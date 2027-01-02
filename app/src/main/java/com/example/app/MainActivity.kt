package com.example.app

import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {
    private var isMono = false
    private var cachedApps: List<android.content.pm.ResolveInfo>? = null
    private val cachedLbls = HashMap<String, String>()
    private val cachedIcons = HashMap<String, android.graphics.drawable.Drawable>()
    private fun preloadApps() {
        Thread {
            val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            val raw = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).filter { it.activityInfo.packageName != packageName }
            raw.forEach { cachedLbls.getOrPut(it.activityInfo.packageName) { it.loadLabel(packageManager).toString() } }
            cachedApps = raw.sortedBy { (cachedLbls[it.activityInfo.packageName] ?: "").lowercase() }
        }.start()
    }
    private val screenOffRx = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { if (getSharedPreferences("ulite_prefs", MODE_PRIVATE).getBoolean("auto_clean_off", true)) Thread { runCatching { PowerEngine.smartScreenOffClean(this@MainActivity, getAllowedPackages()) } }.start() } }
    private lateinit var grid: GridLayout
    private lateinit var appsDrawer: LinearLayout
    private lateinit var tvClock: TextView
    private lateinit var tvBat: TextView
    private lateinit var banner: LinearLayout
    private lateinit var tvAudit: TextView
    private val tickReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { updateHeader()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        grid = findViewById(R.id.gridApps)
        appsDrawer = findViewById(R.id.appsDrawer)
        findViewById<TextView>(R.id.btnCloseDrawer).setOnClickListener { toggleAppsDrawer(false) }
        findViewById<TextView>(R.id.btnAddSlot).setOnClickListener { val pr = getSharedPreferences("ulite_prefs", MODE_PRIVATE); pr.edit().putInt("slot_count", pr.getInt("slot_count", 10) + 1).apply(); renderSlots() }
        findViewById<TextView>(R.id.btnRemoveSlot).setOnClickListener { val pr = getSharedPreferences("ulite_prefs", MODE_PRIVATE); val c = pr.getInt("slot_count", 10); if (c > 1) { pr.edit().remove("slot_${c - 1}").putInt("slot_count", c - 1).apply(); renderSlots() } }
        tvClock = findViewById(R.id.tvClock)
        tvBat = findViewById(R.id.tvBatteryEstimate); tvBat.setOnClickListener { OptimizerDialog.show(this, getAllowedPackages()) { updateHeader() } }
        banner = findViewById(R.id.bannerAudit)
        tvAudit = findViewById(R.id.tvAuditMsg)
        findViewById<Button>(R.id.btnCopyAudit).setOnClickListener { copyAuditError() }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener { openUliteSettings() }
        findViewById<ImageButton>(R.id.btnOptimize).setOnClickListener { v -> if (!v.isEnabled) return@setOnClickListener; v.isEnabled = false; Toast.makeText(this, "Limpiando RAM...", Toast.LENGTH_SHORT).show(); val h = android.os.Handler(android.os.Looper.getMainLooper()); for (i in 1..12) h.postDelayed({ v.rotation = (v.rotation + 30f) % 360f }, i * 25L); val a = getAllowedPackages(); Thread { val msg = PowerEngine.optimizeDevice(this, a); runOnUiThread { v.isEnabled = true; updateHeader(); Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() } }.start() }
        findViewById<ImageButton>(R.id.btnOptimize).setOnLongClickListener { OptimizerDialog.show(this, getAllowedPackages()) { updateHeader() }; true }
        findViewById<TextView>(R.id.btnToggleMono).setOnClickListener {
            isMono = !isMono
            PowerEngine.toggleMono(this, isMono)?.let { showAudit(it) }
        }
        findViewById<TextView>(R.id.btnExitUltra).setOnClickListener { exitUltraMode() }
        runCatching { registerReceiver(screenOffRx, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF)) }
        preloadApps()
        activateUltra()
        applySavedWallpaper()
    }
    private fun activateUltra() {
        getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().putBoolean("active", true).apply()
        renderSlots()
        updateHeader()
        val allowed = getAllowedPackages()
        Thread { val err = PowerEngine.applyUltraMode(this, allowed); if (err != null) runOnUiThread { showAudit(err) } }.start()
    }

    private fun exitUltraMode() {
        getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().putBoolean("active", false).apply()
        val appCtx = applicationContext
        Thread { PowerEngine.restoreNormalMode(appCtx) }.start()
        packageManager.clearPackagePreferredActivities(packageName)
        val home = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        startActivity(Intent.createChooser(home, "Selecciona tu inicio habitual"))
        finish()
    }

    private fun updateHeader() {
        tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        Thread {
            val est = PowerEngine.getBatteryEstimate(this)
        val bLv = registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, 100) ?: 100
        if (bLv in 1..10 && !isMono) { isMono = true; PowerEngine.toggleMono(this, true); runCatching { android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, 0); android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 38) } }
            val blv = registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: 100
            runOnUiThread { tvBat.text = est; val tc = Regex("""\(([0-9.]+)C\)""").find(est)?.groupValues?.get(1)?.toFloatOrNull() ?: 25f; tvBat.setTextColor(when { blv in 1..12 || tc >= 42f -> Color.parseColor("#F87171"); blv in 13..20 || tc >= 38f -> Color.parseColor("#FBBF24"); else -> Color.parseColor("#A3E635") }) }
        }.start()
    }
    private fun renderSlots() {
        grid.removeAllViews()
        val prefs = getSharedPreferences("ulite_prefs", MODE_PRIVATE)
        val total = prefs.getInt("slot_count", 10).coerceAtLeast(1)
        for (idx in 0 until total) {
            val pkg = prefs.getString("slot_$idx", null)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(4, 10, 4, 10)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(idx % 5, 1f)
                    rowSpec = GridLayout.spec(idx / 5)
                    setMargins(4, 8, 4, 8)
                }
            }
            populateCard(card, idx, pkg)
            grid.addView(card)
        }
    }

    private fun populateCard(card: LinearLayout, idx: Int, pkg: String?) {
        val label = TextView(this).apply { setTextColor(Color.WHITE); gravity = Gravity.CENTER; textSize = 11f; maxLines = 2; setPadding(2, 8, 2, 0); setShadowLayer(3f, 0f, 1f, Color.BLACK) }
        if (pkg == null) {
            val plusBox = TextView(this).apply { text = "+"; textSize = 24f; setTextColor(Color.WHITE); alpha = 0.55f; gravity = Gravity.CENTER; setBackgroundResource(R.drawable.bg_slot_circle) }
            card.addView(plusBox, LinearLayout.LayoutParams(112, 112))
            label.text = " "; card.addView(label)
            card.setOnClickListener { pickAppForSlot(idx) }
        } else {
            try {
                val info = packageManager.getApplicationInfo(pkg, 0)
                val frozen = (getSharedPreferences("ulite_prefs", MODE_PRIVATE).getStringSet("frozen_pkgs", emptySet()) ?: emptySet()).contains(pkg) || !info.enabled; val iv = ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(info)); if (frozen) { colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) }); alpha = 0.65f } }; if (frozen) label.setTextColor(Color.parseColor("#999999"))
                card.addView(iv, LinearLayout.LayoutParams(112, 112))
                label.text = packageManager.getApplicationLabel(info)
                card.addView(label)
                card.setOnClickListener { val i = packageManager.getLaunchIntentForPackage(pkg); if (i != null) startActivity(i) else Thread { PowerEngine.ensurePkgReady(this, pkg); runOnUiThread { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } ?: showAudit("No se pudo abrir: $pkg") } }.start() }
                card.setOnLongClickListener { showAppMenu(pkg, idx); true }
            } catch (e: Exception) { showAudit("App no disponible: $pkg") }
        }
    }

    private fun showAppMenu(pkg: String, slotIdx: Int?) {
        val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return
        val nm = packageManager.getApplicationLabel(info).toString()
        val isSys = (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(44, 40, 44, 32); background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.parseColor("#1A1A1A")); cornerRadius = 44f; setStroke(2, Color.parseColor("#333333")) } }
        val hdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, 24) }
        hdr.addView(ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(info)) }, LinearLayout.LayoutParams(76, 76))
        hdr.addView(TextView(this).apply { text = nm; setTextColor(Color.WHITE); textSize = 18f; setTypeface(null, android.graphics.Typeface.BOLD); setPadding(24, 0, 0, 0) })
        box.addView(hdr)
        box.addView(View(this).apply { setBackgroundColor(Color.parseColor("#2C2C2C")) }, LinearLayout.LayoutParams(-1, 2))
        val dlg = AlertDialog.Builder(this).setView(box).create()
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        val opts = mutableListOf(if (slotIdx != null) "Eliminar" else "Abrir sin fijar", "Informacion de la app", "Suspender / Congelar", "Activar")
        if (!isSys) opts.add("Desinstalar")
        opts.forEach { op -> box.addView(TextView(this).apply { text = op; textSize = 15f; setTextColor(when (op) { "Eliminar", "Desinstalar" -> Color.parseColor("#FF7A7A"); "Activar" -> Color.parseColor("#7AE582"); else -> Color.parseColor("#EEEEEE") }); setPadding(8, 30, 8, 30); setOnClickListener { dlg.dismiss(); when (op) { "Eliminar" -> { getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().remove("slot_$slotIdx").apply(); activateUltra() }; "Abrir sin fijar" -> Thread { PowerEngine.ensurePkgReady(this@MainActivity, pkg); runOnUiThread { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } } }.start(); "Informacion de la app" -> startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg"))); "Suspender / Congelar" -> { val pr = getSharedPreferences("ulite_prefs", MODE_PRIVATE); pr.edit().putStringSet("frozen_pkgs", (pr.getStringSet("frozen_pkgs", emptySet()) ?: emptySet()) + pkg).apply(); renderSlots(); Thread { PowerEngine.freezePkg(this@MainActivity, pkg) }.start(); Toast.makeText(this@MainActivity, "$nm suspendida", Toast.LENGTH_SHORT).show() }; "Activar" -> { val pr = getSharedPreferences("ulite_prefs", MODE_PRIVATE); pr.edit().putStringSet("frozen_pkgs", (pr.getStringSet("frozen_pkgs", emptySet()) ?: emptySet()) - pkg).apply(); renderSlots(); Thread { PowerEngine.ensurePkgReady(this@MainActivity, pkg) }.start(); Toast.makeText(this@MainActivity, "$nm activada", Toast.LENGTH_SHORT).show() }; "Desinstalar" -> { val pr = getSharedPreferences("ulite_prefs", MODE_PRIVATE); pr.edit().apply { if (slotIdx != null) remove("slot_$slotIdx"); putStringSet("frozen_pkgs", (pr.getStringSet("frozen_pkgs", emptySet()) ?: emptySet()) - pkg) }.apply(); activateUltra(); Toast.makeText(this@MainActivity, "Limpiando y desinstalando $nm...", Toast.LENGTH_SHORT).show(); Thread { val ok = PowerEngine.cleanUninstallPkg(this@MainActivity, pkg); runOnUiThread { if (ok) Toast.makeText(this@MainActivity, "$nm desinstalada limpiamente", Toast.LENGTH_SHORT).show() else startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg"))) } }.start() } } } }) }
        dlg.show()
    }

    private fun pickAppForSlot(idx: Int) {
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val lbls = cachedLbls
        val icons = cachedIcons
        var apps = cachedApps ?: emptyList()
        val gv = GridView(this).apply { numColumns = 8; setPadding(8, 12, 8, 12); verticalSpacing = 12; horizontalSpacing = 6 }
        val hdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(44, 28, 28, 12) }
        hdr.addView(TextView(this).apply { text = "Elige aplicacion (${idx + 1}/10)"; textSize = 18f; setTextColor(Color.WHITE); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        val btnRef = ImageButton(this).apply { setImageResource(R.drawable.ic_refresh); setBackgroundColor(Color.TRANSPARENT); setPadding(16, 16, 16, 16); contentDescription = "Actualizar" }
        hdr.addView(btnRef)
        val dlg = AlertDialog.Builder(this).setCustomTitle(hdr).setView(gv).create()
        gv.adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(pos: Int) = apps[pos]
            override fun getItemId(pos: Int) = pos.toLong()
            override fun getView(pos: Int, cv: View?, parent: android.view.ViewGroup): View {
                val box = (cv as? LinearLayout) ?: LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(2, 4, 2, 4); addView(ImageView(this@MainActivity).apply { layoutParams = LinearLayout.LayoutParams(64, 64) }); addView(TextView(this@MainActivity).apply { setTextColor(Color.WHITE); textSize = 9f; maxLines = 1; gravity = Gravity.CENTER }) }
                val pkg = apps[pos].activityInfo.packageName
                (box.getChildAt(0) as ImageView).setImageDrawable(icons.getOrPut(pkg) { apps[pos].loadIcon(packageManager) })
                (box.getChildAt(1) as TextView).text = lbls[pkg] ?: pkg
                return box
            }
        }
        gv.setOnItemClickListener { _, _, pos, _ ->
            getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().putString("slot_$idx", apps[pos].activityInfo.packageName).apply()
            dlg.dismiss(); activateUltra()
        }
        fun reloadList(clear: Boolean) {
            if (clear) { lbls.clear(); icons.clear() }
            Thread {
                val fresh = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).filter { it.activityInfo.packageName != packageName }.sortedBy { lbls.getOrPut(it.activityInfo.packageName) { it.loadLabel(packageManager).toString() }.lowercase() }
                cachedApps = fresh
                runOnUiThread { apps = fresh; if (dlg.isShowing) (gv.adapter as BaseAdapter).notifyDataSetChanged() }
            }.start()
        }
        gv.setOnItemLongClickListener { _, _, pos, _ ->
            val ri = apps[pos].activityInfo; val pkg = ri.packageName; val nm = lbls[pkg] ?: pkg
            val isSys = (ri.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            val opts = mutableListOf("Abrir sin fijar", "Informacion de la app", "Suspender / Congelar")
            if (!isSys) opts.add("Desinstalar")
            AlertDialog.Builder(this).setTitle(nm).setItems(opts.toTypedArray()) { _, w ->
                when (opts[w]) {
                    "Abrir sin fijar" -> { dlg.dismiss(); Thread { PowerEngine.ensurePkgReady(this, pkg); runOnUiThread { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } } }.start() }
                    "Informacion de la app" -> startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg")))
                    "Suspender / Congelar" -> { runCatching { packageManager.setApplicationEnabledSetting(pkg, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0) }; reloadList(true); Toast.makeText(this, "$nm suspendida", Toast.LENGTH_SHORT).show() }
                    "Desinstalar" -> { dlg.dismiss(); startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg"))) }
                }
            }.show()
            true
        }
        btnRef.setOnClickListener { v ->
            if (!v.isEnabled) return@setOnClickListener
            v.isEnabled = false
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            for (i in 1..12) h.postDelayed({ v.rotation = (v.rotation + 30f) % 360f }, i * 25L)
            h.postDelayed({ v.isEnabled = true; Toast.makeText(this, "Lista de apps actualizada", Toast.LENGTH_SHORT).show() }, 320L)
            reloadList(true)
        }
        dlg.show()
        reloadList(false)
    }

    private fun getAllowedPackages(): Set<String> {
        val prefs = getSharedPreferences("ulite_prefs", MODE_PRIVATE)
        return (0 until getSharedPreferences("ulite_prefs", MODE_PRIVATE).getInt("slot_count", 10).coerceAtLeast(1)).mapNotNull { prefs.getString("slot_$it", null) }.toSet()
    }

    private fun showAudit(msg: String) { banner.visibility = View.VISIBLE; tvAudit.text = msg }
    private fun copyAuditError() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Ulite Audit", tvAudit.text))
        Toast.makeText(this, R.string.msg_copied, Toast.LENGTH_SHORT).show()
    }
    override fun onResume() {
        super.onResume()
        registerReceiver(tickReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_BATTERY_CHANGED)
        })
        updateHeader()
        preloadApps()
    }
    override fun onPause() { super.onPause(); unregisterReceiver(tickReceiver) }
    private val dtDetector by lazy {
        android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            private var taps = 0; private var lastTap = 0L
            private val h = android.os.Handler(android.os.Looper.getMainLooper())
            private val tapRun = Runnable { val c = taps; taps = 0; if (c == 2) fireG(4) else if (c >= 3) fireG(5) }
            private fun fireG(d: Int): Boolean {
            if (appsDrawer.visibility == View.VISIBLE) { if (d == 0) toggleAppsDrawer(false); return true }
            val a = GestureHelper.getAction(this@MainActivity, d); if (a == 0) return false
            if (a == 9) { toggleAppsDrawer(true); return true }
            GestureHelper.runAction(this@MainActivity, a, { isMono = !isMono; PowerEngine.toggleMono(this@MainActivity, isMono)?.let { showAudit(it) } }, { lockScreenNow() }); return true
        }
        override fun onSingleTapUp(e: android.view.MotionEvent): Boolean { val now = android.os.SystemClock.uptimeMillis(); taps = if (now - lastTap < 340) taps + 1 else 1; lastTap = now; h.removeCallbacks(tapRun); if (taps == 2 && GestureHelper.getAction(this@MainActivity, 5) == 0) { taps = 0; return fireG(4) }; if (taps >= 3) { taps = 0; return fireG(5) }; if (taps == 2) h.postDelayed(tapRun, 230L); return false }
            override fun onLongPress(e: android.view.MotionEvent) { h.removeCallbacks(tapRun); taps = 0; fireG(6) }
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean { h.removeCallbacks(tapRun); taps = 0; val dx = e2.x - (e1?.x ?: e2.x); val dy = e2.y - (e1?.y ?: e2.y); if (kotlin.math.abs(dx) < 110 && kotlin.math.abs(dy) < 110) return false; val dir = if (kotlin.math.abs(dy) > kotlin.math.abs(dx)) (if (dy > 0) 0 else 1) else (if (dx < 0) 2 else 3); return fireG(dir) }
        }).apply { setOnDoubleTapListener(null) }
    }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean { dtDetector.onTouchEvent(ev); return super.dispatchTouchEvent(ev) }
    private fun openUliteSettings() {
        val prefs = getSharedPreferences("ulite_prefs", MODE_PRIVATE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 16) }
        val lbl = TextView(this).apply { textSize = 15f; setPadding(0, 32, 0, 8) }
        val customEt = EditText(this).apply { hint = "Segundos personalizados"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        box.addView(lbl); setupTimeoutSlider(box, lbl, customEt, prefs)
        addWallpaperSection(box)
        box.addView(CheckBox(this).apply { text = "Encender pantalla: Doble toque (GSI)"; isChecked = prefs.getBoolean("dt2w_wake", false); setOnCheckedChangeListener { _, chk -> Thread { PowerEngine.setDoubleTapWake(this@MainActivity, chk); runOnUiThread { Toast.makeText(this@MainActivity, if (chk) "Doble toque encendido: ACTIVADO" else "Doble toque encendido: DESACTIVADO", Toast.LENGTH_SHORT).show() } }.start() } }); box.addView(Button(this).apply { text = "Ajustes Treble (GSI)"; setOnClickListener { runCatching { startActivity(Intent().setClassName("me.phh.treble.app", "me.phh.treble.app.SettingsActivity")) }.onFailure { Toast.makeText(this@MainActivity, "Treble Settings no encontrado", Toast.LENGTH_SHORT).show() } } }); box.addView(Button(this).apply { text = "Control por gestos"; setOnClickListener { GestureHelper.showConfigDialog(this@MainActivity) { ensureLockAdmin() } } })
        box.addView(Button(this).apply { text = "Panel Optimizer (RAM / Red / Apps)"; setOnClickListener { OptimizerDialog.show(this@MainActivity, getAllowedPackages()) { updateHeader() } } })
        AlertDialog.Builder(this).setTitle("Ajustes Ulite").setView(box).setNeutralButton("Ajustes Android") { _, _ -> startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }.setPositiveButton("Guardar") { _, _ -> saveCustomTimeout(customEt, prefs) }.show()
    }
    private fun ensureLockAdmin() {
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val cn = ComponentName(this, ScreenLockAdminReceiver::class.java)
        if (!dpm.isAdminActive(cn)) startActivity(Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, cn))
    }
    private fun lockScreenNow() {
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val cn = ComponentName(this, ScreenLockAdminReceiver::class.java)
        if (dpm.isAdminActive(cn)) dpm.lockNow() else { Thread { runCatching { ProcessBuilder("su", "-c", "input keyevent 26").start() } }.start(); ensureLockAdmin() }
    }
    private fun setupTimeoutSlider(box: LinearLayout, lbl: TextView, et: EditText, prefs: SharedPreferences) {
        val vals = intArrayOf(15000, 30000, 60000, 300000, 600000, 1200000, -1)
        val names = arrayOf("15 seg", "30 seg", "1 min", "5 min", "10 min", "20 min", "Libre")
        val cur = prefs.getInt("screen_timeout_ms", 15000)
        val idx0 = vals.indexOf(cur).let { if (it >= 0) it else 6 }
        if (idx0 == 6) et.setText((cur / 1000).toString())
        et.visibility = if (idx0 == 6) View.VISIBLE else View.GONE
        lbl.text = "Tiempo de Espera: ${names[idx0]}"
        val sb = SeekBar(this).apply { max = 6; progress = idx0 }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) {
                lbl.text = "Tiempo de Espera: ${names[p]}"
                et.visibility = if (p == 6) View.VISIBLE else View.GONE
                if (p < 6) applyTimeoutMs(vals[p], prefs)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        box.addView(sb); box.addView(et)
    }
    private fun saveCustomTimeout(et: EditText, prefs: SharedPreferences) {
        if (et.visibility == View.VISIBLE) {
            val sec = et.text.toString().toIntOrNull()?.coerceIn(5, 86400) ?: return
            applyTimeoutMs(sec * 1000, prefs)
        }
    }
    private fun applyTimeoutMs(ms: Int, prefs: SharedPreferences) {
        prefs.edit().putInt("screen_timeout_ms", ms).apply()
        runCatching { android.provider.Settings.System.putInt(contentResolver, "screen_off_timeout", ms) }
    }
    private fun addWallpaperSection(box: LinearLayout) {
        box.addView(TextView(this).apply { text = "Fondo de Pantalla"; textSize = 15f; setPadding(0, 32, 0, 12) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val bPick = Button(this).apply { text = "Elegir de Galeria"; setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 901) } }
        val bClr = Button(this).apply { text = "Negro AMOLED"; setOnClickListener { java.io.File(filesDir, "ulite_wall.jpg").delete(); applySavedWallpaper() } }
        row.addView(bPick); row.addView(bClr); box.addView(row)
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 901 && res == RESULT_OK) data?.data?.let { u -> runCatching { contentResolver.openInputStream(u)?.use { inp -> java.io.File(filesDir, "ulite_wall.jpg").outputStream().use { inp.copyTo(it) } }; applySavedWallpaper() } }
    }
    private fun applySavedWallpaper() {
        val root = findViewById<View>(R.id.rootFrame); val f = java.io.File(filesDir, "ulite_wall.jpg")
        if (f.exists()) root.background = android.graphics.drawable.Drawable.createFromPath(f.absolutePath) else root.setBackgroundResource(R.color.amoled_black)
    }

    override fun onDestroy() { runCatching { unregisterReceiver(screenOffRx) }; super.onDestroy() }

    private fun toggleAppsDrawer(show: Boolean) {
        val h = resources.displayMetrics.heightPixels.toFloat()
        if (show) {
            if (appsDrawer.visibility == View.VISIBLE) return
            appsDrawer.translationY = h; appsDrawer.alpha = 0f; appsDrawer.visibility = View.VISIBLE
            appsDrawer.animate().translationY(0f).alpha(1f).setDuration(240L).start()
        } else {
            if (appsDrawer.visibility != View.VISIBLE) return
            appsDrawer.animate().translationY(h).alpha(0f).setDuration(200L).withEndAction { appsDrawer.visibility = View.GONE; appsDrawer.translationY = 0f }.start()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (appsDrawer.visibility == View.VISIBLE) toggleAppsDrawer(false) else super.onBackPressed() }
}

package com.example.app

import android.app.*
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothManager
import android.content.*
import android.content.pm.*
import android.graphics.Color
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.*
import android.provider.Settings
import android.widget.*
import java.net.InetSocketAddress
import java.net.Socket

object OptimizerDialog {
    fun show(ctx: Context, allowed: Set<String>, onRefresh: () -> Unit) {
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#0D1117")); setPadding(28, 24, 28, 20) }
        val tabs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val body = ScrollView(ctx).apply { layoutParams = LinearLayout.LayoutParams(-1, 680) }
        val pane = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(4, 16, 4, 8) }
        body.addView(pane)
        val names = arrayOf("RAM", "Apps", "Red", "Seguridad")
        val btns = Array(4) { i -> Button(ctx).apply { text = names[i]; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) } }

        var applyBtn: Button? = null; val sel = LinkedHashSet<String>()
        fun drawTab(idx: Int) {
            sel.clear(); applyBtn?.apply { text = "APLICAR (0)"; isEnabled = false; visibility = if (idx == 1) android.view.View.VISIBLE else android.view.View.GONE }
            pane.removeAllViews()
            btns.forEachIndexed { j, b -> b.setTextColor(if (j == idx) Color.parseColor("#4ADE80") else Color.LTGRAY) }
            val pm = ctx.packageManager
            if (idx == 0) {
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                val st = StatFs(Environment.getDataDirectory().path)
                val bSt = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val temp = (bSt?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
                pane.addView(TextView(ctx).apply { text = "${Build.MODEL} - Android ${Build.VERSION.RELEASE}\nRAM libre: ${mi.availMem / 1048576} MB / ${mi.totalMem / 1048576} MB\nAlmacenamiento libre: ${st.availableBytes / 1073741824} GB | Temp: ${temp} C"; setTextColor(Color.WHITE); textSize = 13f })
                val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 12, 0, 12) }
                row.addView(Button(ctx).apply { text = "Liberar RAM + Cache"; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { isEnabled = false; Thread { val m = PowerEngine.optimizeDevice(ctx, allowed); post { onRefresh(); Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show(); drawTab(0) } }.start() } })
                pane.addView(row)
                val prot = setOf(ctx.packageName, "android", "com.android.systemui", "com.google.android.gms", "com.android.vending") + allowed
                am.runningAppProcesses?.take(12)?.forEach { pr ->
                    val tag = if (pr.pkgList.any { it in prot }) " [PROTEGIDO]" else ""
                    pane.addView(TextView(ctx).apply { text = "- ${pr.processName.substringAfterLast(".")}$tag"; setTextColor(if (tag.isNotEmpty()) Color.parseColor("#4ADE80") else Color.LTGRAY); textSize = 12f; setPadding(0, 4, 0, 4) })
                }
            } else if (idx == 1) {
                val dis = pm.getInstalledApplications(0).filter { !it.enabled && it.packageName != ctx.packageName }
                pane.addView(TextView(ctx).apply { text = "Apps deshabilitadas (${dis.size}):"; setTextColor(Color.parseColor("#4ADE80")); textSize = 13f })
                val ign = PowerEngine.getIgnored(ctx); dis.take(15).forEach { ai -> val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }; row.addView(Button(ctx).apply { text = "Abrir temp: ${ai.loadLabel(pm)}"; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { Thread { PowerEngine.ensurePkgReady(ctx, ai.packageName); android.os.Handler(android.os.Looper.getMainLooper()).post { onRefresh(); pm.getLaunchIntentForPackage(ai.packageName)?.let { ctx.startActivity(it) } ?: drawTab(1) } }.start() } }); row.addView(CheckBox(ctx).apply { text = "Ignorar"; setTextColor(Color.WHITE); textSize = 11f; isChecked = ai.packageName in ign; setOnCheckedChangeListener { _, chk -> if (chk) sel.add(ai.packageName) else sel.remove(ai.packageName); applyBtn?.apply { isEnabled = sel.isNotEmpty(); text = "APLICAR (${sel.size})" } } }); pane.addView(row) }; if (ign.isNotEmpty()) { pane.addView(TextView(ctx).apply { text = "\nApps ignoradas (${ign.size}):"; setTextColor(Color.parseColor("#60A5FA")); textSize = 13f }); ign.forEach { pkg -> val lbl = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg); pane.addView(Button(ctx).apply { text = "Quitar ignorada: $lbl"; textSize = 11f; setOnClickListener { PowerEngine.unignorePkg(ctx, pkg); drawTab(1) } }) } }
                val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
                val now = System.currentTimeMillis()
                val used = usm.queryUsageStats(UsageStatsManager.INTERVAL_MONTHLY, now - 2592000000L, now).filter { it.totalTimeInForeground > 60000L }.map { it.packageName }.toSet()
                val unused = pm.getInstalledApplications(0).filter { it.enabled && (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName !in used && it.packageName !in allowed && it.packageName !in ign && it.packageName != ctx.packageName }
                pane.addView(TextView(ctx).apply { text = "\nApps sin usar 30d (${unused.size}):"; setTextColor(Color.parseColor("#FBBF24")); textSize = 13f })
                unused.take(12).forEach { ai ->
                    pane.addView(Button(ctx).apply { text = "Congelar: ${ai.loadLabel(pm)}"; textSize = 11f; setOnClickListener { runCatching { pm.setApplicationEnabledSetting(ai.packageName, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0) }; drawTab(1) } })
                }
            }

            else if (idx == 2) {
                val rRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                rRow.addView(Button(ctx).apply { text = "Wi-Fi"; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager; runCatching { wm.isWifiEnabled = !wm.isWifiEnabled }; Toast.makeText(ctx, "Wi-Fi alternado", Toast.LENGTH_SHORT).show() } })
                rRow.addView(Button(ctx).apply { text = "Datos"; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { val on = Settings.Global.getInt(ctx.contentResolver, "mobile_data", 1) == 1; runCatching { Runtime.getRuntime().exec(arrayOf("sh", "-c", if (on) "svc data disable" else "svc data enable")).waitFor() }; Toast.makeText(ctx, if (on) "Datos OFF" else "Datos ON", Toast.LENGTH_SHORT).show() } })
                rRow.addView(Button(ctx).apply { text = "BT"; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { val ba = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter; runCatching { if (ba?.isEnabled == true) ba.disable() else ba?.enable() }; Toast.makeText(ctx, "Bluetooth alternado", Toast.LENGTH_SHORT).show() } })
                pane.addView(rRow)
                val dnsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 8, 0, 8) }
                listOf("Auto" to "opportunistic", "1.1.1.1" to "one.one.one.one", "AdGuard" to "https://adguard.com").forEach { (lbl, host) ->
                    dnsRow.addView(Button(ctx).apply { text = lbl; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { runCatching { if (host == "opportunistic") Settings.Global.putString(ctx.contentResolver, "private_dns_mode", host) else { Settings.Global.putString(ctx.contentResolver, "private_dns_mode", "hostname"); Settings.Global.putString(ctx.contentResolver, "private_dns_specifier", host) } }; Toast.makeText(ctx, "DNS: $lbl", Toast.LENGTH_SHORT).show() } })
                }
                pane.addView(dnsRow)
                val pingTv = TextView(ctx).apply { text = "Ping 1.1.1.1: listo para medir"; setTextColor(Color.WHITE); textSize = 12f; setPadding(0, 8, 0, 8) }
                pane.addView(pingTv)
                pane.addView(Button(ctx).apply { text = "Medir Ping real"; setOnClickListener { Thread { val t0 = SystemClock.elapsedRealtime(); val ok = runCatching { Socket().use { it.connect(InetSocketAddress("1.1.1.1", 53), 1500) }; true }.getOrDefault(false); val ms = SystemClock.elapsedRealtime() - t0; Handler(Looper.getMainLooper()).post { pingTv.text = if (ok) "Ping 1.1.1.1: ${ms} ms" else "Sin conexion" } }.start() } })
            } else {
                val sens = setOf("android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.SYSTEM_ALERT_WINDOW", "android.permission.BIND_ACCESSIBILITY_SERVICE")
                val ext = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).filter { pi ->
                    val ai = pi.applicationInfo ?: return@filter false
                    (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && pi.packageName != ctx.packageName && (pi.requestedPermissions?.any { it in sens } == true)
                }
                pane.addView(TextView(ctx).apply { text = "Apps con permisos sensibles (${ext.size}):"; setTextColor(Color.parseColor("#F87171")); textSize = 13f })
                ext.forEach { pi ->
                    val lbl = pi.applicationInfo?.loadLabel(pm) ?: pi.packageName
                    pane.addView(Button(ctx).apply { text = "Revisar: $lbl"; textSize = 11f; setOnClickListener { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${pi.packageName}"))) } })
                }
            }
        }
        btns.forEachIndexed { i, b -> b.setOnClickListener { drawTab(i) }; tabs.addView(b) }
        root.addView(tabs); root.addView(body); drawTab(0)
        val dlg = AlertDialog.Builder(ctx).setTitle("Ulite Optimizer").setView(root).setNeutralButton("APLICAR (0)", null).setPositiveButton("Cerrar", null).create(); dlg.show(); applyBtn = dlg.getButton(AlertDialog.BUTTON_NEUTRAL).apply { visibility = android.view.View.GONE; isEnabled = false; setOnClickListener { val batch = sel.toSet(); if (batch.isNotEmpty()) { isEnabled = false; Thread { PowerEngine.ignoreAndEnableAll(ctx, batch); android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, "${batch.size} apps ignoradas y habilitadas", Toast.LENGTH_SHORT).show(); drawTab(1); onRefresh() } }.start() } } }
    }
}

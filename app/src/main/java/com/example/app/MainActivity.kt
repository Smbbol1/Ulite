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
    private lateinit var grid: GridLayout
    private lateinit var tvClock: TextView
    private lateinit var tvBat: TextView
    private lateinit var banner: LinearLayout
    private lateinit var tvAudit: TextView
    private val tickReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { updateHeader() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        grid = findViewById(R.id.gridApps)
        tvClock = findViewById(R.id.tvClock)
        tvBat = findViewById(R.id.tvBatteryEstimate)
        banner = findViewById(R.id.bannerAudit)
        tvAudit = findViewById(R.id.tvAuditMsg)
        findViewById<Button>(R.id.btnCopyAudit).setOnClickListener { copyAuditError() }
        findViewById<Button>(R.id.btnToggleMono).setOnClickListener {
            isMono = !isMono
            PowerEngine.toggleMono(this, isMono)?.let { showAudit(it) }
        }
        findViewById<Button>(R.id.btnExitUltra).setOnClickListener { exitUltraMode() }
        activateUltra()
    }
    private fun activateUltra() {
        getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().putBoolean("active", true).apply()
        PowerEngine.applyUltraMode(this, getAllowedPackages())?.let { showAudit(it) }
        renderSlots()
        updateHeader()
    }

    private fun exitUltraMode() {
        getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().putBoolean("active", false).apply()
        PowerEngine.restoreNormalMode(this)
        packageManager.clearPackagePreferredActivities(packageName)
        val home = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        startActivity(Intent.createChooser(home, "Selecciona tu inicio habitual"))
        finish()
    }

    private fun updateHeader() {
        tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        tvBat.text = PowerEngine.getBatteryEstimate(this)
    }
    private fun renderSlots() {
        grid.removeAllViews()
        val prefs = getSharedPreferences("ulite_prefs", MODE_PRIVATE)
        for (idx in 0 until 10) {
            val pkg = prefs.getString("slot_$idx", null)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#0D0D0D"))
                setPadding(4, 6, 4, 6)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = 0
                    columnSpec = GridLayout.spec(idx % 5, 1f)
                    rowSpec = GridLayout.spec(idx / 5, 1f)
                    setMargins(4, 4, 4, 4)
                }
            }
            populateCard(card, idx, pkg)
            grid.addView(card)
        }
    }
    private fun populateCard(card: LinearLayout, idx: Int, pkg: String?) {
        val label = TextView(this).apply { setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        if (pkg == null) {
            label.text = "+"
            label.textSize = 28f
            card.addView(label)
            card.setOnClickListener { pickAppForSlot(idx) }
        } else {
            try {
                val info = packageManager.getApplicationInfo(pkg, 0)
                val iv = ImageView(this).apply { setImageDrawable(packageManager.getApplicationIcon(info)) }
                card.addView(iv, LinearLayout.LayoutParams(72, 72))
                label.text = packageManager.getApplicationLabel(info)
                label.textSize = 10f; label.maxLines = 1
                card.addView(label)
                card.setOnClickListener { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } }
                card.setOnLongClickListener {
                    getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().remove("slot_$idx").apply()
                    activateUltra(); true
                }
            } catch (e: Exception) { showAudit("App no disponible: $pkg") }
        }
    }
    private fun pickAppForSlot(idx: Int) {
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString() }
        val names = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Elige aplicacion (${idx + 1}/10)")
            .setItems(names) { _, which ->
                val chosen = apps[which].activityInfo.packageName
                getSharedPreferences("ulite_prefs", MODE_PRIVATE).edit().putString("slot_$idx", chosen).apply()
                activateUltra()
            }.show()
    }

    private fun getAllowedPackages(): Set<String> {
        val prefs = getSharedPreferences("ulite_prefs", MODE_PRIVATE)
        return (0 until 10).mapNotNull { prefs.getString("slot_$it", null) }.toSet()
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
    }
    override fun onPause() { super.onPause(); unregisterReceiver(tickReceiver) }
}

package com.example.app

import android.bluetooth.BluetoothManager
import android.content.*
import android.os.BatteryManager
import android.provider.Settings
import kotlin.math.abs

object PowerEngine {
    fun getBatteryEstimate(ctx: Context): String {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val st = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lv = st?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 50
        val uAh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val uA = abs(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE))
        val hrs = if (uAh > 0 && uA > 1000) ((uAh.toDouble() / uA) * 1.55).toInt() else (lv * 0.48).toInt()
        return "Bateria: $lv%  |  Est. ${hrs / 24}d ${hrs % 24}h restantes"
    }

    fun toggleMono(ctx: Context, enable: Boolean): String? = try {
        Settings.Secure.putInt(ctx.contentResolver, "accessibility_display_daltonizer_enabled", if (enable) 1 else 0)
        if (enable) Settings.Secure.putInt(ctx.contentResolver, "accessibility_display_daltonizer", 0)
        null
    } catch (e: Exception) { "Sin permiso WRITE_SECURE_SETTINGS: ${e.message}" }

    fun applyUltraMode(ctx: Context, allowedPkgs: Set<String>): String? {
        val errs = mutableListOf<String>()
        val cr = ctx.contentResolver
        val prefs = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        try {
            Settings.Global.putInt(cr, "low_power", 1)
            Settings.Global.putInt(cr, "restrict_background_data", 1)
            Settings.Global.putString(cr, "device_idle_constants", "inactive_to=5000,sensing_to=0,locating_to=0,motion_inactive_to=0")
            Settings.Global.putFloat(cr, "window_animation_scale", 0f)
            Settings.Global.putFloat(cr, "transition_animation_scale", 0f)
            Settings.Global.putFloat(cr, "animator_duration_scale", 0f)
            Settings.System.putFloat(cr, "peak_refresh_rate", 60f)
            Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 15000)
            ContentResolver.setMasterSyncAutomatically(false)
            val prevLoc = Settings.Secure.getInt(cr, Settings.Secure.LOCATION_MODE, 0)
            if (prevLoc != 0) { prefs.edit().putInt("prev_loc", prevLoc).apply(); Settings.Secure.putInt(cr, Settings.Secure.LOCATION_MODE, 0) }
            val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (bt != null && bt.isEnabled) { prefs.edit().putBoolean("prev_bt", true).apply(); @Suppress("DEPRECATION") bt.disable() }
        } catch (e: Exception) { errs.add("Ajustes: ${e.message}") }
        suspendOthers(ctx, allowedPkgs, true)?.let { errs.add(it) }
        return if (errs.isEmpty()) null else errs.joinToString(" | ")
    }

    fun restoreNormalMode(ctx: Context): String? {
        val errs = mutableListOf<String>()
        val cr = ctx.contentResolver
        val prefs = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        try {
            toggleMono(ctx, false)
            Settings.Global.putInt(cr, "low_power", 0)
            Settings.Global.putInt(cr, "restrict_background_data", 0)
            Settings.Global.putString(cr, "device_idle_constants", null)
            Settings.Global.putFloat(cr, "window_animation_scale", 1f)
            Settings.Global.putFloat(cr, "transition_animation_scale", 1f)
            Settings.Global.putFloat(cr, "animator_duration_scale", 1f)
            Settings.System.putFloat(cr, "peak_refresh_rate", 120f)
            Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
            ContentResolver.setMasterSyncAutomatically(true)
            val prevLoc = prefs.getInt("prev_loc", 0)
            if (prevLoc != 0) { Settings.Secure.putInt(cr, Settings.Secure.LOCATION_MODE, prevLoc); prefs.edit().remove("prev_loc").apply() }
            if (prefs.getBoolean("prev_bt", false)) {
                val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                @Suppress("DEPRECATION") bt?.enable()
                prefs.edit().remove("prev_bt").apply()
            }
        } catch (e: Exception) { errs.add("Restaurar: ${e.message}") }
        suspendOthers(ctx, emptySet(), false)?.let { errs.add(it) }
        return if (errs.isEmpty()) null else errs.joinToString(" | ")
    }

    private fun suspendOthers(ctx: Context, allowed: Set<String>, suspend: Boolean): String? = try {
        val pm = ctx.packageManager
        val ime = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore("/")
        val safe = setOf(ctx.packageName, "android", "com.android.systemui", "com.android.settings", "com.android.phone", "com.google.android.gms", "com.google.android.gsf", ime ?: "")
        val targets = pm.getInstalledApplications(0).map { it.packageName }.filter { it !in safe && it !in allowed }.toTypedArray()
        val m = pm.javaClass.methods.firstOrNull { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }
        if (targets.isNotEmpty() && m != null) m.invoke(pm, targets, suspend, null, null, null)
        null
    } catch (e: Exception) { "Suspend: ${e.message}" }
}

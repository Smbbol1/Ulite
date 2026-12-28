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

    fun toggleMono(ctx: Context, enable: Boolean): String? = runCatching {
        Settings.Secure.putInt(ctx.contentResolver, "accessibility_display_daltonizer_enabled", if (enable) 1 else 0)
        if (enable) Settings.Secure.putInt(ctx.contentResolver, "accessibility_display_daltonizer", 0)
    }.exceptionOrNull()?.let { "B/N: ${it.message}" }

    fun applyUltraMode(ctx: Context, allowedPkgs: Set<String>): String? {
        val cr = ctx.contentResolver
        val prefs = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        runCatching { Settings.Global.putInt(cr, "low_power", 1) }
        runCatching { Settings.Global.putInt(cr, "restrict_background_data", 1) }
        runCatching { Settings.Global.putString(cr, "device_idle_constants", "inactive_to=5000,sensing_to=0,locating_to=0,motion_inactive_to=0") }
        runCatching {
            Settings.Global.putFloat(cr, "window_animation_scale", 0f)
            Settings.Global.putFloat(cr, "transition_animation_scale", 0f)
            Settings.Global.putFloat(cr, "animator_duration_scale", 0f)
        }
        runCatching { Settings.System.putFloat(cr, "peak_refresh_rate", 60f) }
        runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 15000) }
        runCatching { ContentResolver.setMasterSyncAutomatically(false) }
        runCatching {
            val prevLoc = Settings.Secure.getInt(cr, Settings.Secure.LOCATION_MODE, 0)
            if (prevLoc != 0) { prefs.edit().putInt("prev_loc", prevLoc).apply(); Settings.Secure.putInt(cr, Settings.Secure.LOCATION_MODE, 0) }
        }
        runCatching {
            val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (bt != null && bt.isEnabled) { prefs.edit().putBoolean("prev_bt", true).apply(); @Suppress("DEPRECATION") bt.disable() }
        }
        return suspendOthers(ctx, allowedPkgs, true)
    }

    fun restoreNormalMode(ctx: Context): String? {
        val cr = ctx.contentResolver
        val prefs = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        toggleMono(ctx, false)
        runCatching { Settings.Global.putInt(cr, "low_power", 0) }
        runCatching { Settings.Global.putInt(cr, "restrict_background_data", 0) }
        runCatching { Settings.Global.putString(cr, "device_idle_constants", null) }
        runCatching {
            Settings.Global.putFloat(cr, "window_animation_scale", 1f)
            Settings.Global.putFloat(cr, "transition_animation_scale", 1f)
            Settings.Global.putFloat(cr, "animator_duration_scale", 1f)
        }
        runCatching { Settings.System.putFloat(cr, "peak_refresh_rate", 120f) }
        runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000) }
        runCatching { ContentResolver.setMasterSyncAutomatically(true) }
        runCatching {
            val prevLoc = prefs.getInt("prev_loc", 0)
            if (prevLoc != 0) { Settings.Secure.putInt(cr, Settings.Secure.LOCATION_MODE, prevLoc); prefs.edit().remove("prev_loc").apply() }
        }
        runCatching {
            if (prefs.getBoolean("prev_bt", false)) {
                val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                @Suppress("DEPRECATION") bt?.enable()
                prefs.edit().remove("prev_bt").apply()
            }
        }
        return suspendOthers(ctx, emptySet(), false)
    }

    private fun suspendOthers(ctx: Context, allowed: Set<String>, suspend: Boolean): String? = runCatching {
        val pm = ctx.packageManager
        val ime = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore("/")
        val safe = setOf(ctx.packageName, "android", "com.android.systemui", "com.android.settings", "com.android.phone", "com.google.android.gms", "com.google.android.gsf", ime ?: "")
        val targets = pm.getInstalledApplications(0).map { it.packageName }.filter { it !in safe && it !in allowed }.toTypedArray()
        val m = pm.javaClass.methods.firstOrNull { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }
        if (targets.isNotEmpty() && m != null) m.invoke(pm, targets, suspend, null, null, null)
    }.exceptionOrNull()?.let { "Suspend: ${it.cause?.message ?: it.message}" }
}

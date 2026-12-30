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
        runCatching { if (!prefs.contains("prev_timeout")) prefs.edit().putInt("prev_timeout", Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)).apply(); Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, prefs.getInt("screen_timeout_ms", 15000)) }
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
        runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, prefs.getInt("prev_timeout", 60000)); prefs.edit().remove("prev_timeout").apply() }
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

    private fun suspendOthers(ctx: Context, allowed: Set<String>, suspend: Boolean): String? {
        val pm = ctx.packageManager; val cr = ctx.contentResolver
        val prefs = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        val ime = Settings.Secure.getString(cr, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore("/")
        val core = setOf(ctx.packageName, "android", "com.android.systemui", "com.android.settings", "com.android.providers.settings", "com.android.phone", "com.android.server.telecom", "com.google.android.gms", "com.google.android.gsf", ime ?: "")
        if (!suspend) {
            if (prefs.contains("prev_zen")) { runCatching { Settings.Global.putInt(cr, "zen_mode", prefs.getInt("prev_zen", 0)) }; prefs.edit().remove("prev_zen").apply() }
            val dis = prefs.getStringSet("disabled_pkgs", emptySet()) ?: emptySet()
            val all = (pm.getInstalledApplications(0).map { it.packageName } + dis).distinct().filter { it !in core }
            runCatching { val m = pm.javaClass.methods.first { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }; m.invoke(pm, all.toTypedArray(), false, null, null, null) }
            val sh = (all.map { "pm unsuspend $it" } + dis.map { "pm enable $it" }).joinToString("; ")
            prefs.edit().remove("disabled_pkgs").apply()
            return runCatching { if (sh.isNotEmpty()) ProcessBuilder("su", "-c", sh).start().waitFor() }.exceptionOrNull()?.let { "Restore: ${it.message}" }
        }
        val hasPhone = allowed.any { it.contains("dialer") || it.contains("contacts") || it.contains("phone") }
        if (!hasPhone) { if (!prefs.contains("prev_zen")) prefs.edit().putInt("prev_zen", Settings.Global.getInt(cr, "zen_mode", 0)).apply(); runCatching { Settings.Global.putInt(cr, "zen_mode", 2) } }
        val targets = pm.getInstalledApplications(0).filter { it.packageName !in core && it.packageName !in allowed }
        val pkgs = targets.map { it.packageName }.toTypedArray()
        if (pkgs.isEmpty()) return null
        runCatching { val m = pm.javaClass.methods.first { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }; m.invoke(pm, pkgs, true, null, null, null) }
        val toDisable = targets.filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_PERSISTENT) == 0 && (it.packageName.contains("dialer") || it.packageName.contains("incallui") || (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0) }.map { it.packageName }
        prefs.edit().putStringSet("disabled_pkgs", toDisable.toSet()).apply()
        return runCatching {
            val sh = (pkgs.map { "pm suspend $it; am force-stop $it" } + toDisable.map { "pm disable-user --user 0 $it" }).joinToString("; ")
            val p = ProcessBuilder("su", "-c", sh).redirectErrorStream(true).start()
            if (p.waitFor() != 0) throw RuntimeException(p.inputStream.bufferedReader().readText().trim())
        }.exceptionOrNull()?.let { "Suspend: ${it.message}" }
    }
}

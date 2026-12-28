package com.example.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
        val hrs = if (uAh > 0 && uA > 1000) ((uAh.toDouble() / uA) * 1.45).toInt() else (lv * 0.45).toInt()
        val d = hrs / 24
        val h = hrs % 24
        return "Bateria: $lv%  |  Est. ${d}d ${h}h restantes"
    }
    fun toggleMono(ctx: Context, enable: Boolean): String? = try {
        val cr = ctx.contentResolver
        Settings.Secure.putInt(cr, "accessibility_display_daltonizer_enabled", if (enable) 1 else 0)
        if (enable) Settings.Secure.putInt(cr, "accessibility_display_daltonizer", 0)
        null
    } catch (e: Exception) { "Sin permiso WRITE_SECURE_SETTINGS: ${e.message}" }

    fun applyUltraMode(ctx: Context, allowedPkgs: Set<String>): String? {
        val errs = mutableListOf<String>()
        val cr = ctx.contentResolver
        try {
            Settings.Global.putInt(cr, "low_power", 1)
            Settings.Global.putString(cr, "device_idle_constants", "inactive_to=5000,sensing_to=0,locating_to=0,motion_inactive_to=0")
            Settings.Global.putFloat(cr, "window_animation_scale", 0f)
            Settings.Global.putFloat(cr, "transition_animation_scale", 0f)
            Settings.Global.putFloat(cr, "animator_duration_scale", 0f)
            Settings.System.putFloat(cr, "peak_refresh_rate", 60f)
            Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 15000)
            ContentResolver.setMasterSyncAutomatically(false)
        } catch (e: Exception) { errs.add("Ajustes: ${e.message}") }
        suspendOthers(ctx, allowedPkgs, true)?.let { errs.add(it) }
        return if (errs.isEmpty()) null else errs.joinToString(" | ")
    }
    fun restoreNormalMode(ctx: Context): String? {
        val errs = mutableListOf<String>()
        val cr = ctx.contentResolver
        try {
            toggleMono(ctx, false)
            Settings.Global.putInt(cr, "low_power", 0)
            Settings.Global.putString(cr, "device_idle_constants", null)
            Settings.Global.putFloat(cr, "window_animation_scale", 1f)
            Settings.Global.putFloat(cr, "transition_animation_scale", 1f)
            Settings.Global.putFloat(cr, "animator_duration_scale", 1f)
            Settings.System.putFloat(cr, "peak_refresh_rate", 120f)
            Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
            ContentResolver.setMasterSyncAutomatically(true)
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

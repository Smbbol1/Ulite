package com.example.app

import android.app.ActivityManager
import android.bluetooth.BluetoothManager
import android.content.*
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.provider.Settings
import kotlin.math.abs

object PowerEngine {
    fun getIgnored(ctx: Context): Set<String> = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE).getStringSet("ignored_pkgs", emptySet()) ?: emptySet()
    fun ignoreAndEnable(ctx: Context, pkg: String) { val pr = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE); pr.edit().putStringSet("ignored_pkgs", getIgnored(ctx) + pkg).apply(); ensurePkgReady(ctx, pkg) }
    fun ignoreAndEnableAll(ctx: Context, pkgs: Set<String>) { if (pkgs.isEmpty()) return; val pr = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE); pr.edit().putStringSet("ignored_pkgs", getIgnored(ctx) + pkgs).apply(); pkgs.forEach { ensurePkgReady(ctx, it) } }
    fun unignorePkg(ctx: Context, pkg: String) { val pr = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE); pr.edit().putStringSet("ignored_pkgs", getIgnored(ctx) - pkg).apply() }
    fun setDoubleTapWake(ctx: Context, enable: Boolean) { val pr = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE); pr.edit().putBoolean("dt2w_wake", enable).apply(); val v = if (enable) 1 else 0; runCatching { Settings.Secure.putInt(ctx.contentResolver, "double_tap_to_wake", v) }; if (hasSu()) { val cmd = "settings put secure double_tap_to_wake $v; setprop persist.sys.phh.samsung.double_tap_to_wake $v; [ -w /sys/class/sec/tsp/cmd ] && echo aot_enable,$v > /sys/class/sec/tsp/cmd"; runCatching { ProcessBuilder("su", "-c", cmd).start().waitFor() } } }
    fun smartScreenOffClean(ctx: Context, allowed: Set<String>) { val pr = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE); val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager; val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }; val pct = (mi.availMem * 100) / mi.totalMem.coerceAtLeast(1L); val now = System.currentTimeMillis(); val last = pr.getLong("last_clean_ts", 0L); if (pct < 30L || now - last >= 600000L) { pr.edit().putLong("last_clean_ts", now).apply(); optimizeDevice(ctx, allowed) }; if (pr.getBoolean("active", false)) suspendOthers(ctx, allowed, true) }
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    fun freezePkg(ctx: Context, pkg: String) { val pm = ctx.packageManager; runCatching { pm.setApplicationEnabledSetting(pkg, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0) }; runCatching { val m = pm.javaClass.methods.firstOrNull { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }; m?.invoke(pm, arrayOf(pkg), true, null, null, null) }; if (hasSu()) runCatching { ProcessBuilder("su", "-c", "pm suspend $pkg; pm disable-user --user 0 $pkg").start().waitFor() } }
    fun cleanUninstallPkg(ctx: Context, pkg: String): Boolean { val pm = ctx.packageManager; val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager; runCatching { pm.javaClass.methods.firstOrNull { it.name == "deleteApplicationCacheFiles" }?.invoke(pm, pkg, null) }; runCatching { am.javaClass.methods.firstOrNull { it.name == "clearApplicationUserData" }?.invoke(am, pkg, null) }; runCatching { am.javaClass.methods.firstOrNull { it.name == "forceStopPackage" }?.invoke(am, pkg) }; if (hasSu()) { val rc = runCatching { ProcessBuilder("su", "-c", "rm -rf /data/data/$pkg/cache /data/user/0/$pkg/cache /sdcard/Android/data/$pkg/cache; pm clear $pkg; am force-stop $pkg; pm uninstall $pkg").start().waitFor() }.getOrDefault(-1); if (rc == 0) return true }; return false }
    fun ensurePkgReady(ctx: Context, pkg: String) { val pm = ctx.packageManager; runCatching { pm.setApplicationEnabledSetting(pkg, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0) }; runCatching { val m = pm.javaClass.methods.first { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }; m.invoke(pm, arrayOf(pkg), false, null, null, null) }; if (hasSu()) runCatching { ProcessBuilder("su", "-c", "pm unsuspend $pkg; pm enable $pkg").start().waitFor() } }
    fun getBatteryEstimate(ctx: Context): String {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val st = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lv = st?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)?.coerceIn(0, 100) ?: 50
        val status = st?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        if (status == BatteryManager.BATTERY_STATUS_CHARGING) return "Bateria: $lv%  |  Cargando..."
        val rawCap = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val remMah = when { rawCap > 100_000L -> rawCap / 1000.0; rawCap > 0L -> rawCap.toDouble(); else -> lv * 45.0 }
        val rawCur = abs(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)).takeIf { it > 0L } ?: abs(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
        val activeMa = when { rawCur > 10_000L -> rawCur / 1000.0; rawCur > 0L -> rawCur.toDouble(); else -> 220.0 }.coerceIn(60.0, 900.0)
        val ultraAvgMa = (activeMa * 0.12 + 28.0).coerceIn(32.0, 120.0)
        val hrs = (remMah / ultraAvgMa).toInt().coerceAtLeast(if (lv > 0) 1 else 0)
        val temp = (st?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return "Bateria: $lv% (${temp}C) | Est. ${hrs / 24}d ${hrs % 24}h | RAM: ${mi.availMem / 1048576}MB"
    }

    fun toggleMono(ctx: Context, enable: Boolean): String? = runCatching {
        Settings.Secure.putInt(ctx.contentResolver, "accessibility_display_daltonizer_enabled", if (enable) 1 else 0)
        if (enable) Settings.Secure.putInt(ctx.contentResolver, "accessibility_display_daltonizer", 0)
    }.exceptionOrNull()?.let { "B/N: ${it.message}" }

    fun applyUltraMode(ctx: Context, allowedPkgs: Set<String>): String? {
        if (!busy.compareAndSet(false, true)) return null
        try {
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
        } finally { busy.set(false) }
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

    fun optimizeDevice(ctx: Context, allowed: Set<String>): String { val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager; val pm = ctx.packageManager; val mi1 = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }; val core = setOf(ctx.packageName, "android", "com.android.systemui", "com.android.settings", "com.android.phone", "com.google.android.gms") + allowed + getIgnored(ctx); val fs = runCatching { am.javaClass.getMethod("forceStopPackage", String::class.java) }.getOrNull(); val dc = pm.javaClass.methods.firstOrNull { it.name == "deleteApplicationCacheFiles" }; val running = am.runningAppProcesses?.flatMap { it.pkgList.toList() }?.distinct()?.filter { it !in core } ?: emptyList(); running.forEach { pkg -> runCatching { am.killBackgroundProcesses(pkg) }; runCatching { fs?.invoke(am, pkg) }; runCatching { dc?.invoke(pm, pkg, null) } }; runCatching { pm.javaClass.methods.firstOrNull { it.name == "freeStorageAndNotify" }?.let { m -> if (m.parameterTypes.size == 2) m.invoke(pm, Long.MAX_VALUE, null) else m.invoke(pm, null, Long.MAX_VALUE, 0, null) } }; runCatching { Runtime.getRuntime().exec(arrayOf("sh", "-c", "cmd deviceidle force-idle; am send-trim-memory --user 0 ALL BACKGROUND")) }; val mi2 = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }; val freed = ((mi2.availMem - mi1.availMem) / 1048576L).coerceAtLeast(0L); val pct = ((mi2.availMem * 100) / mi2.totalMem.coerceAtLeast(1L)).toInt(); return "Turbo: +${freed} MB RAM (${pct}% libre) | Cache y Doze OK" }

    private fun hasSu(): Boolean = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su").any { java.io.File(it).exists() }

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
            dis.forEach { runCatching { pm.setApplicationEnabledSetting(it, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0) } }
            prefs.edit().remove("disabled_pkgs").apply()
            if (hasSu()) {
                val sh = (all.map { "pm unsuspend $it" } + dis.map { "pm enable $it" }).joinToString("; ")
                if (sh.isNotEmpty()) runCatching { ProcessBuilder("su", "-c", sh).start().waitFor() }
            }
            return null
        }
        val hasPhone = allowed.any { it.contains("dialer") || it.contains("contacts") || it.contains("phone") }
        if (!hasPhone) { if (!prefs.contains("prev_zen")) prefs.edit().putInt("prev_zen", Settings.Global.getInt(cr, "zen_mode", 0)).apply(); runCatching { Settings.Global.putInt(cr, "zen_mode", 2) } }
        val allowArr = allowed.filter { it !in core }.toTypedArray()
        if (allowArr.isNotEmpty()) {
            runCatching { val m = pm.javaClass.methods.first { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }; m.invoke(pm, allowArr, false, null, null, null) }
            if (hasSu()) { val u = allowArr.joinToString(";") { "pm unsuspend $it;pm enable $it" }; runCatching { ProcessBuilder("su", "-c", u).start().waitFor() } }
        }
        val targets = pm.getInstalledApplications(0).filter { it.packageName !in core && it.packageName !in allowed }
        val pkgs = targets.map { it.packageName }.toTypedArray()
        if (pkgs.isEmpty()) return null
        runCatching { val m = pm.javaClass.methods.first { it.name == "setPackagesSuspended" && it.parameterTypes.size == 5 }; m.invoke(pm, pkgs, true, null, null, null) }
        val toDisable = targets.filter { it.enabled && (it.flags and android.content.pm.ApplicationInfo.FLAG_PERSISTENT) == 0 && (it.packageName.contains("dialer") || it.packageName.contains("incallui") || (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0) }.map { it.packageName }
        prefs.edit().putStringSet("disabled_pkgs", toDisable.toSet()).apply()
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val fs = runCatching { am.javaClass.getMethod("forceStopPackage", String::class.java) }.getOrNull()
        pkgs.forEach { runCatching { fs?.invoke(am, it) } }
        toDisable.forEach { runCatching { pm.setApplicationEnabledSetting(it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0) } }
        if (hasSu()) {
            val sh = (pkgs.map { "pm suspend $it; am force-stop $it" } + toDisable.map { "pm disable-user --user 0 $it" }).joinToString("; ")
            runCatching { ProcessBuilder("su", "-c", sh).start().waitFor() }
        }
        return null
    }
}

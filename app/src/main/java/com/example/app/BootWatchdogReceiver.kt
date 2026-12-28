package com.example.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

class BootWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val active = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE).getBoolean("active", false)
        if (!active) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("ulite_ch", "Ulite", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, "ulite_ch").setSmallIcon(R.drawable.ic_launcher).setContentTitle("Ulite Ultra Ahorro Activo").setContentText("Toca para abrir o salir del modo ahorro").setOngoing(true).setContentIntent(pi).build()
        nm.notify(1001, n)
    }
}

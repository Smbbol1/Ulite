package com.example.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.widget.*

object GestureHelper {
    val actions = arrayOf("Ninguna", "Bajar notificaciones", "Ajustes rapidos", "Panel de volumen", "Subir brillo", "Bajar brillo", "Alternar B/N", "Apagar / Bloquear pantalla", "Ajustes Android", "Abrir cajon de aplicaciones")
    private val keys = arrayOf("gest_down", "gest_up", "gest_left", "gest_right", "gest_tap2", "gest_tap3", "gest_hold")
    private val labels = arrayOf("Deslizar abajo", "Deslizar arriba", "Deslizar izquierda", "Deslizar derecha", "2 clics (Doble toque)", "3 clics (Triple toque)", "Mantener presionado")
    private val defs = intArrayOf(1, 9, 6, 7, 7, 6, 2)
    fun getAction(ctx: Context, dir: Int): Int = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE).getInt(keys[dir], defs[dir])

    fun showConfigDialog(ctx: Context, onNeedLockAdmin: () -> Unit) {
        val prefs = ctx.getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        val sv = ScrollView(ctx)
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 16) }
        sv.addView(box)
        for (i in keys.indices) {
            box.addView(TextView(ctx).apply { text = labels[i]; textSize = 14f; setPadding(0, 16, 0, 4) })
            val sp = Spinner(ctx).apply { adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, actions); setSelection(getAction(ctx, i).coerceIn(0, actions.lastIndex)) }
            sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(av: AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) { prefs.edit().putInt(keys[i], pos).apply(); if (pos == 7) onNeedLockAdmin() }
                override fun onNothingSelected(av: AdapterView<*>?) {}
            }
            box.addView(sp)
        }
        AlertDialog.Builder(ctx).setTitle("Control por gestos").setView(sv).setPositiveButton("Listo", null).show()
    }

    fun runAction(ctx: Context, act: Int, onMono: () -> Unit, onLock: () -> Unit) {
        when (act) {
            1, 2 -> runCatching { val sb = ctx.getSystemService("statusbar"); sb?.javaClass?.getMethod(if (act == 1) "expandNotificationsPanel" else "expandSettingsPanel")?.invoke(sb) }
            3 -> (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            4, 5 -> runCatching { Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0); val c = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128); Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (c + if (act == 4) 64 else -64).coerceIn(10, 255)) }
            6 -> onMono()
            7 -> onLock()
            8 -> ctx.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

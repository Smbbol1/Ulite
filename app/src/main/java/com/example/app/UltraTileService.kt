package com.example.app

import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class UltraTileService : TileService() {
    override fun onStartListening() {
        val active = getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE).getBoolean("active", false)
        qsTile?.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        qsTile?.updateTile()
    }

    override fun onClick() {
        val prefs = getSharedPreferences("ulite_prefs", Context.MODE_PRIVATE)
        val next = !prefs.getBoolean("active", false)
        prefs.edit().putBoolean("active", next).apply()
        if (!next) { val appCtx = applicationContext; Thread { PowerEngine.restoreNormalMode(appCtx) }.start() }
        val i = Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        startActivityAndCollapse(i)
    }
}

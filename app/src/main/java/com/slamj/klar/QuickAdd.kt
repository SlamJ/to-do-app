package com.slamj.klar

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** A button in the quick settings, to write something down from anywhere. */
class QuickAdd : TileService() {
    override fun onStartListening() { qsTile?.run { state = Tile.STATE_INACTIVE; updateTile() } }

    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val add = Intent(this, MainActivity::class.java).setAction(MainActivity.ADD).putExtra("back", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        unlockAndRun {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 1, add, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) else startActivityAndCollapse(add)
        }
    }
}

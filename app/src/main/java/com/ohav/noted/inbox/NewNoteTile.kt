package com.ohav.noted.inbox

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ohav.noted.widget.newNoteIntent

/** The quick settings tile: a new note, from anywhere (a locked phone asks to unlock first). */
class NewNoteTile : TileService() {
    override fun onStartListening() {
        // a button, not a switch: always "off", never greyed out
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(::go) else go()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun go() {
        val intent = newNoteIntent(this, null)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

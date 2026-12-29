package com.xaytag.app.data

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xaytag.app.AppActivity
import com.xaytag.app.R

/** Eine Kachel in Androids Schnelleinstellungen. Sie öffnet nur die App an der richtigen Stelle, ist das Handy gesperrt, erst nach dem Entsperren. */
abstract class AppTile(private val action: String) : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() } }
    @Suppress("DEPRECATION") @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() = unlockAndRun {
        val i = Intent(this, AppActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)) else startActivityAndCollapse(i)
    }
}
class NoteTile : AppTile(AppActivity.NOTE)
class ListTile : AppTile(AppActivity.CHECKLIST)
class RecordTile : AppTile(AppActivity.RECORD)

/** Für die Einstellungen. Namen und Icons stehen genauso im Manifest. */
class TileInfo(val type: Class<out AppTile>, val name: String, val text: String, val icon: Int)
val TILES = listOf(
    TileInfo(NoteTile::class.java, "New note", "Opens an empty note", R.drawable.note),
    TileInfo(ListTile::class.java, "New checklist", "Opens an empty checklist", R.drawable.checklist),
    TileInfo(RecordTile::class.java, "Record", "Starts a recording right away", R.drawable.mic),
)

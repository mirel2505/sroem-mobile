package com.opensro.mobile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.opensro.mobile.session.BotTelemetry
import com.opensro.mobile.session.GameSession
import com.opensro.mobile.session.SessionAction

/** Quick Settings tile: start/stop the bot, or open the game when it is not running. */
class BotTileService : TileService() {
    private val listener: (BotTelemetry?) -> Unit = { render(it) }

    override fun onStartListening() {
        super.onStartListening()
        GameSession.addListener(listener)
    }

    override fun onStopListening() {
        GameSession.removeListener(listener)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val t = GameSession.telemetry
        if (t != null && t.botLoaded && t.inWorld && GameSession.dispatch(SessionAction.TOGGLE_BOT)) {
            return
        }
        // No live game: open it.
        val intent = Intent(this, RealGameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun render(t: BotTelemetry?) {
        val tile = qsTile ?: return
        val live = t != null && t.botLoaded && t.inWorld
        tile.label = "SRO Bot"
        tile.state = when {
            !live -> Tile.STATE_INACTIVE
            t!!.running -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !live -> "Open game"
                t!!.running -> "Botting"
                else -> "Paused"
            }
        }
        tile.updateTile()
    }
}

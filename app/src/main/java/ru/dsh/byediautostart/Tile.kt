package ru.dsh.byediautostart

import android.content.ComponentName
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

object TileHelper {
    fun requestUpdate(context: android.content.Context) {
        try {
            TileService.requestListeningState(
                context.applicationContext,
                ComponentName(context.applicationContext, AutomationTileService::class.java),
            )
        } catch (e: Exception) {
            // Плитки может не быть на панели — это не ошибка.
        }
    }
}

class AutomationTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        val next = !prefs.enabled
        AutomationController.setEnabled(next)
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        val active = prefs.enabled
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "ByeDPI"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) {
                if (AutomationState.vpnUp) "VPN включён" else "Автозапуск включён"
            } else {
                "Выключено"
            }
        }
        tile.updateTile()
    }
}

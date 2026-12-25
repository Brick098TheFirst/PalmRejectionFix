package dev.brick.opensung

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.brick.opensung.core.ModuleConfig
import kotlin.concurrent.thread

/**
 * Quick Settings tile for palm rejection.
 *
 * Reads the config file (the daemon's own source of truth) and flips `enabled`
 * through the same code path the manager uses, so the tile, the app and the Magisk
 * Action button can never disagree.
 */
class PalmTile : TileService() {

    override fun onStartListening() {
        refresh()
    }

    override fun onTileAdded() {
        refresh()
    }

    override fun onClick() {
        thread(name = "tile") {
            val next = !ModuleConfig.enabled()
            ModuleConfig.setEnabled(next, cacheDir)
            publish(next)
        }
    }

    private fun refresh() {
        thread(name = "tile") { publish(ModuleConfig.enabled()) }
    }

    private fun publish(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Palm rejection"
        tile.contentDescription = if (enabled) "Palm rejection on" else "Palm rejection off"
        tile.updateTile()
    }
}

package dev.brick.opensung

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Store
import dev.brick.opensung.dex.DeXExitActivity
import dev.brick.opensung.dex.DeXHomeActivity
import dev.brick.opensung.dex.DeXService
import kotlin.concurrent.thread

/** Quick Settings tile: enter or exit Opensung DeX without opening the manager. */
class DeXTile : TileService() {

    override fun onStartListening() {
        refresh()
    }

    override fun onTileAdded() {
        refresh()
    }

    override fun onClick() {
        thread(name = "dex-tile") {
            val prefs = Store.load(applicationContext)
            if (prefs.dexEnabled) {
                publish(false)
                DeXService.stop(applicationContext)
                startAndCollapse(
                    Intent(this, DeXExitActivity::class.java)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                )
            } else if (DeXManager.enter(applicationContext, prefs)) {
                DeXService.start(applicationContext)
                publish(true)
                startAndCollapse(
                    Intent(this, DeXHomeActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            } else {
                publish(false)
            }
        }
    }

    private fun startAndCollapse(intent: Intent) {
        Handler(Looper.getMainLooper()).post {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pending = PendingIntent.getActivity(
                        this,
                        0,
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    startActivityAndCollapse(pending)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            } catch (t: Throwable) {
                // If the shade refuses to collapse, the activity still starts from the app side.
                runCatching { applicationContext.startActivity(intent) }
            }
        }
    }

    private fun refresh() {
        thread(name = "dex-tile") { publish(Store.load(applicationContext).dexEnabled) }
    }

    private fun publish(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Opensung DeX"
        tile.contentDescription = if (enabled) "Opensung DeX is on" else "Opensung DeX is off"
        tile.updateTile()
    }
}

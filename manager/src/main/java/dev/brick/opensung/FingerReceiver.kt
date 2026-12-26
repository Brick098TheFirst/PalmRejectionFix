package dev.brick.opensung

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.brick.opensung.overlay.HoverService

/**
 * A finger touched the screen somewhere.
 *
 * The menu is a pen control, so a hand arriving anywhere dismisses it at once - and the
 * app cannot see touches outside its own two windows, which is why the daemon sends this.
 * It reads the touch nodes on every poll already, so this costs one `am broadcast` per
 * contact (throttled in the daemon to a quarter of a second).
 *
 * Exported because root is a different uid; a spoofed broadcast can at most hide the
 * icon, which the next pen hover brings straight back.
 */
class FingerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        HoverService.onFingerDown(context)
    }
}

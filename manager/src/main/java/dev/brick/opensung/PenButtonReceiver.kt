package dev.brick.opensung

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.brick.opensung.overlay.HoverService

/**
 * Receives pen-button gestures from opensungd.
 *
 * The daemon decides *which* gesture happened - only it sees the raw evdev timing
 * - and the app decides what that gesture does, because launching apps and taking
 * screenshots needs the app's context. Exported because root is a different uid.
 */
class PenButtonReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val gesture = intent.getStringExtra("gesture") ?: return
        val forward = Intent(context, HoverService::class.java)
            .setAction(HoverService.ACTION_PENBUTTON)
            .putExtra(HoverService.EXTRA_GESTURE, gesture)
        try {
            context.startService(forward)
        } catch (t: Throwable) {
            // the service is not running: nothing sensible to do from here
        }
    }
}

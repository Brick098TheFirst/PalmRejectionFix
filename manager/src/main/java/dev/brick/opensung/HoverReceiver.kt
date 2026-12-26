package dev.brick.opensung

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.brick.opensung.overlay.HoverService

/**
 * Receives the hover state from opensungd.
 *
 * The daemon is root and sends `am broadcast -a com.smileyface.opensung.HOVER -p
 * com.smileyface.opensung --ei near 1 --es reason "..."` on every transition, plus a
 * heartbeat while the pen is up. This receiver is exported because root is a
 * different uid; a spoofed broadcast can at most make the icon appear, which is
 * harmless.
 */
class HoverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val near = intent.getIntExtra("near", 0)
        val forward = Intent(context, HoverService::class.java)
            .setAction(HoverService.ACTION_HOVER)
            .putExtra(HoverService.EXTRA_NEAR, near)
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(forward)
            } else {
                context.startService(forward)
            }
        } catch (t: Throwable) {
            // refused background foreground-service start: nothing to do, the
            // icon simply does not appear until the service is running
        }
    }
}

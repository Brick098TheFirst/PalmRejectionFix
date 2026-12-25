package dev.brick.opensung

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.brick.opensung.overlay.HoverService

/**
 * Boot is one of the few moments an app may start a foreground service from the
 * background (a BOOT_COMPLETED receiver is an explicit exemption), so the pen
 * menu is ready without the user opening anything. The module's service.sh also
 * starts it; whichever runs first wins and the other is a no-op.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        if (!HoverService.canDraw(context)) return
        HoverService.start(context)
    }
}

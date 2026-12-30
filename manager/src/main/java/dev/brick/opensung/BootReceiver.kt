package dev.brick.opensung

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.brick.opensung.overlay.HoverService

/**
 * Boot is one of the few moments an app may start a foreground service from the
 * background (a BOOT_COMPLETED receiver is an explicit exemption), so the pen
 * menu and Edge handle are ready without the user opening anything. No root is
 * requested here: the service reads app-private preferences and only touches root
 * when the user explicitly uses a root action from the manager.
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

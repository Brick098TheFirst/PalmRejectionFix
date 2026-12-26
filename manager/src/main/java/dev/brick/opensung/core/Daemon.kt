package dev.brick.opensung.core

/**
 * The daemon as the app can operate it.
 *
 * Everything the daemon *does* is configuration (`config.conf`), and the app writes that.
 * There is exactly one thing configuration cannot express: "the hand stopped working,
 * put it back". That happens when the touch node is still grabbed after the pen has left
 * range - rare, and the daemon has a stale-release safety net for the cases it can reason
 * about, but when it cannot, the fix is to let go of the device and open it again.
 *
 * Killing the process closes the evdev file descriptors, and closing a grabbed device
 * releases the grab: the kernel does that, so this needs no protocol, no signals and no
 * cooperation from the daemon.
 */
object Daemon {

    /**
     * Restart the daemon. Returns true when it is running again, false when it could not
     * be brought back - the caller shows the outcome rather than assuming success.
     */
    fun restart(): Boolean {
        Root.su("kill \$(cat ${ModuleConfig.STATE_DIR}/opensungd.pid) 2>/dev/null; sleep 1")
        ModuleConfig.applyNow()
        return ModuleConfig.daemonRunning()
    }
}

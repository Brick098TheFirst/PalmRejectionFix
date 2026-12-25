package dev.brick.opensung.ui

import dev.brick.opensung.core.Prefs

enum class RootState { Granted, Denied, Unknown }

/** Everything the manager screen draws, resolved off the main thread. */
data class ManagerState(
    val enabled: Boolean = true,
    val prefs: Prefs = Prefs(),
    val status: Map<String, String> = emptyMap(),
    val daemonRunning: Boolean = false,
    val canDraw: Boolean = false,
    val rootState: RootState = RootState.Unknown,
    val serviceRunning: Boolean = false,
) {
    fun headline(): String = when {
        !enabled -> "Palm rejection is off"
        daemonRunning -> "Palm rejection is running"
        else -> "Palm rejection is not running"
    }

    fun detail(): String {
        if (!enabled) {
            return "Fingers are not blocked. Turn it back on to restore Samsung-style " +
                "palm rejection."
        }
        val pen = status["pen_device"] ?: "pen"
        val driver = status["pen_driver"] ?: "?"
        val state = status["state"] ?: if (daemonRunning) "idle" else "stopped"
        val swallowed = status["swallowed_touch_events"] ?: "0"
        return "$pen (driver $driver) - $state, $swallowed finger events swallowed"
    }
}

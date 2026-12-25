package dev.brick.opensung.ui

import dev.brick.opensung.core.Prefs

enum class RootState { Granted, Denied, Unknown }

/** Everything the manager draws, resolved off the main thread. */
data class ManagerState(
    val enabled: Boolean = true,
    val prefs: Prefs = Prefs(),
    val status: Map<String, String> = emptyMap(),
    val daemonRunning: Boolean = false,
    val canDraw: Boolean = false,
    val rootState: RootState = RootState.Unknown,
    val serviceRunning: Boolean = false,
    val cursorEnabled: String? = null,
    val cursorInstalled: Int = 0,
    val showTouches: Boolean = false,
) {
    /** One short line, no explanations. */
    fun palmSummary(): String = when {
        !enabled -> "Off"
        !daemonRunning -> "Not running"
        else -> {
            val pen = status["pen_device"] ?: "pen"
            val blocked = status["swallowed_touch_events"] ?: "0"
            val state = status["state"] ?: "idle"
            "$pen · $state · $blocked blocked"
        }
    }

    fun penButton(): String = status["pen_button"] ?: "auto"

    fun penClass(): String = status["pen_class"] ?: "unknown"
}

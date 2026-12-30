package dev.brick.opensung.ui

import dev.brick.opensung.core.Prefs

enum class RootState { Granted, Denied, Unknown }

/** Everything the manager draws, resolved off the main thread. */
data class ManagerState(
    val enabled: Boolean = true,
    val prefs: Prefs = Prefs(),
    val status: Map<String, String> = emptyMap(),
    /** config.conf as it stands: the same file the daemon reads */
    val config: Map<String, String> = emptyMap(),
    val daemonRunning: Boolean = false,
    val canDraw: Boolean = false,
    val rootState: RootState = RootState.Unknown,
    val serviceRunning: Boolean = false,
    /** which overlay the installer put in, and whether it is there at all */
    val cursorVariant: String? = null,
    val cursorInstalled: Boolean = false,
    val showTouches: Boolean = false,
    /** lets the user check which build is actually installed */
    val appVersion: String = "",
    val penFiles: Int = 0,
    /**
     * Is the accessibility service that asks SystemUI for a screenshot connected? When
     * not, the Screenshot action falls back to a root capture - a picture, without the
     * screen flash and the system's own thumbnail.
     */
    val screenshotService: Boolean = false,
    /** Opensung Notes is installed, so Quick Note can hand off to it. */
    val notesInstalled: Boolean = false,
    /** Opensung Good Lock is installed, so shortcuts can open it. */
    val goodLockInstalled: Boolean = false,
    /** True after the first refresh completed; gates onboarding vs manager. */
    val loaded: Boolean = false,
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

    fun penDriver(): String = status["pen_driver"] ?: "—"

    fun penPath(): String = status["pen_path"] ?: "—"

    /** Battery line for the hero card, or "No battery" for a passive EMR pen. */
    fun batterySummary(): String {
        val charging = status["pen_charging"] == "1"
        val docked = status["pen_docked"] == "1"
        val battery = status["pen_battery"]?.toIntOrNull()
        return when {
            battery != null && battery >= 0 -> "$battery%" + when {
                charging -> " · charging"
                docked -> " · docked"
                else -> ""
            }
            docked -> "Docked"
            charging -> "Charging"
            penClass().startsWith("passive") -> "No battery"
            else -> "Not reported"
        }
    }

    fun batteryPercent(): Int? = status["pen_battery"]?.toIntOrNull()?.takeIf { it in 0..100 }

    fun pressureMax(): Int = status["pen_pressure_max"]?.toIntOrNull() ?: 0
    fun distanceMax(): Int = status["pen_distance_max"]?.toIntOrNull() ?: 0
    fun hasTilt(): Boolean = status["pen_has_tilt"] == "1"
    fun hasPressure(): Boolean = (status["pen_has_pressure"] ?: "1") != "0"
    fun touchSummary(): String = status["touch_devices"]?.takeIf { it.isNotBlank() && it != "(none found)" }
        ?: "No touch node found"

    /** Short hero badge: the detected pen family, or a clear paused state. */
    fun penTypeSummary(): String = if (!enabled) {
        "Paused"
    } else {
        when (status["pen_class"]) {
            "passive emr pen" -> "Passive EMR pen"
            "bluetooth / air pen" -> "Bluetooth pen"
            else -> "Pen detection pending"
        }
    }
}

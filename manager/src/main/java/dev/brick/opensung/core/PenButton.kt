package dev.brick.opensung.core

import android.content.Context

/**
 * The S Pen's side button.
 *
 * The button is one evdev key, and which key depends on the pen: BTN_STYLUS on
 * almost every EMR pen, but a BT pen or an aftermarket stylus can send something
 * else. Rather than guess, the daemon is asked to listen for the real press and
 * report the code - that is the "hover and press it" calibration.
 */
object PenButton {

    data class Calibration(val code: Int?, val log: String)

    /** Ask the daemon to listen for the next button press (blocks for up to ~25 s). */
    fun calibrate(): Calibration {
        val result = Root.su("${ModuleConfig.binary()} -B 2>&1")
        val code = result.out.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.isNotEmpty() && it.all { ch -> ch.isDigit() } }
            ?.toIntOrNull()
        return Calibration(code, result.out.trim())
    }

    /** Write the learned code into config.conf, so the daemon remaps that key. */
    fun saveCode(code: Int, cacheDir: java.io.File): Boolean =
        ModuleConfig.setValue("pen_button_code", if (code == 0) "off" else "0x%x".format(code), cacheDir)

    /**
     * Run whatever the user mapped to this gesture. Returns a short message for the
     * toast, or null when nothing is mapped.
     */
    fun perform(context: Context, gesture: Gesture, prefs: Prefs): String? =
        performSlot(context, prefs.action(gesture))

    /** Run one action. Shared by the pen button and by menu slots that are keys. */
    fun performSlot(context: Context, action: Slot): String? {
        return when (action.type) {
            "app" -> if (Apps.launch(context, action.value)) {
                null
            } else {
                "Cannot open ${action.label.ifBlank { action.value }}"
            }

            "screenshot" -> {
                val name = Screenshot.capture(context)
                if (name == null) "Screenshot failed" else "Screenshot saved"
            }

            "key" -> {
                val command = keyCommand(action.value)
                if (command == null) null else if (Root.su(command).ok) null else "Action failed"
            }

            else -> null
        }
    }

    /** The key actions, as name -> (title, shell command). */
    val KEYS: List<Triple<String, String, String>> = listOf(
        Triple("back", "Back", "input keyevent KEYCODE_BACK"),
        Triple("home", "Home", "input keyevent KEYCODE_HOME"),
        Triple("recents", "Recent apps", "input keyevent KEYCODE_APP_SWITCH"),
        Triple("notifications", "Notification shade", "cmd statusbar expand-notifications"),
        Triple("playpause", "Play / pause", "input keyevent KEYCODE_MEDIA_PLAY_PAUSE"),
        Triple("next", "Next track", "input keyevent KEYCODE_MEDIA_NEXT"),
        Triple("previous", "Previous track", "input keyevent KEYCODE_MEDIA_PREVIOUS"),
        Triple("volumeup", "Volume up", "input keyevent KEYCODE_VOLUME_UP"),
        Triple("volumedown", "Volume down", "input keyevent KEYCODE_VOLUME_DOWN"),
        Triple("powermenu", "Power menu", "input keyevent KEYCODE_POWER"),
    )

    private fun keyCommand(name: String): String? =
        KEYS.firstOrNull { it.first == name }?.third

    fun keyTitle(name: String): String =
        KEYS.firstOrNull { it.first == name }?.second ?: name
}

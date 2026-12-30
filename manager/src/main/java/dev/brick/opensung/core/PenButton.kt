package dev.brick.opensung.core

import android.content.Context
import dev.brick.opensung.capture.CaptureWorkspace

/**
 * What the pen button runs.
 *
 * Which key *is* the button is the daemon's business: it watches every key the pen
 * sends, recognises the known stylus button codes and adopts anything else, and
 * reports the result in the status file - so there is nothing to calibrate here.
 * This class only carries out the actions the user mapped.
 */
object PenButton {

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

            "screenshot" -> when (Screenshot.capture(context)) {
                Screenshot.Result.SYSTEM -> null
                Screenshot.Result.SAVED -> "Screenshot saved"
                Screenshot.Result.FAILED -> "Screenshot failed"
            }

            "key" -> {
                val command = keyCommand(action.value)
                if (command == null) null else if (Root.su(command).ok) null else "Action failed"
            }

            // The daemon owns palm rejection, so this flips the same config key the
            // Palm tab writes and restarts it - one switch, two places to reach it.
            "palm" -> {
                val wasOn = ModuleConfig.enabled()
                if (!ModuleConfig.setEnabled(!wasOn, context.cacheDir)) {
                    "Could not change palm rejection"
                } else if (wasOn) {
                    "Palm rejection off"
                } else {
                    "Palm rejection on"
                }
            }

            // handled by HoverService, which is the only thing that owns the windows
            "menu" -> null

            // Smart Select / Screen Write / Quick Note share one capture workspace,
            // whether launched from the floating menu or from a pen-button gesture.
            "select", "write", "note", "notes" -> {
                CaptureWorkspace.launch(context, action)
                null
            }

            "goodlock" -> if (OpensungGoodLock.launch(context)) {
                null
            } else {
                "Opensung Good Lock is not installed"
            }

            "magnifier" -> {
                context.startActivity(
                    android.content.Intent(context, dev.brick.opensung.feature.MagnifierActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                null
            }

            "aircommand" -> {
                context.startActivity(
                    android.content.Intent(context, dev.brick.opensung.feature.AirCommandActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                null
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
        Triple("quicksettings", "Quick settings", "cmd statusbar expand-settings"),
        Triple("sleep", "Sleep screen", "input keyevent KEYCODE_SLEEP"),
        Triple("playpause", "Play / pause", "input keyevent KEYCODE_MEDIA_PLAY_PAUSE"),
        Triple("next", "Next track", "input keyevent KEYCODE_MEDIA_NEXT"),
        Triple("previous", "Previous track", "input keyevent KEYCODE_MEDIA_PREVIOUS"),
        Triple("volumeup", "Volume up", "input keyevent KEYCODE_VOLUME_UP"),
        Triple("volumedown", "Volume down", "input keyevent KEYCODE_VOLUME_DOWN"),
        Triple("powermenu", "Power menu", "input keyevent KEYCODE_POWER"),
        Triple("copy", "Copy", "input keyevent KEYCODE_COPY"),
        Triple("cut", "Cut", "input keyevent KEYCODE_CUT"),
        Triple("paste", "Paste", "input keyevent KEYCODE_PASTE"),
        Triple("selectall", "Select all", "input keycombination KEYCODE_CTRL_LEFT KEYCODE_A"),
        Triple("undo", "Undo", "input keyevent KEYCODE_UNDO"),
        Triple("redo", "Redo", "input keyevent KEYCODE_REDO"),
        Triple("enter", "Enter", "input keyevent KEYCODE_ENTER"),
        Triple("backspace", "Backspace", "input keyevent KEYCODE_DEL"),
        Triple("delete", "Delete forward", "input keyevent KEYCODE_FORWARD_DEL"),
        Triple("tab", "Tab", "input keyevent KEYCODE_TAB"),
        Triple("escape", "Escape", "input keyevent KEYCODE_ESCAPE"),
        Triple("search", "Search", "input keyevent KEYCODE_SEARCH"),
        Triple("assistant", "Assistant", "input keyevent KEYCODE_ASSIST"),
    )

    private fun keyCommand(name: String): String? =
        KEYS.firstOrNull { it.first == name }?.third

    fun keyTitle(name: String): String =
        KEYS.firstOrNull { it.first == name }?.second ?: name
}

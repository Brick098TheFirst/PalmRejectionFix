package dev.brick.opensung.core

import java.io.File

/**
 * The module's own files, read and written as root.
 *
 * config.conf is the user's file: it is edited line by line so comments, ordering
 * and any keys this app does not know about survive untouched.
 */
object ModuleConfig {

    const val STATE_DIR = "/data/adb/opensung"
    const val CONFIG = "$STATE_DIR/config.conf"
    const val STATUS = "$STATE_DIR/status"
    const val LOG = "$STATE_DIR/opensungd.log"
    const val MENU = "$STATE_DIR/menu.json"
    const val ACTION_SH = "/data/adb/modules/opensung/action.sh"
    const val MODULE_DIR = "/data/adb/modules/opensung"

    /** Which packages are exempt from palm rejection (one per line, read by the daemon). */
    const val EXCLUDE = "$STATE_DIR/exclude"

    /** The package in front right now (written by the app, read by the daemon). */
    const val FOREGROUND = "$STATE_DIR/foreground"

    /** The pen's side button as the daemon found it, e.g. "BTN_STYLUS2 (0x14c, detected)". */
    fun penButtonLabel(status: Map<String, String>): String =
        status["pen_button"] ?: "auto (no button seen yet)"

    fun readConfig(): String = Root.readFile(CONFIG)

    /** Every key the user has set, comments and blank lines dropped. */
    fun values(): Map<String, String> =
        readConfig().lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
            }
            .toMap()

    /**
     * Put the shipped template back. The file is the user's, so this is only ever
     * called from a row the user taps, never automatically.
     */
    fun reset(cacheDir: File): Boolean {
        val template = Root.readFile("$MODULE_DIR/config/default.conf")
        if (template.isBlank()) return false
        if (!Root.writeFile(CONFIG, template, cacheDir)) return false
        applyNow()
        return true
    }

    fun enabled(): Boolean =
        Regex("(?m)^\\s*enabled\\s*=\\s*0\\s*$").find(readConfig()) == null

    /**
     * Set one key in config.conf, leaving comments, ordering and unknown keys
     * untouched, then make the daemon match it.
     */
    fun setValue(key: String, value: String, cacheDir: File): Boolean {
        var text = readConfig()
        if (text.isBlank()) {
            // the daemon has never run: fall back to the shipped template
            text = Root.readFile("$MODULE_DIR/config/default.conf")
        }
        if (text.isBlank()) return false
        val line = Regex("(?m)^(\\s*" + Regex.escape(key) + "\\s*=\\s*).*$")
        text = if (line.containsMatchIn(text)) {
            line.replace(text, "${'$'}1$value")
        } else {
            "$key = $value\n$text"
        }
        if (!Root.writeFile(CONFIG, text, cacheDir)) return false
        applyNow()
        return true
    }

    fun setEnabled(on: Boolean, cacheDir: File): Boolean =
        setValue("enabled", if (on) "1" else "0", cacheDir)

    fun applyNow() {
        Root.su("test -f $ACTION_SH && sh $ACTION_SH >/dev/null 2>&1")
    }

    /** key=value pairs from the status file the daemon rewrites as it works. */
    fun status(): Map<String, String> =
        Root.readFile(STATUS)
            .lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
            }
            .toMap()

    fun logTail(lines: Int = 40): String =
        Root.su("tail -n $lines $LOG 2>/dev/null").out

    fun daemonRunning(): Boolean =
        Root.su("test -f $STATE_DIR/opensungd.pid && kill -0 \$(cat $STATE_DIR/opensungd.pid) 2>/dev/null && echo yes").out
            .contains("yes")
}

package dev.brick.opensung.core

/**
 * The pen cursor, driven through the framework's own pointer.
 *
 * On Android 12+ inputflinger draws the stylus hover dot itself
 * (PointerChoreographer::processStylusHoverEventLocked) from the framework's
 * `Pointer` style, and only while Show touches is on. An app cannot draw that
 * better: it would lag, cost battery and lose the pen the moment it is held still.
 *
 * So the cursor is a resource overlay on the `android` package, built at build time
 * (tools/make_cursors.py) and shipped inside the module. This class only switches
 * between them and reports what is actually enabled, which is also the fastest way
 * to tell that a build shipped without them.
 */
object Cursor {

    private const val PREFIX = "opensung.cursor."

    fun packageName(shape: CursorShape, size: CursorSize): String =
        "$PREFIX${shape.key}.${size.key}"

    /** One root call for everything the UI shows about the cursor. */
    data class Snapshot(
        val installed: List<String> = emptyList(),
        val enabled: String? = null,
        val showTouches: Boolean = false,
        /** pen input device files: without them the ROM treats the pen as a mouse */
        val penFiles: Int = 0,
    )

    fun snapshot(): Snapshot {
        val raw = Root.su(
            "cmd overlay list --user 0 2>/dev/null; echo ---; " +
                "settings get system show_touches; echo ---; " +
                "ls /data/adb/modules/opensung/system/usr/idc 2>/dev/null"
        ).out
        val parts = raw.split("---")
        val overlays = parts.getOrNull(0).orEmpty().lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                when {
                    line.startsWith("[x]") -> true to line.removePrefix("[x]").trim()
                    line.startsWith("[ ]") -> false to line.removePrefix("[ ]").trim()
                    else -> null
                }
            }
            .filter { it.second.startsWith(PREFIX) }
            .toList()
        return Snapshot(
            installed = overlays.map { it.second },
            enabled = overlays.firstOrNull { it.first }?.second,
            showTouches = parts.getOrNull(1).orEmpty().trim() == "1",
            penFiles = parts.getOrNull(2).orEmpty().lineSequence()
                .count { it.trim().endsWith(".idc") },
        )
    }

    /** Every cursor overlay the module installed, enabled or not. */
    fun installed(): Set<String> = overlayList()
        .filter { it.second.startsWith(PREFIX) }
        .map { it.second }
        .toSet()

    /** The one that is enabled right now, if any. */
    fun enabled(): String? = overlayList()
        .firstOrNull { it.first && it.second.startsWith(PREFIX) }
        ?.second

    /**
     * Enable the chosen overlay and disable the rest.
     *
     * Overlays only apply to already-loaded resources after the system restarts:
     * PointerIcon caches the system icons in system_server, so a change shows up
     * after [restartUi] (or a reboot).
     */
    fun apply(shape: CursorShape, size: CursorSize): Boolean {
        val want = packageName(shape, size)
        if (want !in installed()) return false
        Root.su(
            "for p in \$(cmd overlay list --user 0 2>/dev/null | " +
                "sed -n 's/^\\[x\\] \\($PREFIX[a-z]*\\.[sml]\\)\$/\\1/p'); do " +
                "[ \"\$p\" = '$want' ] || cmd overlay disable --user 0 \"\$p\"; done"
        )
        Root.su("cmd overlay enable --user 0 '$want'")
        return enabled() == want
    }

    /** Show touches is what the hover dot is gated on; finger dots are hidden by the overlay. */
    fun showTouches(): Boolean =
        Root.su("settings get system show_touches").out.trim() == "1"

    fun setShowTouches(on: Boolean): Boolean =
        Root.su("settings put system ${if (on) "show_touches 1" else "show_touches 0"}").ok

    /** Restart the UI so a cursor change takes effect without a full reboot. */
    fun restartUi(): Boolean = Root.su("setprop ctl.restart zygote").ok

    /** `cmd overlay list` as (enabled, package) pairs. */
    private fun overlayList(): List<Pair<Boolean, String>> =
        Root.su("cmd overlay list --user 0 2>/dev/null").out
            .lineSequence()
            .map { it.trim() }
            .filter { it.length > 4 }
            .mapNotNull { line ->
                when {
                    line.startsWith("[x]") -> true to line.removePrefix("[x]").trim()
                    line.startsWith("[ ]") -> false to line.removePrefix("[ ]").trim()
                    else -> null
                }
            }
            .toList()

}

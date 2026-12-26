package dev.brick.opensung.core

/**
 * The pen cursor, as far as the app is concerned: it does not own it.
 *
 * On Android 12+ inputflinger draws the stylus hover dot itself
 * (`PointerChoreographer::processStylusHoverEventLocked`), from the framework's
 * `Pointer` style, and only while Show touches is on. The dot's shape and colour are
 * framework resources, so the only thing that can change them is a resource overlay
 * on the `android` package - and an overlay on a read-only partition is immutable, so
 * it has to be **static** and applied while the framework starts. A static overlay
 * cannot be reloaded while the system runs.
 *
 * Which leaves one honest place to choose it: the installer. `customize.sh` asks for
 * dark or light with the volume keys, defaults to the device's theme after 30 seconds,
 * and installs exactly one overlay in `/system/product/overlay`. So there is no cursor
 * setting in this app - the only thing left to do here is report what is installed and
 * keep Show touches, which the hover dot is gated on.
 */
object Cursor {

    private const val MODULE = ModuleConfig.MODULE_DIR
    private const val STORE = "$MODULE/cursor"

    data class Snapshot(
        /** "dark" or "light": what the installer chose, if the files say so */
        val variant: String? = null,
        /** whether the static overlay file is actually installed */
        val installed: Boolean = false,
        val showTouches: Boolean = false,
        /** pen input device files: without them the ROM treats the pen as a mouse */
        val penFiles: Int = 0,
    )

    /** Everything the app shows about the pen input, from one root call. */
    fun snapshot(): Snapshot {
        val raw = Root.su(
            "cat '$STORE/active' 2>/dev/null; echo ---; " +
                "test -f '$MODULE/system/product/overlay/OpensungCursor.apk' && echo yes; echo ---; " +
                "settings get system show_touches 2>/dev/null; echo ---; " +
                "ls '$MODULE/system/usr/idc' 2>/dev/null"
        ).out
        val parts = raw.split("---")
        fun lines(index: Int) = parts.getOrNull(index).orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        return Snapshot(
            variant = lines(0).firstOrNull(),
            installed = lines(1).firstOrNull() == "yes",
            showTouches = lines(2).firstOrNull() == "1",
            penFiles = lines(3).count { it.endsWith(".idc") },
        )
    }

    /** Show touches is what the hover dot is gated on; the overlay hides finger dots. */
    fun setShowTouches(on: Boolean): Boolean =
        Root.su("settings put system ${if (on) "show_touches 1" else "show_touches 0"}").ok
}

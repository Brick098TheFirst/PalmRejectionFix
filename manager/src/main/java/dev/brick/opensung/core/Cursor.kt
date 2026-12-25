package dev.brick.opensung.core

/**
 * The pen cursor.
 *
 * On Android 12+ inputflinger draws the stylus hover dot itself
 * (`PointerChoreographer::processStylusHoverEventLocked`), from the framework's
 * `Pointer` style, and only while Show touches is on. An app cannot paint that
 * better: it would lag, cost battery, and lose the pen the moment it is held still.
 *
 * So the cursor is a resource overlay on the `android` package, built at build time
 * and shipped with the module. One rule from AOSP decides the whole design: an
 * overlay that targets `android` and sits on a read-only partition is **immutable**,
 * so the overlay manager will never enable a non-static one at runtime. The module
 * therefore installs exactly one **static** overlay in `/system/product/overlay`,
 * chosen at flash time, and this class swaps that file and asks for a reboot -
 * `cmd overlay enable` cannot do it.
 */
object Cursor {

    private const val MODULE = ModuleConfig.MODULE_DIR
    private const val STORE = "$MODULE/cursor"
    private const val ACTIVE = "$MODULE/system/product/overlay/OpensungCursor.apk"

    data class Snapshot(
        /** themes the module shipped, by file name */
        val themes: List<String> = emptyList(),
        /** choice recorded in the store, e.g. "dot-m" */
        val choice: String? = null,
        /** a change was written after boot and needs a reboot */
        val pending: Boolean = false,
        val showTouches: Boolean = false,
        /** pen input device files: without them the ROM treats the pen as a mouse */
        val penFiles: Int = 0,
    ) {
        val count: Int get() = themes.size
    }

    fun fileName(shape: CursorShape, size: CursorSize): String =
        "OpensungCursor-${shape.key}-${size.key}.apk"

    fun choiceOf(shape: CursorShape, size: CursorSize): String = "${shape.key}-${size.key}"

    /** Everything the UI shows about the cursor, from one root call. */
    fun snapshot(): Snapshot {
        val raw = Root.su(
            "ls '$STORE' 2>/dev/null; echo ---; " +
                "cat '$STORE/choice' 2>/dev/null; echo ---; " +
                "settings get system show_touches 2>/dev/null; echo ---; " +
                "ls '$MODULE/system/usr/idc' 2>/dev/null; echo ---; " +
                "ls '$STORE/pending' 2>/dev/null"
        ).out
        val parts = raw.split("---")
        fun lines(index: Int) = parts.getOrNull(index).orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        return Snapshot(
            themes = lines(0).filter { it.startsWith("OpensungCursor-") && it.endsWith(".apk") },
            choice = lines(1).firstOrNull(),
            showTouches = lines(2).firstOrNull() == "1",
            penFiles = lines(3).count { it.endsWith(".idc") },
            pending = lines(4).isNotEmpty(),
        )
    }

    /**
     * Install the chosen theme: copy it over the active overlay and remember the
     * choice. The copy only takes effect on the next boot, because a static overlay
     * is applied while the framework starts.
     */
    fun apply(shape: CursorShape, size: CursorSize): Boolean {
        val file = fileName(shape, size)
        val choice = choiceOf(shape, size)
        val result = Root.su(
            "test -f '$STORE/$file' && " +
                "mkdir -p '${ACTIVE.substringBeforeLast('/')}' && " +
                "cp -f '$STORE/$file' '$ACTIVE' && chmod 644 '$ACTIVE' && " +
                "echo '$choice' > '$STORE/choice' && echo '$choice' > '$STORE/pending' && echo ok"
        )
        return result.out.contains("ok")
    }

    /** Reboot, which is what a static overlay change needs. */
    fun reboot(): Boolean =
        Root.su("svc power reboot || reboot").ok

    /** Show touches is what the hover dot is gated on; the overlay hides finger dots. */
    fun showTouches(): Boolean =
        Root.su("settings get system show_touches").out.trim() == "1"

    fun setShowTouches(on: Boolean): Boolean =
        Root.su("settings put system ${if (on) "show_touches 1" else "show_touches 0"}").ok
}

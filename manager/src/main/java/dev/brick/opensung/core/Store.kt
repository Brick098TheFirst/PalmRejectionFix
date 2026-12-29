package dev.brick.opensung.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One entry of the pen menu, or one pen-button action. */
data class Slot(
    /**
     * "app", "screenshot", "key" (an Android key event), "menu" (open or close the
     * hover menu) or "palm" (flip palm rejection), or "" for empty.
     */
    val type: String = "",
    /** package name for "app", the key name for "key", evdev hex for "evdev" */
    val value: String = "",
    val label: String = "",
)

/** A pen-button gesture: what the pen does, not what it runs. */
enum class Gesture(val key: String, val title: String) {
    TAP("tap", "Tap"),
    DOUBLE("double", "Double tap"),
    TRIPLE("triple", "Triple tap"),
    HOLD("hold", "Hold"),
    LEFT("left", "Swipe left"),
    RIGHT("right", "Swipe right"),
    UP("up", "Swipe up"),
    DOWN("down", "Swipe down"),
    ;

    companion object {
        fun from(key: String?): Gesture? = entries.firstOrNull { it.key == key }
    }
}

/** Light, dark, or whatever the system is doing. */
enum class ThemeMode(val key: String, val title: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    ;

    companion object {
        fun from(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/** How the hover menu is arranged. */
enum class MenuLayout(val key: String, val title: String) {
    /** a card beside the icon: icon, name, one per row */
    LIST("list", "List"),

    /** one bubble per entry, arranged around the icon */
    RADIAL("radial", "Ring"),

    /** a two-column card of icons, no names */
    GRID("grid", "Grid"),

    /** one row of icons, no names - the shortest menu there is */
    STRIP("strip", "Strip"),

    /** bubbles in a half-ring opening towards the middle of the screen */
    FAN("fan", "Fan"),
    ;

    /** the shapes that are drawn as a card, as opposed to the bubble layouts */
    val isCard: Boolean get() = this != RADIAL && this != FAN

    /** only the list has room for names */
    val hasLabels: Boolean get() = this == LIST

    companion object {
        fun from(key: String?): MenuLayout = entries.firstOrNull { it.key == key } ?: LIST
    }
}

/** What the menu and the icon do when they appear. */
enum class MenuAnimation(val key: String, val title: String, val detail: String) {
    SCALE("scale", "Scale", "Grows out of the icon-facing edge with a spring; rows cascade in."),
    FADE("fade", "Fade", "A calm, staggered fade. The quietest of the classics."),
    SLIDE("slide", "Slide", "Slides out from the icon; ring bubbles travel outward with it."),
    DROP("drop", "Drop", "Drops into place with a soft overshoot, both card and ring."),
    POP("pop", "Pop", "Punches out of the icon with an elastic overshoot and a little bounce."),
    SPIN("spin", "Spin", "Twirls open while scaling up; bubbles orbit into their places."),
    FLIP("flip", "Flip", "Turns over on its vertical axis like a card being revealed."),
    BOUNCE("bounce", "Bounce", "Squashes in from above and rebounds like a rubber button."),
    ZOOM("zoom", "Zoom", "Snaps in from a larger size with a crisp, fast settle."),
    SPIRAL("spiral", "Spiral", "Unwinds from a quarter turn while growing out of the icon."),
    SWING("swing", "Swing", "Swings in on a pivot beside the icon like a hanging sign."),
    UNFOLD("unfold", "Unfold", "Unrolls horizontally from the icon-facing edge."),
    MIST("mist", "Mist", "Drifts in from a slightly larger, transparent veil."),
    TYPEWRITER("typewriter", "Typewriter", "Rows appear one after another from the first entry."),
    CASCADE("cascade", "Cascade", "Entries tumble down into place with a long stagger."),
    ORBIT("orbit", "Orbit", "Bubbles circle into place before locking to the ring."),
    ELASTIC("elastic", "Elastic", "Leaps from a tiny seed with a deep, playful overshoot."),
    FLY("fly", "Fly", "Flies in from off the icon side with a touch of spin."),
    JELLY("jelly", "Jelly", "Wobbles on both axes and settles with a soft jiggle."),
    FOLD("fold", "Fold", "Opens like a folded card, vertically from the centre."),
    SHATTER("shatter", "Shatter", "Each entry pops in from its own direction with a twist."),
    RIPPLE("ripple", "Ripple", "A slow, watery ripple expands from the icon outward."),
    ;

    companion object {
        fun from(key: String?): MenuAnimation = entries.firstOrNull { it.key == key } ?: SCALE
    }
}

/** What the floating pen button is made of. */
enum class ButtonTheme(
    val key: String,
    val title: String,
    /** main disc colour, ARGB */
    val base: Long,
    /** gradient / rim colour, ARGB */
    val edge: Long,
    /** pen glyph colour, ARGB */
    val glyph: Long,
    /** glow / halo colour, ARGB */
    val accent: Long,
    /** draw an outer halo while the menu is open */
    val halo: Boolean = false,
) {
    CLASSIC("classic", "Classic", 0xFF1E1E26, 0xFF525260, 0xFFFFFFFF, 0xFFFFFFFF),
    GLASS("glass", "Glass", 0xE6F4F7FA, 0xFF93A4B8, 0xFF0B1E2D, 0xFFFFFFFF),
    AMOLED("amoled", "AMOLED", 0xFF000000, 0xFF343434, 0xFFFFFFFF, 0xFFFFFFFF),
    NEON("neon", "Neon", 0xFF0B0B12, 0xFF00F5D4, 0xFFFFFFFF, 0xFF00F5D4, halo = true),
    ONEUI("oneui", "One UI", 0xFF1B4DFF, 0xFF7B9BFF, 0xFFFFFFFF, 0xFF9EC5FF, halo = true),
    AURORA("aurora", "Aurora", 0xFF0F766E, 0xFF7C3AED, 0xFFFFFFFF, 0xFF5EEAD4, halo = true),
    SUNSET("sunset", "Sunset", 0xFFFF7A45, 0xFFD9376E, 0xFFFFFFFF, 0xFFFFD166, halo = true),
    OCEAN("ocean", "Ocean", 0xFF0B4F8A, 0xFF00B4D8, 0xFFFFFFFF, 0xFF90E0EF),
    FOREST("forest", "Forest", 0xFF1B5E20, 0xFF66BB6A, 0xFFFFFFFF, 0xFFB9F6CA),
    CANDY("candy", "Candy", 0xFFFF5FA2, 0xFFFFC1E3, 0xFFFFFFFF, 0xFFFFF0F6),
    GOLD("gold", "Gold", 0xFFD4A017, 0xFFFFE08A, 0xFF2A1D00, 0xFFFFF3C4, halo = true),
    SILVER("silver", "Silver", 0xFFCBD5E1, 0xFFFFFFFF, 0xFF1E293B, 0xFFF8FAFC),
    PAPER("paper", "Paper", 0xFFF7F1E2, 0xFFE2D6BC, 0xFF3A2B1C, 0xFF8D6E63),
    INK("ink", "Ink", 0xFFFFFFFF, 0xFF111111, 0xFF111111, 0xFF000000),
    LAVENDER("lavender", "Lavender", 0xFF7C5CFF, 0xFFC4B5FD, 0xFFFFFFFF, 0xFFEDE9FE, halo = true),
    CHERRY("cherry", "Cherry", 0xFFC62828, 0xFFFF6B6B, 0xFFFFFFFF, 0xFFFFCDD2, halo = true),
    ;

    companion object {
        fun from(key: String?): ButtonTheme = entries.firstOrNull { it.key == key } ?: CLASSIC
    }
}

/** What the menu is made of: the plate colour, the glyph colour and an accent. */
enum class MenuLook(
    val key: String,
    val title: String,
    val plate: Long,
    val glyph: Long,
    val accent: Long,
    val dark: Boolean,
) {
    DARK("dark", "Dark", 0xF228262C, 0xFFFFFFFF, 0xFFB4C5FF, true),
    LIGHT("light", "Light", 0xF8F9F8FC, 0xFF201E26, 0xFF3F51B5, false),
    GLASS("glass", "Glass", 0x96121216, 0xFFFFFFFF, 0xFFBCE8FF, true),
    AMOLED("amoled", "Black", 0xFF040406, 0xFFFFFFFF, 0xFFFFFFFF, true),
    OCEAN("ocean", "Ocean", 0xF00C2E48, 0xFFC4F1FF, 0xFF64D2FF, true),
    PAPER("paper", "Paper", 0xF8F7F1E2, 0xFF3A2B1C, 0xFF8D6E63, false),

    // 15 colour themes added with the Opensung Manager upgrade.
    MIDNIGHT("midnight", "Midnight", 0xF00D1329, 0xFFE0E7FF, 0xFF8EA2FF, true),
    FOREST("forest", "Forest", 0xF00F2418, 0xFFD9FBE5, 0xFF6EE7A8, true),
    SUNSET("sunset", "Sunset", 0xF02A1024, 0xFFFFE8D6, 0xFFFF9E64, true),
    ROSE("rose", "Rose", 0xF82B1622, 0xFFFFE4EF, 0xFFFF7EB6, true),
    LAVENDER("lavender", "Lavender", 0xF01E1636, 0xFFF0E9FF, 0xFFB79CFF, true),
    GOLD("gold", "Gold", 0xF0181408, 0xFFFFE7A3, 0xFFFFC94D, true),
    MINT("mint", "Mint", 0xF00E2A28, 0xFFDDFBF6, 0xFF5EEAD4, true),
    COFFEE("coffee", "Coffee", 0xF02A1C14, 0xFFF6E7D8, 0xFFD9A066, true),
    CRIMSON("crimson", "Crimson", 0xF02A0E12, 0xFFFFE0E0, 0xFFFF6B6B, true),
    ARCTIC("arctic", "Arctic", 0xF0EAF6FF, 0xFF0B2A44, 0xFF2B8CDB, false),
    NEON("neon", "Neon", 0xFF0B0F0A, 0xFFD9FF3F, 0xFF9EFF00, true),
    CYBER("cyber", "Cyberpunk", 0xF0160B2E, 0xFFFFE3FA, 0xFFFF3CC8, true),
    ONEUI("oneui", "One UI", 0xF0101B3A, 0xFFFFFFFF, 0xFF5B8DEF, true),
    SAND("sand", "Sand", 0xF8F2E3CB, 0xFF3B2F1E, 0xFFC28A3D, false),
    GRAPHITE("graphite", "Graphite", 0xF01F2226, 0xFFF3F4F6, 0xFF9CA3AF, true),
    ;

    companion object {
        fun from(key: String?): MenuLook = entries.firstOrNull { it.key == key } ?: DARK
    }
}

/**
 * Everything the app owns: the icon, the eight menu slots, the eight pen-button
 * gestures, the per-app exceptions and the app's own theme. The pen cursor is not
 * here on purpose - it is a static overlay, chosen while the module is flashed.
 *
 * Kept in the module's state directory, not in app-private storage: the APK is
 * reinstalled by the module on every update and a re-signed update loses app data,
 * while /data/adb survives.
 */
data class Prefs(
    val iconEnabled: Boolean = true,
    /** Show the pen menu as soon as the S Pen enters hover range (Air-command style). */
    val autoOpenMenu: Boolean = false,
    /** Let the pen icon rest against the nearest side when dropped. */
    val iconSnapEdges: Boolean = false,
    /**
     * Hide the icon ten seconds after the pen stops. Off by default: with the pen
     * away nothing can bring the icon back, so hiding it would leave a finger with no
     * way to reach the menu at all.
     */
    val iconIdleHide: Boolean = false,
    /**
     * Where the icon sits, as a fraction of the usable screen: 0 is the left/top edge,
     * 1 the right/bottom one. Free position, not an edge - the icon is dragged wherever
     * the user wants it and lands there.
     */
    val xFraction: Float = 1f,
    val yFraction: Float = 0.5f,
    /** card beside the icon, or a ring of icons around it */
    val menuLayout: MenuLayout = MenuLayout.LIST,
    /** list only: draw the label next to the icon, or the icon alone */
    val menuText: Boolean = true,
    val menuAnimation: MenuAnimation = MenuAnimation.SCALE,
    val menuLook: MenuLook = MenuLook.DARK,
    /** the floating pen button's finish */
    val buttonTheme: ButtonTheme = ButtonTheme.CLASSIC,
    /** draw the outer halo on themes that support it */
    val iconGlow: Boolean = true,
    /** tint the manager itself from the selected colour theme */
    val appColorTheme: Boolean = true,
    /** floating icon diameter in dp (40..64) */
    val iconSizeDp: Float = 48f,
    /** light haptic tick when a pen picks a menu entry or grabs the icon */
    val menuHaptic: Boolean = true,
    /** a pen touch outside the open card closes it immediately instead of restarting its timer */
    val menuCloseOutside: Boolean = false,
    /** Quick Note opens a fresh note in Opensung Notes when that app is installed */
    val quickNoteInNotes: Boolean = true,
    val slots: List<Slot> = defaultSlots(),
    val penActions: Map<String, Slot> = emptyMap(),
    val exemptPalm: List<String> = emptyList(),
    val exemptButton: List<String> = emptyList(),
    /** follow the system, or force one of them */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,

    // --- Opensung DeX --------------------------------------------------------
    /** DeX mode is active: the module hides the Android tablet taskbar and the desktop runs. */
    val dexEnabled: Boolean = false,
    /** wallpaper key chosen on the DeX desktop */
    val dexWallpaper: String = "bloom",
    /** packages pinned to the DeX taskbar */
    val dexPinned: List<String> = emptyList(),
    /** packages placed on the DeX desktop grid; "" is an empty grid cell */
    val dexGrid: List<String> = emptyList(),
    /** true after the first-run desktop and taskbar suggestions were written */
    val dexLayoutReady: Boolean = false,
    /** hide the Android tablet taskbar with settings through the module's root grant */
    val dexHideTaskbar: Boolean = true,
    /** hide system status and navigation bars while DeX mode is active */
    val dexImmersive: Boolean = true,
    /** launch apps into resizable freeform windows (desktop mode) */
    val dexFreeform: Boolean = true,
) {
    fun action(gesture: Gesture): Slot = penActions[gesture.key] ?: Slot()

    val mapped: Int get() = Gesture.entries.count { (penActions[it.key]?.type ?: "").isNotEmpty() }

    companion object {
        /**
         * Eight, not five: the ring asks for more entries than a card does, and the
         * slots are what fills it.
         */
        const val SLOT_COUNT = 8

        fun defaultSlots(): List<Slot> = List(SLOT_COUNT) { i ->
            if (i == 0) Slot(type = "screenshot", label = "Screenshot") else Slot()
        }
    }
}

object Store {

    @Volatile
    private var cached: Prefs? = null

    fun load(context: Context): Prefs {
        cached?.let { return it }
        val text = Root.readFile(ModuleConfig.MENU)
        val prefs = if (text.isNotBlank()) parse(text) else prefsFallback(context)
        cached = prefs
        return prefs
    }

    fun save(context: Context, prefs: Prefs): Boolean {
        cached = prefs
        prefsFallbackWrite(context, prefs)
        return Root.writeFile(ModuleConfig.MENU, toJson(prefs), context.cacheDir)
    }

    fun invalidate() {
        cached = null
    }

    // --- json ---------------------------------------------------------------

    private fun slotJson(slot: Slot): JSONObject = JSONObject()
        .put("type", slot.type)
        .put("value", slot.value)
        .put("label", slot.label)

    private fun slotsJson(slots: List<Slot>): JSONArray {
        val array = JSONArray()
        slots.forEach { array.put(slotJson(it)) }
        return array
    }

    private fun toJson(prefs: Prefs): String {
        val actions = JSONObject()
        prefs.penActions.forEach { (key, slot) -> actions.put(key, slotJson(slot)) }
        return JSONObject()
            .put("iconEnabled", prefs.iconEnabled)
            .put("autoOpenMenu", prefs.autoOpenMenu)
            .put("iconSnapEdges", prefs.iconSnapEdges)
            .put("iconIdleHide", prefs.iconIdleHide)
            .put("xFraction", prefs.xFraction.toDouble())
            .put("yFraction", prefs.yFraction.toDouble())
            .put("menuLayout", prefs.menuLayout.key)
            .put("menuText", prefs.menuText)
            .put("menuAnimation", prefs.menuAnimation.key)
            .put("menuLook", prefs.menuLook.key)
            .put("buttonTheme", prefs.buttonTheme.key)
            .put("iconGlow", prefs.iconGlow)
            .put("appColorTheme", prefs.appColorTheme)
            .put("iconSizeDp", prefs.iconSizeDp.toDouble())
            .put("menuHaptic", prefs.menuHaptic)
            .put("menuCloseOutside", prefs.menuCloseOutside)
            .put("quickNoteInNotes", prefs.quickNoteInNotes)
            .put("slots", slotsJson(prefs.slots.take(Prefs.SLOT_COUNT)))
            .put("penActions", actions)
            .put("exemptPalm", JSONArray(prefs.exemptPalm))
            .put("exemptButton", JSONArray(prefs.exemptButton))
            .put("themeMode", prefs.themeMode.key)
            .put("dexEnabled", prefs.dexEnabled)
            .put("dexWallpaper", prefs.dexWallpaper)
            .put("dexPinned", JSONArray(prefs.dexPinned))
            .put("dexGrid", JSONArray(prefs.dexGrid))
            .put("dexLayoutReady", prefs.dexLayoutReady)
            .put("dexHideTaskbar", prefs.dexHideTaskbar)
            .put("dexImmersive", prefs.dexImmersive)
            .put("dexFreeform", prefs.dexFreeform)
            .toString(2)
    }

    private fun parseSlot(o: JSONObject?): Slot? = o?.let {
        Slot(
            type = it.optString("type"),
            value = it.optString("value"),
            label = it.optString("label"),
        )
    }

    private fun parseList(json: JSONObject, key: String): List<String> {
        val array = json.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val value = array.optString(i, "")
            if (value.isNotBlank() && value !in out) out.add(value)
        }
        return out
    }

    /** Like [parseList] but keeps empty strings: they are empty cells in the DeX grid. */
    private fun parseGrid(json: JSONObject, key: String): List<String> {
        val array = json.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            out.add(array.optString(i, ""))
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)
        return out
    }

    private fun parse(text: String): Prefs = try {
        val json = JSONObject(text)
        val slots = ArrayList<Slot>()
        json.optJSONArray("slots")?.let { array ->
            for (i in 0 until array.length()) slots.add(parseSlot(array.optJSONObject(i)) ?: Slot())
        }
        while (slots.size < Prefs.SLOT_COUNT) slots.add(Slot())

        val actions = HashMap<String, Slot>()
        json.optJSONObject("penActions")?.let { obj ->
            obj.keys().forEach { key -> parseSlot(obj.optJSONObject(key))?.let { actions[key] = it } }
        }

        // 2.4 and earlier stored an edge plus a vertical fraction; 2.5 stores two
        // fractions. Reading the old keys keeps an existing icon where it was.
        val hasFreePosition = json.has("xFraction") || json.has("yFraction")
        val xFraction = if (hasFreePosition) {
            json.optDouble("xFraction", 1.0).toFloat()
        } else if (json.optBoolean("leftEdge", false)) {
            0f
        } else {
            1f
        }
        val yFraction = if (hasFreePosition) {
            json.optDouble("yFraction", 0.5).toFloat()
        } else {
            json.optDouble("verticalFraction", 0.5).toFloat()
        }

        Prefs(
            iconEnabled = json.optBoolean("iconEnabled", true),
            autoOpenMenu = json.optBoolean("autoOpenMenu", false),
            iconSnapEdges = json.optBoolean("iconSnapEdges", false),
            iconIdleHide = json.optBoolean("iconIdleHide", false),
            xFraction = xFraction.coerceIn(0f, 1f),
            yFraction = yFraction.coerceIn(0f, 1f),
            menuLayout = MenuLayout.from(json.optString("menuLayout")),
            menuText = json.optBoolean("menuText", true),
            menuAnimation = MenuAnimation.from(json.optString("menuAnimation")),
            menuLook = MenuLook.from(json.optString("menuLook")),
            buttonTheme = ButtonTheme.from(json.optString("buttonTheme")),
            iconGlow = json.optBoolean("iconGlow", true),
            appColorTheme = json.optBoolean("appColorTheme", true),
            iconSizeDp = json.optDouble("iconSizeDp", 48.0).toFloat().coerceIn(40f, 64f),
            menuHaptic = json.optBoolean("menuHaptic", true),
            menuCloseOutside = json.optBoolean("menuCloseOutside", false),
            quickNoteInNotes = json.optBoolean("quickNoteInNotes", true),
            slots = slots.take(Prefs.SLOT_COUNT),
            penActions = actions,
            exemptPalm = parseList(json, "exemptPalm"),
            exemptButton = parseList(json, "exemptButton"),
            themeMode = ThemeMode.from(json.optString("themeMode")),
            dexEnabled = json.optBoolean("dexEnabled", false),
            dexWallpaper = json.optString("dexWallpaper", "bloom").ifBlank { "bloom" },
            dexPinned = parseList(json, "dexPinned"),
            dexGrid = parseGrid(json, "dexGrid"),
            dexLayoutReady = json.optBoolean("dexLayoutReady", false),
            dexHideTaskbar = json.optBoolean("dexHideTaskbar", true),
            dexImmersive = json.optBoolean("dexImmersive", true),
            dexFreeform = json.optBoolean("dexFreeform", true),
        )
    } catch (t: Throwable) {
        Prefs()
    }

    // --- app-private fallback ----------------------------------------------

    private const val KEY = "prefs"

    private fun prefsFallback(context: Context): Prefs {
        val raw = context.getSharedPreferences("opensung", Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return Prefs()
        return parse(raw)
    }

    private fun prefsFallbackWrite(context: Context, prefs: Prefs) {
        context.getSharedPreferences("opensung", Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, toJson(prefs))
            .apply()
    }
}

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
    FADE("fade", "Fade", "A calm, staggered fade. The quietest of the four."),
    SLIDE("slide", "Slide", "Slides out from the icon; ring bubbles travel outward with it."),
    DROP("drop", "Drop", "Drops into place with a soft overshoot, both card and ring."),
    POP("pop", "Pop", "Punches out of the icon with an elastic overshoot and a little bounce."),
    SPIN("spin", "Spin", "Twirls open while scaling up; bubbles orbit into their places."),
    FLIP("flip", "Flip", "Turns over on its vertical axis like a card being revealed."),
    ;

    companion object {
        fun from(key: String?): MenuAnimation = entries.firstOrNull { it.key == key } ?: SCALE
    }
}

/** What the menu is made of: the plate colour and the glyph colour. */
enum class MenuLook(val key: String, val title: String) {
    /** dark translucent plate, white glyphs - the default, works over anything */
    DARK("dark", "Dark"),

    /** light plate, dark glyphs - for a bright page */
    LIGHT("light", "Light"),

    /** almost see-through dark plate, frosted */
    GLASS("glass", "Glass"),

    /** pure black plate, crisp white glyphs: no glow on OLED and blends into dark apps */
    AMOLED("amoled", "Black"),

    /** deep ocean-blue plate with pale cyan glyphs */
    OCEAN("ocean", "Ocean"),

    /** warm paper-cream plate with dark brown glyphs */
    PAPER("paper", "Paper"),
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
            .put("iconSizeDp", prefs.iconSizeDp.toDouble())
            .put("menuHaptic", prefs.menuHaptic)
            .put("menuCloseOutside", prefs.menuCloseOutside)
            .put("quickNoteInNotes", prefs.quickNoteInNotes)
            .put("slots", slotsJson(prefs.slots.take(Prefs.SLOT_COUNT)))
            .put("penActions", actions)
            .put("exemptPalm", JSONArray(prefs.exemptPalm))
            .put("exemptButton", JSONArray(prefs.exemptButton))
            .put("themeMode", prefs.themeMode.key)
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
            iconSizeDp = json.optDouble("iconSizeDp", 48.0).toFloat().coerceIn(40f, 64f),
            menuHaptic = json.optBoolean("menuHaptic", true),
            menuCloseOutside = json.optBoolean("menuCloseOutside", false),
            quickNoteInNotes = json.optBoolean("quickNoteInNotes", true),
            slots = slots.take(Prefs.SLOT_COUNT),
            penActions = actions,
            exemptPalm = parseList(json, "exemptPalm"),
            exemptButton = parseList(json, "exemptButton"),
            themeMode = ThemeMode.from(json.optString("themeMode")),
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

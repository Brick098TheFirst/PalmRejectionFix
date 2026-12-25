package dev.brick.opensung.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One entry of the pen menu, or one pen-button action. */
data class Slot(
    /** "app", "screenshot", "key" (an Android key event) or "" for empty */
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

/** The drawn shapes the cursor overlay can install. */
enum class CursorShape(val key: String, val title: String) {
    DOT("dot", "Dot"),
    RING("ring", "Ring"),
    CROSSHAIR("crosshair", "Crosshair"),
    CROSS("cross", "Cross"),
    SQUARE("square", "Square"),
    ;

    companion object {
        fun from(key: String?): CursorShape = entries.firstOrNull { it.key == key } ?: DOT
    }
}

/** Sizes are physical: the overlay ships one bitmap per density bucket. */
enum class CursorSize(val key: String, val title: String, val dp: Int) {
    S("s", "Small", 10),
    M("m", "Medium", 14),
    L("l", "Large", 20),
    ;

    companion object {
        fun from(key: String?): CursorSize = entries.firstOrNull { it.key == key } ?: M
    }
}

/**
 * Everything the app owns: the icon, the five menu slots, the four pen-button
 * gestures, the per-app exceptions, the cursor and the app's own theme.
 *
 * Kept in the module's state directory, not in app-private storage: the APK is
 * reinstalled by the module on every update and a re-signed update loses app data,
 * while /data/adb survives.
 */
data class Prefs(
    val iconEnabled: Boolean = true,
    /** the icon sits on the right edge unless the user moves it */
    val leftEdge: Boolean = false,
    val verticalFraction: Float = 0.5f,
    val slots: List<Slot> = defaultSlots(),
    val penActions: Map<String, Slot> = emptyMap(),
    val exemptPalm: List<String> = emptyList(),
    val exemptButton: List<String> = emptyList(),
    /** follow the system, or force one of them */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val cursorShape: CursorShape = CursorShape.DOT,
    val cursorSize: CursorSize = CursorSize.M,
) {
    fun action(gesture: Gesture): Slot = penActions[gesture.key] ?: Slot()

    val mapped: Int get() = Gesture.entries.count { (penActions[it.key]?.type ?: "").isNotEmpty() }

    companion object {
        const val SLOT_COUNT = 5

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
            .put("leftEdge", prefs.leftEdge)
            .put("verticalFraction", prefs.verticalFraction.toDouble())
            .put("slots", slotsJson(prefs.slots.take(Prefs.SLOT_COUNT)))
            .put("penActions", actions)
            .put("exemptPalm", JSONArray(prefs.exemptPalm))
            .put("exemptButton", JSONArray(prefs.exemptButton))
            .put("themeMode", prefs.themeMode.key)
            .put("cursorShape", prefs.cursorShape.key)
            .put("cursorSize", prefs.cursorSize.key)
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

        Prefs(
            iconEnabled = json.optBoolean("iconEnabled", true),
            leftEdge = json.optBoolean("leftEdge", false),
            verticalFraction = json.optDouble("verticalFraction", 0.5).toFloat(),
            slots = slots.take(Prefs.SLOT_COUNT),
            penActions = actions,
            exemptPalm = parseList(json, "exemptPalm"),
            exemptButton = parseList(json, "exemptButton"),
            themeMode = ThemeMode.from(json.optString("themeMode")),
            cursorShape = CursorShape.from(json.optString("cursorShape")),
            cursorSize = CursorSize.from(json.optString("cursorSize")),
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

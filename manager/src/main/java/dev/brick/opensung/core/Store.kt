package dev.brick.opensung.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One entry of the pen menu, or one pen-button action. */
data class Slot(
    /** "app", "screenshot", "key" (an Android key event) or "" for empty */
    val type: String = "",
    /** package name for "app", the key name for "key" */
    val value: String = "",
    val label: String = "",
)

/** A pen-button gesture: what the pen does, not what it runs. */
enum class Gesture(val key: String, val title: String) {
    TAP("tap", "Tap"),
    DOUBLE("double", "Double tap"),
    TRIPLE("triple", "Triple tap"),
    HOLD("hold", "Press and hold"),
    ;

    companion object {
        fun from(key: String?): Gesture? = entries.firstOrNull { it.key == key }
    }
}

/** The shapes the pointer can be drawn as, without any image file. */
enum class PointerKind(val key: String, val title: String) {
    DOT("dot", "Dot"),
    RING("ring", "Ring"),
    CROSSHAIR("crosshair", "Crosshair"),
    CROSS("cross", "Cross"),
    SQUARE("square", "Square"),
    IMAGE("image", "My image"),
    ;

    companion object {
        fun from(key: String?): PointerKind =
            entries.firstOrNull { it.key == key } ?: RING
    }
}

/**
 * Everything the app owns: the icon, the pointer, the five menu slots, the four
 * pen-button gestures and the per-app exceptions.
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
    // --- hover pointer ---
    val pointerEnabled: Boolean = false,
    val pointerKind: PointerKind = PointerKind.RING,
    val pointerSizeDp: Int = 28,
    val pointerStrokeDp: Int = 2,
    val pointerColor: Int = 0xFFFFFFFF.toInt(),
    // --- pen button ---
    val penButtonCode: Int = 0x14b,
    val penActions: Map<String, Slot> = emptyMap(),
    // --- per-app exceptions ---
    val exemptPalm: List<String> = emptyList(),
    val exemptButton: List<String> = emptyList(),
) {
    fun action(gesture: Gesture): Slot = penActions[gesture.key] ?: Slot()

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
            .put("pointerEnabled", prefs.pointerEnabled)
            .put("pointerKind", prefs.pointerKind.key)
            .put("pointerSizeDp", prefs.pointerSizeDp)
            .put("pointerStrokeDp", prefs.pointerStrokeDp)
            .put("pointerColor", prefs.pointerColor)
            .put("penButtonCode", prefs.penButtonCode)
            .put("penActions", actions)
            .put("exemptPalm", JSONArray(prefs.exemptPalm))
            .put("exemptButton", JSONArray(prefs.exemptButton))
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
            pointerEnabled = json.optBoolean("pointerEnabled", false),
            pointerKind = PointerKind.from(json.optString("pointerKind")),
            pointerSizeDp = json.optInt("pointerSizeDp", 28).coerceIn(8, 128),
            pointerStrokeDp = json.optInt("pointerStrokeDp", 2).coerceIn(1, 12),
            pointerColor = json.optInt("pointerColor", 0xFFFFFFFF.toInt()),
            penButtonCode = json.optInt("penButtonCode", 0x14b),
            penActions = actions,
            exemptPalm = parseList(json, "exemptPalm"),
            exemptButton = parseList(json, "exemptButton"),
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

package dev.brick.opensung.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One entry of the pen menu. */
data class Slot(
    /** "app", "screenshot" or "" for an empty slot */
    val type: String = "",
    /** package name for "app" */
    val value: String = "",
    val label: String = "",
)

/**
 * Icon placement and the five menu slots.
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
) {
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

    private fun toJson(prefs: Prefs): String {
        val slots = JSONArray()
        prefs.slots.take(Prefs.SLOT_COUNT).forEach { slot ->
            slots.put(
                JSONObject()
                    .put("type", slot.type)
                    .put("value", slot.value)
                    .put("label", slot.label)
            )
        }
        return JSONObject()
            .put("iconEnabled", prefs.iconEnabled)
            .put("leftEdge", prefs.leftEdge)
            .put("verticalFraction", prefs.verticalFraction.toDouble())
            .put("slots", slots)
            .toString(2)
    }

    private fun parse(text: String): Prefs = try {
        val json = JSONObject(text)
        val array = json.optJSONArray("slots")
        val slots = ArrayList<Slot>()
        if (array != null) {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                slots.add(
                    Slot(
                        type = o.optString("type"),
                        value = o.optString("value"),
                        label = o.optString("label"),
                    )
                )
            }
        }
        while (slots.size < Prefs.SLOT_COUNT) slots.add(Slot())
        Prefs(
            iconEnabled = json.optBoolean("iconEnabled", true),
            leftEdge = json.optBoolean("leftEdge", true),
            verticalFraction = json.optDouble("verticalFraction", 0.5).toFloat(),
            slots = slots.take(Prefs.SLOT_COUNT),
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

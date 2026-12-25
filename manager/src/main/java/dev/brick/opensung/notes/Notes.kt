package dev.brick.opensung.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.Root
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** One sample of the pen: normalised 0..1, with pressure 0..1. */
data class InkPoint(val x: Float, val y: Float, val p: Float)

/**
 * One stroke, in page space. Coordinates are fractions of the page, so a note looks
 * the same at any screen size and survives the page being resized.
 */
data class InkStroke(
    val points: List<InkPoint>,
    val color: Int,
    val width: Float,
    val highlighter: Boolean = false,
)

/** A typed box: the second kind of content a page can hold. */
data class TextBox(
    val x: Float,
    val y: Float,
    val text: String,
    val size: Float = 0.035f,
    val color: Int = 0xFF1B1B1F.toInt(),
)

enum class Template(val key: String, val title: String) {
    BLANK("blank", "Blank"),
    RULED("ruled", "Ruled"),
    GRID("grid", "Grid"),
    DOTTED("dotted", "Dotted"),
    ;

    companion object {
        fun from(key: String?): Template = entries.firstOrNull { it.key == key } ?: BLANK
    }
}

/** A4 by default; the others are the "custom page" sizes. */
enum class PageSize(val key: String, val title: String, val ratio: Float) {
    A4("a4", "A4", 210f / 297f),
    LETTER("letter", "Letter", 8.5f / 11f),
    SQUARE("square", "Square", 1f),
    WIDE("wide", "16:10", 1.6f),
    ;

    companion object {
        fun from(key: String?): PageSize = entries.firstOrNull { it.key == key } ?: A4
    }
}

data class Page(
    val strokes: List<InkStroke> = emptyList(),
    val texts: List<TextBox> = emptyList(),
    val template: Template = Template.BLANK,
    /**
     * JPEG of an imported PDF page, base64. Kept inside the note so one note is one
     * file that survives anything happening to the original document.
     */
    val background: String? = null,
)

data class Note(
    val id: String,
    val title: String,
    val created: Long,
    val modified: Long,
    val pageSize: PageSize = PageSize.A4,
    val pages: List<Page> = listOf(Page()),
    /** small JPEG of page one, for the list */
    val thumb: String? = null,
) {
    fun withPage(index: Int, page: Page): Note {
        val copy = pages.toMutableList()
        if (index in copy.indices) copy[index] = page
        return copy(pages = copy, modified = System.currentTimeMillis())
    }

    fun addPage(after: Int = pages.size - 1, duplicate: Boolean = false): Note {
        val source = pages.getOrNull(after)
        val fresh = if (duplicate && source != null) {
            source
        } else {
            Page(template = source?.template ?: Template.BLANK)
        }
        val copy = pages.toMutableList()
        copy.add((after + 1).coerceIn(0, copy.size), fresh)
        return copy(pages = copy, modified = System.currentTimeMillis())
    }

    fun removePage(index: Int): Note {
        if (pages.size <= 1) return this
        val copy = pages.toMutableList()
        copy.removeAt(index)
        return copy(pages = copy, modified = System.currentTimeMillis())
    }
}

/**
 * Notes live in the module's state directory, not in app storage: the module
 * reinstalls the app on every update and a re-signed build loses app data, while
 * /data/adb survives. Everything goes through one root shell, and a whole note is
 * always written as a single file.
 */
object NoteStore {

    private const val DIR = "${ModuleConfig.STATE_DIR}/notes"
    private const val INDEX = "$DIR/index.json"

    fun list(context: Context): List<Note> {
        ensureDir()
        val text = Root.readFile(INDEX)
        if (text.isBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let(::parseSummary)
            }.sortedByDescending { it.modified }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun load(context: Context, id: String): Note? {
        val text = Root.readFile("$DIR/$id.json")
        if (text.isBlank()) return null
        return try {
            parse(JSONObject(text))
        } catch (t: Throwable) {
            null
        }
    }

    fun save(context: Context, note: Note): Boolean {
        ensureDir()
        if (!Root.writeFile("$DIR/${note.id}.json", toJson(note).toString(), context.cacheDir)) {
            return false
        }
        // the index carries summaries only, so opening the list never reads every
        // page of every note
        val array = JSONArray()
        list(context).filter { it.id != note.id }.forEach { array.put(summaryJson(it)) }
        array.put(summaryJson(note.copy(pages = emptyList())))
        Root.writeFile(INDEX, array.toString(), context.cacheDir)
        return true
    }

    fun delete(context: Context, id: String): Boolean {
        Root.su("rm -f '$DIR/$id.json'")
        val array = JSONArray()
        list(context).filter { it.id != id }.forEach { array.put(summaryJson(it)) }
        Root.writeFile(INDEX, array.toString(), context.cacheDir)
        return true
    }

    fun newNote(): Note {
        val now = System.currentTimeMillis()
        return Note(
            id = "n" + now.toString(36) + (0..9999).random(),
            title = "",
            created = now,
            modified = now,
        )
    }

    // --- json ---------------------------------------------------------------

    private fun ensureDir() {
        Root.su("mkdir -p '$DIR' && chmod 700 '$DIR'")
    }

    private fun summaryJson(note: Note): JSONObject = JSONObject()
        .put("id", note.id)
        .put("title", note.title)
        .put("created", note.created)
        .put("modified", note.modified)
        .put("pages", note.pages.size)
        .put("thumb", note.thumb ?: "")
        .put("pageSize", note.pageSize.key)

    private fun parseSummary(o: JSONObject): Note = Note(
        id = o.optString("id"),
        title = o.optString("title"),
        created = o.optLong("created"),
        modified = o.optLong("modified"),
        pageSize = PageSize.from(o.optString("pageSize")),
        // the list only shows the count, but Note keeps pages as its truth
        pages = List(o.optInt("pages", 0).coerceIn(1, 5000)) { Page() },
        thumb = o.optString("thumb").takeIf { it.isNotEmpty() },
    )

    private fun toJson(note: Note): JSONObject {
        val pages = JSONArray()
        note.pages.forEach { page ->
            val strokes = JSONArray()
            page.strokes.forEach { stroke ->
                val points = JSONArray()
                stroke.points.forEach { p ->
                    points.put(JSONArray().put(round(p.x)).put(round(p.y)).put(round(p.p)))
                }
                strokes.put(
                    JSONObject()
                        .put("c", stroke.color)
                        .put("w", round(stroke.width))
                        .put("h", stroke.highlighter)
                        .put("p", points)
                )
            }
            val texts = JSONArray()
            page.texts.forEach { box ->
                texts.put(
                    JSONObject()
                        .put("x", round(box.x))
                        .put("y", round(box.y))
                        .put("t", box.text)
                        .put("s", round(box.size))
                        .put("c", box.color)
                )
            }
            pages.put(
                JSONObject()
                    .put("template", page.template.key)
                    .put("background", page.background ?: "")
                    .put("strokes", strokes)
                    .put("texts", texts)
            )
        }
        return JSONObject()
            .put("id", note.id)
            .put("title", note.title)
            .put("created", note.created)
            .put("modified", note.modified)
            .put("pageSize", note.pageSize.key)
            .put("thumb", note.thumb ?: "")
            .put("pages", pages)
    }

    private fun parse(o: JSONObject): Note {
        val pages = ArrayList<Page>()
        val array = o.optJSONArray("pages") ?: JSONArray()
        for (i in 0 until array.length()) {
            val p = array.optJSONObject(i) ?: continue
            val strokes = ArrayList<InkStroke>()
            val strokeArray = p.optJSONArray("strokes") ?: JSONArray()
            for (s in 0 until strokeArray.length()) {
                val so = strokeArray.optJSONObject(s) ?: continue
                val points = ArrayList<InkPoint>()
                val pointArray = so.optJSONArray("p") ?: JSONArray()
                for (k in 0 until pointArray.length()) {
                    val po = pointArray.optJSONArray(k) ?: continue
                    points.add(
                        InkPoint(
                            x = po.optDouble(0).toFloat(),
                            y = po.optDouble(1).toFloat(),
                            p = po.optDouble(2, 1.0).toFloat(),
                        )
                    )
                }
                strokes.add(
                    InkStroke(
                        points = points,
                        color = so.optInt("c", 0xFF1B1B1F.toInt()),
                        width = so.optDouble("w", 0.004).toFloat(),
                        highlighter = so.optBoolean("h", false),
                    )
                )
            }
            val texts = ArrayList<TextBox>()
            val textArray = p.optJSONArray("texts") ?: JSONArray()
            for (t in 0 until textArray.length()) {
                val to = textArray.optJSONObject(t) ?: continue
                texts.add(
                    TextBox(
                        x = to.optDouble("x", 0.06).toFloat(),
                        y = to.optDouble("y", 0.08).toFloat(),
                        text = to.optString("t", ""),
                        size = to.optDouble("s", 0.035).toFloat(),
                        color = to.optInt("c", 0xFF1B1B1F.toInt()),
                    )
                )
            }
            pages.add(
                Page(
                    strokes = strokes,
                    texts = texts,
                    template = Template.from(p.optString("template")),
                    background = p.optString("background").takeIf { it.isNotEmpty() },
                )
            )
        }
        if (pages.isEmpty()) pages.add(Page())
        return Note(
            id = o.optString("id"),
            title = o.optString("title"),
            created = o.optLong("created"),
            modified = o.optLong("modified"),
            pageSize = PageSize.from(o.optString("pageSize")),
            pages = pages,
            thumb = o.optString("thumb").takeIf { it.isNotEmpty() },
        )
    }

    private fun round(value: Float): Double = (value * 10000.0).toInt() / 10000.0

    // --- images -------------------------------------------------------------

    fun decode(base64: String?): Bitmap? = try {
        if (base64.isNullOrEmpty()) {
            null
        } else {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    } catch (t: Throwable) {
        null
    }

    fun encode(bitmap: Bitmap, quality: Int = 72): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

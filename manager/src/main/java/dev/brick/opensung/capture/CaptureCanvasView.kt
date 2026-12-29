package dev.brick.opensung.capture
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.BitmapShader
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
enum class PenTool { PEN, HIGHLIGHTER, ERASER }
enum class SelectionShape { RECTANGLE, OVAL, LASSO }
/**
 * Pen-only surface for both Screen Write and Smart Select.
 *
 * Samples are stored in screenshot pixels, not view pixels, so rendering to the saved
 * image and drawing on screen use the same geometry. Pressure is kept per sample for
 * variable-width ink; the eraser removes whole marks it touches, which avoids painting
 * white over dark screenshots. Fingers never modify the canvas.
 */
class CaptureCanvasView(context: Context) : View(context) {
    data class Sample(val x: Float, val y: Float, val pressure: Float = 0.5f)
    data class Mark(
        val points: List<Sample>,
        val color: Int,
        val width: Float,
        val alpha: Float,
        val eraser: Boolean = false,
    )
    private val density = resources.displayMetrics.density
    private var source: Bitmap? = null
    private var marks = ArrayList<Mark>()
    private val history = ArrayList<List<Mark>>().apply { add(emptyList()) }
    private var historyAt = 0
    private var redo = ArrayList<List<Mark>>()
    private var current: Mark? = null
    private var currentEraser = false
    private var eraserDirty = false
    private var selectionShape = SelectionShape.RECTANGLE
    private var selecting = false
    private var selection: List<Sample> = emptyList()
    private var hoverX = -1f
    private var hoverY = -1f
    private var showHover = false
    private var pickingColor = false
    var selectionMode = false
    var brushTool = PenTool.PEN
    var brushColor = Color.rgb(255, 255, 255)
    var brushWidthDp = 4f
    var onChanged: (() -> Unit)? = null
    var onPicked: ((String, Int) -> Unit)? = null
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(80, 190, 255)
    }
    private val selectionFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(34, 80, 190, 255)
    }
    init {
        isFocusable = true
        isClickable = true
    }
    fun setImage(bitmap: Bitmap) {
        source = bitmap
        marks = ArrayList()
        history.clear()
        history.add(emptyList())
        historyAt = 0
        redo.clear()
        selection = emptyList()
        invalidate()
        onChanged?.invoke()
    }
    fun setSelectionShape(shape: SelectionShape) {
        if (selectionShape == shape) return
        selectionShape = shape
        selection = emptyList()
        selecting = false
        invalidate()
        onChanged?.invoke()
    }
    fun setColourPicker(on: Boolean) {
        pickingColor = on
        current = null
        invalidate()
    }
    val canUndo: Boolean get() = historyAt > 0
    val canRedo: Boolean get() = redo.isNotEmpty()
    val canSaveSelection: Boolean get() = !selectionMode || hasSelection
    val hasContent: Boolean get() = marks.isNotEmpty()
    val hasSelection: Boolean get() = selectionReady(selection)
    fun undo() {
        if (historyAt <= 0) return
        redo.add(ArrayList(marks.ifEmpty { history[historyAt] }))
        historyAt--
        marks = ArrayList(history[historyAt])
        current = null
        invalidate()
        onChanged?.invoke()
    }
    fun redo() {
        if (redo.isEmpty()) return
        val next = redo.removeAt(redo.lastIndex)
        marks = ArrayList(next)
        if (historyAt + 1 < history.size) historyAt++ else {
            history.add(ArrayList(marks))
            historyAt = history.lastIndex
        }
        current = null
        invalidate()
        onChanged?.invoke()
    }
    fun clear() {
        if (marks.isEmpty() && selection.isEmpty()) return
        marks.clear()
        selection = emptyList()
        current = null
        commit()
    }
    // --- geometry -------------------------------------------------------------
    private fun fit(): FloatArray {
        val image = source ?: return floatArrayOf(1f, 0f, 0f)
        // Cover the whole view edge to edge: Screen Write must have no border or
        // letterbox around the screenshot, and the capture matches the screen size
        // in the normal case anyway. Any tiny aspect difference is centre-cropped.
        val scale = max(width.toFloat() / image.width, height.toFloat() / image.height)
        val ox = (width - image.width * scale) / 2f
        val oy = (height - image.height * scale) / 2f
        return floatArrayOf(scale, ox, oy)
    }
    private fun toImage(x: Float, y: Float): Sample {
        val f = fit()
        val p = pressure
        return Sample(
            ((x - f[1]) / f[0]).coerceIn(0f, (source?.width ?: 1) - 1f),
            ((y - f[2]) / f[0]).coerceIn(0f, (source?.height ?: 1) - 1f),
            p,
        )
    }
    private fun toView(s: Sample): Sample {
        val f = fit()
        return Sample(s.x * f[0] + f[1], s.y * f[0] + f[2], s.pressure)
    }
    private fun selectionBounds(points: List<Sample>): RectF? {
        if (points.isEmpty()) return null
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (p in points) {
            left = min(left, p.x)
            top = min(top, p.y)
            right = max(right, p.x)
            bottom = max(bottom, p.y)
        }
        return RectF(left, top, right, bottom)
    }
    private fun selectionReady(points: List<Sample>): Boolean {
        if (points.isEmpty()) return false
        val bounds = selectionBounds(points) ?: return false
        val minimum = max(4f, density * 4f)
        return when (selectionShape) {
            SelectionShape.LASSO -> points.size >= 3 &&
                bounds.width() > minimum && bounds.height() > minimum
            else -> bounds.width() > minimum && bounds.height() > minimum
        }
    }
    private fun selectionPath(points: List<Sample>, shape: SelectionShape = selectionShape): Path {
        val path = Path()
        val b = selectionBounds(points) ?: return path
        when (shape) {
            SelectionShape.RECTANGLE -> path.addRect(b, Path.Direction.CW)
            SelectionShape.OVAL -> path.addOval(b, Path.Direction.CW)
            SelectionShape.LASSO -> {
                if (points.isNotEmpty()) {
                    path.moveTo(points[0].x, points[0].y)
                    for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
                    path.close()
                }
            }
        }
        return path
    }
    // --- touch ----------------------------------------------------------------
    private var pressure = 0.5f
    private fun stylusIndex(event: MotionEvent): Int {
        for (i in 0 until event.pointerCount) {
            val tool = event.getToolType(i)
            if (tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER) return i
        }
        return -1
    }
    private fun activeTool(event: MotionEvent, index: Int): PenTool {
        val tool = event.getToolType(index)
        if (tool == MotionEvent.TOOL_TYPE_ERASER) return PenTool.ERASER
        return if (selectionMode) PenTool.PEN else brushTool
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val image = source ?: return true
        val index = stylusIndex(event)
        if (index < 0) return true // fingers never edit the page
        val x = event.getX(index)
        val y = event.getY(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (pickingColor) {
                    val f = fit()
                    val ix = ((x - f[1]) / f[0]).roundToInt()
                    val iy = ((y - f[2]) / f[0]).roundToInt()
                    if (ix in 0 until image.width && iy in 0 until image.height) {
                        val colour = image.getPixel(ix, iy)
                        val hex = String.format("#%06X", colour and 0xFFFFFF)
                        onPicked?.invoke(hex, colour)
                    }
                    return true
                }
                pressure = event.getPressure(index).coerceIn(0f, 1f)
                if (selectionMode) {
                    selecting = true
                    selection = listOf(toImage(x, y))
                } else {
                    val tool = activeTool(event, index)
                    currentEraser = tool == PenTool.ERASER
                    eraserDirty = false
                    if (currentEraser) {
                        eraseAt(x, y)
                    } else {
                        val todo = toImage(x, y)
                        current = Mark(
                            points = listOf(todo),
                            color = brushColor,
                            width = brushWidthDp * density,
                            alpha = if (tool == PenTool.HIGHLIGHTER) 0.36f else 1f,
                        )
                    }
                }
                invalidate()
                onChanged?.invoke()
            }
            MotionEvent.ACTION_MOVE -> {
                if (selectionMode) {
                    if (!selecting) return true
                    if (selectionShape == SelectionShape.LASSO) {
                        selection = selection + toImage(x, y)
                    } else {
                        selection = listOf(selection.first(), toImage(x, y))
                    }
                    invalidate()
                } else {
                    if (pickingColor) return true
                    val tool = activeTool(event, index)
                    if (currentEraser || tool == PenTool.ERASER) {
                        currentEraser = true
                        // historical samples keep a fast eraser from skipping strokes
                        for (h in 0 until event.historySize) {
                            eraseAt(event.getHistoricalX(index, h), event.getHistoricalY(index, h))
                        }
                        eraseAt(x, y)
                    } else {
                        val active = current ?: return true
                        val more = ArrayList<Sample>(active.points.size + event.historySize + 1)
                        for (h in 0 until event.historySize) {
                            val ix = event.getHistoricalX(index, h)
                            val iy = event.getHistoricalY(index, h)
                            pressure = event.getHistoricalPressure(index, h).coerceIn(0f, 1f)
                            more.add(toImage(ix, iy))
                        }
                        pressure = event.getPressure(index).coerceIn(0f, 1f)
                        more.add(toImage(x, y))
                        current = active.copy(points = active.points + more)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pickingColor) return true
                if (selectionMode) {
                    if (selecting && !selectionReady(selection)) selection = emptyList()
                    selecting = false
                    invalidate()
                    onChanged?.invoke()
                } else {
                    if (currentEraser) {
                        if (eraserDirty) commit()
                    } else {
                        current?.let { active ->
                            val points = active.points
                            val first = points.first()
                            val last = points.last()
                            if (hypot(first.x - last.x, first.y - last.y) < 0.01f && points.size == 1) {
                                marks.add(active.copy(points = points))
                            } else {
                                marks.add(active.copy(points = points))
                            }
                            current = null
                            commit(appendCurrent = false)
                        }
                    }
                    current = null
                    invalidate()
                }
            }
        }
        return true
    }
    private fun eraseAt(viewX: Float, viewY: Float) {
        val f = fit()
        val p = Sample((viewX - f[1]) / f[0], (viewY - f[2]) / f[0])
        val radius = brushWidthDp * density / f[0]
        val before = marks.size
        marks.removeAll { mark ->
            mark.points.any { s ->
                hypot(s.x - p.x, s.y - p.y) <= radius + mark.width / (2f * f[0])
            }
        }
        if (marks.size != before) eraserDirty = true
    }
    private fun commit(appendCurrent: Boolean = true) {
        if (appendCurrent && current != null) {
            marks.add(current!!)
            current = null
        }
        // trim any redo path once a new edit is committed
        redo.clear()
        while (history.size > historyAt + 1) history.removeAt(history.lastIndex)
        history.add(ArrayList(marks))
        historyAt = history.lastIndex
        onChanged?.invoke()
    }
    override fun onHoverEvent(event: MotionEvent): Boolean {
        val index = stylusIndex(event)
        if (index < 0) return super.onHoverEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                hoverX = event.getX(index)
                hoverY = event.getY(index)
                showHover = true
                invalidate()
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                showHover = false
                invalidate()
            }
        }
        return true
    }
    // --- drawing --------------------------------------------------------------
    override fun onDraw(canvas: Canvas) {
        val image = source ?: return
        canvas.drawColor(Color.rgb(24, 24, 28))
        val scale = fit()[0]
        val dx = (width - image.width * scale) / 2f
        val dy = (height - image.height * scale) / 2f
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        canvas.drawBitmap(image, 0f, 0f, null)
        drawMarks(canvas, 1f / scale, marks)
        current?.let { drawMark(canvas, it, 1f / scale) }
        canvas.restore()
        if (selectionMode && selection.isNotEmpty()) {
            drawSelection(canvas, dx, dy, scale)
        }
        if (showHover && !pickingColor) drawBrushPreview(canvas, dx, dy)
    }
    private fun drawSelection(canvas: Canvas, dx: Float, dy: Float, scale: Float) {
        val points = selection.map { Sample(it.x * scale + dx, it.y * scale + dy) }
        val path = selectionPath(points)
        if (selectionShape != SelectionShape.LASSO && points.size < 2) return
        if (selectionShape == SelectionShape.LASSO && points.size < 2) {
            fillPaint.color = Color.rgb(80, 190, 255)
            canvas.drawCircle(points[0].x, points[0].y, 4f * density, fillPaint)
            return
        }
        canvas.drawPath(path, selectionFill)
        canvas.drawPath(path, outlinePaint)
    }
    private fun drawBrushPreview(canvas: Canvas, dx: Float, dy: Float) {
        val diameter = brushWidthDp * density
        val tool = brushTool
        inkPaint.color = if (tool == PenTool.ERASER) Color.WHITE else brushColor
        inkPaint.alpha = if (tool == PenTool.ERASER) 220 else 200
        inkPaint.strokeWidth = 1.5f * density
        canvas.drawCircle(hoverX, hoverY, max(diameter / 2f, 3f * density), inkPaint)
    }
    private fun drawMarks(canvas: Canvas, widthFactor: Float, list: List<Mark>) {
        for (mark in list) drawMark(canvas, mark, widthFactor)
    }
    private fun drawMark(canvas: Canvas, mark: Mark, widthFactor: Float) {
        if (mark.eraser || mark.points.isEmpty()) return
        inkPaint.color = mark.color
        inkPaint.alpha = (255 * mark.alpha).roundToInt().coerceIn(0, 255)
        if (mark.points.size == 1) {
            val p = mark.points[0]
            fillPaint.color = mark.color
            fillPaint.alpha = inkPaint.alpha
            canvas.drawCircle(p.x, p.y, mark.width * widthFactor * (0.45f + 0.55f * p.pressure), fillPaint)
            return
        }
        for (i in 1 until mark.points.size) {
            val p0 = mark.points[i - 1]
            val p1 = mark.points[i]
            val p = p1.pressure
            inkPaint.strokeWidth = mark.width * widthFactor * (0.42f + 0.78f * p)
            val path = Path()
            path.moveTo(p0.x, p0.y)
            val midX = (p0.x + p1.x) / 2f
            val midY = (p0.y + p1.y) / 2f
            path.quadTo(p0.x, p0.y, midX, midY)
            path.lineTo(p1.x, p1.y)
            canvas.drawPath(path, inkPaint)
        }
    }
    // --- exports --------------------------------------------------------------
    /**
     * Render at screenshot resolution. With a selection, only the selected region is
     * kept, using an anti-aliased bitmap shader so an oval/lasso has a transparent
     * outside rather than a black rectangle.
     */
    fun renderImage(cropSelection: Boolean = true): Bitmap? {
        val image = source ?: return null
        val rawMarks = marks
        // Derive stroke scaling from the current view, not from a cached draw call:
        // saving before the first frame or after a resize must still match the preview.
        val fitted = fit()[0].let { if (it > 0f) it else 1f }
        val widthFactor = 1f / fitted
        if (!selectionMode || !hasSelection || !cropSelection) {
            val out = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(image, 0f, 0f, null)
            drawMarks(canvas, widthFactor, rawMarks)
            return out
        }
        val bounds = selectionBounds(selection) ?: return null
        val left = bounds.left.toInt().coerceIn(0, image.width - 1)
        val top = bounds.top.toInt().coerceIn(0, image.height - 1)
        val right = bounds.right.toInt().coerceIn(left + 1, image.width)
        val bottom = bounds.bottom.toInt().coerceIn(top + 1, image.height)
        val out = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.clipRect(0f, 0f, out.width.toFloat(), out.height.toFloat())
        if (selectionShape == SelectionShape.RECTANGLE) {
            canvas.drawBitmap(
                image,
                android.graphics.Rect(left, top, right, bottom),
                RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()),
                null,
            )
        } else {
            val shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            fillPaint.shader = shader
            fillPaint.alpha = 255
            canvas.save()
            canvas.translate(-left.toFloat(), -top.toFloat())
            canvas.drawPath(selectionPath(selection), fillPaint)
            canvas.restore()
            fillPaint.shader = null
        }
        // A path given to clipPath is transformed by the canvas matrix, so translate
        // to crop-origin space and pass the original screenshot coordinates.
        canvas.save()
        canvas.translate(-left.toFloat(), -top.toFloat())
        if (selectionShape == SelectionShape.RECTANGLE) {
            canvas.clipRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        } else {
            canvas.clipPath(selectionPath(selection))
        }
        drawMarks(canvas, widthFactor, rawMarks)
        canvas.restore()
        return out
    }
    val imageWidth: Int get() = source?.width ?: 0
    val imageHeight: Int get() = source?.height ?: 0
    /** Release the decoded screenshot when the editor closes. */
    fun release() {
        source?.recycle()
        source = null
    }
}

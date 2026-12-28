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
    companion object {
        /** Blue used for Math Solver answers, matching the familiar Samsung result colour. */
        val ANSWER_BLUE: Int = Color.rgb(38, 132, 255)
    }
    data class Sample(val x: Float, val y: Float, val pressure: Float = 0.5f)
    data class Mark(
        val points: List<Sample>,
        val color: Int,
        val width: Float,
        val alpha: Float,
        val eraser: Boolean = false,
        /** True for pen/highlighter strokes; the Math Solver only reads real ink. */
        val penStyle: Boolean = true,
        /** True for generated blue Math Solver ink; tapping it never re-solves. */
        val resultInk: Boolean = false,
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
    /** Math Solver: an equation stroke that ends in `=` is solved when the pen lifts,
     *  and the answer is written in blue ink that supports the same editing as handwriting. */
    var mathSolver = false
    /** Called on the background recogniser thread with the page-space marks that make up
     *  an equation (usually one line) and a callback that expects the recognised text. */
    var onMathRecognise: ((List<Mark>, (List<String>) -> Unit) -> Unit)? = null
    /** Called after the answer marks have been added so the editor can refresh undo/redo. */
    var onMathResult: ((text: String, ok: Boolean) -> Unit)? = null
    /** Text recognition result for the current equation, when Math Solver is off. */
    var onRecognised: ((String) -> Unit)? = null
    private var lastRecognisedMark: Mark? = null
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

    /** Restore a snapshot from [previousMarks] (used by configuration changes). */
    fun restoreMarks(previous: List<Mark>) {
        marks = ArrayList(previous)
        history.clear()
        history.add(ArrayList(marks))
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
        // Push the state we are leaving (the current marks), not history[historyAt],
        // so undo after e.g. Clear can be redone.
        redo.add(ArrayList(marks))
        historyAt--
        marks = ArrayList(history[historyAt])
        current = null
        invalidate()
        onChanged?.invoke()
    }

    /** All page-space marks; used to save ink in note files / recognise equations. */
    fun exportMarks(): List<Mark> = marks.toList()

    /** Add generated ink on the caller's thread (used by tests and by Math Solver). */
    fun addGeneratedMarks(generated: List<Mark>) {
        if (generated.isEmpty()) return
        marks.addAll(generated)
        commit(appendCurrent = false)
        invalidate()
    }

    /** Render just the horizontal band occupied by [strokes], padded, for OCR fallback. */
    fun renderRegion(strokes: List<Mark>): Bitmap? {
        val image = source ?: return null
        val b = boundsOf(strokes) ?: return null
        // Crop only to the current line; a previous answer sitting below must not leak
        // into OCR and get mistaken for part of the new equation.
        val padTop = (b.height() * 0.75f).coerceAtLeast(24f)
        val padBottom = (b.height() * 0.25f).coerceAtLeast(12f)
        val top = (b.top - padTop).toInt().coerceIn(0, image.height - 1)
        val bottom = (b.bottom + padBottom).toInt().coerceIn((top + 1).coerceAtMost(image.height), image.height)
        val left = (b.left - (b.width() * 0.25f).coerceAtLeast(24f)).toInt().coerceIn(0, image.width - 1)
        val right = (b.right + (b.width() * 0.25f).coerceAtLeast(24f)).toInt().coerceIn((left + 1).coerceAtMost(image.width), image.width)
        val fitted = fit()[0].let { if (it > 0f) it else 1f }
        val out = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(
            image,
            android.graphics.Rect(left, top, right, bottom),
            RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()),
            null,
        )
        canvas.save()
        canvas.translate(-left.toFloat(), -top.toFloat())
        drawMarks(canvas, 1f / fitted, marks)
        canvas.restore()
        return out
    }

    /** Solve a typed equation and write it as blue ink at the next free line. */
    fun writeTypedAnswer(answerText: String, typed: String): Boolean {
        val image = source ?: return false
        val pageW = image.width
        val pageH = image.height
        val lineHeight = (pageH * 0.032f).coerceIn(38f, 96f)
        val style = Handwriter.Style(colour = ANSWER_BLUE, width = lineHeight * 0.06f)
        val total = answerText + if (typed.isNotBlank()) "\n$typed" else ""
        val (w, h) = Handwriter.measure(total, lineHeight, style)
        val x = ((pageW - w) / 2f).coerceAtLeast(12f)
        var y = ((pageH - h) / 2f).coerceAtLeast(12f)
        // Make sure typed answers never sit on top of existing ink.
        val occupied = boundsOf(marks)
        if (occupied != null && occupied.height() > 0f) {
            y = (occupied.bottom + lineHeight * 0.6f).coerceAtMost((pageH - h - 12f).coerceAtLeast(12f))
        }
        val generated = Handwriter.write(total, x, y, lineHeight, style)
        if (generated.isEmpty()) return false
        marks.addAll(generated)
        commit(appendCurrent = false)
        mathAnswerPresent = true
        invalidate()
        return true
    }

    /**
     * Recognise a handwritten or typed equation for the manual Math Solver button.
     * Unlike the automatic pen-up pass this can also work from ink history alone, or
     * from a screenshot region that is drawn over with blue ink.
     */
    fun manualSolve() {
        if (mathBusy.compareAndSet(false, true)) {
            val candidates = marks.filter { it.penStyle }
            val recogniser = onMathRecognise
            if (recogniser != null && candidates.isNotEmpty()) {
                recogniser(candidates) { results ->
                    try {
                        val last = candidates.lastOrNull()
                        if (last != null) solveCandidates(last, candidates, results)
                        else onMathResult?.invoke("", false)
                    } finally {
                        mathBusy.set(false)
                    }
                }
            } else {
                mathBusy.set(false)
                MathSolverState.pendingMessage = "Write an equation first"
            }
        }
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

    // --- Math Solver ------------------------------------------------------------

    private val mathBusy = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Math Solver writes the answer as blue ink that can be selected and moved. */
    val answerBlue: Int get() = ANSWER_BLUE

    /** Whether Math Solver recognised text and wrote an answer on this page. */
    var mathAnswerPresent: Boolean = false
        private set

    /**
     * Ask the recogniser to read the equation that was just written. The equation is
     * the committed stroke plus any earlier strokes on the same horizontal band (a
     * student writes "2x + 5 = 15" as several separate pen-downs), in writing order.
     */
    private fun requestMathSolve() {
        val trigger = lastRecognisedMark ?: return
        if (isSolvedAnswer(trigger)) return
        // Do not re-solve a line that already has a blue answer below it.
        val tb = bounds(trigger)
        if (tb != null) {
            val probe = RectF(tb.left - 8f, tb.top - 8f, tb.right + 8f, tb.bottom + 8f)
            if (MathSolverState.solvedRects.any { RectF.intersects(it, probe) }) return
        }
        if (!mathBusy.compareAndSet(false, true)) return
        val equation = equationAround(trigger)
        val recogniser = onMathRecognise
        if (recogniser == null) {
            mathBusy.set(false)
            return
        }
        recogniser(equation) { candidates ->
            try {
                solveCandidates(trigger, equation, candidates)
            } finally {
                mathBusy.set(false)
            }
        }
    }

    /** True when this stroke is one of the generated answer/result marks. */
    private fun isSolvedAnswer(trigger: Mark): Boolean =
        trigger.color == ANSWER_BLUE && trigger.resultInk

    /** Recognise any equation on the page by stroke history (used by the Solve button). */
    private fun looksLikeEquation(trigger: Mark): Boolean {
        val b = bounds(trigger) ?: return false
        return b.width() > 2f || b.height() > 2f
    }

    /** Strokes belonging to the same line as [trigger] (nearest baseline band). */
    private fun equationAround(trigger: Mark): List<Mark> {
        val self = bounds(trigger) ?: return listOf(trigger)
        val lineTop = self.top
        val lineBottom = self.bottom
        val lineHeight = (lineBottom - lineTop).coerceAtLeast(8f)
        val top = lineTop - lineHeight * 1.6f
        val bottom = lineBottom + lineHeight * 0.9f
        val candidates = marks.filter { mark ->
            if (mark === trigger) true
            else {
                val mb = bounds(mark) ?: return@filter false
                mb.bottom >= top && mb.top <= bottom
            }
        }
        // Keep writing order; the trigger stroke is always part of its own equation.
        return if (candidates.any { it === trigger }) candidates else candidates + trigger
    }

    private fun solveCandidates(trigger: Mark, equation: List<Mark>, candidates: List<String>) {
        // Always require a trailing equals sign, like Samsung: it is the explicit "solve
        // this" gesture and stops every ordinary handwritten sum from being solved.
        if (!MathSolver.clean(candidates.joinToString(" ")).contains('=')) {
            onMathResult?.invoke("", false)
            MathSolverState.pendingMessage = "End the equation with ="
            return
        }
        // Prefer a candidate the solver understands; recognisers return several n-best
        // spellings and the top one is not always the mathematically valid reading.
        val text = candidates
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .firstOrNull { MathSolver.solve(it) is MathSolver.Outcome.Solved }
            ?: candidates.firstOrNull { it.isNotBlank() }?.trim()
            ?: run {
                onMathResult?.invoke("", false)
                return
            }
        when (val outcome = MathSolver.solve(text)) {
            is MathSolver.Outcome.Failed -> {
                MathSolverState.pendingMessage = outcome.reason
                onMathResult?.invoke(text, false)
            }
            is MathSolver.Outcome.Solved -> {
                val result = outcome.result
                val b = bounds(trigger) ?: boundsOf(equation)
                if (b == null) {
                    onMathResult?.invoke(text, false)
                    return
                }
                val lineHeight = (b.height() * 1.15f).coerceIn(34f, 120f)
                val style = mathStyle(trigger, equation, lineHeight)
                // Span the whole equation line (it may be several strokes) so the answer
                // starts under the first character, like Samsung's result line.
                val line = boundsOf(equation) ?: b
                val startX = line.left
                var startY = line.bottom + lineHeight * 0.55f
                // Keep the answer on the page. If there is no room below, put it to the
                // right of the equation as a continuation ("3 + 4 = 7").
                val pageW = source?.width ?: this.width
                val pageH = source?.height ?: this.height
                if (startY + lineHeight > pageH - 6f) {
                    startY = line.bottom - lineHeight * 0.15f
                    val (w, _) = Handwriter.measure(result.answerText, lineHeight, style)
                    val rightX = line.right + lineHeight * 0.35f
                    val answerX = if (rightX + w < pageW - 6f) rightX else line.left
                    val answerText = if (answerX == rightX) result.answerText else result.fullText
                    addMathAnswer(answerText, answerX, startY, lineHeight, style)
                } else {
                    addMathAnswer(result.answerText, startX, startY, lineHeight, style)
                }
                mathAnswerPresent = true
                lastRecognisedMark = null
                onMathResult?.invoke(result.answer, true)
            }
        }
    }

    /** Called by the activity after a manual solve so the automatic pass does not immediately guess again. */
    fun consumeRecognisedMark() {
        lastRecognisedMark = null
    }

    private fun addMathAnswer(text: String, x: Float, y: Float, lineHeight: Float, style: Handwriter.Style) {
        val generated = Handwriter.write(text, x, y, lineHeight, style)
        if (generated.isEmpty()) return
        MathSolverState.pendingGenerated = generated
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val answer = MathSolverState.pendingGenerated ?: return@post
            MathSolverState.pendingGenerated = null
            marks.addAll(answer)
            commit(appendCurrent = false)
            invalidate()
        }
        // Record the line as solved so the auto pass does not treat the fresh answer as
        // another equation to solve when the user writes next to it.
        if (MathSolverState.solvedRects.size > 24) MathSolverState.solvedRects.removeAt(0)
        MathSolverState.solvedRects.add(RectF(x - lineHeight, y - lineHeight, x + lineHeight * 12f, y + lineHeight))
    }

    private fun mathStyle(trigger: Mark, equation: List<Mark>, lineHeight: Float): Handwriter.Style {
        val stroke = trigger
        val all = equation.flatMap { it.points }
        val slope = measureSlope(all)
        val wobble = measureWobble(all, slope, lineHeight)
        // Blue, like Samsung's Math Solver result. A slightly lighter blue than the pen
        // palette keeps it recognisable as generated answer even on a dark page.
        return Handwriter.Style(
            colour = ANSWER_BLUE,
            width = stroke.width.coerceIn(lineHeight * 0.045f, lineHeight * 0.09f),
            slope = slope,
            wobble = wobble,
        )
    }

    private fun measureSlope(points: List<Sample>): Float {
        if (points.size < 2) return -0.08f
        // Least-squares slope of the stroke pixels. Clamp so a stray vertical stroke
        // (a fraction bar or an exclamation mark) cannot tilt the answer sideways.
        var sumX = 0.0
        var sumY = 0.0
        var sumXX = 0.0
        var sumXY = 0.0
        for (p in points) {
            sumX += p.x
            sumY += p.y
            sumXX += p.x * p.x
            sumXY += p.x * p.y
        }
        val n = points.size.toDouble()
        val denom = n * sumXX - sumX * sumX
        if (kotlin.math.abs(denom) < 1e-6) return -0.08f
        val slope = ((n * sumXY - sumX * sumY) / denom).toFloat()
        // Pixel coordinates have y down; writing that climbs to the right has a
        // negative slope. The writer renders y positive down too, so keep the sign and
        // only clamp the magnitude.
        return slope.coerceIn(-0.28f, 0.12f)
    }

    private fun measureWobble(points: List<Sample>, slope: Float, lineHeight: Float): Float {
        if (points.size < 6) return 0.04f
        // Residual distance of each sample from the best-fit line, normalised by line
        // height. This is the visible "shake" of the writer's hand.
        val meanY = points.map { it.y }.average().toFloat()
        val meanX = points.map { it.x }.average().toFloat()
        var residual = 0.0
        for (p in points) {
            val predicted = meanY + slope * (p.x - meanX)
            residual += kotlin.math.abs(p.y - predicted).toDouble()
        }
        val meanResidual = (residual / points.size).toFloat()
        return (meanResidual / lineHeight.coerceAtLeast(1f)).coerceIn(0.02f, 0.11f)
    }

    private fun bounds(mark: Mark): RectF? {
        if (mark.points.isEmpty()) return null
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (p in mark.points) {
            left = min(left, p.x)
            top = min(top, p.y)
            right = max(right, p.x)
            bottom = max(bottom, p.y)
        }
        return RectF(left, top, right, bottom)
    }

    private fun boundsOf(list: List<Mark>): RectF? {
        if (list.isEmpty()) return null
        var out: RectF? = null
        for (m in list) {
            val b = bounds(m) ?: continue
            if (out == null) out = RectF(b) else out.union(b)
        }
        return out
    }

    // --- geometry -------------------------------------------------------------
    private fun fit(): FloatArray {
        val image = source ?: return floatArrayOf(1f, 0f, 0f)
        val scale = min(width.toFloat() / image.width, height.toFloat() / image.height)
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
                        // Store the width in page pixels so the stroke's displayed and
                        // exported thickness never depends on the view zoom: the view
                        // used to be drawn at 1/scale and exported at 1/fit scale, which
                        // were different whenever the view was taller than the bitmap.
                        val fitted = fit()[0].let { if (it > 0f) it else 1f }
                        current = Mark(
                            points = listOf(todo),
                            color = brushColor,
                            width = brushWidthDp * density / fitted,
                            alpha = if (tool == PenTool.HIGHLIGHTER) 0.36f else 1f,
                            penStyle = true,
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
                // Android's palm-rejection guidance marks a cancelled stream with
                // FLAG_CANCELED; both the action and the flag abort the gesture.
                val cancel = event.actionMasked == MotionEvent.ACTION_CANCEL ||
                    (event.flags and MotionEvent.FLAG_CANCELED) != 0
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
                            // A cancelled stream means palm rejection or the navigation
                            // bar took the pen away: drop the partial stroke rather than
                            // committing a stray line to the page.
                            if (!cancel) {
                                val committed = active.copy(
                                    points = InkUnits.simplify(active.points, 0.6f),
                                )
                                marks.add(committed)
                                commit(appendCurrent = false)
                                lastRecognisedMark = committed
                                if (mathSolver) requestMathSolve()
                            }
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
        // The brush is a diameter in dp; the eraser radius is its half. Dividing by
        // 2*f[0] (view -> page) used to be missing, so the eraser deleted strokes at
        // roughly double its drawn radius.
        val radius = brushWidthDp * density / (2f * f[0])
        var changed = false
        val rewritten = ArrayList<Mark>(marks.size)
        for (mark in marks) {
            if (mark.eraser || mark.points.isEmpty()) {
                rewritten.add(mark)
                continue
            }
            // `mark.width` is already in page pixels (brushWidthDp * density / fit),
            // so it does not need another /f[0] here.
            val pieces = InkUnits.erasePieces(
                points = mark.points,
                cx = p.x,
                cy = p.y,
                radius = radius + mark.width / 2f,
            )
            // erasePieces returns the untouched stroke itself when nothing changed.
            if (pieces.size == 1 && pieces[0] === mark.points) {
                rewritten.add(mark)
                continue
            }
            changed = true
            // A touched stroke becomes the surviving segments; the page never paints
            // white over itself, so screenshot/photo backgrounds stay intact.
            for (piece in pieces) {
                if (piece.size >= 2) {
                    rewritten.add(mark.copy(points = InkUnits.simplify(piece, 0.35f / f[0])))
                }
            }
        }
        if (changed) {
            marks = rewritten
            eraserDirty = true
        }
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
        // Draw the preview at the same diameter the stroke will actually have. Marks
        // store width in page pixels (brushWidthDp * density / fit), so the preview
        // has to multiply by fit when converted to view pixels.
        val scale = fit()[0].let { if (it > 0f) it else 1f }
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

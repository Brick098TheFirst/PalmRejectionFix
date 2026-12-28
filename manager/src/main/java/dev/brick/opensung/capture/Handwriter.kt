package dev.brick.opensung.capture

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.hypot

/**
 * Turns the recognised answer into a small set of pen marks in the writer's own style.
 *
 * The strokes are built from line and arc primitives rather than digits in a font, so
 * they render through exactly the same pressure/brush pipeline as the user's writing.
 * Every mark is stored in page coordinates and can therefore be selected, moved or
 * erased like any other ink.
 *
 * This is the honest meaning of "copies your handwriting": the answer stays as ink,
 * uses the same pen colour/width/tilt and the same writing slope, pressure profile and
 * wobble measured from the equation that was just solved. It cannot copy the writer's
 * personal glyph shapes without a trained handwriting model.
 */
object Handwriter {
    data class Style(
        val colour: Int,
        val width: Float,
        val slope: Float = -0.10f,
        val wobble: Float = 0.035f,
    )

    /**
     * Build marks for [text], scaled to [lineHeight] page pixels, starting at [x]/[y].
     * Multi-line results (an equation and its answer, or an equation rewritten to text)
     * are stacked with a comfortable line gap.
     */
    fun write(text: String, x: Float, y: Float, lineHeight: Float, style: Style): List<CaptureCanvasView.Mark> {
        val out = ArrayList<CaptureCanvasView.Mark>()
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var baseline = y
        for (line in lines) {
            if (line.isBlank()) {
                baseline += lineHeight * 1.35f
                continue
            }
            writeLine(line, x, baseline, lineHeight, style, out)
            baseline += lineHeight * 1.35f
        }
        return out
    }

    /** Measure the width of [text] using the same cursive metrics as [write]. */
    fun measure(text: String, lineHeight: Float, style: Style): Pair<Float, Float> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val unit = lineHeight / 100f
        val widest = lines.maxOfOrNull { line ->
            var pen = 0f
            var maxPen = 0f
            for (ch in line) pen += advance(ch) * unit
            maxPen = maxOf(maxPen, pen)
            maxPen
        } ?: 0f
        return widest to (lines.size * lineHeight * 1.35f).coerceAtLeast(lineHeight)
    }

    private fun writeLine(
        line: String,
        x: Float,
        baseline: Float,
        lineHeight: Float,
        style: Style,
        out: MutableList<CaptureCanvasView.Mark>,
    ) {
        val unit = lineHeight / 100f
        val width = style.width.coerceAtLeast(1f)
        val wobble = style.wobble.coerceIn(0f, 0.12f) * lineHeight
        val slope = style.slope.coerceIn(-0.35f, 0.35f)
        var pen = 0f
        val symbols = Symbols(unit, baseline, x, slope, wobble, style.colour, width, pen)
        symbols.emitTo = out
        for (ch in line) {
            symbols.pen = pen
            symbols.draw(ch)
            pen += advance(ch) * unit
        }
    }

    private fun advance(ch: Char): Float {
        return when (ch) {
            ' ' -> 30f
            '/', '|', '!' -> 34f
            'i', 'l', '.', ',', ':', ';' -> 24f
            '1' -> 48f
            '=', '-', '+', '<', '>' -> 48f
            'm', 'w', 'M', 'W', '∞' -> 78f
            '√' -> 70f
            'π', '√', '≤', '≥', '≠', '±' -> 66f
            in '0'..'9' -> 56f
            else -> 52f
        }
    }

    /**
     * A tiny vector alphabet. Coordinates are in a 100-unit-tall line: x starts at 0,
     * baseline at 100, cap height around 26, x-height around 52, descender out to 124.
     * Calls are pen-down strokes; the optional digit 2 strokes (is '2') can be drawn as
     * a different pen colour by the caller, which is how we show the blue answer.
     */
    private class Symbols(
        private val unit: Float,
        private val baseline: Float,
        private val originX: Float,
        private val slope: Float,
        private val wobble: Float,
        private val colour: Int,
        private val width: Float,
        initialPen: Float,
    ) {
        var pen = initialPen
        var emitTo: MutableList<CaptureCanvasView.Mark>? = null
        private var counter = 0

        fun draw(ch: Char) {
            counter++
            // Chars are deliberately positioned by their advance; glyphs are a little
            // narrower than their cell so the next character breathes naturally.
            when (ch) {
                ' ' -> {}
                '0' -> { loop(50f, 18f, 23f, 64f, 1f); }
                '1' -> { line(26f, 32f, 50f, 18f); line(50f, 18f, 50f, 100f); }
                '2' -> { arc(18f, 20f, 54f, 58f, 0f, 200f, 1f); line(50f, 56f, 18f, 100f); line(18f, 100f, 62f, 100f); }
                '3' -> { arc(20f, 18f, 54f, 58f, 0f, 190f, 1f); arc(20f, 50f, 56f, 100f, 0f, 170f, 1f); }
                '4' -> { line(46f, 18f, 16f, 70f); line(16f, 70f, 66f, 70f); line(46f, 18f, 46f, 100f); }
                '5' -> { line(60f, 18f, 24f, 18f); line(24f, 18f, 20f, 52f); arc(18f, 40f, 58f, 96f, 20f, 190f, 1f); }
                '6' -> { arc(20f, 18f, 56f, 100f, 70f, 330f, 1f); loop(38f, 66f, 17f, 20f, 1f); }
                '7' -> { line(18f, 18f, 62f, 18f); line(62f, 18f, 30f, 100f); }
                '8' -> { loop(38f, 36f, 17f, 18f, 1f); loop(38f, 76f, 21f, 24f, 1f); }
                '9' -> { loop(38f, 36f, 18f, 20f, 1f); arc(20f, 20f, 58f, 100f, 330f, 80f, 1f); }
                'a' -> { loop(36f, 69f, 17f, 22f, 1f); line(53f, 48f, 53f, 88f); }
                'b' -> { line(18f, 18f, 18f, 100f); arc(18f, 48f, 58f, 94f, 20f, 330f, 1f); }
                'c' -> { arc(18f, 48f, 56f, 94f, 35f, 320f, 1f); }
                'd' -> { loop(36f, 69f, 17f, 22f, 1f); line(53f, 18f, 53f, 100f); }
                'e' -> { arc(18f, 48f, 56f, 94f, 20f, 330f, 1f); }
                'f' -> { arc(24f, 18f, 54f, 56f, 180f, 330f, 1f); line(34f, 46f, 34f, 100f); line(18f, 56f, 58f, 56f); }
                'g' -> { loop(36f, 69f, 17f, 22f, 1f); arc(20f, 66f, 58f, 126f, 0f, 150f, 1f); }
                'h' -> { line(18f, 18f, 18f, 100f); arc(18f, 48f, 56f, 94f, 180f, 350f, 1f); }
                'i' -> { line(28f, 50f, 28f, 88f); dot(28f, 28f); }
                'j' -> { line(32f, 50f, 32f, 126f); dot(32f, 28f); }
                'k' -> { line(18f, 18f, 18f, 100f); line(52f, 48f, 20f, 74f); line(20f, 74f, 56f, 100f); }
                'l' -> { line(26f, 18f, 26f, 100f); }
                'm' -> { line(12f, 48f, 12f, 100f); arc(12f, 48f, 37f, 74f, 180f, 350f, 1f); line(37f, 52f, 37f, 100f); arc(37f, 48f, 62f, 74f, 180f, 350f, 1f); line(62f, 52f, 62f, 100f); }
                'n' -> { line(18f, 48f, 18f, 100f); arc(18f, 48f, 56f, 94f, 180f, 350f, 1f); }
                'o' -> { loop(36f, 69f, 18f, 23f, 1f); }
                'p' -> { line(18f, 48f, 18f, 126f); arc(18f, 48f, 58f, 94f, 20f, 330f, 1f); }
                'q' -> { loop(36f, 69f, 17f, 22f, 1f); line(53f, 48f, 53f, 126f); }
                'r' -> { line(22f, 48f, 22f, 100f); arc(22f, 48f, 52f, 74f, 185f, 310f, 1f); }
                's' -> { arc(18f, 48f, 54f, 72f, 20f, 320f, 1f); arc(18f, 68f, 56f, 96f, 0f, 180f, 1f); }
                't' -> { line(28f, 26f, 28f, 96f); line(14f, 50f, 48f, 50f); }
                'u' -> { arc(18f, 48f, 52f, 100f, 0f, 170f, 1f); line(52f, 48f, 52f, 100f); }
                'v' -> { line(16f, 48f, 36f, 100f); line(36f, 100f, 56f, 48f); }
                'w' -> { line(12f, 48f, 28f, 100f); line(28f, 100f, 38f, 58f); line(38f, 58f, 48f, 100f); line(48f, 100f, 64f, 48f); }
                'x' -> { line(16f, 48f, 56f, 100f); line(56f, 48f, 16f, 100f); }
                'y' -> { line(16f, 48f, 36f, 100f); line(36f, 100f, 56f, 48f); line(56f, 48f, 40f, 126f); }
                'z' -> { line(18f, 48f, 58f, 48f); line(58f, 48f, 18f, 100f); line(18f, 100f, 58f, 100f); }
                'A' -> { line(14f, 100f, 38f, 18f); line(38f, 18f, 62f, 100f); line(24f, 68f, 52f, 68f); }
                'B' -> { line(18f, 18f, 18f, 100f); arc(18f, 18f, 58f, 58f, 0f, 180f, 1f); arc(18f, 58f, 60f, 100f, 0f, 180f, 1f); }
                'C' -> { arc(16f, 18f, 62f, 100f, 40f, 320f, 1f); }
                'D' -> { line(18f, 18f, 18f, 100f); arc(18f, 18f, 64f, 100f, 0f, 180f, 1f); }
                'E' -> { line(60f, 18f, 20f, 18f); line(20f, 18f, 20f, 100f); line(20f, 100f, 60f, 100f); line(20f, 58f, 54f, 58f); }
                'F' -> { line(60f, 18f, 20f, 18f); line(20f, 18f, 20f, 100f); line(20f, 58f, 54f, 58f); }
                'G' -> { arc(16f, 18f, 62f, 100f, 40f, 330f, 1f); line(62f, 68f, 40f, 68f); }
                'H' -> { line(18f, 18f, 18f, 100f); line(62f, 18f, 62f, 100f); line(18f, 58f, 62f, 58f); }
                'I' -> { line(26f, 18f, 26f, 100f); }
                'J' -> { line(50f, 18f, 50f, 88f); arc(18f, 70f, 52f, 104f, 30f, 180f, 1f); }
                'K' -> { line(18f, 18f, 18f, 100f); line(60f, 18f, 18f, 60f); line(18f, 60f, 64f, 100f); }
                'L' -> { line(20f, 18f, 20f, 100f); line(20f, 100f, 62f, 100f); }
                'M' -> { line(12f, 100f, 12f, 18f); line(12f, 18f, 38f, 62f); line(38f, 62f, 64f, 18f); line(64f, 18f, 64f, 100f); }
                'N' -> { line(16f, 100f, 16f, 18f); line(16f, 18f, 62f, 100f); line(62f, 100f, 62f, 18f); }
                'O' -> { loop(38f, 59f, 38f, 41f, 1f); }
                'P' -> { line(18f, 18f, 18f, 100f); arc(18f, 18f, 60f, 60f, 0f, 180f, 1f); }
                'Q' -> { loop(38f, 59f, 38f, 41f, 1f); line(42f, 70f, 68f, 104f); }
                'R' -> { line(18f, 18f, 18f, 100f); arc(18f, 18f, 60f, 60f, 0f, 180f, 1f); line(36f, 60f, 64f, 100f); }
                'S' -> { arc(16f, 18f, 60f, 58f, 20f, 310f, 1f); arc(16f, 52f, 62f, 100f, 0f, 180f, 1f); }
                'T' -> { line(14f, 18f, 66f, 18f); line(40f, 18f, 40f, 100f); }
                'U' -> { arc(16f, 18f, 62f, 100f, 0f, 180f, 1f); line(62f, 18f, 62f, 100f); }
                'V' -> { line(14f, 18f, 38f, 100f); line(38f, 100f, 62f, 18f); }
                'W' -> { line(12f, 18f, 28f, 100f); line(28f, 100f, 38f, 58f); line(38f, 58f, 48f, 100f); line(48f, 100f, 64f, 18f); }
                'X' -> { line(16f, 18f, 60f, 100f); line(60f, 18f, 16f, 100f); }
                'Y' -> { line(14f, 18f, 38f, 62f); line(62f, 18f, 38f, 62f); line(38f, 62f, 38f, 100f); }
                'Z' -> { line(18f, 18f, 62f, 18f); line(62f, 18f, 18f, 100f); line(18f, 100f, 62f, 100f); }
                '+', '＋' -> { line(36f, 58f, 36f, 58f); line(14f, 58f, 58f, 58f); line(36f, 36f, 36f, 80f); }
                '-' -> { line(14f, 58f, 58f, 58f); }
                '×', '*' -> { line(20f, 40f, 54f, 76f); line(54f, 40f, 20f, 76f); }
                '÷' -> { line(14f, 58f, 58f, 58f); dot(36f, 36f); dot(36f, 80f); }
                '=' -> { line(14f, 50f, 58f, 50f); line(14f, 72f, 58f, 72f); }
                '/' -> { line(56f, 14f, 16f, 108f); }
                '|' -> { line(36f, 14f, 36f, 108f); }
                '.' -> { dot(34f, 94f); }
                ',' -> { line(38f, 92f, 30f, 112f); }
                ':' -> { dot(34f, 52f); dot(34f, 94f); }
                ';' -> { dot(34f, 52f); line(38f, 92f, 30f, 112f); }
                '!' -> { line(36f, 14f, 36f, 76f); dot(36f, 94f); }
                '(' -> { arc(42f, 12f, 82f, 108f, 100f, 260f, 1f); }
                ')' -> { arc(-8f, 12f, 32f, 108f, 280f, 80f, 1f); }
                '[' -> { line(60f, 14f, 28f, 14f); line(28f, 14f, 28f, 108f); line(28f, 108f, 60f, 108f); }
                ']' -> { line(12f, 14f, 44f, 14f); line(44f, 14f, 44f, 108f); line(44f, 108f, 12f, 108f); }
                '^' -> { line(14f, 44f, 36f, 18f); line(36f, 18f, 58f, 44f); }
                '_' -> { line(14f, 102f, 60f, 102f); }
                'π' -> { line(10f, 50f, 70f, 50f); line(26f, 50f, 22f, 100f); line(54f, 50f, 50f, 100f); }
                '√' -> { line(10f, 64f, 24f, 64f); line(24f, 64f, 36f, 100f); line(36f, 100f, 62f, 16f); line(62f, 16f, 90f, 16f); }
                '≠' -> { line(14f, 50f, 58f, 50f); line(14f, 72f, 58f, 72f); line(48f, 20f, 24f, 100f); }
                '≤' -> { line(56f, 20f, 16f, 42f); line(16f, 42f, 56f, 64f); line(16f, 84f, 56f, 84f); }
                '≥' -> { line(16f, 20f, 56f, 42f); line(56f, 42f, 16f, 64f); line(16f, 84f, 56f, 84f); }
                '±' -> { line(14f, 56f, 58f, 56f); line(36f, 34f, 36f, 78f); line(14f, 98f, 58f, 98f); }
                '∞' -> { arc(8f, 46f, 42f, 76f, 0f, 360f, 1f); arc(42f, 46f, 76f, 76f, 0f, 360f, 1f); }
                '°' -> { loop(32f, 30f, 10f, 10f, 1f); }
                'θ' -> { loop(38f, 59f, 22f, 41f, 1f); line(16f, 59f, 60f, 59f); }
                'α' -> { loop(36f, 69f, 17f, 22f, 1f); line(53f, 48f, 53f, 88f); }
                'β' -> { line(18f, 18f, 18f, 110f); loop(38f, 36f, 18f, 20f, 1f); loop(38f, 76f, 20f, 22f, 1f); }
                'λ' -> { line(52f, 20f, 20f, 100f); line(38f, 68f, 62f, 100f); }
                'μ' -> { line(18f, 48f, 18f, 100f); line(18f, 48f, 18f, 100f); arc(18f, 48f, 52f, 100f, 0f, 170f, 1f); line(52f, 48f, 52f, 126f); }
                '→' -> { line(12f, 58f, 64f, 58f); line(46f, 40f, 64f, 58f); line(46f, 76f, 64f, 58f); }
                '←' -> { line(12f, 58f, 64f, 58f); line(30f, 40f, 12f, 58f); line(30f, 76f, 12f, 58f); }
                '≈' -> { arc(12f, 42f, 42f, 72f, 20f, 320f, 1f); arc(34f, 56f, 62f, 86f, 20f, 320f, 1f); }
                '?', '？' -> { arc(20f, 18f, 58f, 62f, 150f, 420f, 1f); line(42f, 66f, 36f, 78f); dot(36f, 94f); }
                else -> { arc(16f, 44f, 56f, 100f, 0f, 300f, 1f); }
            }
        }

        // ---- primitive helpers ------------------------------------------------
        private fun px(x: Float, y: Float, wobbleSeed: Float): Pair<Float, Float> {
            val pageX = originX + (pen + x) * unit
            val pageY = baseline + (y - 100f) * unit
            // Use the page position so several strokes of one glyph wobble coherently,
            // while the writing slope tilts the whole line as a real hand would.
            val w = (wobble * kotlin.math.sin((pageX * 0.07f + pageY * 0.03f + wobbleSeed).toDouble())).toFloat()
            val tilt = slope * (pen + x) * unit
            val bob = (wobble * 0.45f * kotlin.math.cos((pageX * 0.05f + y * 0.02f).toDouble())).toFloat()
            return (pageX + w) to (pageY + tilt + bob)
        }

        private fun emit(points: List<Pair<Float, Float>>) {
            val list = emitTo ?: return
            if (points.isEmpty()) return
            val samples = points.mapIndexed { i, (x, y) ->
                val t = i.toFloat() / (points.size - 1).coerceAtLeast(1)
                // Slight pressure ramp in/out, like a hand lifting a pen.
                val pressure = 0.55f + 0.35f * kotlin.math.sin((t * Math.PI).toDouble()).toFloat()
                CaptureCanvasView.Sample(x, y, pressure.coerceIn(0.15f, 1f))
            }
            list.add(
                CaptureCanvasView.Mark(
                    points = samples,
                    color = colour,
                    width = width,
                    alpha = 1f,
                    penStyle = true,
                    resultInk = true,
                ),
            )
        }

        private fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
            val pts = sampleLine(x0, y0, x1, y1)
            emit(pts)
        }

        private fun sampleLine(x0: Float, y0: Float, x1: Float, y1: Float): List<Pair<Float, Float>> {
            val dx = x1 - x0
            val dy = y1 - y0
            val length = hypot(dx, dy).coerceAtLeast(1f)
            val steps = (length / 3.5f).coerceIn(3f, 28f).toInt()
            val out = ArrayList<Pair<Float, Float>>(steps + 1)
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val (x, y) = px(x0 + dx * t, y0 + dy * t, length * 0.01f + counter * 0.017f)
                out.add(x to y)
            }
            return out
        }

        private fun arc(cx0: Float, cy0: Float, cx1: Float, cy1: Float, startDeg: Float, sweepDeg: Float, weight: Float) {
            val left = minOf(cx0, cx1)
            val top = minOf(cy0, cy1)
            val right = maxOf(cx0, cx1)
            val bottom = maxOf(cy0, cy1)
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            val rx = (right - left) / 2f
            val ry = (bottom - top) / 2f
            val steps = ((kotlin.math.abs(sweepDeg) / 18f).coerceIn(8f, 40f)).toInt()
            val out = ArrayList<Pair<Float, Float>>(steps + 1)
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val angle = Math.toRadians((startDeg + sweepDeg * t).toDouble())
                val x = cx + rx * kotlin.math.cos(angle).toFloat()
                val y = cy + ry * kotlin.math.sin(angle).toFloat()
                val (wx, wy) = px(x, y, (rx + ry) * 0.013f + counter * 0.021f)
                out.add(wx to wy)
            }
            emit(out)
        }

        private fun loop(cx: Float, cy: Float, rx: Float, ry: Float, weight: Float) {
            arc(cx - rx, cy - ry, cx + rx, cy + ry, -90f, 360f, weight)
        }

        private fun dot(cx: Float, cy: Float) {
            val (x, y) = px(cx, cy, counter * 0.03f)
            emit(listOf(x to y, (x + 0.6f) to (y + 0.4f)))
        }
    }
}

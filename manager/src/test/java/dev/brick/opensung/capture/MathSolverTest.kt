package dev.brick.opensung.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the offline Math Solver. These run on the host JVM (no Android
 * framework), which is why MathSolver and Handwriter keep their maths in plain Kotlin.
 */
class MathSolverTest {
    private fun answer(input: String): String {
        val result = MathSolver.solve(input)
        assertTrue("expected solved: $input -> $result", result is MathSolver.Outcome.Solved)
        return (result as MathSolver.Outcome.Solved).result.answer
    }

    private fun fails(input: String) {
        val result = MathSolver.solve(input)
        assertTrue("expected failure: $input -> $result", result is MathSolver.Outcome.Failed)
    }

    @Test
    fun arithmetic() {
        assertEquals("19", answer("12 + 7 ="))
        assertEquals("6", answer("2 * 3 ="))
        assertEquals("2", answer("8 / 4 ="))
        assertEquals("9", answer("3^2 ="))
        assertEquals("9", answer("(3 + 6) ="))
        assertEquals("15", answer("10 + 2 * 2 + 1 ="))
        assertEquals("10", answer("2(3 + 2) ="))
        assertEquals("0.17", answer("17% ="))
        assertEquals("7", answer("√49 ="))
        assertEquals("0", answer("sin(180°) ="))
        assertEquals("24", answer("4! ="))
        assertEquals("1400", answer("1.4x10^3 ="))
    }

    @Test
    fun unicodeOperators() {
        assertEquals("19", answer("12 × 7 − 65 ="))
        assertEquals("2", answer("8 ÷ 4 ="))
        assertEquals("9", answer("3² ="))
        assertEquals("12", answer("4 + 8 = 12"))
    }

    @Test
    fun linearEquations() {
        assertEquals("5", answer("2x + 5 = 15"))
        assertEquals("4", answer("3x = 12"))
        assertEquals("-2", answer("x + 5 = 3"))
        assertEquals("3", answer("2(x + 1) = 8"))
    }

    @Test
    fun rejectsUnsupported() {
        fails("")
        fails("12 + 7")
        fails("2x^2 = 8")
        fails("2 + 3 = 6")
        fails("hello")
    }

    @Test
    fun partialEraserSplitsAStroke() {
        val stroke = (0..20).map { CaptureCanvasView.Sample(it * 10f, 100f, 0.5f) }
        // Erase the middle of the stroke: two pieces survive, both away from the hole.
        val pieces = InkUnits.erasePieces(stroke, cx = 100f, cy = 100f, radius = 15f)
        assertTrue("expected a split, got ${pieces.size}", pieces.size == 2)
        assertTrue(pieces.all { piece -> piece.none { p -> kotlin.math.hypot(p.x - 100f, p.y - 100f) < 10f } })
        // Erasing far away leaves the stroke untouched (same list reference).
        val untouched = InkUnits.erasePieces(stroke, cx = 0f, cy = 0f, radius = 5f)
        assertEquals(1, untouched.size)
        assertTrue(untouched[0] === stroke)
    }

    @Test
    fun handwriterWritesBlueInkMarks() {
        val style = Handwriter.Style(colour = 0xFF2684FF.toInt(), width = 3f, slope = -0.1f, wobble = 0.04f)
        val marks = Handwriter.write("= 19", 100f, 50f, 60f, style)
        assertTrue(marks.isNotEmpty())
        assertTrue(marks.all { it.color == 0xFF2684FF.toInt() })
        assertTrue(marks.all { it.points.size >= 2 })
        val xs = marks.flatMap { it.points.map { p -> p.x.coerceIn(0f, 10_000f) } }
        assertTrue(xs.isNotEmpty())
    }
}

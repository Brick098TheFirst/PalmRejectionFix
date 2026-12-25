package dev.brick.opensung.notes

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The maths solver: arithmetic with steps, and one-variable equations.
 *
 * It is a real parser and a real solver rather than a cloud call, because a note is
 * meant to work on a tablet with no network. Arithmetic is evaluated through the
 * syntax tree so every intermediate operation can be shown; an equation is solved by
 * detecting a linear one exactly and falling back to bisection on `lhs - rhs`, which
 * covers anything a handwriting app is realistically asked to solve by hand.
 */
object MathSolver {

    data class Result(
        val input: String,
        val answer: String,
        val steps: List<String> = emptyList(),
        val error: String? = null,
    )

    fun solve(input: String): Result {
        val text = input.trim()
        if (text.isEmpty()) return Result(input, "", error = "Nothing to solve")
        return try {
            if (text.contains('=')) solveEquation(text) else solveExpression(text)
        } catch (t: Throwable) {
            Result(input, "", error = t.message ?: "Cannot read that")
        }
    }

    // --- expressions --------------------------------------------------------

    private fun solveExpression(text: String): Result {
        val node = Parser(text).parse()
        val variables = node.variables()
        if (variables.isNotEmpty()) {
            return Result(
                input = text,
                answer = "x = ${format(bisect(node, 0.0))}",
                steps = listOf(
                    "Treating ${variables.first()} as the unknown",
                    "Solving ${text.replace(variables.first().toString(), variables.first().toString())} = 0",
                    "${variables.first()} = ${format(bisect(node, 0.0))}",
                ),
            )
        }
        val steps = ArrayList<String>()
        val value = node.eval(0.0, steps)
        return Result(
            input = text,
            answer = format(value),
            steps = steps + "${text} = ${format(value)}",
        )
    }

    // --- equations ----------------------------------------------------------

    private fun solveEquation(text: String): Result {
        val sides = text.split('=')
        if (sides.size != 2) return Result(text, "", error = "One = sign, please")
        val left = Parser(sides[0]).parse()
        val right = Parser(sides[1]).parse()
        val f = { x: Double -> left.eval(x, null) - right.eval(x, null) }

        val variable = (left.variables() + right.variables()).firstOrNull()
            ?: return Result(text, "", error = "No unknown to solve for")

        val f0 = f(0.0)
        val f1 = f(1.0)
        val f2 = f(2.0)
        val steps = ArrayList<String>()
        steps.add("Input: $text")
        steps.add("Bring everything to one side: f($variable) = ${sides[0].trim()} − ${sides[1].trim()}")

        // linear: the slope between 0,1 and 1,2 is the same
        val slope = f1 - f0
        if (abs((f2 - f1) - slope) < 1e-9) {
            steps.add("f(0) = ${format(f0)}, f(1) = ${format(f1)} → constant slope ${format(slope)}")
            if (abs(slope) < 1e-12) {
                return if (abs(f0) < 1e-9) {
                    Result(text, "every $variable", steps + "f is zero everywhere, so any value works")
                } else {
                    Result(text, "no solution", steps + "f never reaches zero")
                }
            }
            val root = -f0 / slope
            steps.add("$variable = −(${format(f0)}) / (${format(slope)}) = ${format(root)}")
            return Result(text, "$variable = ${format(root)}", steps)
        }

        val root = bisectChecked(f)
            ?: return Result(text, "", steps = steps, error = "No solution found in −1000 … 1000")
        steps.add("Not linear: searched f($variable) = 0 and narrowed it down")
        steps.add("$variable ≈ ${format(root)}")
        return Result(text, "$variable ≈ ${format(root)}", steps)
    }

    private fun bisect(node: Node, around: Double): Double {
        val f = { x: Double -> node.eval(x, null) }
        return bisectChecked(f) ?: around
    }

    /** Scan for a sign change, then bisect: 60 iterations is ~1e-18 on a unit range. */
    private fun bisectChecked(f: (Double) -> Double): Double? {
        var previousX = -1000.0
        var previous = f(previousX)
        var x = -1000.0
        while (x <= 1000.0) {
            x += 0.25
            val value = f(x)
            if (abs(value) < 1e-12) return x
            if (previous * value < 0) {
                var low = previousX
                var high = x
                var flo = previous
                repeat(80) {
                    val mid = (low + high) / 2
                    val fmid = f(mid)
                    if (flo * fmid <= 0) {
                        high = mid
                    } else {
                        low = mid
                        flo = fmid
                    }
                }
                return (low + high) / 2
            }
            previousX = x
            previous = value
        }
        return null
    }

    private fun format(value: Double): String {
        if (value.isNaN()) return "not a number"
        if (value.isInfinite()) return if (value > 0) "infinity" else "−infinity"
        if (abs(value - value.toLong()) < 1e-9 && abs(value) < 1e15) return value.toLong().toString()
        val text = "%.8f".format(value).trimEnd('0').trimEnd('.')
        return text.ifEmpty { "0" }
    }

    // --- syntax tree --------------------------------------------------------

    private sealed interface Node {
        fun eval(x: Double, steps: MutableList<String>?): Double
        fun variables(): Set<Char> = emptySet()
    }

    private class Num(val value: Double) : Node {
        override fun eval(x: Double, steps: MutableList<String>?) = value
    }

    private class Var(val name: Char) : Node {
        override fun eval(x: Double, steps: MutableList<String>?) = when (name) {
            'e' -> Math.E
            else -> x
        }

        override fun variables(): Set<Char> = setOf(name)
    }

    private class Neg(val inner: Node) : Node {
        override fun eval(x: Double, steps: MutableList<String>?) = -inner.eval(x, steps)
        override fun variables(): Set<Char> = inner.variables()
    }

    private class Call(val name: String, val inner: Node) : Node {
        override fun eval(x: Double, steps: MutableList<String>?): Double {
            val v = inner.eval(x, steps)
            val result = when (name) {
                "sqrt" -> sqrt(v)
                "abs" -> abs(v)
                "sin" -> sin(v)
                "cos" -> cos(v)
                "tan" -> tan(v)
                "asin" -> asin(v)
                "acos" -> acos(v)
                "atan" -> atan(v)
                "log" -> log10(v)
                "ln" -> ln(v)
                "exp" -> exp(v)
                "floor" -> floor(v)
                "ceil" -> ceil(v)
                "round" -> round(v)
                else -> throw IllegalArgumentException("no function $name")
            }
            steps?.add("$name(${format(v)}) = ${format(result)}")
            return result
        }

        override fun variables(): Set<Char> = inner.variables()
    }

    private class Binary(val op: Char, val a: Node, val b: Node) : Node {
        override fun eval(x: Double, steps: MutableList<String>?): Double {
            val left = a.eval(x, steps)
            val right = b.eval(x, steps)
            val result = when (op) {
                '+' -> left + right
                '-' -> left - right
                '*' -> left * right
                '/' -> left / right
                '^' -> left.pow(right)
                else -> throw IllegalArgumentException("no operator $op")
            }
            steps?.add("${format(left)} $op ${format(right)} = ${format(result)}")
            return result
        }

        override fun variables(): Set<Char> = a.variables() + b.variables()
    }

    // --- parser -------------------------------------------------------------

    private class Parser(private val src: String) {
        private var i = 0

        fun parse(): Node {
            val node = expression()
            skipSpaces()
            if (i < src.length) throw IllegalArgumentException("Unexpected '${src[i]}'")
            return node
        }

        private fun expression(): Node {
            var node = term()
            while (true) {
                skipSpaces()
                when (peek()) {
                    '+' -> {
                        i++
                        node = Binary('+', node, term())
                    }

                    '-' -> {
                        i++
                        node = Binary('-', node, term())
                    }

                    else -> return node
                }
            }
        }

        private fun term(): Node {
            var node = unary()
            while (true) {
                skipSpaces()
                when (val c = peek()) {
                    '*' -> {
                        i++
                        node = Binary('*', node, unary())
                    }

                    '/' -> {
                        i++
                        node = Binary('/', node, unary())
                    }

                    // implicit multiplication: 2x, 3(x+1), 2sin(x)
                    '(', '.' -> node = Binary('*', node, unary())
                    else -> if (c != null && (c.isDigit() || c.isLetter())) {
                        node = Binary('*', node, unary())
                    } else {
                        return node
                    }
                }
            }
        }

        private fun unary(): Node {
            skipSpaces()
            return when (peek()) {
                '-' -> {
                    i++
                    Neg(unary())
                }

                '+' -> {
                    i++
                    unary()
                }

                else -> power()
            }
        }

        private fun power(): Node {
            val base = atom()
            skipSpaces()
            if (peek() == '^') {
                i++
                return Binary('^', base, unary())
            }
            return base
        }

        private fun atom(): Node {
            skipSpaces()
            val c = peek() ?: throw IllegalArgumentException("Expression ends too early")
            if (c == '(') {
                i++
                val inner = expression()
                skipSpaces()
                if (peek() != ')') throw IllegalArgumentException("Missing )")
                i++
                return inner
            }
            if (c.isDigit() || c == '.') return number()
            if (c.isLetter()) return identifier()
            throw IllegalArgumentException("Unexpected '$c'")
        }

        private fun number(): Node {
            val start = i
            while (i < src.length && (src[i].isDigit() || src[i] == '.')) i++
            val text = src.substring(start, i)
            val value = text.toDoubleOrNull() ?: throw IllegalArgumentException("Bad number '$text'")
            return Num(value)
        }

        private fun identifier(): Node {
            val start = i
            while (i < src.length && src[i].isLetter()) i++
            val name = src.substring(start, i).lowercase()
            skipSpaces()
            if (peek() == '(') {
                i++
                val inner = expression()
                skipSpaces()
                if (peek() != ')') throw IllegalArgumentException("Missing ) after $name")
                i++
                return Call(name, inner)
            }
            if (name == "pi") return Num(Math.PI)
            if (name == "e") return Num(Math.E)
            if (name.length != 1) throw IllegalArgumentException("Unknown name '$name'")
            return Var(name[0])
        }

        private fun skipSpaces() {
            while (i < src.length && src[i].isWhitespace()) i++
        }

        private fun peek(): Char? = if (i < src.length) src[i] else null
    }
}

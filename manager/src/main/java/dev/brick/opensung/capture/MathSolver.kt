package dev.brick.opensung.capture

import java.math.MathContext
import java.math.RoundingMode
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
 * Offline arithmetic and linear-equation solver behind the Math Solver toggle.
 *
 * Samsung Notes' Math Solver reads a handwritten or typed equation that ends with an
 * equals sign and turns it into a blue handwritten result that stays editable. On
 * Samsung hardware that feature is backed by Galaxy AI, which does not exist on a
 * custom ROM; this is a native evaluator with the same interaction model:
 *
 *  - linear arithmetic: `12 + 7 =`, `2^10 =`, `(3/4) * 8 =`, `17% =`
 *  - one-variable linear equations: `2x + 5 = 15` (answer `x = 5`)
 *  - the numeric surface also accepts an explicit right-hand side: `2+3=5`
 *
 * It deliberately rejects unparseable input instead of guessing. That is better than a
 * wrong result the user would copy into homework.
 */
object MathSolver {
    data class Result(
        val answer: String,
        val answerText: String,
        val fullText: String,
    )

    sealed class Outcome {
        data class Solved(val result: Result) : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    /**
     * Try to solve [input]. The caller passes the recogniser's text, optionally already
     * cleaned (`×`, `÷`, `−`, `²`, `π`).
     */
    fun solve(input: String): Outcome {
        val raw = input.trim()
        if (raw.isEmpty()) return Outcome.Failed("Write an equation that ends with =")
        val cleaned = clean(raw)
        val equals = cleaned.lastIndexOf('=')
        if (equals < 0) return Outcome.Failed("End the equation with =")
        if (cleaned.indexOf('=') != equals) return Outcome.Failed("Only one = is supported")
        // Accept both `8 + 5 =` and the explicit `8 + 5 = 13` style.
        val lhs = cleaned.substring(0, equals).trim()
        val rhs = if (equals == cleaned.lastIndex) "" else cleaned.substring(equals + 1).trim()
        if (lhs.isEmpty()) return Outcome.Failed("Write something before =")

        // Linear equations: "2x + 5 = 15" / "3x = 12" are the usual algebra style.
        val variable = firstVariable(lhs + rhs)
        if (variable != null) return solveLinear(lhs, rhs, variable)

        // Arithmetic: `12 + 7 =` or `2 + 3 = 5`. An explicit RHS is evaluated too, so a
        // wrong claim is not silently accepted.
        val leftValue = try {
            Calculator(lhs).parse()
        } catch (t: Throwable) {
            null
        } ?: return Outcome.Failed("Could not read the equation")
        if (rhs.isNotEmpty()) {
            val rightValue = try {
                Calculator(rhs).parse()
            } catch (t: Throwable) {
                null
            } ?: return Outcome.Failed("Could not read the equation")
            if (!nearlyEqual(leftValue, rightValue)) {
                return Outcome.Failed("Check the right side: $lhs = ${format(leftValue)}")
            }
        }
        val answer = format(leftValue)
        return Outcome.Solved(
            Result(
                answer = answer,
                answerText = "= $answer",
                fullText = "$lhs = $answer",
            ),
        )
    }

    /** Convert recogniser/IME symbols to ASCII operators the parser understands. */
    fun clean(text: String): String {
        var s = text
            .replace('×', '*')
            .replace('·', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace('–', '-')
            .replace('—', '-')
            .replace('（', '(')
            .replace('）', ')')
            .replace('＋', '+')
            .replace('－', '-')
            .replace('＝', '=')
            .replace('，', ',')
            .replace("⁰", "^0")
            .replace("¹", "^1")
            .replace("²", "^2")
            .replace("³", "^3")
            .replace("⁴", "^4")
            .replace("⁵", "^5")
            .replace("⁶", "^6")
            .replace("⁷", "^7")
            .replace("⁸", "^8")
            .replace("⁹", "^9")
            .replace("π", "p")
            .replace("sqrt", "√")
            .replace(Regex("""\s+"""), "")
        // `x10^` scientific shorthand (`1.4 x 10^3` / `1.4x10^3` after spaces are gone).
        s = s.replace(Regex("""(?<=\d)[xX]10\^"""), "*10^")
        // Factorial suffix: 5! -> fact(5), the only common postfix operator people write.
        s = s.replace(Regex("""(\d+(?:\.\d+)?)!"""), "fact($1)")
        return s
    }

    private fun firstVariable(s: String): Char? {
        // `sin(180°)`, `sqrt(...)`, `fact(...)` are function names, not variables. Mask
        // known function names before deciding this is an algebra equation.
        var masked = s
        for (name in FUNCTIONS) masked = masked.replace(name, "")
        for (ch in masked) {
            if (ch in 'a'..'z' && ch != 'e') return ch
        }
        return null
    }

    private fun solveLinear(lhs: String, rhs: String, variable: Char): Outcome {
        val left = try {
            linearForm(lhs, variable)
        } catch (t: Throwable) {
            null
        } ?: return Outcome.Failed("Only linear equations like 2x + 5 = 15 are supported")
        val right = try {
            linearForm(rhs, variable)
        } catch (t: Throwable) {
            null
        } ?: return Outcome.Failed("Only linear equations like 2x + 5 = 15 are supported")
        val a = left.first - right.first
        val b = right.second - left.second // a*x = b
        if (abs(a) < EPS) {
            return Outcome.Failed(if (abs(b) < EPS) "Every value works (identity)" else "No solution")
        }
        val answer = format(b / a)
        val text = "$variable = $answer"
        return Outcome.Solved(Result(answer = answer, answerText = text, fullText = text))
    }

    /**
     * Parse an expression as `coef * variable + constant`, or null if not linear.
     *
     * A tiny recursive-descent parser rather than a string splitter: it understands
     * brackets, unary signs, `2x`, `2(x + 1)` and `(x + 1) / 2`, and rejects `x^2` and
     * `x * x` because those are not linear.
     */
    private fun linearForm(expr: String, variable: Char): Pair<Double, Double>? {
        if (expr.isBlank()) return null
        val result = LinearParser(expr.trim(), variable).parseAll() ?: return null
        if (!result.first.isFinite() || !result.second.isFinite()) return null
        return result
    }

    private class LinearParser(val s: String, val v: Char) {
        var i = 0

        fun parseAll(): Pair<Double, Double>? {
            val result = parseExpression() ?: return null
            return if (i == s.length) result else null
        }

        private fun parseExpression(): Pair<Double, Double>? {
            var result = parseTerm() ?: return null
            while (i < s.length) {
                val ch = s[i]
                if (ch != '+' && ch != '-') break
                i++
                val term = parseTerm() ?: return null
                result = if (ch == '+') {
                    result.first + term.first to result.second + term.second
                } else {
                    result.first - term.first to result.second - term.second
                }
            }
            return result
        }

        private fun parseTerm(): Pair<Double, Double>? {
            var result = parseFactor() ?: return null
            while (i < s.length) {
                val ch = s[i]
                when {
                    ch == '*' || ch == '/' -> {
                        i++
                        val right = parseFactor() ?: return null
                        result = if (ch == '*') multiply(result, right) ?: return null
                        else divide(result, right) ?: return null
                    }
                    // Implicit multiplication: 2x, 2(x + 1), (x + 1)(x - 1), x x (invalid)
                    ch == v || ch == '(' || ch == '.' || ch.isDigit() -> {
                        val right = parseFactor() ?: return null
                        result = multiply(result, right) ?: return null
                    }
                    else -> break
                }
            }
            return result
        }

        /** Multiply two linear forms. Linear only if at least one side is constant. */
        private fun multiply(a: Pair<Double, Double>, b: Pair<Double, Double>): Pair<Double, Double>? {
            val aHasVar = abs(a.first) > EPS
            val bHasVar = abs(b.first) > EPS
            if (aHasVar && bHasVar) return null
            return (a.first * b.second + a.second * b.first) to (a.second * b.second)
        }

        private fun divide(a: Pair<Double, Double>, b: Pair<Double, Double>): Pair<Double, Double>? {
            if (abs(b.first) > EPS || abs(b.second) < EPS) return null
            return (a.first / b.second) to (a.second / b.second)
        }

        private fun parseFactor(): Pair<Double, Double>? {
            var sign = 1.0
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                if (s[i] == '-') sign = -sign
                i++
            }
            if (i >= s.length) return null
            val ch = s[i]
            val base: Pair<Double, Double> = when {
                ch == '(' -> {
                    i++
                    val inner = parseExpression() ?: return null
                    if (i >= s.length || s[i] != ')') return null
                    i++
                    inner
                }
                ch == v -> {
                    i++
                    if (!linearSuffix()) return null // x^n is not linear
                    1.0 to 0.0
                }
                ch.isDigit() || ch == '.' -> {
                    val start = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                    val num = s.substring(start, i).toDoubleOrNull() ?: return null
                    if (i < s.length && s[i] == v) {
                        i++
                        if (!linearSuffix()) return null // x^n is not linear
                        // Coefficient of the variable: x has coefficient 1, 2x has 2.
                        num to 0.0
                    } else {
                        // Plain constant.
                        0.0 to num
                    }
                }
                else -> return null
            }
            return sign * base.first to sign * base.second
        }

        /** `x` or `x*...` is fine; `x^anything` is polynomial, not linear. */
        private fun linearSuffix(): Boolean = !(i < s.length && s[i] == '^')
    }

    // ---- arithmetic evaluator ---------------------------------------------------

    private class Calculator(val source: String) {
        private val s = source
        private var i = 0

        fun parse(): Double? {
            val value = expression() ?: return null
            if (i != s.length || value.isNaN() || value.isInfinite()) return null
            return value
        }

        private fun expression(): Double? {
            var result = term()
            if (result == null) return null
            while (i < s.length) {
                when (s[i]) {
                    '+' -> { i++; result = result!! + (term() ?: return null) }
                    '-' -> { i++; result = result!! - (term() ?: return null) }
                    else -> return result
                }
            }
            return result
        }

        private fun term(): Double? {
            var result = unary()
            if (result == null) return null
            while (i < s.length) {
                when (s[i]) {
                    '*' -> { i++; result = result!! * (unary() ?: return null) }
                    '/' -> {
                        i++
                        val d = unary() ?: return null
                        if (abs(d) < EPS) return null
                        result = result!! / d
                    }
                    '%' -> {
                        // 17% -> 0.17. A `%` between two values is almost never modulo in
                        // hand-written arithmetic, so always treat it as percent.
                        i++
                        result = result!! / 100.0
                    }
                    '(', '√' -> {
                        // implicit multiplication: 2(3+4), 2√9
                        val next = unary() ?: return null
                        result = result!! * next
                    }
                    else -> return result
                }
            }
            return result
        }

        private fun unary(): Double? {
            if (i >= s.length) return null
            if (s[i] == '+') { i++; return unary() }
            if (s[i] == '-') { i++; return unary()?.let { -it } }
            return power()
        }

        private fun power(): Double? {
            var base = atom() ?: return null
            if (i < s.length && s[i] == '^') {
                i++
                val exponent = unary() ?: return null
                base = base.pow(exponent)
            }
            return base
        }

        private fun atom(): Double? {
            if (i >= s.length) return null
            val ch = s[i]
            if (ch == '(') {
                i++
                val value = expression() ?: return null
                if (i >= s.length || s[i] != ')') return null
                i++
                return value
            }
            if (ch == '√') {
                i++
                val arg = unary() ?: return null
                return if (arg < -EPS) null else sqrt(arg.coerceAtLeast(0.0))
            }
            if (ch == 'p') {
                if (i + 1 < s.length && s[i + 1] == 'i') { i += 2; return Math.PI }
                return null
            }
            if (ch in 'a'..'z') {
                for (name in FUNCTIONS) {
                    if (s.startsWith(name, i)) {
                        i += name.length
                        if (i >= s.length || s[i] != '(') return null
                        i++
                        var arg = expression() ?: return null
                        var degrees = false
                        if (i < s.length && s[i] == '°') {
                            i++
                            degrees = true
                        }
                        if (i >= s.length || s[i] != ')') return null
                        i++
                        if (degrees) arg = Math.toRadians(arg)
                        return applyFunction(name, arg)
                    }
                }
                return null
            }
            if (ch.isDigit() || ch == '.') {
                val start = i
                var dots = 0
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                    if (s[i] == '.') dots++
                    if (dots > 1) return null
                    i++
                }
                // Scientific notation: 2e3, 1.4e-3.
                if (i < s.length && s[i] == 'e') {
                    val save = i
                    i++
                    if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                    val expStart = i
                    while (i < s.length && s[i].isDigit()) i++
                    if (expStart == i) i = save
                }
                val value = s.substring(start, i).toDoubleOrNull() ?: return null
                // A degree sign after a number means degrees when used as a trig argument.
                if (i < s.length && s[i] == '°') {
                    i++
                    return Math.toRadians(value)
                }
                return value
            }
            return null
        }

        private fun applyFunction(name: String, arg: Double): Double? = when (name) {
            "sin" -> sin(arg)
            "cos" -> cos(arg)
            "tan" -> tan(arg)
            "ln" -> if (arg <= 0) null else ln(arg)
            "log" -> if (arg <= 0) null else log10(arg)
            "abs" -> abs(arg)
            "exp" -> exp(arg)
            "asin" -> if (arg < -1 || arg > 1) null else asin(arg)
            "acos" -> if (arg < -1 || arg > 1) null else acos(arg)
            "atan" -> atan(arg)
            "floor" -> floor(arg)
            "ceil" -> ceil(arg)
            "round" -> round(arg)
            "fact" -> factorial(arg)
            else -> null
        }
    }

    private val FUNCTIONS = listOf(
        "sin", "cos", "tan", "ln", "log", "abs", "exp", "asin", "acos", "atan",
        "floor", "ceil", "round", "fact",
    )

    private fun factorial(x: Double): Double? {
        if (x < 0 || x > 170 || x % 1.0 != 0.0) return null
        var result = 1.0
        var n = 2
        while (n <= x.toInt()) {
            result *= n
            n++
        }
        return result
    }

    private fun nearlyEqual(a: Double, b: Double): Boolean =
        abs(a - b) <= 1e-9 * maxOf(1.0, abs(a), abs(b))

    /** Trim floating-point noise without losing exact integers. */
    fun format(value: Double): String {
        if (!value.isFinite()) return "undefined"
        if (abs(value - round(value)) < 1e-10 && abs(value) < 1e15) {
            return round(value).toLong().toString()
        }
        val rounded = value.toBigDecimal().round(MathContext(8, RoundingMode.HALF_UP))
        return rounded.stripTrailingZeros().toPlainString()
    }

    private const val EPS = 1e-12
}

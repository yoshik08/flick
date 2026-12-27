package dev.flick

import java.math.BigDecimal
import java.math.MathContext

/**
 * Inline calculator: "12*7", "(3+4)^2/7", "15% * 80", "2 x 3". Main thread, per keystroke, O(n) with an
 * early exit: anything containing a letter (other than x as times) or lacking an operator returns null
 * before parsing, so ordinary app searches pay one character scan.
 */
internal object Calc {
    private const val MAX_DEPTH = 32

    fun eval(raw: CharSequence): String? {
        val s = raw.trim()
        if (s.length < 3 || s.length > 120) return null
        var digit = false
        var op = false
        for (c in s) {
            when {
                c in '0'..'9' -> digit = true
                c == '+' || c == '-' || c == '*' || c == '/' || c == '^' || c == '%' || c == '×' || c == '÷' || c == '−' || c == 'x' || c == 'X' -> op = true
                c == '.' || c == ',' || c == ' ' || c == '(' || c == ')' -> {}
                else -> return null
            }
        }
        if (!digit || !op) return null
        val v = Parser(s.toString()).parse() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        return format(v)
    }

    fun format(v: Double): String {
        if (v == 0.0) return "0"
        val bd = BigDecimal(v).round(MathContext(12)).stripTrailingZeros()
        val exp = bd.precision() - bd.scale() - 1 // decimal exponent of the leading digit
        return if (exp in -6..14) bd.toPlainString() else bd.toString().replace("E+", "e").replace("E", "e")
    }

    /** expr := term (± term)*; term := unary (×÷ unary)*; unary := ± unary | power; power := postfix (^ unary)?; postfix := atom %* */
    private class Parser(private val s: String) {
        private var i = 0
        private var depth = 0

        fun parse(): Double? {
            val v = expr() ?: return null
            skip()
            return if (i == s.length) v else null
        }

        private fun skip() {
            while (i < s.length && s[i] == ' ') i++
        }

        private fun peek(): Char {
            skip()
            return if (i < s.length) s[i] else '\u0000'
        }

        private fun expr(): Double? {
            var v = term() ?: return null
            while (true) {
                when (peek()) {
                    '+' -> { i++; v += term() ?: return null }
                    '-', '−' -> { i++; v -= term() ?: return null }
                    else -> return v
                }
            }
        }

        private fun term(): Double? {
            var v = unary() ?: return null
            while (true) {
                when (peek()) {
                    '*', '×', 'x', 'X' -> { i++; v *= unary() ?: return null }
                    '/', '÷' -> { i++; v /= unary() ?: return null }
                    else -> return v
                }
            }
        }

        private fun unary(): Double? {
            if (++depth > MAX_DEPTH) return null
            try {
                return when (peek()) {
                    '-', '−' -> { i++; unary()?.let { -it } }
                    '+' -> { i++; unary() }
                    else -> power()
                }
            } finally {
                depth--
            }
        }

        private fun power(): Double? {
            val base = postfix() ?: return null
            if (peek() != '^') return base
            i++
            val e = unary() ?: return null // right-associative: 2^3^2 = 2^9
            return Math.pow(base, e)
        }

        private fun postfix(): Double? {
            var v = atom() ?: return null
            while (peek() == '%') { i++; v /= 100.0 }
            return v
        }

        /** No separator, or exactly three digits between the last one and [end]. */
        private fun lastGroup(comma: Int, end: Int) = comma < 0 || end - comma == 4

        private fun atom(): Double? {
            if (peek() == '(') {
                i++
                val v = expr() ?: return null
                if (peek() != ')') return null
                i++
                return v
            }
            val start = i
            var dot = false
            var comma = -1 // index of the last thousands separator
            while (i < s.length) {
                val c = s[i]
                if (c in '0'..'9') i++
                else if (c == '.' && !dot) { if (!lastGroup(comma, i)) return null; dot = true; i++ }
                else if (c == ',') {
                    // Thousands separators only (1,234,567 or 12,34,567). "1,5" may mean 1.5: no answer beats 15.
                    val group = i - (if (comma < 0) start else comma + 1)
                    if (dot || group !in (if (comma < 0) 1..3 else 2..3)) return null
                    comma = i++
                } else break
            }
            if (i == start || (!dot && !lastGroup(comma, i))) return null
            return s.substring(start, i).replace(",", "").toDoubleOrNull()
        }
    }
}

package dev.flick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalcTest {
    @Test fun basics() {
        assertEquals("84", Calc.eval("12*7"))
        assertEquals("7", Calc.eval("(3+4)^2/7"))
        assertEquals("2.5", Calc.eval("10/4"))
        assertEquals("6", Calc.eval("2 x 3"))
        assertEquals("6", Calc.eval("2×3"))
        assertEquals("4", Calc.eval("8÷2"))
        assertEquals("-1", Calc.eval("1-2"))
    }

    @Test fun precedenceAndAssociativity() {
        assertEquals("14", Calc.eval("2+3*4"))
        assertEquals("-4", Calc.eval("-2^2"))
        assertEquals("512", Calc.eval("2^3^2"))
        assertEquals("0.5", Calc.eval("2^-1"))
        assertEquals("2", Calc.eval("((((1))))+1"))
    }

    @Test fun percentAndSeparators() {
        assertEquals("12", Calc.eval("15% * 80"))
        assertEquals("0.5", Calc.eval("50%"))
        assertEquals("2000", Calc.eval("1,000*2"))
        assertEquals("1234567", Calc.eval("1,234,566+1"))
        assertEquals("Indian grouping", "1234567", Calc.eval("12,34,566+1"))
    }

    /** A comma that isn't a thousands separator (decimal comma, half-typed group): no answer beats a wrong one. */
    @Test fun ambiguousComma_givesNoAnswer() {
        for (q in listOf("1,5*2", "3,14*2", "1,00+1", "1,0000*2", "1000,000*2", "1.5,000*2")) assertNull("\"$q\"", Calc.eval(q))
    }

    @Test fun floatingPointIsTidied() {
        assertEquals("0.3", Calc.eval("0.1+0.2"))
        assertEquals("0.333333333333", Calc.eval("1/3"))
        assertEquals("1e20", Calc.format(1e20))
    }

    @Test fun notMath_isNull() {
        for (q in listOf("spotify", "maps", "12", "1.5", "2+", "x264", "+", "(5)", "1/0", "0/0", "7zip", "", "  ", "((((((((((((((((((((((((((((((((((1))))))))))))))))))))))))))))))))))+1")) {
            assertNull("\"$q\"", Calc.eval(q))
        }
    }
}

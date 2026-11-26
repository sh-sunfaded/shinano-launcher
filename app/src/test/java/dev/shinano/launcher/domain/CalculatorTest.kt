package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorTest {
    private fun calc(s: String) = Calculator.evaluateToString(s)

    @Test fun observedExamples_g02() {
        // SPEC-v0.2 N9: G-02 の入出力 8 件
        assertEquals("40", calc("12*3+4"))
        assertEquals("2.5", calc("10/4"))
        assertEquals("1,024", calc("2^10"))
        assertEquals("1", calc("7%3"))
        assertEquals("110", calc("100*1.1"))
        assertEquals("0.3", calc("0.1+0.2"))
        assertNull(calc("1/0"))
        assertNull(calc("2+"))
    }

    @Test fun precedence_multiplicationBeforeAddition_powerBeforeMultiplication() {
        assertEquals("14", calc("2+3*4"))
        assertEquals("20", calc("(2+3)*4"))
        assertEquals("18", calc("2*3^2"))
        assertEquals("512", calc("2^3^2")) // 右結合: 2^(3^2)
    }

    @Test fun unaryMinus_isWeakerThanPower() {
        assertEquals("-4", calc("-2^2"))
        assertEquals("3", calc("-2+5"))
        assertEquals("0.5", calc("2^-1"))
        assertEquals("-6", calc("2*-3"))
    }

    @Test fun parentheses_areSupported() {
        assertEquals("9", calc("(1+2)*3"))
        assertEquals("7", calc("((1+2))*2+1"))
        assertNull(calc("(1+2")) // 閉じていない
        assertNull(calc("1+2)"))
    }

    @Test fun remainder_followsKotlinRem() {
        assertEquals("1", calc("7%3"))
        assertEquals("0", calc("6%3"))
        assertEquals("-1", calc("-7%3"))
        assertNull(calc("5%0")) // NaN
    }

    @Test fun notAnExpression_returnsNull() {
        assertNull(calc(""))
        assertNull(calc("   "))
        assertNull(calc("5")) // 数字だけは式として扱わない
        assertNull(calc("(5)"))
        assertNull(calc("-5"))
        assertNull(calc("abc"))
        assertNull(calc("sqrt(16)")) // 関数は観察待ち(暫定: 非対応)
        assertNull(calc("2++"))
        assertNull(calc("*3"))
        assertNull(calc("1..2+1"))
    }

    @Test fun spaces_areIgnored_andFullWidthIsNormalized() {
        assertEquals("40", calc(" 12 * 3 + 4 "))
        assertEquals("40", calc("１２＊３＋４")) // 全角(日本語 IME の入力)
        assertEquals("6", calc("2×3"))
        assertEquals("2", calc("6÷3"))
        assertEquals("1", calc("3−2"))
    }

    @Test fun decimals_leadingAndTrailingDots() {
        assertEquals("1", calc(".5+.5"))
        assertEquals("4", calc("3.+1"))
    }

    @Test fun format_groupsIntegerPart_andStripsTrailingZeros() {
        assertEquals("1,234,567", Calculator.format(1234567.0))
        assertEquals("1,234.5", Calculator.format(1234.5))
        assertEquals("-1,000", Calculator.format(-1000.0))
        assertEquals("0.001", Calculator.format(0.001))
        assertEquals("0", Calculator.format(0.0))
        assertEquals("100", Calculator.format(100.0))
    }

    @Test fun format_roundsTo12SignificantDigits() {
        assertEquals("0.3", Calculator.format(0.1 + 0.2))
        assertEquals("110", Calculator.format(100 * 1.1))
        assertEquals("0.333333333333", Calculator.format(1.0 / 3.0))
        assertEquals("3.33333333333", Calculator.format(10.0 / 3.0))
    }

    @Test fun format_extremeValues_useExponent() {
        assertEquals("1E15", Calculator.format(1e15))
        assertEquals("1E-10", Calculator.format(1e-10))
        assertEquals("1,000,000,000,000,000".let { "1E15" }, Calculator.format(1e15))
    }
}

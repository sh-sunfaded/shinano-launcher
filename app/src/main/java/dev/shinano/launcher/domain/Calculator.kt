package dev.shinano.launcher.domain

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer

/**
 * 検索欄の電卓(SPEC-v0.2 SR5、根拠 G-02)。純粋関数。ネットワーク・権限は使わない。
 *
 * - 四則 `+ - * /`、べき乗 `^`、剰余 `%`(`7%3` = 1)。優先順位は `^`(右結合)> 単項マイナス > `* / %` > `+ -`。
 * - 括弧と単項マイナス(`-2+5`、`2^-1`)は、観察待ちの暫定で対応する。
 * - `1/0`(結果が無限大・非数)と未完成の式(`2+`)は、行を出さない(null)。
 * - 数字だけ(`5`)や、演算子のない括弧(`(5)`)は式として扱わない(2 項演算子が 1 つ以上ある式だけ)。
 * - 結果は有効 12 桁で丸め、末尾の 0 を除き、整数部に桁区切りのカンマを付ける(`0.1+0.2` → `0.3`、`2^10` → `1,024`)。
 */
object Calculator {
    /** 式として成立すれば、整形した結果(例 `1,024`)。成立しなければ null。 */
    fun evaluateToString(input: String): String? = evaluate(input)?.let { format(it) }

    /** 式として成立すれば結果、そうでなければ null(無限大・非数も null)。 */
    fun evaluate(input: String): Double? {
        val text = Normalizer.normalize(input, Normalizer.Form.NFKC)
            .replace('×', '*').replace('÷', '/').replace('−', '-')
            .filterNot { it.isWhitespace() }
        if (text.isEmpty()) return null
        val parser = Parser(text)
        val value = parser.parse() ?: return null
        if (!parser.sawBinaryOperator) return null
        return if (value.isFinite()) value else null
    }

    /** 有効 12 桁で丸め、末尾の 0 を除き、整数部にカンマを付ける。極端に大きい・小さい値は指数表記にする。 */
    fun format(value: Double): String {
        if (value == 0.0) return "0"
        val rounded = BigDecimal(value).round(MathContext(12, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val abs = rounded.abs()
        if (abs >= BigDecimal("1E15") || abs < BigDecimal("1E-9")) {
            return rounded.round(MathContext(12)).toString().replace("E+", "E")
        }
        val plain = rounded.toPlainString()
        val negative = plain.startsWith("-")
        val digits = plain.removePrefix("-")
        val intPart = digits.substringBefore('.')
        val fraction = digits.substringAfter('.', "")
        val grouped = intPart.reversed().chunked(3).joinToString(",").reversed()
        return (if (negative) "-" else "") + grouped + (if (fraction.isNotEmpty()) ".$fraction" else "")
    }

    private class Parser(private val s: String) {
        private var pos = 0
        var sawBinaryOperator = false
            private set

        fun parse(): Double? = try {
            val v = expr()
            if (pos == s.length) v else null
        } catch (e: ParseError) {
            null
        }

        private class ParseError : Exception()

        private fun peek(): Char? = s.getOrNull(pos)

        // expr := term (('+' | '-') term)*
        private fun expr(): Double {
            var v = term()
            while (true) {
                when (peek()) {
                    '+' -> { pos++; sawBinaryOperator = true; v += term() }
                    '-' -> { pos++; sawBinaryOperator = true; v -= term() }
                    else -> return v
                }
            }
        }

        // term := unary (('*' | '/' | '%') unary)*
        private fun term(): Double {
            var v = unary()
            while (true) {
                when (peek()) {
                    '*' -> { pos++; sawBinaryOperator = true; v *= unary() }
                    '/' -> { pos++; sawBinaryOperator = true; v /= unary() }
                    '%' -> { pos++; sawBinaryOperator = true; v %= unary() }
                    else -> return v
                }
            }
        }

        // unary := ('-' | '+') unary | power   (単項マイナスは `^` より弱い: -2^2 = -4)
        private fun unary(): Double = when (peek()) {
            '-' -> { pos++; -unary() }
            '+' -> { pos++; unary() }
            else -> power()
        }

        // power := atom ('^' unary)?   (右結合。指数には単項マイナスを許す: 2^-1)
        private fun power(): Double {
            val base = atom()
            if (peek() == '^') {
                pos++
                sawBinaryOperator = true
                return Math.pow(base, unary())
            }
            return base
        }

        // atom := number | '(' expr ')'
        private fun atom(): Double {
            if (peek() == '(') {
                pos++
                val v = expr()
                if (peek() != ')') throw ParseError()
                pos++
                return v
            }
            return number()
        }

        private fun number(): Double {
            val start = pos
            var digits = 0
            var dot = false
            while (true) {
                val c = peek() ?: break
                if (c in '0'..'9') { digits++; pos++ }
                else if (c == '.' && !dot) { dot = true; pos++ }
                else break
            }
            if (digits == 0) throw ParseError()
            return s.substring(start, pos).toDouble()
        }
    }
}

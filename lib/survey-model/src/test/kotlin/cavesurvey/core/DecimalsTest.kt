package cavesurvey.core

import java.time.Instant
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DecimalsTest {
    private fun java(v: Double, d: Int) = String.format(Locale.ROOT, "%.${d}f", v)

    private fun check(v: Double) {
        for (d in 0..8) assertEquals(java(v, d), Decimals.fixed(v, d), "value $v with $d places")
    }

    @Test
    fun sameAsStringFormatForAwkwardValues() {
        val awkward = listOf(0.0, -0.0, 1.0, -1.0, 0.5, 1.5, 2.5, -2.5, 0.125, 1.005, 2.675, 9.995, 99.995, 999.9995,
            0.0004, 0.00049, 0.00051, 1e-7, 1.234e-5, 5e-324, 1e7, 1.23456789e7, 1e15, 9.999999999999999e22,
            123456789.987654321, 0.1 + 0.2, 359.99995, -359.99995, 0.045, 0.055, 1e21, 4.35, 8.675, 1.0E-3)
        for (v in awkward) { check(v); check(-v) }
    }

    @Test
    fun sameAsStringFormatForRandomValues() {
        val r = Random(42)
        repeat(200_000) {
            val v = when (it % 8) {
                6 -> r.nextLong(-100_000_000, 100_000_000) / 1000.0
                7 -> r.nextLong(-1_000_000_000_000, 1_000_000_000_000) / Math.pow(10.0, r.nextInt(0, 10).toDouble())
                0 -> r.nextDouble(-1000.0, 1000.0)
                1 -> r.nextDouble(-1.0, 1.0)
                2 -> Math.round(r.nextDouble(-500.0, 500.0) * 1000) / 1000.0 + 0.0005   // exact half-way-looking values
                3 -> r.nextDouble() * Math.pow(10.0, r.nextInt(-12, 22).toDouble())
                4 -> Double.fromBits(r.nextLong()).let { d -> if (d.isFinite()) d else 1.0 }
                else -> r.nextInt(-100000, 100000) / 100.0
            }
            val d = r.nextInt(0, 9)
            assertEquals(java(v, d), Decimals.fixed(v, d), "value $v with $d places")
        }
    }

    /** The quick path stops just short of half way; either side of that line must still round as the digits do. */
    @Test
    fun sameAsStringFormatRoundHalfWay() {
        val r = Random(7)
        repeat(100_000) {
            val d = r.nextInt(0, 9)
            val steps = r.nextLong(0, if (it % 2 == 0) 10_000 else 100_000_000_000_000)
            var v = (steps + 0.5) / Math.pow(10.0, d.toDouble())
            repeat(r.nextInt(0, 9)) { v = if (steps % 2 == 0L) Math.nextUp(v) else Math.nextDown(v) }
            assertEquals(java(v, d), Decimals.fixed(v, d), "value $v with $d places")
        }
    }

    @Test
    fun trimmedIsFixedWithoutItsLastZeros() {
        val r = Random(8)
        val sb = StringBuilder("x")
        repeat(50_000) {
            val d = r.nextInt(0, 12)
            val v = if (it % 3 == 0) r.nextInt(-9_999, 9_999) / 100.0 else r.nextDouble(-1.0, 1.0) * Math.pow(10.0, r.nextInt(-8, 16).toDouble())
            var want = java(v, d)
            if ('.' in want) want = want.trimEnd('0').trimEnd('.')
            if (want == "-0") want = "0"
            assertEquals(want, Decimals.trimmed(v, d), "value $v with $d places")
            sb.setLength(1)
            Decimals.appendTrimmed(sb, v, d)
            assertEquals("x$want", sb.toString())
        }
        for (v in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) assertEquals("$v", Decimals.trimmed(v, 3))
    }

    @Test
    fun trimmedLikeTheShotLog() {
        assertEquals("4.312", Decimals.trimmed(4.312, 4))
        assertEquals("0", Decimals.trimmed(-0.00001, 4))
        assertEquals("12", Decimals.trimmed(12.00004, 4))
        assertEquals("-3.5", Decimals.trimmed(-3.5, 2))
    }
}

class FastDoubleTest {
    @Test
    fun sameAsToDoubleOrNull() {
        val fixed = listOf("", " ", "1", "-1", "+1", "1.", ".5", "1e5", "1E-5", "1e", "e5", "NaN", "-Infinity", "Infinity",
            "0x1p3", "1.0d", "1.0f", "1.0D", " 4.2 ", "4.2\\n", "1,5", "1..2", "--1", "0.000", "12.345", "1e400", "-0", "abc", "1 2")
        for (s in fixed) assertEquals(s.toDoubleOrNull(), s.fastDoubleOrNull(), "'$s'")
        val r = Random(5)
        val chars = "0123456789.-+eExXpPdDfFaNIinfty \\t"
        repeat(100_000) {
            val s = (0 until r.nextInt(0, 9)).map { chars[r.nextInt(chars.length)] }.joinToString("")
            assertEquals(s.toDoubleOrNull(), s.fastDoubleOrNull(), "'$s'")
        }
    }

    @Test
    fun readsANumberInsideALongerText() {
        val r = Random(6)
        repeat(50_000) {
            val digits = (1..r.nextInt(1, 19)).map { '0' + r.nextInt(10) }.joinToString("")
            val point = r.nextInt(0, digits.length + 1)
            val s = (if (r.nextBoolean()) "-" else "") + digits.substring(0, point) + (if (r.nextInt(5) > 0) "." else "") + digits.substring(point)
            assertEquals(s.toDouble(), Decimals.parse("9,$s;9", 2, 2 + s.length), "'$s'")
        }
        assertEquals(null, Decimals.parse("1,2", 1, 1))
        assertEquals(null, Decimals.parse("1,2", 0, 3))
    }
}

class LogTimeTest {
    @Test
    fun theQuickTimeReaderAgreesWithInstantParse() {
        val r = Random(5)
        repeat(20_000) {
            val nanos = when (r.nextInt(4)) {
                0 -> 0L
                1 -> r.nextLong(0, 1000) * 1_000_000L
                2 -> r.nextLong(0, 1_000_000) * 1000L
                else -> r.nextLong(0, 1_000_000_000L)
            }
            val t = Instant.ofEpochSecond(r.nextLong(-62_000_000_000L, 250_000_000_000L), nanos)
            val text = t.toString()
            assertEquals(Instant.parse(text), LogEntry.parseTime(text), text)
        }
        for (odd in listOf("2026-12-21T10:00:00Z", "2024-02-29T23:59:59.999999999Z", "2026-12-21T10:00:00.1Z",
            "+12026-12-21T10:00:00Z", "2026-12-21T10:00Z", "2026-12-21T10:00:00+01:00")) {
            val want = runCatching { Instant.parse(odd) }
            val got = runCatching { LogEntry.parseTime(odd) }
            assertEquals(want.getOrNull(), got.getOrNull(), odd)
        }
        assertTrue(runCatching { LogEntry.parseTime("2026-02-30T10:00:00Z") }.isFailure)
    }
}

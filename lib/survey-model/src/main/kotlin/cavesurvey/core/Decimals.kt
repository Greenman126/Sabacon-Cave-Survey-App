package cavesurvey.core

import kotlin.math.abs

/**
 * Fast decimal formatting that gives exactly what `String.format(Locale.ROOT, "%.Nf", value)`
 * gives, without parsing a format string for every number. Java's `%.Nf` takes the digits of
 * `Double.toString(value)` and rounds them half up to N places (as its documentation says);
 * this does the same with whole-number arithmetic, going to the digits only for the rare number too
 * close to half way to be sure of, which is many times quicker. Used wherever the
 * libraries write lots of numbers: the shot log, sketch files, SVG, PDF and the text exports.
 */
object Decimals {
    /** [value] with exactly [decimals] places, as `"%.${decimals}f".format(Locale.ROOT, value)`. */
    fun fixed(value: Double, decimals: Int): String =
        StringBuilder(24).also { appendFixed(it, value, decimals) }.toString()

    /** Adds [fixed]'s text to [sb], without making a string of its own: files hold millions of numbers. */
    fun appendFixed(sb: StringBuilder, value: Double, decimals: Int) {
        require(decimals in 0..30) { "decimals out of range: $decimals" }
        val k = steps(value, decimals)
        if (k >= 0) appendSteps(sb, k, decimals, isNegative(value)) else sb.append(fixedFromDigits(value, decimals))
    }

    /**
     * [value] with up to [decimals] places and no trailing zeros, and never "-0": the way the
     * shot log and sketch files write numbers.
     */
    fun trimmed(value: Double, decimals: Int): String =
        StringBuilder(24).also { appendTrimmed(it, value, decimals) }.toString()

    /** Adds [trimmed]'s text to [sb], without making a string of its own. */
    fun appendTrimmed(sb: StringBuilder, value: Double, decimals: Int) {
        require(decimals in 0..30) { "decimals out of range: $decimals" }
        var k = steps(value, decimals)
        if (k > 0) {
            var places = decimals
            while (places > 0 && k % 10 == 0L) { k /= 10; places-- }
            appendSteps(sb, k, places, isNegative(value))
        } else if (k == 0L) {
            sb.append('0')
        } else {
            var s = fixedFromDigits(value, decimals)
            if ('.' in s) s = s.trimEnd('0').trimEnd('.')
            sb.append(if (s == "-0") "0" else s)
        }
    }

    /** Whether the text starts with a minus. -0.0 keeps its sign, as Formatter does. */
    private fun isNegative(value: Double) = value < 0 || (value == 0.0 && 1.0 / value < 0)

    private val POW10 = doubleArrayOf(1.0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9)

    /**
     * How many steps of 10^-[decimals] |[value]| rounds to, or -1 where plain arithmetic can't
     * be sure to round as the digits do: a number too close to half way between two steps
     * (0.125 to two places), too big, or not a number. The scaled value is within two units in
     * its last place of the true one, so anything further than four from half way is certain.
     */
    private fun steps(value: Double, decimals: Int): Long {
        if (decimals >= POW10.size) return -1
        val scaled = abs(value) * POW10[decimals]
        if (!(scaled < 1e15)) return -1
        val whole = scaled.toLong()
        val rest = scaled - whole
        if (abs(rest - 0.5) <= 4 * Math.ulp(scaled)) return -1
        return if (rest > 0.5) whole + 1 else whole
    }

    /** [k] / 10^[decimals] written with exactly [decimals] places. */
    private fun appendSteps(sb: StringBuilder, k: Long, decimals: Int, negative: Boolean) {
        if (negative) sb.append('-')
        if (decimals == 0) { sb.append(k); return }
        var unit = 1L
        repeat(decimals) { unit *= 10 }
        sb.append(k / unit).append('.')
        var rest = k % unit
        while (unit > 1) { unit /= 10; sb.append('0' + (rest / unit).toInt()); rest %= unit }
    }

    /** [fixed], worked out from the digits of `Double.toString`: right for every number, but slow. */
    private fun fixedFromDigits(value: Double, decimals: Int): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
        val (intPart, fracPart) = plain(java.lang.Double.toString(abs(value)))
        val sb = StringBuilder(intPart.length + decimals + 2)
        if (isNegative(value)) sb.append('-')
        if (fracPart.length <= decimals) {
            sb.append(intPart)
            if (decimals > 0) {
                sb.append('.').append(fracPart)
                repeat(decimals - fracPart.length) { sb.append('0') }
            }
            return sb.toString()
        }
        // Round half up on the decimal digits: look only at the first digit dropped.
        val digits = (intPart + fracPart.substring(0, decimals)).toCharArray()
        if (fracPart[decimals] >= '5') {
            var i = digits.size - 1
            while (i >= 0) {
                if (digits[i] == '9') { digits[i] = '0'; i-- } else { digits[i] = digits[i] + 1; break }
            }
            if (i < 0) sb.append('1')
        }
        val intLen = intPart.length
        sb.append(digits, 0, intLen)
        if (decimals > 0) sb.append('.').append(digits, intLen, decimals)
        return sb.toString()
    }

    /**
     * A compass bearing with [decimals] places, always from 0 up to but not including the full
     * circle ([full] is 360 for degrees, 400 for grads): 359.97 to one place is "0.0", not
     * "360.0", and -0.4 is "359.6".
     */
    fun bearing(value: Double, decimals: Int, full: Double = 360.0): String {
        if (!value.isFinite()) return fixed(value, decimals)
        var v = ((value % full) + full) % full
        var text = fixed(v, decimals)
        if (text.toDouble() >= full) { v = 0.0; text = fixed(v, decimals) }
        return text
    }

    /** Splits a `Double.toString` result (no sign) into plain integer and fraction digits. */
    private fun plain(s: String): Pair<String, String> {
        val e = s.indexOf('E')
        if (e < 0) {
            val dot = s.indexOf('.')
            return if (dot < 0) s to "" else s.substring(0, dot) to s.substring(dot + 1)
        }
        val mantissa = s.substring(0, e)
        val exp = s.substring(e + 1).toInt()
        val dot = mantissa.indexOf('.')
        val digits = mantissa.replace(".", "")
        val point = (if (dot < 0) mantissa.length else dot) + exp   // where the decimal point falls in digits
        return when {
            point <= 0 -> "0" to ("0".repeat(-point) + digits)
            point >= digits.length -> (digits + "0".repeat(point - digits.length)) to ""
            else -> digits.substring(0, point) to digits.substring(point)
        }.let { (i, f) -> (i.trimStart('0').ifEmpty { "0" }) to f }
    }

    private val WHOLE_POW10 = DoubleArray(16) { i -> var f = 1.0; repeat(i) { f *= 10 }; f }

    /**
     * The number written in [text] from [from] up to [to], or null if it isn't one: what
     * `toDoubleOrNull()` gives, without cutting the piece out first. A plain number of up to
     * 15 digits ("-12.345") is one whole number divided by a power of ten, both exact, so the
     * division gives the nearest double, as Java's parser does; anything else goes to that parser.
     */
    fun parse(text: String, from: Int = 0, to: Int = text.length): Double? {
        var i = from
        val negative = i < to && text[i] == '-'
        if (negative) i++
        var whole = 0L
        var digits = 0
        var point = -1
        while (i < to) {
            val c = text[i++]
            if (c in '0'..'9' && digits < 15) { whole = whole * 10 + (c - '0'); digits++ }
            else if (c == '.' && point < 0) point = digits
            else return parseSlowly(text, from, to)
        }
        if (digits == 0) return parseSlowly(text, from, to)
        val v = if (point < 0) whole.toDouble() else whole / WHOLE_POW10[digits - point]
        return if (negative) -v else v
    }

    private fun parseSlowly(text: String, from: Int, to: Int): Double? =
        try { java.lang.Double.parseDouble(text.substring(from, to)) } catch (_: NumberFormatException) { null }
}

/**
 * The same as Kotlin's `toDoubleOrNull()` (Java's number syntax, surrounding spaces allowed),
 * without the regular expression Kotlin runs on every string first. Reading a big survey or
 * sketch parses tens of thousands of numbers, and that check was most of the time.
 */
fun String.fastDoubleOrNull(): Double? = Decimals.parse(this)

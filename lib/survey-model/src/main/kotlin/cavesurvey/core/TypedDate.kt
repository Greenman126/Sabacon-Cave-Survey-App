package cavesurvey.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A date as someone types it. */
object TypedDate {
    private val parts = Regex("""\s*(\d{1,4})\s*([-/. ])\s*(\d{1,2})\s*[-/. ]\s*(\d{1,4})\s*""")
    private val words = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)

    /**
     * 2026-12-21 (also with dots, slashes or spaces), 12/21/2026 as written in the United States, or
     * 21.12.2026 as in Europe. Where only one reading is a real date, that one is taken: 21/12/2026 is the 21st.
     * Null for anything else, and for a year that isn't four digits: 21-12-26 could be three dates.
     */
    fun parse(text: String): LocalDate? {
        val (a, mark, b, c) = parts.matchEntire(text)?.destructured ?: return null
        fun date(y: String, m: String, d: String): LocalDate? =
            try { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) } catch (_: DateTimeException) { null }
        return when {
            a.length == 4 && c.length <= 2 -> date(a, b, c)
            c.length != 4 || a.length > 2 -> null
            mark == "/" -> date(c, a, b) ?: date(c, b, a)
            else -> date(c, b, a) ?: date(c, a, b)
        }?.takeIf { it.year in 1800..2200 }
    }

    /** "Monday 21 December 2026", to check a typed date by. */
    fun inWords(d: LocalDate): String = words.format(d)
}

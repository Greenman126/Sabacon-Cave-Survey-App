package cavesurvey.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypedDateTest {
    private val day = LocalDate.of(2026, 12, 21)

    @Test
    fun theWaysPeopleWriteADate() {
        for (t in listOf("2026-12-21", " 2026-12-21 ", "2026/12/21", "2026.12.21", "2026 12 21", "12/21/2026", "21/12/2026", "21.12.2026", "21-12-2026")) {
            assertEquals(day, TypedDate.parse(t), t)
        }
        assertEquals(LocalDate.of(2026, 3, 4), TypedDate.parse("3/4/2026"), "slashes are month first")
        assertEquals(LocalDate.of(2026, 4, 3), TypedDate.parse("3.4.2026"), "dots are day first")
        assertEquals(LocalDate.of(2026, 1, 5), TypedDate.parse("2026-1-5"))
    }

    @Test
    fun whatIsNotADateIsRefused() {
        for (t in listOf("", "2026", "2026-12", "2026-02-30", "2026-13-01", "13/13/2026", "21-12-26", "12/21/26", "yesterday", "0026-01-01", "2026-12-21x"))
            assertNull(TypedDate.parse(t), t)
    }

    @Test
    fun everyDateReadsBackAsItIsStored() {
        var d = LocalDate.of(1999, 12, 25)
        repeat(800) { assertEquals(d, TypedDate.parse(d.toString())); d = d.plusDays(17) }
        assertEquals("Monday 21 December 2026", TypedDate.inWords(day))
    }
}

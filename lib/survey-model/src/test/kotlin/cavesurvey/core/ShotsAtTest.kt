package cavesurvey.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ShotsAtTest {
    private var id = 0L
    private fun shot(from: String, to: String?, deleted: Boolean = false) =
        Shot(++id, Instant.EPOCH, ShotKind.SHOT, from, to, 5.0, 10.0, 0.0, null, null, null, null, emptySet(), null, deleted)

    private val shots = listOf(shot("1", "2"), shot("1", "2"), shot("1", "2"), shot("2", null), shot("2", ""), shot("2", "3"), shot(" 3 ", "2"), shot("3", "4"), shot("2", null, deleted = true), shot("12", "13"))

    @Test
    fun aStationHasTheShotsToItAndFromIt() {
        val at = ShotsAt("2")
        assertEquals(listOf(1L, 2, 3, 4, 5, 6, 7, 9), shots.filter { at.has(it) }.map { it.id })
        assertEquals("Shots at 2: 2 legs, 2 splays", at.inWords(shots))
        assertEquals(listOf("1 to 2 x3", "2", "2", "2 to 3", "3 to 2", "2"), ShotRow.of(shots).filter { at.has(it) }.map { r ->
            when (r) { is ShotRow.Leg -> "${r.from} to ${r.to} x${r.shots.size}"; is ShotRow.Single -> r.shot.from!!.trim() + (r.shot.to?.ifEmpty { null }?.let { " to $it" } ?: "") } })
    }

    @Test
    fun aLegHasBothWaysAndNoSplays() {
        val leg = ShotsAt("3", "2")
        assertEquals(listOf(6L, 7), shots.filter { leg.has(it) }.map { it.id })
        assertEquals("Leg 3 to 2: 2 shots", leg.inWords(shots))
        assertEquals("Shots at 13: 1 leg, 0 splays", ShotsAt("13").inWords(shots))
    }
}

package cavesurvey.core.survex

import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.SvxWriter
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Remembering the last answer never gives a stale one. */
class IsForCacheTest {
    private fun shot(id: Long, from: String, to: String?, d: Double) =
        Shot(id, Instant.EPOCH, ShotKind.SHOT, from, to, d, 10.0, 0.0, null, null, null, null, emptySet(), null, false)

    private fun result(info: SurveyInfo, shots: List<Shot>) =
        SurvexResult(SvxWriter.build(info, shots, legsOnly = true).text, true, null, emptyMap(), null, emptyList(), emptyList(),
            emptyList(), "", 0, false, 1, true)

    @Test
    fun aNewListOrNewSettingsIsCheckedAgain() {
        val info = SurveyInfo("c")
        val shots = listOf(shot(1, "1", "2", 5.0), shot(2, "2", null, 1.0))
        val r = result(info, shots)
        assertTrue(r.isFor(info, shots))
        assertTrue(r.isFor(info, shots))
        // A splay added: the legs are the same, so the result still applies.
        assertTrue(r.isFor(info, shots + shot(3, "2", null, 2.0)))
        // A leg changed in a new list: checked again, not answered from memory.
        assertFalse(r.isFor(info, listOf(shot(1, "1", "2", 6.0), shot(2, "2", null, 1.0))))
        assertTrue(r.isFor(info, shots))
        assertFalse(r.isFor(info.copy(declination = 3.0), shots))
        assertTrue(r.isFor(info, shots))
    }

    /** The line that names the app and its version isn't data, whichever name the app had. */
    @Test
    fun theAppsNameAndVersionDontMatter() {
        val info = SurveyInfo("c")
        val shots = listOf(shot(1, "1", "2", 5.0), shot(2, "2", null, 1.0))
        val now = SvxWriter.build(info, shots, "0.1.0").text
        val before = now.replace("Written by Sabacon 0.1.0", "Written by Cave Survey 0.0.9")
        assertTrue(before != now)
        for (svx in listOf(now, before)) {
            val r = SurvexResult(svx, true, null, emptyMap(), null, emptyList(), emptyList(), emptyList(), "", 0, false, 1, false)
            assertTrue(r.isFor(info, shots))
            assertFalse(r.isFor(info, listOf(shot(1, "1", "2", 6.0), shot(2, "2", null, 1.0))))
        }
    }
}

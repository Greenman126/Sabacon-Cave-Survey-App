package cavesurvey.core.sheet

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.ExportData
import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** The survey sheet for empty, tiny, huge and odd surveys: always a PDF a reader can open. */
class SurveySheetEdgeTest {
    private fun shot(id: Long, from: String?, to: String?, d: Double, az: Double, inc: Double, comment: String? = null,
                     flags: Set<ShotFlag> = emptySet()) =
        Shot(id, Instant.EPOCH.plusSeconds(id), ShotKind.SHOT, from, to, d, az, inc, null, null, null, comment, flags, null, false)

    private fun structureOk(bytes: ByteArray) {
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.") && text.endsWith("%%EOF\n"))
        val startXref = text.substringAfterLast("startxref\n").substringBefore('\n').trim().toInt()
        val lines = text.substring(startXref).lines()
        val count = lines[1].split(' ')[1].toInt()
        for (i in 1 until count) assertTrue(text.startsWith("$i 0 obj\n", lines[2 + i].substring(0, 10).toInt()), "object $i misplaced")
        assertTrue("/Count 0" !in text, "a sheet with no pages")
    }

    private fun sheet(shots: List<Shot>, info: SurveyInfo = SurveyInfo("Test")) = SurveySheet.write(ExportData(info, shots), "test")

    @Test fun anEmptySurveyStillGivesAPage() = structureOk(sheet(emptyList()))

    @Test fun onlySplaysAndShotsWithNoStation() = structureOk(sheet(listOf(
        shot(1, "1", null, 2.0, 10.0, 0.0), shot(2, null, null, 3.0, 20.0, 5.0))))

    @Test
    fun longNamesCommentsAndExtremeNumbers() {
        val r = Random(2)
        val shots = (1..400L).map { i ->
            val name = if (i % 37 == 0L) "a-very-long-station-name-that-will-not-fit-$i" else "$i"
            shot(i, name, "${i + 1}", listOf(0.001, 99_999.9, r.nextDouble(0.1, 30.0)).random(r),
                listOf(0.0, 359.999, r.nextDouble(0.0, 360.0)).random(r), listOf(-90.0, 90.0, r.nextDouble(-60.0, 60.0)).random(r),
                comment = if (i % 9 == 0L) "note (with) back\\slash and ${"words ".repeat(r.nextInt(1, 60))}" else null,
                flags = if (i % 50 == 0L) setOf(ShotFlag.DUPLICATE) else emptySet())
        }
        structureOk(sheet(shots, SurveyInfo("Name (with) brackets 洞窟", team = "A, B, C".repeat(20), lengthUnit = "feet")))
    }
}

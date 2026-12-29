package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.LineCodec
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.ExportData
import cavesurvey.core.formats.SvxWriter
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The app's own exports come back as they went out, whatever the survey's details say. */
class OwnFilesTest {
    private var id = 0L
    private fun shot(from: String?, to: String?, d: Double, az: Double, inc: Double, comment: String? = null,
                     flags: Set<ShotFlag> = emptySet(), extend: String? = null) =
        Shot(++id, Instant.EPOCH, ShotKind.MANUAL, from, to, d, az, inc, null, null, null, comment, flags, extend, false)

    private val info = SurveyInfo("Upper Passage", LocalDate.of(2026, 12, 21), team = "Sam Ortiz", lengthUnit = Lengths.FEET, declination = -3.25)
    private val shots = listOf(
        shot("1", "2", 20.0, 40.0, -5.0, "wet; \"cold\" too", extend = "left"),
        shot("2", null, 4.0, 310.0, 0.0),
        shot("2", "3", 99.0, 10.0, 0.0, "blunder ; read it twice", setOf(ShotFlag.EXCLUDED)),
        shot("2", null, 55.0, 12.0, 1.0, null, setOf(ShotFlag.EXCLUDED)),
        shot("2", "3", 22.0, 80.0, 3.0, extend = "vertical"),
        shot("3", "2", 22.0, 260.0, -3.0, extend = "vertical"),
        shot(null, null, 7.5, 123.0, 4.0, "taken before the station was set"),
        shot("3", "4", 12.0, 190.0, 0.0, extend = "right"),
    )

    private fun back(i: SurveyInfo, version: String = "0.9") = SurvexImport.read(SvxWriter.write(i, shots, version), "file").single()

    private fun assertWhole(i: SurveyInfo, got: ImportedSurvey) {
        assertEquals(i.name, got.info.name)
        assertEquals(i.cave, got.info.cave)
        // To the 4 places the app stores: a length in feet goes through metres on the way in.
        fun row(from: String?, to: String?, d: Double, az: Double, inc: Double, c: String?, f: Set<ShotFlag>) =
            listOf(from, to, LineCodec.num(d), LineCodec.num(az), LineCodec.num(inc), c, f)
        assertEquals(shots.map { row(it.from, it.to, it.distance, it.azimuth, it.clino, it.comment, it.flags) },
            got.shots.map { row(it.from, it.to, it.distance, it.azimuth, it.clino, it.comment, it.flags) },
            "with the comment ${i.comment.lines().size} lines long")
    }

    @Test
    fun aCommentOfAnyLengthKeepsTheExcludedShots() {
        for (cave in listOf("", "Big Cave")) for (n in listOf(0, 1, 2, 3, 4, 5, 12, 200)) {
            val i = info.copy(cave = cave, comment = (1..n).joinToString("\n") { "Line $it of what was found; look again." })
            val got = back(i)
            assertWhole(i, got)
            assertEquals((i.commentLines() + "Imported from file.svx").joinToString("\n"), got.info.comment)
        }
    }

    @Test
    fun whatTheCommentSaysIsNeverTakenForAShot() {
        val i = info.copy(cave = "Big Cave", comment = "excluded: 1 2 3 4 5\n*eleft a.1 a.2\nno station yet: 1 2 3\nWritten by hand")
        assertWhole(i, back(i))
        // Not even when it quotes the line the app signs its files with.
        val quoted = info.copy(comment = "a\nb\nc\nd\nWritten by Sabacon 0.1. The app rewrites this\ne\nf\ng")
        assertWhole(quoted, back(quoted))
    }

    @Test
    fun theDirectionsOnTheExtendedProfileComeBack() {
        val got = back(info).shots.filter { it.isLeg && ShotFlag.EXCLUDED !in it.flags }
        assertEquals(listOf("left", "vertical", "vertical", "right"), got.map { it.extend })
        // A leg also shot from its far end gets the direction turned round there.
        val both = SvxWriter.write(info, listOf(shot("1", "2", 5.0, 10.0, 0.0, extend = "left"), shot("2", "1", 5.0, 190.0, 0.0, extend = "right")))
        assertEquals(listOf<String?>("left", "right"), SurvexImport.read(both, "f").single().shots.map { it.extend })
    }

    @Test
    fun importedAgainTheCommentDoesNotGrow() {
        val once = back(info.copy(comment = "Pushed the crawl."))
        val twice = SurvexImport.read(SvxWriter.write(once.info, shots), "file").single()
        assertEquals("Pushed the crawl.\nImported from file.svx", twice.info.comment)
    }

    @Test
    fun anotherProgramsCommentsStayComments() {
        val text = "; My cave\n; excluded: 1 2 3 4 5\n*begin a\n*data normal from to tape compass clino\n1 2 10 20 0\n; excluded: 2 3 10 20 0\n*end a\n"
        assertEquals(1, SurvexImport.read(text, "f").single().shots.size)
    }

    @Test
    fun namesThatDifferOnlyInCapitalsAreOneStationAsInSurvex() {
        val data = "*data normal from to tape compass clino\nA1 a2 10 20 0\nA2 A3 10 20 0\na1 - 2 90 0\n"
        val got = SurvexImport.read("*begin x\n$data*end x\n", "f").single()
        assertEquals(listOf("A1" to "a2", "a2" to "A3", "A1" to null), got.shots.map { it.from to it.to }, "spelled as the file first does")
        val kept = SurvexImport.read("*case preserve\n*begin x\n$data*end x\n", "f").single()
        assertEquals(listOf("A1" to "a2", "A2" to "A3", "a1" to null), kept.shots.map { it.from to it.to })
    }

    @Test
    fun aDateWithDashesIsNotJustItsYear() {
        val day = LocalDate.of(2026, 12, 21)
        for (d in listOf("2026.12.21", "2026-12-21", "2026.12.21-2026.12.24")) assertEquals(day, SurvexImport.parseDate(d), d)
        assertEquals(LocalDate.of(2026, 1, 1), SurvexImport.parseDate("2026-2027"))
        assertNull(SurvexImport.parseDate("2026-13-41"))
    }

    @Test
    fun theDetailsReadBackFromSurveySvx() {
        val i = SurveyInfo("Old Mine; \"north\"", LocalDate.of(2026, 3, 4), team = "Ana, Ben", lengthUnit = Lengths.FEET, angleUnit = "grads",
            declination = 2.5, comment = "One.\nTwo.\nThree.\nFour.\nFive.", cave = "Big Cave", sketcher = "Ben")
        assertEquals(i, SurvexImport.appDetails(SvxWriter.write(i, shots, "0.9")))
        val bare = SurveyInfo("s", LocalDate.of(2026, 3, 4))
        assertEquals(bare, SurvexImport.appDetails(SvxWriter.write(bare, emptyList())))
        assertNull(SurvexImport.appDetails("*begin a\n*data normal from to tape compass clino\n1 2 3 4 5\n*end a\n"), "another program's file")
        // Cut off or scrambled, it gives something or nothing, and never fails.
        val text = SvxWriter.write(i, shots, "0.9")
        val rnd = Random(29)
        repeat(300) {
            SurvexImport.appDetails(text.take(rnd.nextInt(text.length)))
            SurvexImport.appDetails(text.map { c -> if (rnd.nextInt(40) == 0) rnd.nextInt(32, 127).toChar() else c }.joinToString(""))
        }
    }

    @Test
    fun aCompassFileKeepsTheSurveysWholeName() {
        fun name(i: SurveyInfo) = CompassImport.read(CompassExport.write(ExportData(i, shots), "0.9"), "f").single().info.let { it.name to it.cave }
        assertEquals("Upper Passage beyond the squeeze" to "", name(info.copy(name = "Upper Passage beyond the squeeze")))
        assertEquals("Upper Passag" to "Big Cave", name(info.copy(cave = "Big Cave")), "with a cave there is only the 12-letter name")
    }
}

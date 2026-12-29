package cavesurvey.core.formats

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.importer.CompassImport
import cavesurvey.core.importer.ImportedSurvey
import cavesurvey.core.importer.SurvexImport
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The app was called Cave Survey first. Files made under either name are known as its own. */
class AppNameTest {
    private val info = SurveyInfo("Upper Passage", LocalDate.of(2026, 12, 21), team = "Sam Ortiz, Lee Park",
        cave = "Spring Hollow", sketcher = "Lee Park", comment = "Wet below station 6")

    private fun shot(id: Long, from: String, to: String?, d: Double, flags: Set<ShotFlag> = emptySet()) =
        Shot(id, Instant.EPOCH.plusSeconds(id), ShotKind.MANUAL, from, to, d, 40.0, -5.0, null, null, null, null, flags, null, false)

    private val shots = listOf(shot(1, "1", "2", 25.4), shot(2, "2", null, 4.0), shot(3, "2", "3", 31.2),
        shot(4, "3", "4", 140.0, setOf(ShotFlag.EXCLUDED)))

    /** The same file as the app made it under its first name. */
    private fun first(text: String): String {
        assertTrue("Sabacon 0.1.0" in text, text)
        return text.replace("Sabacon 0.1.0", "Cave Survey 0.1.0")
    }

    @Test
    fun newFilesCarryTheNewName() {
        val data = ExportData(info, shots)
        for (text in listOf(SvxWriter.write(info, shots, "0.1.0"), WallsExport.write(data, "0.1.0"), CompassExport.write(data, "0.1.0"))) {
            assertTrue("Sabacon 0.1.0" in text, text)
            assertFalse("Cave Survey" in text, text)
        }
    }

    @Test
    fun survexFilesFromBothNamesComeInWhole() {
        val now = SvxWriter.write(info, shots, "0.1.0")
        val imports: List<ImportedSurvey> = listOf(now, first(now)).map { SurvexImport.read(it, "Upper").single() }
        for (imp in imports) {
            assertEquals("Upper Passage", imp.info.name)
            assertEquals("Spring Hollow", imp.info.cave)
            // Only the app's own files bring back the shots it was told to leave out.
            assertEquals(4, imp.shots.size, "the excluded shot comes back")
            assertEquals(setOf(ShotFlag.EXCLUDED), imp.shots.last().flags)
        }
        assertEquals(imports[0], imports[1])
        // Any other program's file with the same data: that line is only a comment.
        val other = SurvexImport.read(now.replace("Sabacon 0.1.0", "Another Program 2"), "Upper").single()
        assertEquals(3, other.shots.size)
    }

    @Test
    fun compassFilesFromBothNamesComeInWithoutTheAppsMark() {
        val now = CompassExport.write(ExportData(info, shots), "0.1.0")
        val imports = listOf(now, first(now)).map { CompassImport.read(it, "Upper").single() }
        for (imp in imports) {
            assertEquals("Lee Park", imp.info.sketcher)
            assertEquals("Wet below station 6. Imported from Upper.dat", imp.info.comment)
        }
        assertEquals(imports[0], imports[1])
    }

    /** The app is named like the project it is used on, so a surveyor may well type the name. */
    @Test
    fun aCommentAboutTheProjectIsKept() {
        for (typed in listOf("Sabacon trip", "Sabacon trip 3, upper level", "Cave Survey weekend")) {
            val text = CompassExport.write(ExportData(info.copy(comment = typed), shots), "0.1.0")
            assertEquals("$typed. Imported from Upper.dat", CompassImport.read(text, "Upper").single().info.comment)
        }
    }
}

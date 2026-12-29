package cavesurvey.core.formats

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Edge cases and random surveys through every text export. */
class ExportEdgeTest {
    private fun shot(id: Long, from: String?, to: String?, d: Double, az: Double, inc: Double, comment: String? = null) =
        Shot(id, Instant.EPOCH.plusSeconds(id), ShotKind.SHOT, from, to, d, az, inc, null, null, null, comment, emptySet(), null, false)

    /** A bearing just under north must be written as 0, never as a full circle. */
    @Test
    fun aBearingJustUnderNorthIsNeverWrittenAs360() {
        val shots = listOf(
            shot(1, "1", "2", 5.0, 359.97, 0.0), shot(2, "1", "2", 5.0, 359.98, 0.0), shot(3, "1", "2", 5.0, 359.99, 0.0),
            shot(4, "2", "1", 5.0, 179.97, 0.0),
            shot(5, "2", null, 1.0, 359.996, 10.0),
        )
        val info = SurveyInfo("North")
        val data = ExportData(info, shots)
        val walls = WallsExport.write(data, "t")
        assertFalse(Regex("\\b360\\.0\\b").containsMatchIn(walls), walls)
        val compass = CompassExport.write(data, "t")
        assertFalse(Regex("\\b360\\.00\\b").containsMatchIn(compass), compass)
        val csv = CsvExport.write(info, shots)
        assertFalse(Regex("\\b360\\.00\\b").containsMatchIn(csv), csv)
    }

    /** A tiny CSV reader: quoted cells, doubled quotes, and line breaks inside quotes. */
    private fun readCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row += cell.toString(); cell.clear() }
                !quoted && c == '\r' && i + 1 < text.length && text[i + 1] == '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = ArrayList(); i++ }
                else -> cell.append(c)
            }
            i++
        }
        return rows
    }

    @Test
    fun csvCellsSurviveAnyComment() {
        val r = Random(8)
        val nasty = listOf("a,b", "say \"hi\"", "two\nlines", "=SUM(A1)", "+1", "-x", "@me", "\tTab", "-5", "plain", "\r\n", "")
        val shots = (1..300L).map { shot(it, "$it", if (it % 3 == 0L) null else "${it + 1}", 1.0, 10.0, 0.0, nasty.random(r)) }
        val rows = readCsv(CsvExport.write(SurveyInfo("csv"), shots))
        assertEquals(301, rows.size)
        assertTrue(rows.all { it.size == 11 }, "a row with the wrong number of cells")
        for ((k, row) in rows.drop(1).withIndex()) {
            val want = shots[k].comment!!
            val got = row[8]
            // Formula starters get a quote in front, so a spreadsheet shows them as text.
            assertEquals(if (want.isNotEmpty() && (want[0] in "=+@" || (want.startsWith("-") && want.toDoubleOrNull() == null))) "'$want" else want, got)
        }
    }

    @Test
    fun oddStationNamesStayApartInEveryFormat() {
        val names = listOf("1", "1.", "1 ", " 1", "1_", "1-1", "1.1", "a/b", "a:b", "a;b", "a,b", "a#b", "洞", "x".repeat(40), "x".repeat(41), "*", "-", "<A>")
        val shots = names.mapIndexed { i, n -> shot(i + 1L, n, names[(i + 1) % names.size] + "z", 2.0, 30.0 * i % 360, 0.0) }
        val info = SurveyInfo("names")
        val data = ExportData(info, shots)
        val survex = SvxWriter.build(info, shots)
        assertEquals(survex.stationNames.size, survex.stationNames.values.toSet().size)
        assertTrue(survex.stationNames.keys.all { Regex("[A-Za-z0-9_-]+").matches(it) && it != "-" }, survex.stationNames.keys.toString())
        val walls = WallsExport.write(data, "t")
        val legLines = walls.lines().filter { it.isNotEmpty() && !it.startsWith(";") && !it.startsWith("#") && "\t<" !in it }
        for (l in legLines) {
            val (a, b) = l.split('\t')
            assertTrue(a.length <= 8 && b.length <= 8 && a.none { it in ":;,# " } && b.none { it in ":;,# " }, l)
        }
        val compass = CompassExport.write(data, "t")
        assertTrue(compass.isNotEmpty())
    }

    @Test
    fun extremeNumbersAndNumbersThatAreNotExportCleanly() {
        val shots = listOf(shot(1, "1", "2", 0.0, 0.0, -90.0), shot(2, "2", "3", 99_999.0, 720.0, 90.0),
            shot(3, "3", "4", 1e-9, -45.0, 0.0), shot(4, "4", null, 5.0, Double.NaN, 0.0), shot(5, "4", "5", Double.POSITIVE_INFINITY, 1.0, 1.0))
        for (unit in listOf("metres", "feet")) for (angle in listOf("degrees", "grads")) {
            val info = SurveyInfo("x", lengthUnit = unit, angleUnit = angle)
            val data = ExportData(info, shots)
            for (text in listOf(WallsExport.write(data, "t"), CompassExport.write(data, "t"), CsvExport.write(info, shots), SvxWriter.write(info, shots))) {
                assertFalse("NaN" in text || "Infinity" in text, "$unit $angle: $text")
            }
        }
    }
}

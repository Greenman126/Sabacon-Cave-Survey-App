package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.CompassExport
import cavesurvey.core.formats.ExportData
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Compass files in each layout Compass has written since the 1980s. The caves are made up; the
 * layouts are those of its published file format and of files from 1985 to 2026.
 */
class CompassLayoutsTest {
    private val oldHeading = "    FROM      TO   LENGTH  BEARING      DIP     LEFT       UP     DOWN    RIGHT"
    private val heading = "    FROM       TO   LENGTH  BEARING      INC     LEFT       UP     DOWN    RIGHT   FLAGS  COMMENTS"
    private val backHeading = "        FROM           TO   LENGTH  BEARING      INC     LEFT       UP     DOWN    RIGHT     AZM2     INC2   FLAGS  COMMENTS"
    private val none = "-9.90 -9.90 -9.90 -9.90"

    private fun file(header: String, vararg rows: String, columns: String = heading, date: String = "7 10 1995", cave: String = "TEST CAVE", name: String = "A") =
        (listOf(cave, "SURVEY NAME: $name", "SURVEY DATE: $date", "SURVEY TEAM: ", "Ann Bee", header, "", columns, "") + rows + "\u000c").joinToString("\r\n", postfix = "\r\n")

    private fun readAll(text: String, fileName: String = "a.dat") = SurveyImport.read(fileName, text.toByteArray(charset("windows-1252"))).surveys
    private fun read(text: String, fileName: String = "a.dat") = readAll(text, fileName).single()

    private fun ImportedSurvey.legs() = shots.filter { it.isLeg }.map { "${it.from} ${it.to} ${num(it.distance)} ${num(it.azimuth)} ${num(it.clino)}" + (it.comment?.let { c -> " $c" } ?: "") }
    private fun num(v: Double) = "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')
    private fun ImportedSurvey.says(start: String) = notes.any { it.startsWith(start) }
    private fun assertSays(s: ImportedSurvey, start: String) = assertTrue(s.says(start), "\"$start\" isn't in ${s.notes}")

    /** The same two shots, one with a comment that starts with numbers, as every version wrote them. */
    @Test
    fun everyLayoutGivesTheSameShots() {
        val rows = arrayOf(
            "      A1       A2    12.00   135.00     5.00    -9.90    -9.90    -9.90    -9.90  12 40 ft drops here",
            "      A2       A3    41.20    46.00     2.00    -9.90    -9.90    -9.90    -9.90")
        val withBack = arrayOf(
            "          A1           A2    12.00   135.00     5.00    -9.90    -9.90    -9.90    -9.90   315.00    -5.00  12 40 ft drops here",
            "          A2           A3    41.20    46.00     2.00    -9.90    -9.90    -9.90    -9.90  -999.00  -999.00")
        val plain = listOf("A1 A2 12 135 5 12 40 ft drops here", "A2 A3 41.2 46 2")
        val both = listOf("A1 A2 12 135 5 12 40 ft drops here", "A2 A1 12 315 -5", "A2 A3 41.2 46 2")
        val corrections = "  CORRECTIONS:  0.00 0.00 0.00"

        assertEquals(plain, read(file("DECLINATION:     0.00000", *rows, columns = oldHeading, date = "2 17 85")).legs(), "no FORMAT, 1980s")
        assertEquals(plain, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLAD", *rows)).legs(), "11 letters")
        assertEquals(plain, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLADN", *rows)).legs(), "12 letters")
        assertEquals(both, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLADB$corrections", *withBack, columns = backHeading)).legs(), "12 letters, backsights")
        assertEquals(plain, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLADNF$corrections  CORRECTIONS2:  0.00 0.00", *rows)).legs(), "13 letters")
        assertEquals(both, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLADBT$corrections  CORRECTIONS2:  0.00 0.00", *withBack, columns = backHeading)).legs(), "13 letters, backsights")
        for (letter in "BC") assertEquals(both, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLAaDd${letter}F$corrections  CORRECTIONS2:  0.00 0.00  DISCOVERY: 7 10 1995  PREFIX:  ",
            *withBack, columns = backHeading)).legs(), "15 letters, backsights")
        assertEquals(plain, read(file("DECLINATION:    0.00  FORMAT: DDDDLRUDLAaDdNT$corrections  CORRECTIONS2:  0.00 0.00", *rows)).legs(), "15 letters")
    }

    /** What the header doesn't say is assumed, and said; a new file needs no such note. */
    @Test
    fun assumptionsAreSaidAndOnlyThose() {
        val row = "A1 A2 12.00 135.00 5.00 1.00 2.00 3.00 4.00"
        val oldest = read(file("DECLINATION:     0.00000", row, columns = oldHeading, date = "2 17 85"))
        assertEquals(LocalDate.of(1985, 2, 17), oldest.info.date)
        assertEquals(Lengths.FEET, oldest.info.lengthUnit)
        assertNull(oldest.info.declination)
        assertTrue(oldest.notes[0].startsWith("It has no FORMAT line"), oldest.notes.toString())
        assertTrue(oldest.notes[0].endsWith("read as feet, with no backsights."), oldest.notes.toString())
        assertTrue(oldest.notes[1].startsWith("Old Compass files don't say which end"), oldest.notes.toString())

        for (format in listOf("DMMDLRUDLAD", "DMMDLRUDLADN")) {
            val s = read(file("DECLINATION:    1.50  FORMAT: $format", row))
            assertEquals(Lengths.METRES, s.info.lengthUnit)
            assertEquals(1.5, s.info.declination)
            assertEquals(listOf("Old Compass files don't", "Passage sizes (LRUD) at 1"), s.notes.map { it.take(if (it.startsWith("Old")) 23 else 25) })
            assertEquals(4, s.shots.count { it.from == "A1" && it.to == null }, "at the From station")
        }
        for (format in listOf("DDDDLRUDLADNF", "DDDDLRUDLAaDdNF")) assertEquals(1, read(file("DECLINATION: 0.00  FORMAT: $format", row)).notes.size)
        for (format in listOf("DDDDLRUDLADNT", "DDDDLRUDLAaDdNT")) {
            val s = read(file("DECLINATION: 0.00  FORMAT: $format", row))
            assertEquals(1, s.notes.size)
            assertEquals(setOf("A2"), s.shots.filter { !it.isLeg }.map { it.from }.toSet(), "at the To station")
        }
        // No sizes, nothing to assume.
        assertEquals(emptyList(), read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADN", "A1 A2 12.00 135.00 5.00 $none")).notes)

        // The app's own files say everything.
        val shots = listOf(Shot(1, Instant.EPOCH, ShotKind.MANUAL, "1", "2", 20.0, 40.0, -5.0, null, null, null, "12 5 ft pit", emptySet(), null, false))
        val own = read(CompassExport.write(ExportData(SurveyInfo("Own", LocalDate.of(2024, 3, 9)), shots), "1.0"))
        assertEquals(emptyList(), own.notes)
        assertEquals("12 5 ft pit", own.shots.single().comment)
    }

    /** A FORMAT of a length Compass never wrote: the column headings say whether there are backsights. */
    @Test
    fun otherProgramsFormatLines() {
        val back = "A1 A2 12.00 135.00 5.00 $none 315.00 -5.00 wet"
        for (format in listOf("DDDDLRUDLADaoeuaeouB", "DDDDLRUDLADBFX", "DDDD")) {
            val named = read(file("DECLINATION: 0.00  FORMAT: $format", back, columns = backHeading))
            assertEquals(listOf("A1 A2 12 135 5 wet", "A2 A1 12 315 -5"), named.legs(), format)
            assertSays(named, "Its FORMAT line has ${format.length} letters, and Compass writes 11, 12, 13 or 15. It was read with backsights")
            val not = read(file("DECLINATION: 0.00  FORMAT: $format", back))
            assertEquals(listOf("A1 A2 12 135 5 315.00 -5.00 wet"), not.legs(), format)
            assertSays(not, "Its FORMAT line has ${format.length} letters, and Compass writes 11, 12, 13 or 15. It was read with no backsights")
        }
        assertEquals(2, read(file("DECLINATION: 0.00", back, columns = backHeading)).legs().size)
        // FORMAT decides where Compass knows its length, but the numbers aren't dropped unsaid.
        val odd = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADN", back, columns = backHeading))
        assertEquals(listOf("A1 A2 12 135 5 315.00 -5.00 wet"), odd.legs())
        assertSays(odd, "The headings name backsights but FORMAT says there are none, so the numbers in their place on 1 shot")
    }

    @Test
    fun yearsWithTwoDigits() {
        val today = LocalDate.of(2026, 12, 29)
        fun year(s: String, on: LocalDate = today) = CompassImport.parseDate("7 10 $s", on)?.year
        assertEquals(listOf(1985, 1999, 2000, 2024, 2026, 1927, 1949, 1992, 2024), listOf("85", "99", "00", "24", "26", "27", "49", "1992", "2024").map { year(it) })
        assertEquals(2031, year("31", LocalDate.of(2031, 1, 1)))
        assertEquals(2024, year("24", LocalDate.of(2015, 1, 1)), "a tablet whose clock is years behind")
        assertNull(year("100"))

        val row = "A1 A2 12.00 135.00 5.00 $none"
        fun notes(date: String) = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADN", row, date = date)).notes
        assertEquals(listOf("The year is written with two digits and was read as 2024."), notes("7 10 24  COMMENT:"))
        assertEquals(emptyList(), notes("7 10 85"), "it can only be 1985")
        assertEquals(emptyList(), notes("7 10 2024"))
        // What Compass stores when no date was entered.
        assertEquals(listOf("The survey gives no date, so today's date was used."), notes("1 1 1901"))
    }

    /** Two surveys that both have an A1 don't share it when their prefixes differ. */
    @Test
    fun prefixesKeepSurveysApart() {
        fun f(prefix: String) = file("DECLINATION: 0.00  FORMAT: DDDDLRUDLAaDdNF  CORRECTIONS: 0.00 0.00 0.00  CORRECTIONS2: 0.00 0.00  DISCOVERY: 1 1 1900  $prefix",
            "A1 A2 12.00 135.00 5.00 1.00 1.00 1.00 1.00", "A2 |A3 10.00 90.00 0.00 $none", "A2 S|A1 10.00 90.00 0.00 $none")
        val (n, s, no) = readAll(f("PREFIX: N") + f("PREFIX: S") + f("PREFIX: "))
        assertEquals(listOf("N|A1" to "N|A2", "N|A2" to "A3", "N|A2" to "S|A1"), n.shots.filter { it.isLeg }.map { it.from to it.to })
        assertEquals(setOf("N|A1"), n.shots.filter { !it.isLeg }.map { it.from }.toSet())
        assertSays(n, "Station names start with the survey's prefix, as in Compass: N|A1.")
        assertEquals("S|A1", s.shots[0].from)
        assertEquals("A1", no.shots[0].from)
        assertEquals(1, no.notes.size, no.notes.toString())
    }

    @Test
    fun namesStartingWithABracketAreSplays() {
        val s = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLAaDdNF  PREFIX: N", "A1 A2 12.00 135.00 5.00 $none",
            "A2 )1 3.00 20.00 0.00 $none wall", "A2 ) 4.00 30.00 0.00 $none", ")x A1 5.00 40.00 10.00 $none"))
        assertEquals(listOf("N|A1" to "N|A2", "N|A2" to null, "N|A2" to null, "N|A1" to null), s.shots.map { it.from to it.to })
        assertEquals("wall", s.shots[1].comment)
        assertEquals(220.0, s.shots[3].azimuth, 1e-9)
        assertEquals(-10.0, s.shots[3].clino, 1e-9)
    }

    /** Damage that old files show: no cave name, no team line, no form feed, a DOS end mark in the middle. */
    @Test
    fun headersWithLinesMissing() {
        val row = "A1 A2 12.00 135.00 5.00 $none"
        val noCave = read(file("DECLINATION: 2.00  FORMAT: DMMDLRUDLAD", row, cave = "", name = "Upper"))
        assertEquals("Upper" to "", noCave.info.name to noCave.info.cave)
        assertEquals("a", read(file("DECLINATION: 2.00  FORMAT: DMMDLRUDLAD", row, cave = "", name = "???")).info.name, "named by the file")
        val noTeam = read(file("DECLINATION: 2.00  FORMAT: DMMDLRUDLAD", row).replace("Ann Bee\r\n", ""))
        assertEquals(listOf("", 2.0, Lengths.METRES), noTeam.info.let { listOf(it.team, it.declination, it.lengthUnit) })
        val noHeading = read(file("DECLINATION: 2.00  FORMAT: DMMDLRUDLAD", row, columns = ""))
        assertEquals(1, noHeading.legs().size)

        val a = file("DECLINATION: 1.00  FORMAT: DDDDLRUDLAD", row)
        val b = file("DECLINATION: 2.00  FORMAT: DDDDLRUDLAD", row, "A2 A3 9.00 10.00 0.00 $none", cave = "OTHER CAVE", name = "B")
        for (joined in listOf(a + b, a.replace("\u000c\r\n", "") + b, a + "\u001a" + b + "\u001a")) {
            val both = readAll(joined)
            assertEquals(listOf(Triple("A", "TEST CAVE", 1.0), Triple("B", "OTHER CAVE", 2.0)), both.map { Triple(it.info.name, it.info.cave, it.info.declination) })
            assertEquals(listOf(1, 2), both.map { it.legs().size })
            assertEquals(emptyList(), both.flatMap { it.notes })
        }
        val empty = readAll(a + file("DECLINATION: 0.00", name = "Nothing"))
        assertSays(empty.single(), "A survey in this file with no shots was left out: Nothing.")
    }

    /** A shot lies where Compass puts it when one of its readings is missing. */
    @Test
    fun missingReadings() {
        val s = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADBF  CORRECTIONS: 1.00 0.00 0.00", columns = backHeading, rows = arrayOf(
            "A1 A2 10.00 30.00 5.00 $none 210.00 -999.00",
            "A2 A3 10.00 40.00 -999.00 $none 220.00 -7.00",
            "A3 A4 10.00 50.00 -999.00 $none -999.00 8.00",
            "A4 A5 10.00 -999.00 -999.00 $none 240.00 9.00",
            "A5 A6 10.00 -999.00 90.00 $none 0.00 -999.00",
            "A6 A7 10.00 999.00 -90.00 $none 999.00 90.00",
            "A7 A8 10.00 60.00 -999.00 $none -999.00 -999.00",
            "A8 A9 10.00 -999.00 3.00 $none -999.00 -999.00")))
        assertEquals(listOf("A1 A2 10 31 5", "A2 A1 10 211 -5", "A2 A3 10 41 7", "A3 A2 10 221 -7", "A3 A4 10 51 -8", "A5 A4 10 241 9",
            "A5 A6 10 0 90", "A6 A7 10 0 -90", "A7 A6 10 180 90", "A7 A8 10 61 0"), s.legs())
        assertSays(s, "3 shots lacked a reading at one end")
        assertSays(s, "1 shot with no inclination came in as level: A7 to A8.")
        assertSays(s, "1 shot with no bearing was skipped: A8 to A9.")
    }

    @Test
    fun negativeLengthsTurnTheShotRound() {
        val s = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADBF", "A1 A2 -10.00 30.00 5.00 $none 210.00 -5.00", columns = backHeading))
        assertEquals(listOf("A1 A2 10 210 -5", "A2 A1 10 30 5"), s.legs())
        assertSays(s, "1 shot with a negative length was turned round")
    }

    @Test
    fun zeroPassageSizesDontHideRealOnes() {
        val s = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADNF",
            "A1 A2 10.00 30.00 5.00 1.00 2.00 3.00 4.00",
            "A2 B1 5.00 80.00 0.00 0.00 0.00 0.00 0.00 side lead",
            "A2 A3 10.00 40.00 5.00 5.00 6.00 7.00 8.00",
            "A2 C1 5.00 90.00 0.00 9.00 9.00 9.00 9.00"))
        assertEquals(setOf(5.0, 6.0, 7.0, 8.0), s.shots.filter { it.from == "A2" && it.to == null }.map { it.distance }.toSet())
        assertSays(s, "Passage sizes were noted more than once at 1 station, and the first were kept.")
    }

    @Test
    fun nothingIsLeftOutUnsaid() {
        val s = read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADNF  CORRECTIONS: 0.00 0.00 0.00 CORRECTIONS2: 0.00 0.00  DISCOVERY: 12 17 1975",
            "A1 A2 10.00 30.00 5.00 $none #|CQ# tight",
            "A2 A3 10.00 40.00 5.00 $none #|L no closing mark, see #5",
            "A3 A3 0.00 0.00 0.00 1.00 1.00 1.00 1.00 big room",
            "A3 A3 7.00 10.00 0.00 $none",
            "A3 A4 ten 10.00 0.00 $none", "A3 A5"))
        assertEquals(listOf("A1 A2 10 30 5 tight", "A2 A3 10 40 5 no closing mark, see #5"), s.legs())
        assertEquals(setOf(ShotFlag.DUPLICATE), s.shots[1].flags)
        for (start in listOf("The date of discovery, 12 17 1975,", "Comments on lines with only passage sizes were left out: A3 (big room).", "1 shot from a station to itself was left out: A3.",
            "2 lines that aren't shots were skipped, the first: A3 A4 ten", "1 shot that Compass holds still", "Flags the app doesn't know were left out: Q.")) assertSays(s, start)
    }

    @Test
    fun correctionsAreAppliedOnceAndReadWithCommas() {
        val text = file("DECLINATION:    2,50  FORMAT: DDDDLRUDLADN  CORRECTIONS:  1,00 -2,00 0,50", "A1 A2 10,00 30,00 5,00 -9,90 -9,90 -9,90 -9,90")
        val s = read(text)
        assertEquals(listOf("A1 A2 10.5 31 3"), s.legs())
        assertEquals(2.5, s.info.declination)
        // Compass's loop-closed copy already has them in its readings.
        assertEquals(listOf("A1 A2 10 30 5"), read(text, "a.clp").legs())
        assertSays(read(file("DECLINATION: 0.00  FORMAT: DDDDLRUDLADN  CORRECTIONS: 1.00", "A1 A2 10.00 30.00 5.00 $none")), "CORRECTIONS holds 1 of its 3 numbers")
    }
}

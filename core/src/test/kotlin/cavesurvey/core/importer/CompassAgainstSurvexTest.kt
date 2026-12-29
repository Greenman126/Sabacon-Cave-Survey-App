package cavesurvey.core.importer

import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.survex.Cavern
import cavesurvey.core.survex.Img3d
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Survex reads Compass files by itself, so its cavern can check the import: a made-up cave in each
 * layout Compass has written has to have every station in the same place both ways.
 */
class CompassAgainstSurvexTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "build/cavern-host/cavern")
    private val lib = File(System.getProperty("survex.lib") ?: "../survex/assets/survex")

    private val corrections = "  CORRECTIONS:  1.50 -0.50 0.25"
    private val plain = listOf("", "", "", " #|P#", " 12 40 numbers first", " #|L# seen before")
    private val back = listOf("  211.00    -5.00", "  -999.00  -999.00", "  260.00   -30.00", "  -999.00     1.00 #|P#", "  101.00  -999.00", "  -999.00  -999.00 #|L#")

    /** No loop, so that every difference is one of reading. */
    private fun file(header: String, ends: List<String>, heading: String): String {
        val shots = listOf("A1 A2 40.00 30.00 5.50", "A2 A3 25.50 -999.00 -90.00", "A3 A4 31.20 80.00 30.00", "A4 A5 28.00 170.00 -1.00", "A5 A6 45.10 280.00 -12.00", "A6 A7 16.00 10.00 3.00")
        return (listOf("TEST CAVE", "SURVEY NAME: A", "SURVEY DATE: 7 10 95", "SURVEY TEAM:", "Ann Bee", header, "", heading, "") +
            shots.zip(ends) { s, e -> "$s 1.00 2.00 3.00 4.00$e" } + "\u000c").joinToString("\r\n", postfix = "\r\n")
    }

    @Test
    fun everyLayoutPutsTheStationsWhereSurvexDoes() {
        assumeTrue(exe.canExecute(), "cavern not built for this computer: ${exe.path}")
        val old = "FROM TO LENGTH BEARING DIP LEFT UP DOWN RIGHT"
        val new = "FROM TO LENGTH BEARING INC LEFT UP DOWN RIGHT AZM2 INC2 FLAGS COMMENTS"
        val files = mapOf(
            "no FORMAT" to file("DECLINATION: 3.00", plain, old),
            "11 letters" to file("DECLINATION: 3.00  FORMAT: DDDDLRUDLAD", plain, old),
            "12 letters" to file("DECLINATION: 3.00  FORMAT: DDDDLRUDLADN$corrections", plain, old),
            "12 letters, backsights" to file("DECLINATION: 3.00  FORMAT: DDDDLRUDLADB$corrections", back, new),
            "13 letters" to file("DECLINATION: 3.00  FORMAT: DMMDLRUDLADNT$corrections CORRECTIONS2: 0.75 0.25", plain, old),
            "13 letters, backsights" to file("DECLINATION: 3.00  FORMAT: DMMDLRUDLADBF$corrections CORRECTIONS2: 0.75 0.25", back, new),
            "15 letters" to file("DECLINATION: 3.00  FORMAT: DDDDLRUDLAaDdNF$corrections CORRECTIONS2: 0.75 0.25  DISCOVERY: 7 10 1995", plain, old),
            "15 letters, backsights" to file("DECLINATION: 3.00  FORMAT: DDDDLRUDLAaDdCT$corrections CORRECTIONS2: 0.75 0.25  DISCOVERY: 7 10 1995", back, new),
        )
        for ((layout, text) in files) {
            val theirs = survexReading(text, layout)
            val s = SurveyImport.read("a.dat", text.toByteArray()).surveys.single()
            val shots = s.shots.mapIndexed { i, x -> Shot(i + 1L, Instant.EPOCH, ShotKind.MANUAL, x.from, x.to, x.distance, x.azimuth, x.clino,
                null, null, null, x.comment, x.flags, x.extend, false) }
            val ours = Cavern(exe, lib, Files.createTempDirectory("ours").toFile()).process(s.info, shots).stations
            assertEquals((1..7).map { "A$it" }.toSet(), ours.keys, layout)
            assertEquals(ours.keys, theirs.keys, layout)
            for (name in ours.keys) {
                val p = ours.from("A1").getValue(name)
                val q = theirs.from("A1").getValue(name)
                val miss = listOf(p.x - q.x, p.y - q.y, p.z - q.z).maxOf { abs(it) }
                assertTrue(miss < 0.05, "$layout: $name at $p, and Survex puts it at $q")
            }
        }
    }

    private fun Map<String, Img3d.Point>.from(station: String) = getValue(station).let { o -> mapValues { (_, p) -> Img3d.Point(p.x - o.x, p.y - o.y, p.z - o.z) } }

    private fun survexReading(text: String, layout: String): Map<String, Img3d.Point> {
        val work = Files.createTempDirectory("theirs").toFile()
        File(work, "a.dat").writeText(text)
        val proc = ProcessBuilder(exe.path, "a.dat").directory(work).redirectErrorStream(true)
            .apply { environment()["SURVEXLIB"] = lib.absolutePath }.start()
        val log = proc.inputStream.bufferedReader().readText()
        assertTrue(proc.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, proc.exitValue(), "cavern failed on $layout:\n$log")
        return Img3d.read(File(work, "a.3d").readBytes()).stations.filter { it.label.isNotEmpty() }.associate { it.label to it.at }
    }
}

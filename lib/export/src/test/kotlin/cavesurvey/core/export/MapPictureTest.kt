package cavesurvey.core.export

import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.store.SurveyFolder
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MapPictureTest {
    /** Paints with Java's own graphics, as the app does with Android's. */
    private class Awt(image: BufferedImage) : PicturePainter {
        val g = image.createGraphics().apply { setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON) }
        val words = ArrayList<Pair<String, ClosedFloatingPointRange<Double>>>()
        private fun shape(p: Path2) = Path2D.Double().apply { for (s in p.segs) when (s) {
            is Seg.MoveTo -> moveTo(s.p.x, s.p.y); is Seg.LineTo -> lineTo(s.p.x, s.p.y)
            is Seg.CubicTo -> curveTo(s.c1.x, s.c1.y, s.c2.x, s.c2.y, s.p.x, s.p.y); Seg.Close -> closePath() } }
        override fun fill(path: Path2, argb: Int) { g.color = Color(argb, true); g.fill(shape(path)) }
        override fun line(path: Path2, argb: Int, width: Double, dash: DoubleArray?) {
            g.color = Color(argb, true)
            g.stroke = BasicStroke(width.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, dash?.takeIf { it.size >= 2 }?.let { d -> FloatArray(d.size) { d[it].toFloat() } }, 0f)
            g.draw(shape(path))
        }
        private fun font(size: Double, bold: Boolean) = Font(Font.SANS_SERIF, if (bold) Font.BOLD else Font.PLAIN, 1).deriveFont(size.toFloat())
        override fun width(text: String, size: Double, bold: Boolean) = g.getFontMetrics(font(size, bold)).stringWidth(text).toDouble()
        override fun text(text: String, at: P2, size: Double, argb: Int, side: Int, bold: Boolean, angle: Double) {
            g.color = Color(argb, true); g.font = font(size, bold)
            val w = width(text, size, bold); val x = at.x - w * (side + 1) / 2
            words += text to x..x + w
            g.drawString(text, x.toFloat(), (at.y + size * 0.35).toFloat())
        }
    }

    private var said = ArrayList<Pair<String, ClosedFloatingPointRange<Double>>>()
    private val maker = PictureMaker { p ->
        val image = BufferedImage(p.width, p.height, BufferedImage.TYPE_INT_RGB)
        val a = Awt(image); p.paint(a); said = a.words
        ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
    private fun read(b: ByteArray) = ImageIO.read(ByteArrayInputStream(b))

    private fun survey(unit: String = "feet"): SurveyFolder {
        val s = SurveyFolder.create(File(Files.createTempDirectory("map").toFile(), "S"), SurveyInfo("Upper Series (north)", LocalDate.parse("2026-12-29"), team = "Ana, Ben", cave = "Test Cave", lengthUnit = unit))
        for ((i, leg) in listOf(Triple(22.4, 48.0, -3.0), Triple(31.0, 71.0, -6.0), Triple(18.7, 104.0, 2.0), Triple(24.1, 118.0, -21.0)).withIndex()) {
            s.record(ShotKind.MANUAL, leg.first, leg.second, leg.third, from = "${i + 1}", to = "${i + 2}")
            for (a in listOf(90.0, 270.0)) s.record(ShotKind.SCAN, 5.0, leg.second + a - if (leg.second + a >= 360) 360 else 0, 0.0, from = "${i + 1}")
        }
        return s
    }
    private fun SurveyFolder.draw(): SurveyFolder = apply {
        val st = SketchStore.open(folder, SketchView.PLAN)
        st.commit(listOf(SketchOp.Add(LineItem(st.newId(), "wall", Ink(2.0), listOf(P2(0.0, 2.0), P2(6.0, -3.0), P2(14.0, -8.0)).map { Node(it) })),
            SketchOp.Add(PointItem(st.newId(), "label", Ink(2.0), Node(P2(8.0, -1.0)), text = "Big room"))))
    }
    private fun plan(s: SurveyFolder) = SketchDrawing.load(s.folder, SketchView.PLAN, s.info, s.shots, null)!!

    @Test
    fun aSheetHasTheDrawingItsNameAndAScaleBarThatIsTrue() {
        val s = survey().draw(); val p = MapPicture.page(plan(s), s.info, "9.9")
        val image = read(maker.png(p).also { File("build/page.png").writeBytes(it) })
        assertEquals(p.width to p.height, image.width to image.height)
        assertTrue(max(p.width, p.height) in 1000..MapPicture.MOST, "${p.width} by ${p.height}")
        for (w in listOf("Upper Series (north) · Plan", "2026-12-29 · Test Cave · Ana, Ben", "Made with Sabacon 9.9", "Big room", "1", "5", "N", "0")) assertTrue(said.any { it.first == w }, "$w in ${said.map { it.first }}")
        // Nothing written runs off the sheet or into the scale bar.
        for ((w, x) in said) assertTrue(x.start >= 0 && x.endInclusive <= p.width, "$w at $x of ${p.width}")
        val north = said.first { it.first == "N" }.second
        for (t in listOf("Upper Series (north) · Plan", "2026-12-29 · Test Cave · Ana, Ben")) assertTrue(said.first { it.first == t }.second.endInclusive < north.start, "$t ${said.first { it.first == t }.second}, north $north")
        // The wall is black where it was drawn, and a corner of the sheet is white.
        val at = p.toPixel(P2(6.0, -3.0)); assertTrue(Color(image.getRGB(at.x.toInt(), at.y.toInt())).let { it.red + it.green + it.blue } < 250)
        assertEquals(Color.WHITE, Color(image.getRGB(2, 2)))
        // The bar's length: from its 0 to its label, in the survey's unit.
        val bar = said.last { it.first.endsWith(" ft") }; val zero = said.last { it.first == "0" }
        fun middle(r: ClosedFloatingPointRange<Double>) = (r.start + r.endInclusive) / 2
        assertEquals(bar.first.removeSuffix(" ft").toDouble() * 0.3048 * p.scale, middle(bar.second) - middle(zero.second), 0.5)
    }

    @Test
    fun withNothingDrawnTheCentrelineIsThePicture() {
        val s = survey("metres"); val out = SurveyExport.writeAll(s.folder, listOf(ExportFormat.PICTURE, ExportFormat.THERION), s.info, s.shots, "t",
            maps = listOf(SketchView.PLAN, SketchView.PROFILE).mapNotNull { SketchDrawing.bare(s.folder, it, s.info, s.shots, null) }, pictures = maker)
        assertEquals(listOf("Upper Series (north) 2026-12-29 plan.png", "Upper Series (north) 2026-12-29 profile.png", "Upper_Series_(north)_2026-12-29_plan.th2",
            "Upper_Series_(north)_2026-12-29_plan_trace.png", "Upper_Series_(north)_2026-12-29_profile.th2", "Upper_Series_(north)_2026-12-29_profile_trace.png"), out.map { it.name })
        assertTrue(out.all { it.length() > 300 })
        val empty = SurveyFolder.create(File(Files.createTempDirectory("map").toFile(), "E"), s.info)
        assertEquals(null, SketchDrawing.bare(empty.folder, SketchView.PLAN, empty.info, empty.shots, null))
        assertFailsWith<IllegalArgumentException> { SurveyExport.sketchFiles(ExportFormat.PICTURE, s.info, listOf(plan(survey().draw())), "t") }
    }

    @Test
    fun picturesStayASizeAPhoneCanOpen() {
        for (far in listOf(0.5, 40.0, 900.0, 60_000.0)) {
            val s = SurveyFolder.create(File(Files.createTempDirectory("map").toFile(), "S"), SurveyInfo("S", LocalDate.parse("2026-12-29")))
            s.record(ShotKind.MANUAL, far, 80.0, 5.0, from = "1", to = "2")
            val d = SketchDrawing.bare(s.folder, SketchView.PLAN, s.info, s.shots, null)!!
            for (p in listOf(MapPicture.page(d, s.info, "t"), MapPicture.trace(d))) assertTrue(p.width in 1..4100 && p.height in 1..4100 && max(p.width, p.height) >= 1000, "$far m: ${p.width} by ${p.height}")
        }
    }

    @Test
    fun stationsInTheTherionFileLieOnThePictureAndAtTheRightScale() {
        val s = survey().draw(); val d = plan(s); val p = MapPicture.trace(d)
        val t = Th2Export.write(p, "x_trace.png", s.info, "9.9")
        assertTrue("##XTHERION## xth_me_image_insert {0.0 1 1.0} {${p.height}.0 {}} x_trace.png 0 {}\n" in t, t)
        assertTrue("\nscrap Upper_Series_north-plan-1 -projection plan -scale [" in t, t)
        val points = Regex("""point (\S+) (\S+) station -name (\S+)""").findAll(t).associate { it.groupValues[3] to P2(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        assertEquals(setOf("1", "2", "3", "4", "5"), points.keys)
        // The scale line gives two places on the drawing and the same two in the cave; every station follows from them.
        val c = Regex("""-scale \[(.*) m]""").find(t)!!.groupValues[1].split(" ").map { it.toDouble() }
        val k = (c[6] - c[4]) / (c[2] - c[0])
        for ((name, at) in d.centreline.stations) {
            val q = points.getValue(name)
            assertEquals(at.x, c[4] + (q.x - c[0]) * k, 0.01); assertEquals(-at.y, c[5] + (q.y - c[1]) * k, 0.01)
            val px = p.toPixel(at); assertTrue(abs(px.x - q.x) < 0.01 && abs(p.height - px.y - q.y) < 0.01)
        }
        assertEquals(listOf("4", "A.1", "main_12", "a_b", "_x"), listOf("4", "A.1", "main 12", "a?b", ".x").map { Th2Export.station(it) })
        assertEquals("[elevation 45.2]", Regex("projection (\\[.*?])").find(Th2Export.write(MapPicture.trace(SketchDrawing(SketchView.PROJECTED, emptyList(), d.centreline, 240, "feet", facing = 45.2)), "x.png", s.info, "t"))!!.groupValues[1])
    }

    /** Therion itself reads the files, where it is installed: each view fitted to the same survey, with no more than rounding between them. */
    @Test
    fun therionReadsThem() {
        val exe = System.getenv("PATH").split(':').map { File(it, "therion") }.firstOrNull { it.canExecute() } ?: return println("no therion here")
        val s = survey("metres").draw()
        val maps = SketchView.entries.mapNotNull { SketchDrawing.bare(s.folder, it, s.info, s.shots, null) }
        val dir = Files.createTempDirectory("th").toFile()
        val files = SurveyExport.sketchFiles(ExportFormat.THERION, s.info, maps, "t", maker)
        for ((name, bytes) in files) File(dir, name).writeBytes(bytes)
        val th2 = files.map { it.first }.filter { it.endsWith(".th2") }
        assertEquals(3, th2.size)
        File(dir, "s.th").writeText("survey s\ncentreline\ndata normal from to tape compass clino\n" + s.shots.filter { it.isLeg }.joinToString("\n") { "${it.from} ${it.to} ${it.distance} ${it.azimuth} ${it.clino}" } +
            "\nendcentreline\n" + th2.joinToString("\n") { "input \"$it\"" } + "\n" + th2.mapIndexed { i, f -> val id = File(dir, f).readLines().first { it.startsWith("scrap ") }.split(" ")[1]; "map m$i\n $id\nendmap" }.joinToString("\n") + "\nendsurvey\n")
        File(dir, "thconfig").writeText("source s.th\nexport database -o db.sql\n")
        val run = ProcessBuilder(exe.path, "-d", "-x").directory(dir).redirectErrorStream(true).start()
        val out = run.inputStream.bufferedReader().readText(); assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, run.exitValue(), out)
        assertTrue("error" !in out, out)
        // How much Therion had to pull each scrap about to fit its own idea of where the stations are.
        val pulled = Regex("""average distortion: ([\d.]+)%""").findAll(out).map { it.groupValues[1].toDouble() }.toList()
        assertTrue(pulled.size >= 3 && pulled.all { it < 0.2 }, "$pulled")
        println("Therion fits them within ${pulled.max()}%")
    }
}

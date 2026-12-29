package cavesurvey.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontFamily
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.export.MapPicture
import cavesurvey.core.export.SketchDrawing
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.store.SurveyFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/** The map picture as the app itself draws it, with the device's own fonts and lines. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SharedPictureTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theSheetHasInkWhereThingsWereDrawnAndNowhereElse() {
        val s = SurveyFolder.create(File(Files.createTempDirectory("picture").toFile(), "S"), SurveyInfo("Upper Series", LocalDate.parse("2026-12-29"), lengthUnit = "feet"))
        s.record(ShotKind.MANUAL, 40.0, 90.0, 0.0, from = "1", to = "2")
        val bare = SketchDrawing.bare(s.folder, SketchView.PLAN, s.info, s.shots, null)!!
        val items = listOf(LineItem(1, "wall", Ink(3.0), listOf(P2(0.0, 2.0), P2(12.0, 2.0)).map { Node(it) }), PointItem(2, "label", Ink(2.0), Node(P2(6.0, 4.0)), text = "Big room"))
        val p = MapPicture.page(SketchDrawing(SketchView.PLAN, items, bare.centreline, 240, "feet"), s.info, "t")
        var fonts: FontFamily.Resolver? = null
        compose.setContent { fonts = LocalFontFamilyResolver.current }
        compose.waitForIdle()

        // What is painted, before it becomes a file.
        val image = ImageBitmap(p.width, p.height)
        paintMap(p, image, fonts!!)
        val px: PixelMap = image.toPixelMap()
        fun dark(at: P2, round: Int = 3) = (-round..round).any { dx -> (-round..round).any { dy -> px[at.x.toInt() + dx, at.y.toInt() + dy].luminance() < 0.3f } }
        assertTrue("the wall is black on paper", dark(p.toPixel(P2(6.0, 2.0))))
        assertTrue("the words are there", dark(p.toPixel(P2(6.0, 4.0)), 25))
        assertTrue("and nothing between them", !dark(p.toPixel(P2(6.0, 3.0))))
        val foot = (p.height * 0.75).toInt() until p.height
        fun ink(x: IntRange) = foot.sumOf { y -> x.count { px[it, y].luminance() < 0.3f } }
        assertTrue("the name at the left, the scale bar at the right", ink(0 until p.width / 3) > 300 && ink(p.width * 2 / 3 until p.width) > 300)

        val file = pictureMaker(fonts!!).png(p)
        assertEquals("a PNG file", listOf(0x89, 0x50, 0x4e, 0x47), file.take(4).map { it.toInt() and 0xff })
        assertTrue(file.size > 2000)
    }
}

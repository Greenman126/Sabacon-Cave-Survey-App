package cavesurvey.app

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.Toolbar
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * The Radial sketch with a finger, a pen and a mouse, as Android sends them: whole touch events
 * with the tool, its buttons and its times, given to the app's own view. [RingWalk] says what is
 * tried, on a phone, a tablet and a laptop's window.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class RingUseTest {
    @get:Rule val compose = createComposeRule()

    @After fun classicAgain() { Field.look = Looks.CLASSIC }

    private inner class AndroidHand(private val view: View, private val d: Float, private val samsung: Boolean) : Hand {
        private var tool = Tool.FINGER
        private var at = Offset.Zero
        private var buttons = 0
        private var began = 0L
        private var now = SystemClock.uptimeMillis()

        private fun send(action: Int, points: List<Offset>, type: Int, source: Int) {
            now += 8
            compose.mainClock.advanceTimeBy(8)
            val props = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = type } }
            val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply { x = points[i].x; y = points[i].y; pressure = 1f; size = 1f } }
            val e = MotionEvent.obtain(began, now, action, points.size, props, coords, 0, buttons, 1f, 1f, 0, 0, source, 0)
            // As the app's activity passes them on.
            if (samsung && buttons == MotionEvent.BUTTON_STYLUS_PRIMARY) e.action = 211 + listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE).indexOf(action)
            val plain = plainPen(e)
            compose.runOnUiThread { view.dispatchTouchEvent(plain ?: e) }
            plain?.recycle(); e.recycle()
        }
        private fun one(action: Int) = when (tool) {
            Tool.FINGER -> send(action, listOf(at), MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN)
            Tool.PEN -> send(action, listOf(at), MotionEvent.TOOL_TYPE_STYLUS, InputDevice.SOURCE_STYLUS)
            Tool.MOUSE -> send(action, listOf(at), MotionEvent.TOOL_TYPE_MOUSE, InputDevice.SOURCE_MOUSE)
        }
        override fun down(tool: Tool, x: Float, y: Float, side: Boolean) {
            this.tool = tool; at = Offset(x * d, y * d); began = now + 8
            buttons = when (tool) {
                Tool.FINGER -> 0
                Tool.PEN -> if (side) MotionEvent.BUTTON_STYLUS_PRIMARY else 0
                Tool.MOUSE -> if (side) MotionEvent.BUTTON_SECONDARY else MotionEvent.BUTTON_PRIMARY
            }
            one(MotionEvent.ACTION_DOWN)
        }
        override fun move(x: Float, y: Float) { at = Offset(x * d, y * d); one(MotionEvent.ACTION_MOVE) }
        override fun up() { if (tool == Tool.MOUSE) buttons = 0; one(MotionEvent.ACTION_UP); buttons = 0 }
        override fun pinch(from: Pair<Offset, Offset>, to: Pair<Offset, Offset>) {
            fun two(action: Int, a: Offset, b: Offset) = send(action, listOf(a * d, b * d), MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN)
            val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            buttons = 0; began = now + 8
            send(MotionEvent.ACTION_DOWN, listOf(from.first * d), MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN)
            two(MotionEvent.ACTION_POINTER_DOWN or second, from.first, from.second)
            for (k in 1..6) two(MotionEvent.ACTION_MOVE, from.first + (to.first - from.first) * (k / 6f), from.second + (to.second - from.second) * (k / 6f))
            two(MotionEvent.ACTION_POINTER_UP or second, to.first, to.second)
            send(MotionEvent.ACTION_UP, listOf(to.first * d), MotionEvent.TOOL_TYPE_FINGER, InputDevice.SOURCE_TOUCHSCREEN)
        }
        override fun rest(ms: Long) { now += ms; compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
        override fun settle() { shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle() }
    }

    private fun walk(samsung: Boolean = false, run: (RingWalk) -> Unit) {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val model = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
        val s = SurveyFolder.create(File(Files.createTempDirectory("ring").toFile(), "Upper-Series"), SurveyInfo("Upper Series", LocalDate.parse("2026-12-21")))
        s.record(ShotKind.MANUAL, 6.2, 95.0, -4.0, from = "0", to = "1")
        s.record(ShotKind.MANUAL, 5.4, 120.0, -8.0, from = "1", to = "2")
        model.showSurvey(s)
        val busy = System.currentTimeMillis() + 30_000
        while (model.survexBusy && System.currentTimeMillis() < busy) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        model.sketchView = SketchView.PLAN; model.openSketch()
        Field.look = Looks.RADIAL
        val ui = SketchUi(Toolbar.DEFAULT)
        compose.setContent { FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { SketchScreen(model, ui) } } }
        val session = model.sketch(SketchView.PLAN)!!
        val open = System.currentTimeMillis() + 15_000
        while ((!session.loaded || ui.canvasView == null) && System.currentTimeMillis() < open) { shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle(); Thread.sleep(20) }
        assertTrue("the sketch opened", session.loaded && ui.canvasView != null)
        compose.waitForIdle()
        val root = compose.onRoot().fetchSemanticsNode()
        val d = app.resources.displayMetrics.density
        val view = (root.root as RootForTest as ViewRootForTest).view
        run(RingWalk(AndroidHand(view, d, samsung), root.size.width / d, root.size.height / d, ui, session).also { it.density = d })
    }

    @Test @Config(qualifiers = PHONE) fun aPhoneDraws() = walk { it.drawsWhereARingCouldOpen() }
    @Test @Config(qualifiers = PHONE) fun aPhonePicks() = walk { it.everyButtonAnswersATap(); it.aFlickPicksWithoutTheRing(); it.restingThenSlidingPicks() }
    @Test @Config(qualifiers = PHONE) fun aPhoneAsksForARing() = walk { it.drawingPastAnOpenRingWorks(); it.theRingOpensWhereTheHandIs() }
    @Test @Config(qualifiers = TABLET) fun aTabletDraws() = walk { it.drawsWhereARingCouldOpen(); it.drawingPastAnOpenRingWorks() }
    @Test @Config(qualifiers = TABLET) fun aTabletPicks() = walk { it.everyButtonAnswersATap(); it.aFlickPicksWithoutTheRing(); it.restingThenSlidingPicks(); it.theRingOpensWhereTheHandIs() }
    @Test @Config(qualifiers = LAPTOP) fun aLaptopDraws() = walk { it.drawsWhereARingCouldOpen(); it.drawingPastAnOpenRingWorks() }
    @Test @Config(qualifiers = LAPTOP) fun aLaptopPicks() = walk { it.everyButtonAnswersATap(); it.aFlickPicksWithoutTheRing(); it.restingThenSlidingPicks(); it.theRingOpensWhereTheHandIs() }

    /** An S Pen's side button comes with actions Samsung made up. */
    @Test @Config(qualifiers = TABLET) fun aSamsungPensButtonWorks() = walk(samsung = true) { it.theRingOpensWhereTheHandIs() }

    private companion object {
        const val PHONE = "w411dp-h891dp-port-xhdpi"
        const val TABLET = "w960dp-h552dp-land-hdpi"
        const val LAPTOP = "w1600dp-h900dp-land-mdpi"
    }
}

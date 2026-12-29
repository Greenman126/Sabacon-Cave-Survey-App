package cavesurvey.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** For one run only: what Android does with each dialog of the Surveys screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-port-mdpi")
class DialogProbeTest {
    @get:Rule val compose = createComposeRule()
    private fun parts(v: View): List<ViewRootForTest> = when (v) {
        is ViewRootForTest -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { parts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun probe() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        app.surveyRoot.deleteRecursively(); app.crashMarker.delete()
        val model = AppModel(app); model.start()
        val until = System.currentTimeMillis() + 5_000
        while (model.screen == Screen.Loading && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        var turn by mutableStateOf(0); var shown by mutableStateOf(true)
        compose.setContent { FieldTheme { key(turn) { if (shown) SurveyListScreen(model) } } }
        compose.waitForIdle()
        val out = StringBuilder("\n")
        val root = compose.onRoot().fetchSemanticsNode().root as ViewRootForTest
        fun frame(n: Int) = repeat(n) { compose.mainClock.advanceTimeByFrame(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
        fun press(name: String): Boolean {
            val n = root.semanticsOwner.getAllSemanticsNodes(true).firstOrNull { x ->
                x.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(name) == true || x.config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true } ?: return false
            return n.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
        }
        compose.mainClock.autoAdvance = false
        for ((look, way) in listOf(Looks.RADIAL to listOf("Surveys menu", "New survey"), Looks.RADIAL to listOf("Surveys menu", "Look"), Looks.RADIAL to listOf("Surveys menu", "SD card backup"),
            Looks.CLASSIC to listOf("New survey"), Looks.CLASSIC to listOf("Look"), Looks.CLASSIC to listOf("SD card"))) {
            Field.look = look; turn++; frame(20)
            ShadowDialog.reset()
            out.append("${look.id} ${way.last()}: ")
            for (w in way) { out.append("press=${press(w)} "); frame(30) }
            for (k in 0 until 2) {
                val d = ShadowDialog.getLatestDialog()
                var layouts = 0; var draws = 0; var writes = 0; var mine = 0
                val h = Snapshot.registerApplyObserver { c, _ -> if (c.isNotEmpty()) writes++ }
                d?.window?.decorView?.viewTreeObserver?.addOnGlobalLayoutListener { layouts++ }
                d?.window?.decorView?.viewTreeObserver?.addOnDrawListener { draws++ }
                root.view.viewTreeObserver.addOnGlobalLayoutListener { mine++ }
                frame(60); h.dispose()
                val p = d?.window?.decorView?.let(::parts).orEmpty()
                out.append("| dialog=${d != null} showing=${d?.isShowing} shown=${ShadowDialog.getShownDialogs().size} layouts=$layouts draws=$draws writes=$writes behind=$mine " +
                    "pending=${p.map { it.hasPendingMeasureOrLayout }} behindPending=${root.hasPendingMeasureOrLayout} size=${d?.window?.decorView?.let { "${it.width}x${it.height} asked=${it.isLayoutRequested}" }} " +
                    "words=${p.flatMap { r -> r.semanticsOwner.getAllSemanticsNodes(true).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } } }.take(3)} " +
                    "recomposers=${Recomposer.runningRecomposers.value.map { "${it.hasPendingWork} ${it.changeCount}" }} ")
            }
            out.append("\n")
            shown = false; frame(20); shown = true; frame(5)
        }
        Field.look = Looks.CLASSIC
        fail(out.toString())
    }
}

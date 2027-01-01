package cavesurvey.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cavesurvey.core.survex.CavernLayout

/** What the surveys screen asks of the activity it is in. */
class HomeActions(
    val allowAccess: () -> Unit = {},
    val sideways: Boolean = false,
    val setSideways: (Boolean) -> Unit = {},
    val pickCard: () -> Unit = {},
    val setLook: (Look) -> Unit = {},
    /**
     * Turns the screen sideways now, or upright again, for the Side by side look; null where that isn't the
     * app's to do: on a computer, in a split screen, or when the screen turns with the device anyway.
     */
    val turn: (() -> Unit)? = null,
)

/** The screen the app is on, set out as the look now chosen does it. */
@Composable
fun AppRoot(model: AppModel, onAskPermission: () -> Unit, home: HomeActions = HomeActions()) {
    // The keys that go to a screen work from every screen of an open survey.
    OnShortcut { key ->
        if (model.survey == null) return@OnShortcut false
        when (key) {
            Shortcut.SHOTS -> model.goToShots()
            Shortcut.PLOT -> model.openPlot()
            Shortcut.SKETCH -> model.openSketch()
            Shortcut.STATS -> model.openSurveyStats()
            else -> return@OnShortcut false
        }
        true
    }
    when (val s = model.screen) {
        Screen.Loading -> Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(color = Field.accent)
            model.loadingDetail?.let {
                Spacer(Modifier.size(20.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = Field.muted)
            }
        }
        Screen.NeedPermission -> PermissionScreen(onAskPermission)
        is Screen.Recovery -> RecoveryScreen(s.report, model, home.allowAccess)
        Screen.Surveys -> SurveyListScreen(model, home)
        Screen.AllStats -> {
            BackHandler { model.closeStats() }
            AllStatsScreen(model)
        }
        Screen.Shots, Screen.Plot, Screen.Sketch, Screen.SurveyStats -> when (Field.look.layout) {
            Setout.SIDE -> SideShell(model, home.turn)
            else -> OneScreen(model, s)
        }
    }
}

/** An open survey one screen at a time. */
@Composable
private fun OneScreen(model: AppModel, s: Screen) {
    val layout = Field.look.layout
    when (s) {
        Screen.Plot -> {
            BackHandler { model.closePlot() }
            PlotScreen(model, method = survexLayout(model), frame = if (layout == Setout.RADIAL) PlotFrame.RING else PlotFrame.SCREEN)
        }
        Screen.Sketch -> {
            BackHandler { model.closeSketch() }
            SketchScreen(model)
        }
        Screen.SurveyStats -> {
            BackHandler { model.closeStats() }
            SurveyStatsScreen(model)
        }
        else -> {
            BackHandler { model.closeSurvey() }
            when (layout) {
                Setout.BIG -> BigShotScreen(model)
                Setout.MAP -> MapScreen(model)
                Setout.RADIAL -> RadialShotScreen(model)
                else -> ShotListScreen(model)
            }
        }
    }
}

/** Positions from Survex once it has run on these shots; the simple traverse until then. */
@Composable
fun survexLayout(model: AppModel): CavernLayout {
    val survex = model.survex
    return rememberWorkedOut(model.worked, "layout", many = false, CavernLayout(null), survex) { CavernLayout(survex) }
}

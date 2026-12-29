package cavesurvey.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cavesurvey.core.sketch.SketchView

/** Sideways, from this width (Android's "expanded" windows) the shot list stays beside the plot, sketch or stats. */
val TWO_PANES = 840.dp
/** From this width there is room for a third: the plot beside the sketch, or the figures beside the plot. */
val THREE_PANES = 1400.dp
/** From this width ("medium" windows) the places to go are a rail at the left, not a bar at the bottom. */
val RAIL = 600.dp

/**
 * The Side by side look: an open survey as panes. Upright there is always one, so the shot
 * screen is only the shots; sideways how many depends on the window's width, which suits a
 * phone, a tablet, half a split screen and a laptop. The places to go are always on the screen.
 */
@Composable
fun SideShell(model: AppModel) {
    val survey = model.survey ?: return
    val v = rememberShotView(model, survey)
    val dialogs = remember { ShotDialogs() }
    var listOpen by rememberSaveable { mutableStateOf(true) }
    // Beside a sketch the list starts shut until the screen is wide: on a tablet the drawing needs the room.
    var listBySketch by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val screen = model.screen
    BackHandler { if (screen == Screen.Shots) model.closeSurvey() else model.goToShots() }
    OnShortcut { if (it == Shortcut.NEW_SHOT) { dialogs.adding = true; true } else false }

    // Moved whole from one arrangement to the next, so the plot's view and the sketch's tool are the same after a turn.
    val main = remember(model) { movableContentOf { place: Screen, pane: Boolean -> MainPane(model, place, pane) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val rail = width >= RAIL
        val upright = upright()
        val two = width >= TWO_PANES && !upright
        val three = width >= THREE_PANES && !upright
        val showList = when (screen) {
            Screen.Shots -> true
            Screen.Sketch -> listBySketch ?: (width >= 1100.dp)
            else -> listOpen
        }
        val go: @Composable (Modifier, Dp) -> Unit = { m, height ->
            // With the list always there, its button shows and hides it, to give the drawing the room.
            NamedTool(ShotListIcons.shots, "Shots", {
                if (!two || screen == Screen.Shots) model.goToShots()
                else if (screen == Screen.Sketch) listBySketch = !showList else listOpen = !showList
            }, m, on = if (two) showList else screen == Screen.Shots, plain = true, height = height)
            NamedTool(ShotListIcons.lineplot, "Plot", { model.openPlot() }, m, on = screen == Screen.Plot, plain = true, height = height)
            NamedTool(ShotListIcons.sketch, "Sketch", { model.openSketch() }, m, on = screen == Screen.Sketch, plain = true, height = height)
            NamedTool(ShotListIcons.stats, "Stats", { model.openSurveyStats() }, m, on = screen == Screen.SurveyStats, plain = true, height = height)
        }
        if (rail) Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(76.dp).fillMaxHeight().background(Field.panel).verticalScroll(rememberScrollState()).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BackButton({ model.closeSurvey() }, "Back to surveys")
                Spacer(Modifier.size(2.dp))
                go(Modifier.fillMaxWidth(), 56.dp)
                Spacer(Modifier.size(2.dp))
                InstrumentButtonFor(model)
            }
            VerticalLine()
            if (!two) Box(Modifier.weight(1f)) {
                if (screen == Screen.Shots) ShotsPane(model, v, dialogs, back = false) else main(screen, true)
            } else {
                val listWidth = when { three -> 440.dp; width >= 1100.dp -> 420.dp; else -> 360.dp }
                if (showList) {
                    Box(Modifier.width(listWidth).fillMaxHeight()) { ShotsPane(model, v, dialogs, back = false) }
                    VerticalLine()
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { main(screen, true) }
                if (three) {
                    VerticalLine()
                    Box(Modifier.width(if (screen == Screen.Shots || screen == Screen.Plot) 380.dp else 460.dp).fillMaxHeight()) {
                        // Beside the plot, the figures; beside the figures, the plot; and beside a sketch, the
                        // plot from the other side: the profile while the plan is drawn.
                        when (screen) {
                            Screen.Sketch -> key(model.sketchView) {
                                PlotScreen(model, method = survexLayout(model), frame = PlotFrame.PANE, keys = false,
                                    initialView = if (model.sketchView == SketchView.PLAN) PlotView.PROFILE else PlotView.PLAN)
                            }
                            Screen.SurveyStats -> MainPane(model, Screen.Plot)
                            else -> MainPane(model, Screen.SurveyStats)
                        }
                    }
                }
            }
        } else Column(Modifier.fillMaxSize()) {
            // On a phone one pane at a time. The sketch takes the whole screen, since every bit of it is drawing.
            Box(Modifier.weight(1f)) {
                if (screen == Screen.Shots) ShotsPane(model, v, dialogs, back = true) else main(screen, screen != Screen.Sketch)
            }
            if (screen != Screen.Sketch) {
                HorizontalDivider(color = Field.line)
                Box(Modifier.fillMaxWidth().background(Field.panel).padding(6.dp)) { EvenRow(4, 6.dp) { go(it, 52.dp) } }
            }
        }
    }
    ShowShotDialogs(model, v, dialogs)
}

@Composable
private fun VerticalLine() = Box(Modifier.width(1.dp).fillMaxHeight().background(Field.line))

/** The shot list as a pane: the survey's name, adding a shot, the table, and Survex's verdict under it. */
@Composable
private fun ShotsPane(model: AppModel, v: ShotView, dialogs: ShotDialogs, back: Boolean) {
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (back) BackButton({ model.closeSurvey() }, "Back to surveys")
                SurveyTitle(v, Modifier.weight(1f).padding(horizontal = 4.dp))
                SplayToggle(model.showSplays, v.facts.splays) { model.toggleSplays() }
                MoreMenu(shotMenu(model, v, dialogs, stats = false, splays = false)) { open -> IconTool(ShotListIcons.menu, "Details and export", open) }
                IconTool(ShotListIcons.addShot, "Add a shot", { dialogs.adding = true }, on = true)
                if (back) InstrumentButtonFor(model)
            }
            HorizontalDivider(color = Field.line)
            ShotNotices(model, v.pending, 8.dp)
            ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxWidth(), wide)
            Column(Modifier.fillMaxWidth().background(Field.panel).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NextLeg(v, Modifier.padding(horizontal = 6.dp))
                SurvexStrip(model)
            }
        }
    }
}

/**
 * What fills the main pane: the plot (also while the shot list is the place chosen), the sketch or the
 * figures. A sketch that isn't a [pane] has the whole screen, with its own way back.
 */
@Composable
private fun MainPane(model: AppModel, screen: Screen, pane: Boolean = true) {
    when (screen) {
        Screen.Sketch -> SketchScreen(model, pane = pane)
        Screen.SurveyStats -> SurveyStatsScreen(model, pane = true)
        else -> PlotScreen(model, method = survexLayout(model), frame = PlotFrame.PANE)
    }
}

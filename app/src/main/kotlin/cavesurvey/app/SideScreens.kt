package cavesurvey.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cavesurvey.core.sketch.SketchView

/** Sideways, from this width the shot list stays beside the plot, sketch or stats: nearly every phone, and every tablet. */
val TWO_PANES = 700.dp
/** From this width there is room for a third: the plot beside the sketch, or the figures beside the plot. */
val THREE_PANES = 1400.dp
/** Sideways with less height than this (a phone) the sketch starts with the window to itself, and bars are slim. */
private val LOW = 480.dp

/**
 * The Side by side look: an open survey as panes, with every button in sight and named or drawn
 * as what it does. Upright there is always one pane, so the shot screen is only the shots; sideways
 * the shot list stays at the left and what was picked stands beside it. The places to go are on
 * every screen, in the same order: along the bottom upright, down the left edge sideways.
 *
 * [onTurn] turns the screen sideways, or upright again; null where the device or its window decides that.
 */
@Composable
fun SideShell(model: AppModel, onTurn: (() -> Unit)? = null) {
    val survey = model.survey ?: return
    val v = rememberShotView(model, survey)
    val dialogs = remember { ShotDialogs() }
    var listOpen by rememberSaveable { mutableStateOf(true) }
    // Beside a sketch the list starts shut on a phone, where the drawing needs the room.
    var listBySketch by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val screen = model.screen
    BackHandler { if (screen == Screen.Shots) model.closeSurvey() else model.goToShots() }
    OnShortcut { if (it == Shortcut.NEW_SHOT) { dialogs.adding = true; true } else false }

    // Moved whole from one arrangement to the next, so the plot's view and the sketch's tool are the same after a turn.
    val main = remember(model) { movableContentOf { place: Screen -> MainPane(model, place) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight
        val low = height < LOW
        val upright = upright()
        val two = width >= TWO_PANES && !upright
        val three = width >= THREE_PANES && !upright
        val showList = when (screen) {
            Screen.Shots -> true
            Screen.Sketch -> listBySketch ?: !low
            else -> listOpen
        }
        val places: @Composable (Modifier, Dp) -> Unit = { m, tall ->
            // Sideways the list has its own place at the left, and its button shows it or gives its room away.
            PlaceTool(ShotListIcons.shots, "Shots", on = if (two) showList else screen == Screen.Shots, m, tall) {
                when {
                    !two -> model.goToShots()
                    screen == Screen.Sketch -> listBySketch = !showList
                    else -> { listOpen = !showList; if (screen == Screen.Shots) model.openPlot() }
                }
            }
            PlaceTool(ShotListIcons.lineplot, "Plot", on = screen == Screen.Plot || (two && screen == Screen.Shots), m, tall) { model.openPlot() }
            PlaceTool(ShotListIcons.sketch, "Sketch", on = screen == Screen.Sketch, m, tall) { model.openSketch() }
            PlaceTool(ShotListIcons.stats, "Stats", on = screen == Screen.SurveyStats, m, tall) { model.openSurveyStats() }
            if (onTurn != null) PlaceTool(ShotListIcons.sideways, if (upright) "Sideways" else "Upright", on = false, m, tall, onTurn)
        }
        if (upright) Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { if (screen == Screen.Shots) ShotsPane(model, v, dialogs, alone = true, low = false) else main(screen) }
            BottomBar(if (onTurn == null) 4 else 5, places)
        } else Row(Modifier.fillMaxSize()) {
            SideRail(height, if (onTurn == null) 4 else 5, top = { BackButton({ model.closeSurvey() }, "Back to surveys") },
                foot = { InstrumentButtonFor(model) }, places)
            VerticalLine()
            if (!two) Box(Modifier.weight(1f)) { if (screen == Screen.Shots) ShotsPane(model, v, dialogs, alone = false, low) else main(screen) }
            else {
                val listWidth = when { three -> 440.dp; width >= 1100.dp -> 420.dp; else -> (width * 0.38f).coerceIn(300.dp, 360.dp) }
                if (showList) {
                    Box(Modifier.width(listWidth).fillMaxHeight()) { ShotsPane(model, v, dialogs, alone = false, low) }
                    VerticalLine()
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { main(screen) }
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
        }
    }
    ShowShotDialogs(model, v, dialogs)
}

/** One place to go (or thing to do) in the bar or the rail: its picture with its name under it, on a white card while it is [on]. */
@Composable
internal fun PlaceTool(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, height: Dp, onClick: () -> Unit) = PlaceTool(icon, label, on, modifier, height, label, true, onClick)

@Composable
internal fun PlaceTool(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, height: Dp, description: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.height(height).semantics { if (description != label) contentDescription = description; selected = on },
        shape = RoundedCornerShape(Field.corner),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
        border = if (on) BorderStroke(1.5.dp, Field.accent) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (on) Field.surface else Field.panel, contentColor = if (on) Field.accent else Field.text,
            disabledContainerColor = Field.panel, disabledContentColor = Field.muted,
        ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(Field.look.icon))
            FitText(label, MaterialTheme.typography.labelMedium, LocalContentColor.current)
        }
    }
}

/** Upright: the places along the bottom edge, under the thumbs. */
@Composable
internal fun BottomBar(count: Int, places: @Composable (Modifier, Dp) -> Unit) {
    HorizontalDivider(color = Field.line)
    Box(Modifier.fillMaxWidth().background(Field.panel).padding(horizontal = 6.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(max = 640.dp)) { EvenRow(count, 4.dp) { places(it, 48.dp) } }
    }
}

/** Sideways, where height is short: the same places down the left edge, drawn lower on a phone so that all of them show. */
@Composable
internal fun SideRail(height: Dp, count: Int, top: (@Composable () -> Unit)?, foot: (@Composable () -> Unit)?, places: @Composable (Modifier, Dp) -> Unit) {
    val ends = (if (top != null) Field.touch + RAIL_GAP else 0.dp) + if (foot != null) Field.touch + RAIL_GAP else 0.dp
    val each = ((height - 8.dp - ends) / count - RAIL_GAP).coerceIn(44.dp, 56.dp)
    // Large text widens it, so the names stay whole.
    val wide = 24.dp + 44.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    Column(Modifier.width(wide).fillMaxHeight().background(Field.panel).verticalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(RAIL_GAP), horizontalAlignment = Alignment.CenterHorizontally) {
        top?.invoke()
        places(Modifier.fillMaxWidth(), each)
        foot?.invoke()
    }
}
private val RAIL_GAP = 4.dp

@Composable
internal fun VerticalLine() = Box(Modifier.width(1.dp).fillMaxHeight().background(Field.line))

/**
 * The shot list as a pane. What is about the survey is at the top: its name, its details, and when the list
 * is [alone] the way back and the instrument (sideways those are on the rail). What is about the shots is
 * at the foot, near the thumb: where the next leg goes, splays, export and adding a shot.
 */
@Composable
private fun ShotsPane(model: AppModel, v: ShotView, dialogs: ShotDialogs, alone: Boolean, low: Boolean) {
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (low) 0.dp else 2.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (alone) BackButton({ model.closeSurvey() }, "Back to surveys")
                SurveyTitle(v, Modifier.weight(1f).padding(horizontal = 4.dp))
                IconTool(ShotListIcons.details, "Survey details", { dialogs.details = true })
                if (alone) InstrumentButtonFor(model)
            }
            HorizontalDivider(color = Field.line)
            ShotNotices(model, v.pending, 8.dp)
            ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxWidth(), wide)
            HorizontalDivider(color = Field.line)
            Column(Modifier.fillMaxWidth().background(Field.panel).padding(horizontal = 8.dp, vertical = if (low) 2.dp else 5.dp), verticalArrangement = Arrangement.spacedBy(if (low) 1.dp else 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NextLeg(v, Modifier.weight(1f).padding(horizontal = 4.dp))
                    SplayToggle(model.showSplays, v.facts.splays) { model.toggleSplays() }
                    IconTool(ShotListIcons.export, "Export", { dialogs.exporting = true })
                    IconTool(ShotListIcons.addShot, "Add a shot", { dialogs.adding = true }, on = true, width = Field.button * 1.6f)
                }
                SurvexStrip(model, slim = low)
            }
        }
    }
}

/** What fills the main pane: the plot (also while the shot list is the place chosen), the sketch or the figures. */
@Composable
private fun MainPane(model: AppModel, screen: Screen) {
    when (screen) {
        Screen.Sketch -> SketchScreen(model, pane = true)
        Screen.SurveyStats -> SurveyStatsScreen(model, pane = true)
        else -> PlotScreen(model, method = survexLayout(model), frame = PlotFrame.PANE)
    }
}

/**
 * The Surveys screen in this look: making a survey at the top, and the rest in the same bar or rail the
 * places of an open survey are in. [content] is the card backup's line, any notices and the list.
 */
@Composable
internal fun SideSurveys(
    home: HomeActions, onNew: () -> Unit, onStats: () -> Unit, onImport: () -> Unit,
    /** What to say while a file is being read, when no other can be picked. */
    importing: String?,
    onLook: () -> Unit, content: @Composable () -> Unit,
) {
    val tools: @Composable (Modifier, Dp) -> Unit = { m, tall ->
        PlaceTool(ShotListIcons.stats, "Stats", false, m, tall, onStats)
        PlaceTool(ShotListIcons.importFile, importing ?: "Import", false, m, tall, importing ?: "Import", importing == null, onImport)
        PlaceTool(ShotListIcons.look, "Look", false, m, tall, onLook)
        PlaceTool(ShotListIcons.sideways, "Auto turn", home.sideways, m, tall,
            if (home.sideways) "The screen turns with the device: tap to keep it as it is" else "Allow sideways: turn the screen with the device", true) { home.setSideways(!home.sideways) }
    }
    val page: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FitText("Surveys", MaterialTheme.typography.titleLarge, Field.text, Modifier.weight(1f).padding(start = 4.dp, end = 8.dp))
                BigButton("New survey", onNew, primary = true)
            }
            content()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        if (upright()) Column(Modifier.fillMaxSize()) { page(Modifier.weight(1f)); BottomBar(4, tools) }
        else Row(Modifier.fillMaxSize()) { SideRail(height, 4, null, null, tools); VerticalLine(); page(Modifier.weight(1f)) }
    }
}

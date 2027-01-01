package cavesurvey.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cavesurvey.core.sketch.AreaItem
import cavesurvey.core.sketch.AreaSymbol
import cavesurvey.core.geom.Box as PageBox
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LegFrames
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.LineJoin
import cavesurvey.core.sketch.LineStyle
import cavesurvey.core.sketch.LineSymbol
import cavesurvey.core.sketch.Mark
import cavesurvey.core.sketch.Node
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.sketch.PointEraser
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.PointSymbol
import cavesurvey.core.geom.Seg
import cavesurvey.core.sketch.SketchItem
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.DrawingScale
import cavesurvey.core.sketch.SketchPlacement
import cavesurvey.core.sketch.Reshape
import cavesurvey.core.sketch.Scraps
import cavesurvey.core.sketch.SketchScale
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchSymbol
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.Slot
import cavesurvey.core.sketch.StrokeFilter
import cavesurvey.core.sketch.LineEdit
import cavesurvey.core.sketch.SymbolKind
import cavesurvey.core.sketch.Toolbar
import cavesurvey.core.survex.LoopClosure
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min

/** What a one-finger (or pen) gesture does on the sketch. */
enum class SketchMode(val label: String) { DRAW("Draw"), ERASE("Erase"), EDIT("Edit"), SELECT("Select"), PAN("Move") }

/**
 * The sketch screen's own choices: tool, preset, weight, mode. Kept while the screen is open;
 * the toolbar (slots, presets, weights) is saved to a file whenever it changes.
 */
class SketchUi(initial: Toolbar) {
    var toolbar by mutableStateOf(initial)
    var slot by mutableStateOf(initial.rows.firstOrNull()?.firstOrNull() ?: Slot(SymbolKind.LINE, "wall"))
    /** Smooth curves to start with, as the curves switch shows. */
    var preset by mutableStateOf(curvesPreset(initial.presets, true) ?: 0)
    var weight by mutableStateOf(min(1, initial.weights.size - 1))
    var mode by mutableStateOf(SketchMode.DRAW)
    /** Only the pen draws and erases; a finger moves the view, and still picks in Select and Edit. */
    var penOnly by mutableStateOf(false)
    /** Which slot row is showing: 0, 1, … or -1 for the quick row. */
    var row by mutableStateOf(0)
    var selected by mutableStateOf<Long?>(null)
    /** The symbol picker: why it is open, or null when closed. */
    var picker by mutableStateOf<PickerFor?>(null)
    /** Choosing a toolbar slot to change. */
    var editingSlots by mutableStateOf(false)
    /** A label point waiting for its text. */
    var askText by mutableStateOf<PointItem?>(null)
    /** The last line continuation, while its Unjoin button shows. */
    var lastJoin by mutableStateOf<LastJoin?>(null)
    /** Edit mode: which point of the chosen item is current. */
    var editPoint by mutableStateOf(0)
    /** Edit mode: how far a drag pulls the neighbouring points (index into SketchEditTool.REACH_DP). */
    var reach by mutableStateOf(0)
    /** The strip of scraps under the top bar is showing. */
    var scrapsOpen by mutableStateOf(false)
    /** What the other scraps show faintly behind the one being drawn. */
    var behind by mutableStateOf(Scraps.Behind.WALLS)
    /** The dialog to name, join or delete the scrap on the screen is open. */
    var scrapDialog by mutableStateOf(false)
    /** The list of deleted scraps, to bring one back, is open. */
    var deletedDialog by mutableStateOf(false)
    /** The projected profile's bearing picker is open. */
    var facingOpen by mutableStateOf(false)
    /** Which bar panel is open over the drawing (symbols from the bottom, settings from the top), or null. */
    var panel by mutableStateOf<BarPanel?>(null)
    /** Where the drawing last was on the canvas; not state, so drawing it never redraws. For tests. */
    internal var canvasView: CanvasView? = null
    /** A line is being drawn or erased now, so what floats over the drawing fades. */
    var busy by mutableStateOf(false)
    /** Which eight of a longer toolbar row the ring shows. */
    var ringPage by mutableStateOf(0)
    /** The open ring, in the Radial look. */
    val ring = RingState()
    /** The drawing's zoom, for the ring. */
    val view = ViewControls()
}

/** The canvas's view of the page: [scale] screen pixels per page metre, page 0,0 at [pan]. */
internal class CanvasView(val scale: Float, val pan: Offset) {
    fun toScreen(p: P2) = Offset(pan.x + p.x.toFloat() * scale, pan.y + p.y.toFloat() * scale)
    fun toPage(o: Offset) = P2(((o.x - pan.x) / scale).toDouble(), ((o.y - pan.y) / scale).toDouble())
}

/** The drawing's test tag, so a test can tap it as a finger would. */
internal const val SKETCH_CANVAS_TAG = "sketch-canvas"

/** The panels the sketch screen's bars open over the drawing. */
enum class BarPanel { SYMBOLS, SETTINGS }

sealed class PickerFor {
    data object Tool : PickerFor()
    data class SlotAt(val row: Int, val index: Int) : PickerFor()
    data class Restyle(val itemId: Long, val kind: SymbolKind) : PickerFor()
}

/** Page centimetres per page metre in the screen's paths: keeps numbers moderate for the GPU. */
private const val CM = 100f

/** How strongly the other scraps show behind the one being drawn. */
private const val BEHIND_ALPHA = 0.3f

@Composable
fun SketchScreen(model: AppModel, ui: SketchUi = remember { SketchUi(Toolbar.load(model.toolbarRoot)) }, pane: Boolean = false) {
    val survey = model.survey ?: return
    val view = model.sketchView
    val session = remember(view, survey) { model.sketch(view) } ?: return
    // Plan and profile share the drawing scale; pick up a change made in the other view.
    LaunchedEffect(session) { session.reloadScale() }

    // Station positions: Survex's once it has run on these shots, the quick traverse until then.
    val survex = model.survex
    val placed = rememberWorkedOut<Placed?>(model.worked, "placed on ${view.name}", survey.shots.size >= MANY_SHOTS, null, model.revision, survex, view, session.facing) {
        runCatching {
            val shots = survey.shots
            val current = survex != null && survex.isFor(survey.info, shots)
            val p = SketchPlacement.place(view, survey.info, shots, survex, session.facing)
            Placed(p.frames, p.centreline, current, p.layout)
        }.getOrNull()
    }
    // The projected profile keeps the bearing it was first drawn at: choose broadside once, and save it.
    LaunchedEffect(session, placed) {
        val p = placed ?: return@LaunchedEffect
        if (view == SketchView.PROJECTED && session.facing == null && p.layout.stations.size >= 2) {
            session.setFacing(cavesurvey.core.plot.ProjectedProfile.bestFacing(p.layout))
        }
    }
    var sentOnce by remember(session) { mutableStateOf(false) }
    LaunchedEffect(placed, session) {
        val p = placed ?: return@LaunchedEffect
        // While Survex works, keep the positions already in use rather than jump to the quick
        // traverse and back.
        if (p.final || !sentOnce || !model.survexBusy) {
            session.updateLegs(p.frames, p.centreline)
            sentOnce = true
        }
    }

    // Loop closures for the banner, only once Survex has run on these very shots.
    val loops = if (placed?.final == true) survex?.loops.orEmpty() else emptyList()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val wide = width >= 720.dp
        val sel = ui.selected?.let { id -> session.items.firstOrNull { it.id == id } }
        if (ui.selected != null && sel == null) ui.selected = null
        // The chosen item's panel shows only while an item is chosen, so the drawing keeps the room.
        val chosen = sel?.takeIf { ui.mode == SketchMode.SELECT || ui.mode == SketchMode.EDIT }
        val canvas: @Composable () -> Unit = { SketchCanvas(session, ui, placed?.centreline, survey.info.lengthUnit, loops) }
        if (Field.look.layout == Setout.RADIAL) RadialSketch(model, session, ui, wide, chosen, canvas)
        else Column(Modifier.fillMaxSize()) {
            // Big buttons still all fit across a small phone: seven tools at most in a row.
            val tool = if (wide) Dp.Unspecified else (width - 16.dp - 12.dp) / 7
            if (Field.look.layout == Setout.SIDE) SideTopBar(model, session, ui, width)
            else CompositionLocalProvider(LocalToolWidth provides tool) { TopBar(model, session, ui, wide, pane, nameFits = !wide || width >= (Field.button + 2.dp) * 15 + 110.dp) }
            HorizontalDivider(color = Field.line)
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    canvas()
                    ui.panel?.let { BarPanelOverCanvas(session, ui, it) }
                }
                if (wide && chosen != null) Column(
                    Modifier.width(280.dp).fillMaxHeight().background(Field.panel).verticalScroll(rememberScrollState()).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { ItemPanel(session, ui, chosen) }
            }
            if (!wide && chosen != null) Column(
                Modifier.fillMaxWidth().heightIn(max = 260.dp).background(Field.panel).verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { ItemPanel(session, ui, chosen) }
            HorizontalDivider(color = Field.line)
            SymbolBar(session, ui)
        }
        ui.picker?.let { SymbolPicker(session, ui, it) }
        ui.askText?.let { LabelDialog(session, ui, it) }
        if (ui.scrapDialog) ScrapDialog(session) { ui.scrapDialog = false; ui.selected = null }
        if (ui.deletedDialog) DeletedScrapsDialog(session) { ui.deletedDialog = false; ui.selected = null }
        if (ui.facingOpen && placed != null) {
            FacingDialog(placed.layout, session.facing ?: cavesurvey.core.plot.ProjectedProfile.bestFacing(placed.layout),
                drawn = session.scrapSizes.values.any { it > 0 } || session.items.isNotEmpty(),
                onUse = { session.setFacing(it); ui.facingOpen = false }, onDismiss = { ui.facingOpen = false })
        }
    }
}

private class Placed(val frames: LegFrames, val centreline: SketchSvg.Centreline, val final: Boolean,
    val layout: cavesurvey.core.plot.Layout)

/** Whether the drawing is saved, and which scrap this is when there are several. */
private fun statusOf(session: SketchSession): String = when {
    !session.loaded -> "Opening…"
    session.unsaved > 0 -> "${plural(session.unsaved, "change")} not saved yet"
    else -> "Saved · ${plural(session.items.size, "item")}"
}.let { if (session.scraps.size > 1) "${session.nameOf(session.scrap)} · ${session.scraps.indexOf(session.scrap) + 1} of ${session.scraps.size} · $it" else it }

@Composable
private fun TopBar(model: AppModel, session: SketchSession, ui: SketchUi, wide: Boolean, pane: Boolean, nameFits: Boolean) {
    val status = statusOf(session)
    // The tools sit at the top; the bar under the drawing picks symbols and how new lines look. Sideways
    // everything fits on one row; upright the tools get a row of their own under the name.
    // Hold an icon to see its name.
    // With big buttons on a phone there is no room left beside them for the name: it gets a line of its own.
    // On a phone held sideways height is short too, so there it is left out.
    val ownLine = !wide && Field.look.bigTools
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (ownLine) 4.dp else 2.dp), verticalArrangement = Arrangement.spacedBy(if (ownLine) 6.dp else 2.dp)) {
        if (ownLine) Text("${model.survey?.info?.name ?: ""} · $status", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = if (session.unsaved > 0) Field.danger else Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            // As a pane it sits beside the shots, so there is nowhere to go back to.
            if (!pane) { BackButton({ model.closeSketch() }, "Back to shots"); Spacer(Modifier.size(8.dp)) }
            if (ownLine || !nameFits) Spacer(Modifier.weight(1f))
            else Column(Modifier.weight(1f)) {
                Text(model.survey?.info?.name ?: "", style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = if (session.unsaved > 0) Field.danger else Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (session.unsaved > 0) IconTool(SketchIcons.warning, "Not saved: save again", { session.retry() }, tint = Field.danger)
            if (wide) {
                ModeTools(session, ui)
                Spacer(Modifier.size(6.dp))
                JoinToggle(session, ui)
                Spacer(Modifier.size(10.dp))
            }
            ViewAndUndo(model, session, ui, wide)
        }
        if (!wide) Row(verticalAlignment = Alignment.CenterVertically) {
            ModeTools(session, ui)
            Spacer(Modifier.weight(1f))
            JoinToggle(session, ui)
        }
        if (ui.scrapsOpen) ScrapStrip(session, ui)
    }
}

/**
 * The Side by side sketch's tools, every one a button in sight. What is used stroke by stroke (the five tools,
 * joining, undo and redo) stands together, and so does what is about the whole drawing (the three views,
 * scraps, settings and sending a picture). On one row where there is room, otherwise on two.
 */
@Composable
private fun SideTopBar(model: AppModel, session: SketchSession, ui: SketchUi, width: Dp) {
    val status = statusOf(session)
    val share = rememberPictureShare(model, session.view) { session.notice = it }
    val each = Field.button + 2.dp
    val strokes: @Composable () -> Unit = {
        ModeTools(session, ui)
        Spacer(Modifier.size(4.dp))
        JoinToggle(session, ui)
    }
    val undo: @Composable () -> Unit = {
        IconTool(SketchIcons.undo, "Undo", { ui.selected = null; session.undo() }, enabled = session.canUndo)
        IconTool(SketchIcons.redo, "Redo", { ui.selected = null; session.redo() }, enabled = session.canRedo)
    }
    val whole: @Composable () -> Unit = {
        for (v in SketchView.entries) IconTool(viewIcon(v), viewMenuLabel(v), { if (model.sketchView != v) { ui.selected = null; model.sketchView = v } }, on = model.sketchView == v)
        if (session.view == SketchView.PROJECTED) IconTool(SketchIcons.facing, session.facing?.let { "Facing ${cavesurvey.core.plot.bearingLabel(it)}" } ?: "Facing",
            { ui.facingOpen = true }, on = ui.facingOpen, solid = false)
        Spacer(Modifier.size(4.dp))
        IconTool(SketchIcons.scraps, "Scraps: ${session.nameOf(session.scrap)}", { ui.scrapsOpen = !ui.scrapsOpen },
            on = ui.scrapsOpen, solid = false, badge = "${session.scraps.indexOf(session.scrap) + 1}")
        IconTool(SketchIcons.settings, "Drawing settings", { ui.panel = if (ui.panel == BarPanel.SETTINGS) null else BarPanel.SETTINGS },
            on = ui.panel == BarPanel.SETTINGS, solid = false, badge = if (session.warnings.isNotEmpty()) "!" else null)
        IconTool(ShotListIcons.export, "Share this view as a picture", share)
    }
    val name: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(horizontal = 4.dp)) {
            Text(model.survey?.info?.name ?: "", style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = if (session.unsaved > 0) Field.danger else Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (session.unsaved > 0) IconTool(SketchIcons.warning, "Not saved: save again", { session.retry() }, tint = Field.danger)
    }
    // Room for every button there can be, Facing and the warning too, so nothing moves about when one comes or goes.
    val one = width >= each * 16 + 40.dp + NAME_ROOM
    val beside = Arrangement.spacedBy(2.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (one) Row(horizontalArrangement = beside, verticalAlignment = Alignment.CenterVertically) {
            name(Modifier.weight(1f)); strokes(); undo(); Spacer(Modifier.size(12.dp)); whole()
        } else {
            Row(horizontalArrangement = beside, verticalAlignment = Alignment.CenterVertically) {
                // The smallest phones have no room for the name; it is on the shot list.
                if (width >= each * 8 + 24.dp + NAME_ROOM) name(Modifier.weight(1f))
                else { if (session.unsaved > 0) IconTool(SketchIcons.warning, "Not saved: save again", { session.retry() }, tint = Field.danger); Spacer(Modifier.weight(1f)) }
                whole()
            }
            Row(horizontalArrangement = beside, verticalAlignment = Alignment.CenterVertically) { strokes(); Spacer(Modifier.weight(1f)); undo() }
        }
        if (ui.scrapsOpen) ScrapStrip(session, ui)
    }
}

/** The least room worth showing a survey's name in. */
private val NAME_ROOM = 64.dp

/**
 * The scraps of this view, one button each, then New scrap and what the other scraps show
 * behind the one being drawn, wrapping onto more rows on a narrow screen.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun ScrapStrip(session: SketchSession, ui: SketchUi) {
    // Wraps onto a second row rather than scrolling, so every button shows on a phone.
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in session.scraps) {
            val size = session.scrapSizes[n] ?: 0
            ToolButton("${shortName(session.nameOf(n))} · $size", {
                if (n != session.scrap) { ui.selected = null; session.switchScrap(n) }
            }, on = n == session.scrap)
        }
        ToolButton("+ New scrap", { ui.selected = null; session.newScrap() }, enabled = session.loaded)
        ToolButton("Name, join, delete…", { ui.scrapDialog = true }, solid = false, enabled = session.loaded)
        if (session.deletedScraps.isNotEmpty()) {
            ToolButton("Deleted (${session.deletedScraps.size})", { ui.deletedDialog = true }, solid = false)
        }
        ToolButton("Behind: ${ui.behind.label}", { ui.behind = ui.behind.next() }, solid = false, on = ui.behind != Scraps.Behind.NONE)
    }
    // Straight after a delete or join: what happened, and Undo (the top bar's Undo does the same).
    session.scrapUndo?.let { words ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(words, Modifier.weight(1f, fill = false), color = Field.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            ToolButton("Undo", { ui.selected = null; session.undo() })
        }
    }
}

@Composable
private fun ViewAndUndo(model: AppModel, session: SketchSession, ui: SketchUi, wide: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        fun choose(v: SketchView) { if (model.sketchView != v) { ui.selected = null; model.sketchView = v } }
        if (!wide) {
            // On a phone the three views share one button with a menu.
            Box {
                var open by remember { mutableStateOf(false) }
                IconTool(viewIcon(model.sketchView), "View: ${viewMenuLabel(model.sketchView)}", { open = true }, on = true)
                androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = Field.surface) {
                    for (v in SketchView.entries) {
                        val colour = if (v == model.sketchView) Field.accent else Field.text
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(viewMenuLabel(v), color = colour) },
                            leadingIcon = { androidx.compose.material3.Icon(viewIcon(v), null, tint = colour) },
                            onClick = { open = false; choose(v) },
                        )
                    }
                }
            }
        } else {
            for (v in SketchView.entries) IconTool(viewIcon(v), viewMenuLabel(v), { choose(v) }, on = model.sketchView == v)
        }
        // Which scrap is on the screen; opens the strip with the others and New scrap.
        // The badge is its place in the list, as in "2 of 3" under the survey name.
        IconTool(SketchIcons.scraps, "Scraps: ${session.nameOf(session.scrap)}", { ui.scrapsOpen = !ui.scrapsOpen },
            on = ui.scrapsOpen, solid = false, badge = "${session.scraps.indexOf(session.scrap) + 1}")
        // The projected profile's bearing; opens the swivelling picker.
        if (session.view == SketchView.PROJECTED) {
            IconTool(SketchIcons.facing, session.facing?.let { "Facing ${cavesurvey.core.plot.bearingLabel(it)}" } ?: "Facing",
                { ui.facingOpen = true }, on = ui.facingOpen, solid = false)
        }
        // Drawing scale and pen only, in a panel that drops down over the drawing.
        IconTool(SketchIcons.settings, "Drawing settings", { ui.panel = if (ui.panel == BarPanel.SETTINGS) null else BarPanel.SETTINGS },
            on = ui.panel == BarPanel.SETTINGS, solid = false, badge = if (session.warnings.isNotEmpty()) "!" else null)
        Spacer(Modifier.size(6.dp))
        IconTool(SketchIcons.undo, "Undo", { ui.selected = null; session.undo() }, enabled = session.canUndo)
        IconTool(SketchIcons.redo, "Redo", { ui.selected = null; session.redo() }, enabled = session.canRedo)
    }
}

private fun viewIcon(v: SketchView) = when (v) {
    SketchView.PLAN -> SketchIcons.plan
    SketchView.PROFILE -> SketchIcons.profile
    SketchView.PROJECTED -> SketchIcons.projected
}

private fun viewMenuLabel(v: SketchView) = when (v) {
    SketchView.PLAN -> "Plan"
    SketchView.PROFILE -> "Extended profile"
    SketchView.PROJECTED -> "Projected profile"
}

/** A choice button in the tool panel: amber when chosen. */
@Composable
private fun Chip(label: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Field.button),
        shape = RoundedCornerShape(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (on) Field.accent else Field.raised,
            contentColor = if (on) Field.onAccent else Field.text,
            disabledContainerColor = Field.raised.copy(alpha = 0.45f), disabledContentColor = Field.muted.copy(alpha = 0.6f),
        ),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
    }
}

// --------------------------------------------------------------------------------- canvas

/** One of the renderer's marks ready for the screen, in page centimetres. */
private class ScreenMark(val path: Path?, val color: Color, val style: DrawStyle, val text: Mark.Text?)

/** An item's marks ready for the screen, and the box round them in page metres (null when nothing is drawn). */
private class ScreenItem(val marks: List<ScreenMark>, val box: PageBox?, val hasText: Boolean) {
    /** Whether any of it can show in [seen]; text can reach a little past its box, so it gets some room. */
    fun shows(seen: PageBox): Boolean = box != null && box.intersects(seen)
}

internal fun composePath(p: Path2, k: Float = CM): Path {
    val out = Path()
    for (s in p.segs) when (s) {
        is Seg.MoveTo -> out.moveTo(s.p.x.toFloat() * k, s.p.y.toFloat() * k)
        is Seg.LineTo -> out.lineTo(s.p.x.toFloat() * k, s.p.y.toFloat() * k)
        is Seg.CubicTo -> out.cubicTo(s.c1.x.toFloat() * k, s.c1.y.toFloat() * k, s.c2.x.toFloat() * k, s.c2.y.toFloat() * k,
            s.p.x.toFloat() * k, s.p.y.toFloat() * k)
        Seg.Close -> out.close()
    }
    return out
}

private fun toScreenMarks(marks: List<Mark>, ink: (Color) -> Color): List<ScreenMark> = marks.map { m ->
    when (m) {
        is Mark.Fill -> ScreenMark(composePath(m.path), ink(Color(m.color)), Fill, null)
        is Mark.Stroke -> ScreenMark(composePath(m.path), ink(Color(m.color)),
            Stroke(width = max((m.width * CM).toFloat(), 0.01f), cap = StrokeCap.Round, join = StrokeJoin.Round,
                pathEffect = m.dash?.takeIf { it.size >= 2 }?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { (d[it] * CM).toFloat() }) }), null)
        is Mark.Text -> ScreenMark(null, ink(Color(m.color)), Fill, m)
    }
}

private fun toScreenItem(marks: List<Mark>, ink: (Color) -> Color): ScreenItem {
    var box: PageBox? = null
    for (m in marks) {
        // Turned text can stand up to its whole length above or below its middle.
        val b = if (m is Mark.Text) (m.size * (m.text.length + 1)).let { r -> PageBox(m.at.x - r, m.at.y - r, m.at.x + r, m.at.y + r) }
            else SketchSvg.markBounds(m)
        if (b != null) box = box?.union(b) ?: b
    }
    return ScreenItem(toScreenMarks(marks, ink), box, marks.any { it is Mark.Text })
}

/** Draws marks already in page centimetres; the caller has set the page transform. */
private fun DrawScope.drawMarks(list: List<ScreenMark>, alpha: Float = 1f) {
    for (m in list) {
        val path = m.path ?: continue
        drawPath(path, if (alpha < 1f) m.color.copy(alpha = m.color.alpha * alpha) else m.color, style = m.style)
    }
}

/** The centreline's points in page centimetres, made once per change rather than for every frame. */
private class CentrelinePoints(c: SketchSvg.Centreline) {
    private fun at(p: P2) = Offset(p.x.toFloat() * CM, p.y.toFloat() * CM)
    val splays = c.splays.flatMap { listOf(at(it.first), at(it.second)) }
    val legs = c.legs.flatMap { listOf(at(it.first), at(it.second)) }
    val stations = c.stations.map { at(it.second) }
}

@Composable
private fun SketchCanvas(session: SketchSession, ui: SketchUi, centreline: SketchSvg.Centreline?, lengthUnit: String = "metres",
    loops: List<LoopClosure> = emptyList()) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(session) { mutableFloatStateOf(40f) } // screen pixels per page metre
    var pan by remember(session) { mutableStateOf(Offset.Zero) }  // where page 0,0 is on screen
    var fitted by remember(session) { mutableStateOf(false) }
    var stroke by remember { mutableStateOf<List<P2>>(emptyList()) }
    // The eraser: the points it has taken so far in this stroke (by item id), and where it is on screen.
    var erased by remember { mutableStateOf<Map<Long, Set<Int>>>(emptyMap()) }
    var eraserAt by remember { mutableStateOf<Offset?>(null) }
    // Only whether it is down, for the drawing: where it is changes with every move.
    val erasing by remember { derivedStateOf { eraserAt != null } }
    val drawing by remember { derivedStateOf { stroke.isNotEmpty() } }
    var dragged by remember { mutableStateOf<SketchItem?>(null) }
    val density = LocalDensity.current.density
    val radial = Field.look.layout == Setout.RADIAL
    // Room for every station name on the screen, so they aren't measured again for every frame.
    val measurer = rememberTextMeasurer(cacheSize = 400)
    val renderer = session.renderer
    // Paths are made again when the drawing scale (and so the renderer) changes. Looked up by the
    // item itself, not its contents: comparing every point of every item took most of a frame.
    val ink = Field.look.ink
    val cache = remember(session, renderer, ink) { IdentityHashMap<SketchItem, ScreenItem>() }
    val linePoints = remember(centreline) { centreline?.let { CentrelinePoints(it) } }
    val ratio = session.drawingRatio
    // The graph paper's finest square at the drawing scale: 2 ft at 20 ft to the inch.
    val square = SketchScale.paperSquare(ratio, lengthUnit)
    val xdpi = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.xdpi.takeIf { it > 50f } ?: (160f * density)
    val items = session.items
    val pending = session.pending
    // The other scraps, faint behind this one: walls only by default.
    val behind = remember(session.otherScraps, ui.behind) { session.otherScraps.values.flatMap { Scraps.behind(it, ui.behind) } }

    fun screenOf(item: SketchItem) = cache.getOrPut(item) { toScreenItem(renderer.render(item), ink) }

    fun fit() {
        if (size.width == 0) return
        var b: PageBox? = null
        for (list in listOf(items, behind)) for (item in list) {
            // The box kept for drawing leaves room for turned text, which would fit the view too loosely.
            val ib = screenOf(item).let { if (it.hasText) renderer.bounds(item) else it.box } ?: continue
            b = b?.union(ib) ?: ib
        }
        centreline?.legs?.forEach { (p, q) -> val lb = PageBox(p.x, p.y, p.x, p.y).include(q); b = b?.union(lb) ?: lb }
        val box = b ?: PageBox(-5.0, -5.0, 5.0, 5.0)
        val w = max(box.width, 4.0); val h = max(box.height, 4.0)
        // The zoom buttons stand at the right edge; the drawing fits beside them. On a ring they take no room.
        val clear = if (radial) 0f else (Field.button + 12.dp).value * density
        val s = min((size.width - clear) * 0.9 / w, size.height * 0.85 / h).toFloat().coerceIn(2f, 4000f)
        scale = s
        pan = Offset((size.width - clear) / 2f - box.centerX.toFloat() * s, size.height / 2f - ((box.top + box.bottom) / 2).toFloat() * s)
    }
    fun fitOnce() {
        if (!fitted && size.width > 0 && session.loaded && (items.isNotEmpty() || centreline != null)) { fit(); fitted = true }
    }
    LaunchedEffect(size, session.loaded, centreline != null) { fitOnce() }

    fun toPage(o: Offset) = P2(((o.x - pan.x) / scale).toDouble(), ((o.y - pan.y) / scale).toDouble())
    fun zoomBy(f: Float, around: Offset) {
        val next = (scale * f).coerceIn(1f, 6000f)
        pan = around - (around - pan) * (next / scale)
        scale = next
    }

    OnShortcut { key ->
        val centre = Offset(size.width / 2f, size.height / 2f)
        fun use(m: SketchMode) { ui.mode = m; if (m != SketchMode.SELECT) ui.selected = null }
        when (key) {
            Shortcut.UNDO -> if (session.canUndo) { ui.selected = null; session.undo() }
            Shortcut.REDO -> if (session.canRedo) { ui.selected = null; session.redo() }
            Shortcut.ZOOM_IN -> zoomBy(1.6f, centre)
            Shortcut.ZOOM_OUT -> zoomBy(1 / 1.6f, centre)
            Shortcut.FIT -> fit()
            Shortcut.DRAW -> use(SketchMode.DRAW)
            Shortcut.ERASE -> use(SketchMode.ERASE)
            Shortcut.SELECT -> use(SketchMode.SELECT)
            Shortcut.MOVE -> use(SketchMode.PAN)
            else -> return@OnShortcut false
        }
        true
    }

    val state by rememberUpdatedState(Triple(ui.mode, ui.penOnly, items))
    // The renderer changes with the drawing scale; the touch handler below outlives it.
    val currentRenderer by rememberUpdatedState(renderer)
    // The scale bar and Unjoin button read the view here, so this runs whenever it moves.
    SideEffect { ui.canvasView = CanvasView(scale, pan) }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                // While a line grows over it, kept as a picture that the phone shows again as it is. Not while it is
                // moved, when it has to be drawn again anyway.
                .graphicsLayer { compositingStrategy = if (drawing) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                .testTag(SKETCH_CANVAS_TAG)
                .onSizeChanged {
                    // Turned or resized, the window keeps the same place in its middle. A panel opening
                    // under the drawing changes only its height, and must not make it jump.
                    if (fitted && size.width > 0 && it.width != size.width) pan += Offset((it.width - size.width) / 2f, (it.height - size.height) / 2f)
                    size = it; fitOnce()
                }
                .wheelZoom { by, at -> zoomBy(by, at) }
                .pointerInput(session) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val (mode0, penOnly, itemsNow) = state
                        val renderer = currentRenderer
                        val stylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                        var mode = when {
                            down.type == PointerType.Eraser -> SketchMode.ERASE
                            // A mouse draws with its left button and moves the page with the others.
                            down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed -> SketchMode.PAN
                            // Pen only keeps a finger from drawing or erasing; it still picks in Select and Edit.
                            penOnly && !stylus && (mode0 == SketchMode.DRAW || mode0 == SketchMode.ERASE) -> SketchMode.PAN
                            else -> mode0
                        }
                        // A finger always shakes a little: in Select and Edit a press counts as a
                        // tap until it has gone further than the system's touch slop.
                        val slop = viewConfiguration.touchSlop
                        val tol = (24.dp.toPx() / scale).toDouble()
                        val snapTol = (LineJoin.SNAP_DP.dp.toPx() / scale).toDouble()
                        // A new stroke, erase or pick: the Unjoin button for the last join goes.
                        if (mode != SketchMode.PAN) ui.lastJoin = null
                        val pts = ArrayList<P2>()
                        // The eraser takes the points it passes over, not whole lines.
                        val eraseR = (ERASER_DP.dp.toPx() / scale).toDouble()
                        val gone = HashMap<Long, MutableSet<Int>>()
                        var eraseFrom: P2? = null
                        fun eraseTo(o: Offset) {
                            val p = toPage(o)
                            if (PointEraser.sweep(itemsNow, eraseFrom ?: p, p, eraseR, gone)) erased = gone.mapValues { it.value.toSet() }
                            eraseFrom = p
                            eraserAt = o
                        }
                        var last = down.position
                        var multi = false
                        var moved = false
                        var taken = false
                        // Select mode: a press on the chosen item drags it, or one of its points.
                        val chosen = ui.selected?.let { id -> itemsNow.firstOrNull { it.id == id } }
                        val grab = if (mode == SketchMode.SELECT && chosen != null) grabOf(chosen, toPage(down.position), tol, renderer) else null
                        // Edit mode: a press near a point of the chosen item picks the point up; on the line between points, adds one.
                        val editGrab = if (mode == SketchMode.EDIT && chosen != null)
                            editGrab(chosen, toPage(down.position), (SketchEditTool.POINT_DP.dp.toPx() / scale).toDouble(),
                                (SketchEditTool.LINE_DP.dp.toPx() / scale).toDouble()) else null
                        val reachPage = (SketchEditTool.REACH_DP[ui.reach.coerceIn(0, 2)].dp.toPx() / scale).toDouble()
                        if (mode == SketchMode.DRAW) { session.penDown = true; pts += toPage(down.position); stroke = pts.toList() }
                        if (mode == SketchMode.ERASE) eraseTo(down.position)
                        // The preset's "line segment": how far apart, on screen, the pen's points are kept.
                        val minStep = max(1f, (ui.toolbar.presets.getOrNull(ui.preset)?.segmentDp ?: 1) * density)
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                // The line ends where the pen lifted, even if that is nearer than the preset's spacing.
                                val up = event.changes.firstOrNull()?.position
                                // A tap that opened or closed a ring does nothing to the drawing.
                                taken = event.changes.any { it.isConsumed }
                                if (mode == SketchMode.DRAW && !multi && moved && up != null && (up - last).getDistance() > 0.5f) pts += toPage(up)
                                break
                            }
                            if (pressed.size >= 2) {
                                // Two fingers always move and zoom the view; a stroke in progress is dropped.
                                if (!multi) { multi = true; pts.clear(); stroke = emptyList(); gone.clear(); erased = emptyMap(); eraserAt = null; dragged = null }
                                val z = event.calculateZoom()
                                val c = event.calculateCentroid(useCurrent = true)
                                if (z != 1f && c != Offset.Unspecified) zoomBy(z, c)
                                pan += event.calculatePan()
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (multi) continue
                            val ch = pressed.first()
                            if (!ch.positionChanged()) continue
                            // The S Pen's side button erases while held.
                            if (stylus && event.penButton && mode == SketchMode.DRAW) {
                                mode = SketchMode.ERASE; pts.clear(); stroke = emptyList(); session.penDown = false
                                eraseTo(ch.position)
                            }
                            if (!moved && (mode == SketchMode.SELECT || mode == SketchMode.EDIT) &&
                                (ch.position - down.position).getDistance() <= slop) { ch.consume(); continue }
                            moved = true
                            if (mode == SketchMode.DRAW || mode == SketchMode.ERASE) ui.busy = true
                            when (mode) {
                                SketchMode.PAN -> pan += ch.position - ch.previousPosition
                                SketchMode.DRAW -> {
                                    for (h in ch.historical) if ((h.position - last).getDistance() >= minStep) { pts += toPage(h.position); last = h.position }
                                    if ((ch.position - last).getDistance() >= minStep) { pts += toPage(ch.position); last = ch.position }
                                    stroke = pts.toList()
                                }
                                SketchMode.ERASE -> {
                                    for (h in ch.historical) eraseTo(h.position)
                                    eraseTo(ch.position)
                                }
                                SketchMode.EDIT -> {
                                    if (editGrab != null) {
                                        val d = toPage(ch.position) - toPage(down.position)
                                        dragged = LineEdit.move(editGrab.base, editGrab.index, d, reachPage)
                                        ui.editPoint = editGrab.index
                                    } else pan += ch.position - ch.previousPosition
                                }
                                SketchMode.SELECT -> {
                                    if (grab != null && chosen != null) {
                                        val d = toPage(ch.position) - toPage(down.position)
                                        dragged = grab.move(chosen, d)
                                    } else pan += ch.position - ch.previousPosition
                                }
                            }
                            ch.consume()
                        }
                        ui.busy = false
                        if (taken) { stroke = emptyList(); erased = emptyMap(); dragged = null }
                        if (multi || taken) { session.penUp(); eraserAt = null; return@awaitEachGesture }
                        when (mode) {
                            SketchMode.DRAW -> {
                                finishStroke(session, ui, pts, moved, snapTol, hookReach = (HOOK_DP.dp.toPx() / scale).toDouble(), dp = (1.dp.toPx() / scale).toDouble())
                                stroke = emptyList()
                                session.penUp()
                            }
                            SketchMode.ERASE -> {
                                val ops = PointEraser.ops(itemsNow, gone)
                                if (ops.isNotEmpty()) session.edit(ops)
                                erased = emptyMap()
                                eraserAt = null
                            }
                            SketchMode.EDIT -> {
                                val d = dragged
                                if (d != null && moved && editGrab != null) {
                                    commitEdit(session, d)
                                    ui.editPoint = editGrab.index
                                } else if (!moved) {
                                    val p = toPage(down.position)
                                    if (editGrab != null && !editGrab.added) ui.editPoint = editGrab.index
                                    else {
                                        val pick = (SketchEditTool.PICK_DP.dp.toPx() / scale).toDouble()
                                        val hitItem = renderer.nearest(itemsNow.asReversed(), p, pick)
                                        ui.selected = hitItem?.id
                                        ui.editPoint = hitItem?.let { h -> LineEdit.nearestNode(h, p)?.first } ?: 0
                                    }
                                }
                                dragged = null
                            }
                            SketchMode.SELECT -> {
                                val d = dragged
                                if (d != null && moved) session.replace(d, retie = true)
                                else if (!moved) {
                                    val p = toPage(down.position)
                                    ui.selected = renderer.nearest(itemsNow.asReversed(), p, tol)?.id
                                }
                                dragged = null
                            }
                            SketchMode.PAN -> {}
                        }
                    }
                },
        ) {
            val px = density
            // Drop cached paths for items that are gone, so the cache stays the size of the sketch.
            if (cache.size > (items.size + behind.size) * 2 + 64) {
                val keep = IdentityHashMap<SketchItem, ScreenItem>()
                for (list in listOf(items, behind)) for (item in list) cache[item]?.let { keep[item] = it }
                cache.clear(); cache.putAll(keep)
            }
            // Only what reaches the screen is drawn, so a big sketch moves as smoothly as a small one when zoomed in.
            val seen = PageBox((-pan.x / scale).toDouble(), (-pan.y / scale).toDouble(),
                ((this.size.width - pan.x) / scale).toDouble(), ((this.size.height - pan.y) / scale).toDouble())
            fun drawItem(item: SketchItem, alpha: Float = 1f) { screenOf(item).let { if (it.shows(seen)) drawMarks(it.marks, alpha) } }
            // The grid goes under everything, in the survey's own unit.
            drawGrid(SketchScale.grid(scale.toDouble(), square, 10.0 * px, 40.0 * px), scale, pan, px)
            withTransform({
                translate(pan.x, pan.y)
                scale(scale / CM, scale / CM, pivot = Offset.Zero)
            }) {
                val k = CM
                val hair = px / scale * CM
                if (linePoints != null) {
                    drawPoints(linePoints.splays, PointMode.Lines, Field.muted.copy(alpha = 0.45f), strokeWidth = 1.2f * hair, cap = StrokeCap.Round)
                    drawPoints(linePoints.legs, PointMode.Lines, Field.accent.copy(alpha = 0.8f), strokeWidth = 2f * hair, cap = StrokeCap.Round)
                    drawPoints(linePoints.stations, PointMode.Points, Field.accent, strokeWidth = 7f * hair, cap = StrokeCap.Round)
                }
                // The other scraps first, faint, so this scrap's lines stay clear on top.
                for (item in behind) drawItem(item, BEHIND_ALPHA)
                val changed = pending?.of(session.scrap)?.changes?.associate { it.first.id to it.second }.orEmpty()
                for (item in items) {
                    val draw = dragged?.takeIf { it.id == item.id } ?: changed[item.id] ?: item
                    if (changed.containsKey(item.id)) drawItem(item, 0.3f)
                    val taken = erased[item.id]
                    if (taken != null) {
                        // Erasing: what was there, faint, and what will be left, as it will look.
                        drawItem(item, 0.25f)
                        for (piece in PointEraser.left(item, taken)) drawMarks(toScreenMarks(renderer.render(piece), ink))
                    } else drawItem(draw)
                }
                // Erasing: every point the eraser can take, and in red the ones it has taken.
                if (ui.mode == SketchMode.ERASE || erasing) drawErasePoints(items, erased, k, hair)
                // The chosen item: its points, for moving them.
                val sel = ui.selected?.let { id -> (dragged?.takeIf { it.id == id }) ?: items.firstOrNull { it.id == id } }
                if (sel != null && ui.mode == SketchMode.EDIT) {
                    drawEditHandles(sel, ui.editPoint, k, hair)
                } else if (sel != null) {
                    val dots = nodesOf(sel).map { Offset(it.p.x.toFloat() * k, it.p.y.toFloat() * k) }
                    drawPoints(dots, PointMode.Points, Field.info, strokeWidth = 12f * hair, cap = StrokeCap.Round)
                    renderer.bounds(sel)?.let { b ->
                        drawRect(Field.info, topLeft = Offset(b.left.toFloat() * k, b.top.toFloat() * k),
                            size = androidx.compose.ui.geometry.Size(b.width.toFloat() * k, b.height.toFloat() * k),
                            style = Stroke(width = 1.5f * hair, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * hair, 6f * hair))))
                    }
                }
            }
            // Text is drawn in screen space so it stays sharp; it is skipped when too small to read.
            fun drawWords(item: SketchItem, faint: Boolean) {
                val on = screenOf(item)
                if (!on.hasText || !on.shows(seen)) return
                for (m in on.marks) {
                    val t = m.text ?: continue
                    val px2 = (t.size * scale).toFloat()
                    if (px2 < 6f) continue
                    val colour = if (faint) m.color.copy(alpha = m.color.alpha * BEHIND_ALPHA) else m.color
                    val layout = measurer.measure(t.text, TextStyle(color = colour, fontSize = (px2 / density).sp, fontWeight = FontWeight.SemiBold))
                    val at = Offset(pan.x + t.at.x.toFloat() * scale, pan.y + t.at.y.toFloat() * scale)
                    rotate(t.angle.toFloat(), pivot = at) {
                        drawText(layout, topLeft = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f))
                    }
                }
            }
            for (item in behind) drawWords(item, faint = true)
            for (item in items) drawWords(item, faint = false)
            if (centreline != null && scale > 12f) {
                val style = TextStyle(color = Field.accent, fontSize = 13.sp)
                var n = 0
                for ((name, p) in centreline.stations) {
                    if (n > 300) break
                    val at = Offset(pan.x + p.x.toFloat() * scale, pan.y + p.y.toFloat() * scale)
                    if (at.x < -40 || at.y < -40 || at.x > size.width + 40 || at.y > size.height + 40) continue
                    drawText(measurer.measure(name, style), topLeft = Offset(at.x + 6f * px, at.y - 22f * px))
                    n++
                }
            }
        }
        // The line being drawn, and the eraser's edge while it is down: over the drawing in a layer of their own, so the
        // drawing under them isn't drawn again for every move of the pen.
        Canvas(Modifier.fillMaxSize()) {
            val px = density
            val line = stroke
            if (line.size >= 2) withTransform({
                translate(pan.x, pan.y)
                scale(scale / CM, scale / CM, pivot = Offset.Zero)
            }) {
                val path = Path().apply {
                    moveTo(line[0].x.toFloat() * CM, line[0].y.toFloat() * CM)
                    for (i in 1 until line.size) lineTo(line[i].x.toFloat() * CM, line[i].y.toFloat() * CM)
                }
                val w = (ui.toolbar.weights.getOrNull(ui.weight)?.weight ?: 2.0) * renderer.inkUnit * CM
                drawPath(path, Field.accent, style = Stroke(width = max(w.toFloat(), 2.5f * px / scale * CM), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            eraserAt?.let { at ->
                val r = ERASER_DP * px
                drawCircle(Field.text.copy(alpha = 0.12f), radius = r, center = at)
                drawCircle(Field.background, radius = r, center = at, style = Stroke(width = 3.5f * px))
                drawCircle(Field.text, radius = r, center = at, style = Stroke(width = 1.5f * px))
            }
        }

        UnjoinButton(session, ui, scale, pan)
        ScaleBar(scale, lengthUnit, Modifier.align(if (radial) Alignment.BottomCenter else Alignment.BottomStart).padding(10.dp))
        pending?.let { r -> RelayoutBanner(session, r, lengthUnit, loops, Modifier.align(Alignment.TopCenter).padding(10.dp)) }
        // After Keep as drawn nothing stays on screen; Reshape is in the tool panel.
        session.notice?.let { msg ->
            Row(Modifier.align(Alignment.BottomStart).padding(10.dp).padding(end = if (radial) 0.dp else 64.dp, bottom = if (radial) 60.dp else 0.dp)
                .background(Field.warnBg, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(msg, Modifier.weight(1f, fill = false), color = Field.warnText, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.size(8.dp))
                BigButton("OK", { session.notice = null })
            }
        }
        val centre = Offset(size.width / 2f, size.height / 2f)
        // Paper: true size on this screen at the drawing scale, as the page would print.
        val paper = (xdpi / (ratio * 0.0254)).toFloat()
        SideEffect {
            ui.view.zoomIn = { zoomBy(1.6f, centre) }; ui.view.zoomOut = { zoomBy(1 / 1.6f, centre) }
            ui.view.fit = { fit() }; ui.view.paper = { zoomBy(paper / scale, centre) }
        }
        // Hidden while the Survex banner is up, so they never cover its buttons; two fingers still zoom.
        if (pending == null && !radial) Column(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
            ZoomButtons(ui.view.zoomIn, ui.view.zoomOut, ui.view.fit, ui.view.paper)
        }
    }
}

/** Grid lines across the canvas: fine ones faded by [SketchScale.Grid.minorAlpha], every tenth stronger. */
private fun DrawScope.drawGrid(g: SketchScale.Grid, scale: Float, pan: Offset, px: Float) {
    val step = g.minor * scale
    if (step < 4 * px || size.width <= 0f) return
    val minor = ArrayList<Offset>()
    val major = ArrayList<Offset>()
    fun lines(from: Float, to: Float, origin: Float, add: (Float, Boolean) -> Unit) {
        val first = kotlin.math.ceil((from - origin) / step).toLong()
        val last = kotlin.math.floor((to - origin) / step).toLong()
        if (last - first > 2000) return
        for (i in first..last) add((origin + i * step).toFloat(), Math.floorMod(i, 10L) == 0L)
    }
    val w = size.width; val h = size.height
    lines(0f, w, pan.x) { x, strong -> (if (strong) major else minor).apply { add(Offset(x, 0f)); add(Offset(x, h)) } }
    lines(0f, h, pan.y) { y, strong -> (if (strong) major else minor).apply { add(Offset(0f, y)); add(Offset(w, y)) } }
    if (g.minorAlpha > 0f && minor.isNotEmpty()) drawPoints(minor, PointMode.Lines, Field.muted.copy(alpha = 0.13f * g.minorAlpha), strokeWidth = 1f * px)
    if (major.isNotEmpty()) drawPoints(major, PointMode.Lines, Field.muted.copy(alpha = 0.26f), strokeWidth = 1.2f * px)
}

/** A round length in the survey's unit, about 120 dp long, with its length under it. */
@Composable
private fun ScaleBar(scale: Float, lengthUnit: String, modifier: Modifier) {
    val density = LocalDensity.current.density
    val bar = SketchScale.bar(scale.toDouble(), lengthUnit, 120.0 * density)
    val length = with(LocalDensity.current) { (bar.metres * scale).toFloat().toDp() }
    Column(modifier.background(Field.background.copy(alpha = 0.78f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Canvas(Modifier.size(length, 14.dp)) {
            val y = size.height / 2
            val sw = 3f * density
            val c = Field.text
            drawLine(c, Offset(0f, y), Offset(size.width, y), strokeWidth = sw)
            drawLine(c, Offset(sw / 2, y - 6 * density), Offset(sw / 2, y + 6 * density), strokeWidth = sw)
            drawLine(c, Offset(size.width - sw / 2, y - 6 * density), Offset(size.width - sw / 2, y + 6 * density), strokeWidth = sw)
        }
        Text(bar.label, color = Field.text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/**
 * Shown when Survex's positions would move the drawing more than a little: says how far, what
 * the loops closed by, and asks whether to reshape the drawing or keep it as drawn.
 */
@Composable
private fun RelayoutBanner(session: SketchSession, r: Reshape, lengthUnit: String,
    loops: List<LoopClosure>, modifier: Modifier) {
    fun d(m: Double) = SketchScale.distance(m, lengthUnit)
    val title = if (loops.isNotEmpty()) "Survex closed ${if (loops.size == 1) "the loop" else "${loops.size} loops"}"
        else "Survex moved the stations"
    val text = buildString {
        append("Stations moved up to ${d(r.maxShift)}. Reshape your drawing to follow them? ")
        append("${plural(r.moving, "item")} would move")
        if (session.scraps.size > 1) append(" in ${plural(r.scrapsMoving, "scrap")}")
        append("; faint lines show it as drawn. Undo puts it back.")
        if (r.retied > 0) append(" ${plural(r.retied, "item")} lost its leg and would be marked for a look.")
    }
    Column(modifier.widthIn(max = 560.dp).background(Field.warnBg, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Field.warnText, style = MaterialTheme.typography.labelLarge)
        val worst = loops.sortedByDescending { it.e ?: it.percent ?: 0.0 }
        for (loop in worst.take(2)) {
            val percent = loop.percent?.let { String.format(java.util.Locale.ROOT, " (%.1f%%)", it) } ?: ""
            Text("Loop ${loopName(loop.stations)}: ${plural(loop.legs, "leg")}, ${d(loop.length)}, off by ${d(loop.moved)}$percent",
                color = Field.text, style = MaterialTheme.typography.bodySmall)
        }
        if (worst.size > 2) Text("${plural(worst.size - 2, "more loop")} on the Survex panel", color = Field.muted,
            style = MaterialTheme.typography.bodySmall)
        Text(text, color = Field.warnText, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Reshape", { session.applyPending() }, Modifier.weight(1f), primary = true)
            BigButton("Keep as drawn", { session.hold() }, Modifier.weight(1f))
        }
    }
}

/** "1 → 2 → 5 → 1", or "1 → … → 1" with the middle left out for a long loop. */
private fun loopName(stations: List<String>): String =
    if (stations.size <= 5) stations.joinToString(" → ")
    else (stations.take(2) + "…" + stations.takeLast(2)).joinToString(" → ")

// ------------------------------------------------------------------------- drawing actions

private fun nodesOf(item: SketchItem): List<Node> = when (item) {
    is LineItem -> item.nodes
    is AreaItem -> item.nodes
    is PointItem -> listOf(item.at)
}

/** What a press in Select mode picked up: one point of the item, or the whole item. */
private class Grab(val node: Int?) {
    fun move(item: SketchItem, d: P2): SketchItem {
        fun shift(n: Node) = Node(n.p + d, n.c1?.let { it + d }, n.c2?.let { it + d }, n.anchors)
        fun shiftOne(list: List<Node>, i: Int) = list.mapIndexed { j, n ->
            when (j) {
                // A point's own first handle belongs to the previous point, so it stays put:
                // only the handle next to the point moves with it.
                i -> Node(n.p + d, n.c1, n.c2?.let { it + d }, n.anchors)
                // The next point's first handle belongs to this point.
                i + 1 -> n.c1?.let { c -> n.copy(c1 = c + d) } ?: n
                else -> n
            }
        }
        return when (item) {
            is LineItem -> item.copy(nodes = if (node == null) item.nodes.map(::shift) else shiftOne(item.nodes, node))
            is AreaItem -> item.copy(nodes = if (node == null) item.nodes.map(::shift) else shiftOne(item.nodes, node))
            is PointItem -> item.copy(at = shift(item.at))
        }
    }
}

private fun grabOf(item: SketchItem, p: P2, tol: Double, renderer: SketchRenderer): Grab? {
    val nodes = nodesOf(item)
    if (item !is PointItem) {
        val i = nodes.indices.minByOrNull { nodes[it].p.distance(p) }
        if (i != null && nodes[i].p.distance(p) <= tol) return Grab(i)
    }
    return if (renderer.isWithin(item, p, tol)) Grab(null) else null
}

/** How big the eraser is: its radius on the screen. */
const val ERASER_DP = 14

/** The points of this scrap's lines, areas and symbols while erasing; the ones taken so far in red. */
private fun DrawScope.drawErasePoints(items: List<SketchItem>, erased: Map<Long, Set<Int>>, k: Float, hair: Float) {
    val kept = ArrayList<Offset>()
    val taken = ArrayList<Offset>()
    for (item in items) {
        val g = erased[item.id]
        PointEraser.points(item).forEachIndexed { i, p ->
            val o = Offset(p.x.toFloat() * k, p.y.toFloat() * k)
            if (g != null && i in g) taken += o else kept += o
        }
    }
    // A dark ring under each dot keeps it clear on any ink.
    drawPoints(kept, PointMode.Points, Field.background, strokeWidth = 7.5f * hair, cap = StrokeCap.Round)
    drawPoints(kept, PointMode.Points, Field.info, strokeWidth = 5f * hair, cap = StrokeCap.Round)
    drawPoints(taken, PointMode.Points, Field.danger, strokeWidth = 6f * hair, cap = StrokeCap.Round)
}

/** How far, on the screen, a pen hook at either end of a stroke may reach before it counts as drawing. */
private const val HOOK_DP = 3

/** Turns a finished stroke into a new item with the chosen tool, preset and weight. */
private fun finishStroke(session: SketchSession, ui: SketchUi, pts: List<P2>, moved: Boolean, snapTol: Double, hookReach: Double, dp: Double) {
    val lib = session.library
    val slot = ui.slot
    val preset = ui.toolbar.presets.getOrNull(ui.preset) ?: return
    val w = ui.toolbar.weights.getOrNull(ui.weight) ?: return
    val ink = Ink(w.weight, w.opacity, w.color)
    when (slot.kind) {
        SymbolKind.POINT -> {
            val sym = lib.point(slot.thName) ?: return
            val at = pts.firstOrNull() ?: return
            val item = PointItem(0, sym.thName, ink, Node(at), scale = w.pointScale)
            if (sym.hasText) ui.askText = item else session.add(item)
        }
        SymbolKind.LINE -> {
            if (!moved || pts.size < 2) return
            val sym = lib.line(slot.thName)
            val style = if (sym?.straight == true) LineStyle.STRAIGHT else preset.style
            val closed = sym?.closed == true
            val nodes = StrokeFilter.apply(pts, style, closed, hookReach, dp) ?: return
            val line = LineItem(0, slot.thName, ink, nodes, closed = closed)
            // Line continuation: started (or ended) near another line's end, it joins that line,
            // while the join switch is on for this symbol. Closed and always-straight symbols never join.
            if (closed || sym?.straight == true) session.add(line)
            else {
                val joins = sym == null || ui.toolbar.joins(sym)
                session.addLine(line, pts.first(), pts.last(), if (joins) snapTol else 0.0) { ui.lastJoin = it }
            }
        }
        SymbolKind.AREA -> {
            if (!moved || pts.size < 3) return
            val sym = lib.area(slot.thName)
            var raw = pts
            // In the profile, water closes level: the last point at the first point's height.
            if (sym?.closeHorizontal == true && session.view.isProfile && kotlin.math.abs(raw.last().y - raw.first().y) < 0.5) {
                raw = raw.dropLast(1) + P2(raw.last().x, raw.first().y)
            }
            val nodes = StrokeFilter.applyArea(raw, preset.style, dp) ?: return
            session.add(AreaItem(0, slot.thName, ink, nodes))
        }
    }
}

// ----------------------------------------------------------------------------- tool panel

/** The chosen item's panel: its properties in Select, its points in Edit. */
@Composable
private fun ItemPanel(session: SketchSession, ui: SketchUi, item: SketchItem) {
    if (ui.mode == SketchMode.EDIT) EditPanel(session, ui, item) else PropertiesPanel(session, ui, item)
}

private fun SketchMode.icon() = when (this) {
    SketchMode.DRAW -> SketchIcons.draw
    SketchMode.ERASE -> SketchIcons.erase
    SketchMode.EDIT -> SketchIcons.edit
    SketchMode.SELECT -> SketchIcons.select
    SketchMode.PAN -> SketchIcons.move
}

private fun toolName(session: SketchSession, slot: Slot) = session.library.get(slot.kind, slot.thName)?.label ?: slot.thName

/**
 * The joining switch for new lines (orange lines meeting when on, grey lines apart when off),
 * kept for each line symbol. In the top bar with the tools.
 */
@Composable
internal fun JoinToggle(session: SketchSession, ui: SketchUi) {
    val join = joinOf(session, ui)
    IconTool(join.icon, join.label, join.flip, enabled = join.can, solid = false, tint = if (join.on) Field.accent else Field.muted)
}

/** Line joining for the symbol being drawn: whether it can, whether it does, and changing that. */
private class Joining(val can: Boolean, val on: Boolean, val label: String, val flip: () -> Unit) {
    val icon get() = if (on) SketchIcons.joinOn else SketchIcons.joinOff
}

private fun joinOf(session: SketchSession, ui: SketchUi): Joining {
    val line = if (ui.slot.kind == SymbolKind.LINE) session.library.line(ui.slot.thName) else null
    val joinable = line != null && !line.closed && !line.straight
    val joins = joinable && ui.toolbar.joins(line!!)
    val name = line?.label ?: toolName(session, ui.slot)
    return Joining(joinable, joins, when {
        !joinable -> "Line joining: only for lines"
        joins -> "Line joining on for $name: tap to turn off"
        else -> "Line joining off for $name: tap to turn on"
    }) { if (line != null) saveToolbar(ui, ui.toolbar.withJoins(line, !joins), session.folder.parentFile) }
}

/**
 * How new lines look, at the right end of the bar under the drawing: smooth curves (orange S
 * curve when on, grey pieces when off), which picks the Smooth or the Fine preset; the preset
 * menu; and the line weight menu.
 */
@Composable
internal fun LineLook(ui: SketchUi) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        val curves = ui.toolbar.presets.getOrNull(ui.preset)?.style == LineStyle.SMOOTH
        IconTool(if (curves) SketchIcons.curvesOn else SketchIcons.curvesOff,
            if (curves) "Smooth curves on: tap to keep lines as drawn" else "Smooth curves off: tap to smooth new lines",
            { curvesPreset(ui.toolbar.presets, !curves)?.let { ui.preset = it } },
            solid = false, tint = if (curves) Field.accent else Field.muted)
        PresetButton(ui)
        WeightButton(ui)
    }
}

private fun presetIcon(style: LineStyle) = when (style) {
    LineStyle.FINE -> SketchIcons.curvesOff
    LineStyle.SMOOTH -> SketchIcons.curvesOn
    LineStyle.SIMPLIFIED -> SketchIcons.presetSimplified
    LineStyle.STRAIGHT -> SketchIcons.presetStraight
    LineStyle.SNAP_22, LineStyle.SNAP_45, LineStyle.SNAP_90 -> SketchIcons.presetSnap
}

/** The icon for weight [i] of [count]: thin, standard or thick by its place among them. */
private fun weightIcon(i: Int, count: Int) =
    SketchIcons.weights[if (count <= 1) 1 else (i * (SketchIcons.weights.size - 1) + (count - 1) / 2) / (count - 1)]

private const val TOOLS_RING = "tools"
private const val SYMBOLS_RING = "symbols"
private const val MORE_RING = "more"

/**
 * The Radial sketch: the drawing fills the window. The round button at the left has the tools,
 * the one at the right what is drawn with, each a ring away; a small line at the top says which
 * survey this is and whether it is saved.
 */
@Composable
private fun RadialSketch(model: AppModel, session: SketchSession, ui: SketchUi, wide: Boolean, chosen: SketchItem?, canvas: @Composable () -> Unit) {
    val ring = ui.ring
    val now = session.library.get(ui.slot.kind, ui.slot.thName)
    val symbol: @Composable (Dp) -> Unit = { w -> if (now != null) SymbolIcon(now, session.renderer, Modifier.size(width = w, height = w * 0.59f)) else Text("?") }
    val share = rememberPictureShare(model, session.view) { session.notice = it }
    // A panel over the drawing has the corners to itself, and so has the Survex banner where there is little height.
    val pucks = if (ui.panel != null) emptyList() else listOf(
        Puck(TOOLS_RING, left = true, "Tools: ${ui.mode.label}", on = ui.mode != SketchMode.DRAW) {
            androidx.compose.material3.Icon(ui.mode.icon(), contentDescription = null, modifier = Modifier.size(24.dp)) },
        Puck(SYMBOLS_RING, left = false, "Symbols: ${toolName(session, ui.slot)}") { symbol(34.dp) },
    )
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                RingLayer(ring, pucks, here = TOOLS_RING, faded = { ui.busy }, rings = { which ->
                    when (which) {
                        SYMBOLS_RING -> symbolsRing(session, ui)
                        MORE_RING -> moreRing(model, session, ui, share)
                        else -> toolsRing(session, ui, symbol)
                    }
                }) {
                    canvas()
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BackButton({ model.closeSketch() }, "Back to shots")
                            Spacer(Modifier.size(8.dp))
                            Column(Modifier.background(Field.background.copy(alpha = 0.78f), RoundedCornerShape(Field.corner)).padding(horizontal = 6.dp)) {
                                Text("${model.survey?.info?.name ?: ""} · ${viewMenuLabel(session.view)}", style = MaterialTheme.typography.labelLarge, color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(statusOf(session), style = MaterialTheme.typography.bodySmall, color = if (session.unsaved > 0) Field.danger else Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (session.unsaved > 0) { Spacer(Modifier.size(8.dp)); IconTool(SketchIcons.warning, "Not saved: save again", { session.retry() }, tint = Field.danger) }
                        }
                        if (ui.scrapsOpen) Column(Modifier.widthIn(max = 560.dp).floating().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { ScrapStrip(session, ui) }
                    }
                    ui.panel?.let { Box(Modifier.fillMaxSize()) { BarPanelOverCanvas(session, ui, it) } }
                }
            }
            if (wide && chosen != null) Column(
                Modifier.width(280.dp).fillMaxHeight().background(Field.panel).verticalScroll(rememberScrollState()).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { ItemPanel(session, ui, chosen) }
        }
        if (!wide && chosen != null) Column(
            Modifier.fillMaxWidth().heightIn(max = 260.dp).background(Field.panel).verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) { ItemPanel(session, ui, chosen) }
    }
}

/**
 * The tools. The eraser is straight up and drawing beside it, undo to the left and redo to the
 * right as their arrows point; what is used least is up and left, the hardest way for a finger.
 */
private fun toolsRing(session: SketchSession, ui: SketchUi, symbol: @Composable (Dp) -> Unit): List<RingButton> {
    fun mode(at: Spot, m: SketchMode) = RingButton(at, m.label, m.icon(), m.label, on = ui.mode == m) { use(ui, m) }
    val join = joinOf(session, ui)
    return listOf(
        RingButton(Spot.MIDDLE, "Symbols, now ${toolName(session, ui.slot)}", leads = SYMBOLS_RING, picture = { symbol(44.dp) }),
        mode(Spot.N, SketchMode.ERASE), mode(Spot.NE, SketchMode.DRAW),
        RingButton(Spot.E, "Redo", SketchIcons.redo, "Redo", enabled = session.canRedo, stays = true) { ui.selected = null; session.redo() },
        mode(Spot.SE, SketchMode.EDIT), mode(Spot.S, SketchMode.PAN), mode(Spot.SW, SketchMode.SELECT),
        RingButton(Spot.W, "Undo", SketchIcons.undo, "Undo", enabled = session.canUndo, stays = true) { ui.selected = null; session.undo() },
        RingButton(Spot.NW, "Views, scraps and settings", ShotListIcons.menu, "More", leads = MORE_RING),
        RingButton(Spot(15, out = true), join.label, join.icon, enabled = join.can, tint = if (join.on) Field.accent else Field.muted, stays = true, pick = join.flip),
        RingButton(Spot(1, out = true), "Zoom out", glyph = "−", stays = true) { ui.view.zoomOut() },
        RingButton(Spot(3, out = true), "Zoom in", glyph = "+", stays = true) { ui.view.zoomIn() },
        RingButton(Spot(5, out = true), "Fit the drawing", SketchIcons.fit, stays = true) { ui.view.fit() },
    )
}

/** The symbols of one toolbar row in clock order, the row itself in the middle, and how new lines look round the outside. */
private fun symbolsRing(session: SketchSession, ui: SketchUi): List<RingButton> {
    val slots = if (ui.row < 0) ui.toolbar.quick else ui.toolbar.rows.getOrElse(ui.row) { emptyList() }
    // Eight at a time: a longer row takes a second turn of the ring rather than smaller buttons.
    val pages = maxOf(1, (slots.size + 7) / 8)
    val page = ui.ringPage.coerceAtMost(pages - 1)
    val rowName = (if (ui.row < 0) "Quick" else "Row ${'A' + ui.row}") + if (page > 0) ", ${page + 1}" else ""
    val curves = ui.toolbar.presets.getOrNull(ui.preset)?.style == LineStyle.SMOOTH
    val presets = ui.toolbar.presets; val weights = ui.toolbar.weights
    return buildList {
        add(RingButton(Spot.MIDDLE, "Symbols: $rowName. Tap for the next row", glyph = (if (ui.row < 0) "Q" else "${'A' + ui.row}") + if (page > 0) "${page + 1}" else "", stays = true) {
            if (page + 1 < pages) ui.ringPage = page + 1
            else { ui.ringPage = 0; ui.row = if (ui.row < 0) 0 else if (ui.row + 1 < ui.toolbar.rows.size) ui.row + 1 else -1 }
        })
        slots.drop(page * 8).take(8).forEachIndexed { i, s ->
            val sym = session.library.get(s.kind, s.thName)
            add(RingButton(Spot.AROUND[i], sym?.label ?: s.thName, on = ui.slot == s, fills = false, glyph = if (sym == null) "?" else null,
                picture = if (sym == null) null else { { SymbolIcon(sym, session.renderer, Modifier.size(width = 44.dp, height = 26.dp)) } }) { drawWith(ui, s) })
        }
        if (weights.isNotEmpty()) add(RingButton(Spot(11, out = true), "Weight: ${weights.getOrNull(ui.weight)?.name}. Tap for the next", weightIcon(ui.weight, weights.size), stays = true) { ui.weight = (ui.weight + 1) % weights.size })
        if (presets.isNotEmpty()) add(RingButton(Spot(13, out = true), "Preset: ${presets.getOrNull(ui.preset)?.name}. Tap for the next", presets.getOrNull(ui.preset)?.let { presetIcon(it.style) }, stays = true) { ui.preset = (ui.preset + 1) % presets.size })
        add(RingButton(Spot(15, out = true), if (curves) "Smooth curves on: tap to keep lines as drawn" else "Smooth curves off: tap to smooth new lines",
            if (curves) SketchIcons.curvesOn else SketchIcons.curvesOff, tint = if (curves) Field.accent else Field.muted, stays = true) { curvesPreset(presets, !curves)?.let { ui.preset = it } })
        add(RingButton(Spot(1, out = true), "All symbols and changing the rows", SketchIcons.more) { ui.panel = BarPanel.SYMBOLS })
    }
}

/** What is used now and then: the three views, scraps, settings, and the way to the shot list. */
private fun moreRing(model: AppModel, session: SketchSession, ui: SketchUi, share: () -> Unit): List<RingButton> = buildList {
    fun view(at: Spot, v: SketchView, name: String) = add(RingButton(at, viewMenuLabel(v), viewIcon(v), name, on = model.sketchView == v) {
        if (model.sketchView != v) { ui.selected = null; model.sketchView = v }
    })
    add(RingButton(Spot.MIDDLE, "Back to the tools", glyph = "‹", leads = TOOLS_RING))
    view(Spot.N, SketchView.PLAN, "Plan"); view(Spot.NE, SketchView.PROFILE, "Extended"); view(Spot.E, SketchView.PROJECTED, "Projected")
    if (session.view == SketchView.PROJECTED) add(RingButton(Spot.SE, session.facing?.let { "Facing ${cavesurvey.core.plot.bearingLabel(it)}" } ?: "Facing", SketchIcons.facing, "Facing") { ui.facingOpen = true })
    add(RingButton(Spot.S, "Drawing settings", SketchIcons.settings, "Settings", tint = if (session.warnings.isNotEmpty()) Field.danger else null) { ui.panel = BarPanel.SETTINGS })
    add(RingButton(Spot.SW, "Scraps: ${session.nameOf(session.scrap)}", SketchIcons.scraps, "Scraps", on = ui.scrapsOpen) { ui.scrapsOpen = !ui.scrapsOpen })
    add(RingButton(Spot.W, "Shot list", ShotListIcons.shots, "Shots") { model.closeSketch() })
    add(RingButton(Spot.NW, "Paper size", SketchIcons.paper, "Paper") { ui.view.paper() })
    // Further out: what isn't about the drawing itself.
    add(RingButton(Spot(1, out = true), "Share this view as a picture", ShotListIcons.export, "Picture", pick = share))
}

/** The preset: a button showing the one in use, with the others on a menu under it. */
@Composable
private fun PresetButton(ui: SketchUi) {
    val presets = ui.toolbar.presets
    val now = presets.getOrNull(ui.preset) ?: return
    Box {
        var open by remember { mutableStateOf(false) }
        IconTool(presetIcon(now.style), "Preset: ${now.name}", { open = true }, on = open, solid = false)
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = Field.surface) {
            presets.forEachIndexed { i, p ->
                val colour = if (i == ui.preset) Field.accent else Field.text
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(p.name, color = colour) },
                    leadingIcon = { androidx.compose.material3.Icon(presetIcon(p.style), null, tint = colour) },
                    onClick = { open = false; ui.preset = i },
                )
            }
        }
    }
}

/** The line weight: a button showing the one in use, with the others on a menu under it. */
@Composable
private fun WeightButton(ui: SketchUi) {
    val weights = ui.toolbar.weights
    val now = weights.getOrNull(ui.weight) ?: return
    Box {
        var open by remember { mutableStateOf(false) }
        IconTool(weightIcon(ui.weight, weights.size), "Weight: ${now.name}", { open = true }, on = open, solid = false)
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = Field.surface) {
            weights.forEachIndexed { i, w ->
                val colour = if (i == ui.weight) Field.accent else Field.text
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(w.name, color = colour) },
                    leadingIcon = { androidx.compose.material3.Icon(weightIcon(i, weights.size), null, tint = colour) },
                    onClick = { open = false; ui.weight = i },
                )
            }
        }
    }
}

/** The preset the curves switch picks: the first Smooth one when [on], else the first Fine (kept as drawn) one. */
internal fun curvesPreset(presets: List<cavesurvey.core.sketch.Preset>, on: Boolean): Int? {
    val want = if (on) LineStyle.SMOOTH else LineStyle.FINE
    return presets.indexOfFirst { it.style == want }.takeIf { it >= 0 }
        ?: if (!on) presets.indexOfFirst { it.style != LineStyle.SMOOTH }.takeIf { it >= 0 } else null
}

/** Changes what a finger does on the drawing. */
private fun use(ui: SketchUi, m: SketchMode) {
    ui.mode = m
    if (m != SketchMode.SELECT && m != SketchMode.EDIT) ui.selected = null
    if (ui.panel == BarPanel.SETTINGS) ui.panel = null
}

/** The five ways a finger works on the drawing: draw, erase, edit, select and move. */
@Composable
private fun ModeTools(session: SketchSession, ui: SketchUi) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (m in SketchMode.entries) {
            IconTool(m.icon(), m.label, { use(ui, m) }, on = ui.mode == m)
        }
    }
}

/**
 * The bar under the drawing: symbol picking, then how new lines look. The current row's symbols,
 * one tap each to draw with; a button that steps through the rows (A, B, Quick); one that opens
 * all the symbols and changing the slots; then smooth curves, the preset and the weight.
 */
@Composable
private fun SymbolBar(session: SketchSession, ui: SketchUi) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Field.panel).padding(horizontal = 8.dp, vertical = 2.dp)) {
        // One row, unless the look's buttons are so big that fewer than three symbols would show.
        val others = (Field.button + 2.dp) * 5 + 14.dp
        // Side by side has no ring or second page to find a symbol on, so on a phone the row of symbols gets the
        // whole width, and how lines look stays at the right under it.
        if (Field.look.layout == Setout.SIDE && maxWidth - others < 54.dp * 5) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row { SymbolRow(session, ui, Modifier.fillMaxWidth()) }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    RowButton(ui); AllSymbolsButton(session, ui)
                    Text(toolName(session, ui.slot), Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.labelLarge,
                        color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LineLook(ui)
                }
            }
            return@BoxWithConstraints
        }
        if (Field.look.bigTools && maxWidth - others < 54.dp * 3) Column(Modifier.padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { SymbolPicks(session, ui) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(toolName(session, ui.slot), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleMedium,
                    color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LineLook(ui)
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            SymbolPicks(session, ui)
            Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 28.dp).background(Field.line))
            LineLook(ui)
        }
    }
}

/** Draws with [s] from now on. */
private fun drawWith(ui: SketchUi, s: Slot) { ui.slot = s; ui.mode = SketchMode.DRAW; ui.selected = null; ui.panel = null }

/** The row button, the row's symbols, and the button for all of them. */
@Composable
private fun RowScope.SymbolPicks(session: SketchSession, ui: SketchUi) {
    RowButton(ui)
    SymbolRow(session, ui, Modifier.weight(1f))
    AllSymbolsButton(session, ui)
}

/** Steps through the rows of symbols: A, B, … then Quick, then back to A. */
@Composable
private fun RowButton(ui: SketchUi) {
    val rowName = if (ui.row < 0) "Quick" else "Row ${'A' + ui.row}"
    IconTool(null, "Symbols: $rowName. Tap for the next row", {
        ui.row = when {
            ui.row < 0 -> 0
            ui.row + 1 < ui.toolbar.rows.size -> ui.row + 1
            else -> -1
        }
    }, glyph = if (ui.row < 0) "Q" else "${'A' + ui.row}", solid = false)
}

/** The symbols of the row now showing, one tap each to draw with. */
@Composable
private fun SymbolRow(session: SketchSession, ui: SketchUi, modifier: Modifier) {
    val slots = if (ui.row < 0) ui.toolbar.quick else ui.toolbar.rows.getOrElse(ui.row) { emptyList() }
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(if (Field.look.bigTools) 6.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        for (s in slots) {
            val sym = session.library.get(s.kind, s.thName)
            IconTool(null, sym?.label ?: s.thName, { drawWith(ui, s) }, on = ui.slot == s, solid = false, width = maxOf(52.dp, Field.button + 4.dp), glyph = if (sym == null) "?" else null,
                content = if (sym != null) { { SymbolIcon(sym, session.renderer, Modifier.size(width = 44.dp, height = 26.dp)) } } else null)
        }
    }
}

@Composable
private fun AllSymbolsButton(session: SketchSession, ui: SketchUi) {
    IconTool(SketchIcons.more, "All symbols and changing the rows (now ${toolName(session, ui.slot)})",
        { ui.panel = if (ui.panel == BarPanel.SYMBOLS) null else BarPanel.SYMBOLS },
        on = ui.panel == BarPanel.SYMBOLS, solid = false)
}

/**
 * A bar panel, over the drawing next to the bar it opened from. A tap anywhere else on the drawing closes it,
 * so it never gets in the way of the next stroke for long.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.BarPanelOverCanvas(session: SketchSession, ui: SketchUi, which: BarPanel) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); ui.panel = null } })
    Column(
        // Symbols open up from the bar under the drawing; settings drop down from the top bar.
        Modifier.align(if (which == BarPanel.SYMBOLS) Alignment.BottomStart else Alignment.TopEnd).padding(8.dp)
            .widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 380.dp)
            .background(Field.panel, RoundedCornerShape(14.dp)).verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (which) {
            BarPanel.SYMBOLS -> SymbolsPanel(session, ui)
            BarPanel.SETTINGS -> SettingsPanel(session, ui)
        }
    }
}

/** The rows of toolbar slots, the whole symbol list, and changing the slots. */
@Composable
private fun SymbolsPanel(session: SketchSession, ui: SketchUi) {
    Label(if (ui.editingSlots) "Tap a slot to change it" else "Symbol: ${toolName(session, ui.slot)}")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ui.toolbar.rows.indices.forEach { r -> Chip("Row ${'A' + r}", ui.row == r, Modifier.weight(1f)) { ui.row = r } }
        Chip("Quick", ui.row == -1, Modifier.weight(1f)) { ui.row = -1 }
    }
    val slots = if (ui.row < 0) ui.toolbar.quick else ui.toolbar.rows.getOrElse(ui.row) { emptyList() }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        slots.forEachIndexed { i, s ->
            val sym = session.library.get(s.kind, s.thName)
            SlotButton(sym, s, on = !ui.editingSlots && ui.slot == s, renderer = session.renderer) {
                if (ui.editingSlots) ui.picker = PickerFor.SlotAt(ui.row, i)
                else drawWith(ui, s)
            }
        }
        if (ui.editingSlots) SlotButton(null, null, on = false, renderer = session.renderer) { ui.picker = PickerFor.SlotAt(ui.row, slots.size) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BigButton("All symbols", { ui.picker = PickerFor.Tool; ui.panel = null }, Modifier.weight(1f))
        Chip(if (ui.editingSlots) "Done" else "Change slots", ui.editingSlots, Modifier.weight(1f)) { ui.editingSlots = !ui.editingSlots }
    }
}

/** Drawing scale and pen only: chosen now and then, so kept out of the bar. Preset and weight have buttons in the bar under the drawing. */
@Composable
private fun SettingsPanel(session: SketchSession, ui: SketchUi) {
    Label("Drawing scale")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (r in DrawingScale.choices(session.lengthUnit)) {
            Chip(SketchScale.ratioLabel(r, session.lengthUnit), session.drawingRatio == r, Modifier.weight(1f)) { session.setDrawingScale(r) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Pen only", ui.penOnly, Modifier.weight(1f)) { ui.penOnly = !ui.penOnly }
        if (session.unsaved > 0) BigButton("Save again", { session.retry() }, Modifier.weight(1f), danger = true)
    }
    if (session.held) {
        // Kept as drawn earlier; this asks again with the latest positions.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Kept as drawn after a loop change", Modifier.weight(1f), color = Field.muted, style = MaterialTheme.typography.bodySmall)
            ToolButton("Reshape…", { session.review() })
        }
    }
    if (session.warnings.isNotEmpty()) {
        Text(session.warnings.joinToString("\n"), color = Field.warnText, style = MaterialTheme.typography.bodySmall)
    }
    val tip = when (ui.mode) {
        SketchMode.DRAW -> "Draw with one finger or the pen. Two fingers move and zoom. The pen's side button erases."
        SketchMode.ERASE -> "Drag over the dots to erase those points; a line is cut where they go. Undo puts them back."
        SketchMode.EDIT -> "Tap a line to reshape it: drag near any of its points, or the line between them, to move it there."
        SketchMode.SELECT -> "Tap an item to change it. Drag one of its points, or the item, to move it."
        SketchMode.PAN -> "Drag to move the view. Two fingers zoom."
    }
    Text(tip + if (Field.look.layout == Setout.RADIAL) " Flick from a round button to pick without opening its ring. Two fingers tapped, a right click or a tap with the pen's side button held opens the tools where you are."
        else " Hold any icon to see its name.", color = Field.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Label(text: String) {
    Text(text, color = Field.muted, style = MaterialTheme.typography.labelMedium)
}

/** A toolbar slot: a picture of the symbol and its name. An empty one adds a slot. */
@Composable
private fun SlotButton(sym: SketchSymbol?, slot: Slot?, on: Boolean, renderer: SketchRenderer, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.width(68.dp).heightIn(min = 58.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(3.dp),
        border = if (on) BorderStroke(2.dp, Field.accent) else null,
        colors = ButtonDefaults.buttonColors(containerColor = Field.raised, contentColor = Field.text),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (sym != null) SymbolIcon(sym, renderer, Modifier.size(width = 58.dp, height = 32.dp))
            else Text("+", style = MaterialTheme.typography.titleLarge, color = Field.accent)
            Text(sym?.label ?: slot?.thName ?: "Add", style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                maxLines = 1, softWrap = false, color = if (on) Field.accent else Field.text)
        }
    }
}

private val iconCache = HashMap<String, List<Mark>>()

/**
 * A small picture of a symbol, drawn by the same renderer as the sketch. Lines that look alike
 * (wall and detail) get their letter beside the picture.
 */
@Composable
fun SymbolIcon(sym: SketchSymbol, renderer: SketchRenderer, modifier: Modifier) {
    val mark = (sym as? LineSymbol)?.mark
    if (mark == null) { SymbolPicture(sym, renderer, modifier); return }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(mark, color = LocalContentColor.current, maxLines = 1,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = fixed(15), fontWeight = FontWeight.Bold))
        Spacer(Modifier.size(2.dp))
        SymbolPicture(sym, renderer, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun SymbolPicture(sym: SketchSymbol, renderer: SketchRenderer, modifier: Modifier) {
    val marks = remember(sym.kind, sym.thName) {
        iconCache.getOrPut("${sym.kind.word}/${sym.thName}") {
            val item: SketchItem = when (sym) {
                is LineSymbol -> LineItem(1, sym.thName, Ink(2.0), listOf(Node(P2(0.0, 0.0)), Node(P2(0.6, -0.12), P2(0.2, 0.0), P2(0.4, -0.12)),
                    Node(P2(1.2, 0.0), P2(0.8, -0.12), P2(1.0, 0.0))))
                is AreaSymbol -> AreaItem(1, sym.thName, Ink(2.0), listOf(P2(0.0, 0.0), P2(1.0, 0.0), P2(1.0, 0.6), P2(0.0, 0.6)).map { Node(it) })
                is PointSymbol -> PointItem(1, sym.thName, Ink(2.0), Node(P2(0.0, 0.0)), text = if (sym.hasText && sym.frame == null) "Aa" else null)
            }
            // Icons keep one look whatever the drawing scale: drawn at the symbol set's own sizes.
            SketchRenderer(renderer.library).render(item)
        }
    }
    Canvas(modifier) {
        var b: PageBox? = null
        for (m in marks) if (m !is Mark.Text) SketchSvg.markBounds(m)?.let { mb -> b = b?.union(mb) ?: mb }
        val box = b ?: return@Canvas
        val s = min(size.width / max(box.width, 0.05), size.height / max(box.height, 0.05)).toFloat() * 0.85f
        val sm = toScreenMarks(marks, Field.look.ink)
        withTransform({
            translate(size.width / 2f - box.centerX.toFloat() * s, size.height / 2f - ((box.top + box.bottom) / 2).toFloat() * s)
            scale(s / CM, s / CM, pivot = Offset.Zero)
        }) { drawMarks(sm) }
        if (marks.any { it is Mark.Text } && (sym as? PointSymbol)?.frame == null) {
            drawCircle(Field.text, radius = 3f, center = Offset(size.width / 2f, size.height / 2f))
        }
    }
}

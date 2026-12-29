package cavesurvey.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import cavesurvey.core.Lrud
import cavesurvey.core.formats.ExportData
import cavesurvey.core.plot.DepthBands
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.plot.Layout
import cavesurvey.core.Lengths
import cavesurvey.core.plot.Profile
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.plot.SurveyLayout
import cavesurvey.core.plot.ProjectedProfile
import cavesurvey.core.plot.Reach
import cavesurvey.core.plot.Turn
import cavesurvey.core.plot.Xyz
import cavesurvey.core.plot.normalizeBearing
import cavesurvey.core.sketch.ProjectedFacing
import kotlinx.coroutines.delay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The lineplot's views: the plan, the extended profile (unrolled along the passage), the
 * projected profile (seen from the side facing a bearing the person picks) and the 3D view,
 * which turns the whole survey in the hand.
 */
enum class PlotView(val label: String) {
    PLAN("Plan"), PROFILE("Profile"), PROJECTED("Projected"), TURN("3D");

    /** Views drawn by turning the survey ([Turn]) rather than laid flat. */
    val turns: Boolean get() = this == PROJECTED || this == TURN
}

/**
 * Everything the plot draws, in metres with y up: east and north for the plan, distance
 * along the passage and height for the profile. Built once per survey change and view.
 */
private class Drawing(
    val names: List<String>,
    /** Each station's x and y, one after the other. */
    val stations: FloatArray,
    /** Lines, four numbers each: x and y of both ends. */
    val legs: FloatArray,
    val surface: FloatArray,
    val closers: FloatArray,
    val splays: FloatArray,
    val bounds: Rect?,
    val origin: String?,
    /** Legs on the far side of a turning view, drawn fainter so the near side reads in front. */
    val far: FloatArray = FloatArray(0),
    /**
     * The plot fits itself to the screen again when this changes. A turning view keeps the
     * same key (and the same bounds) at every turn, so it turns in place instead of jumping.
     */
    val fitKey: Any? = null,
    /** The turn this was drawn at, for the compass axes; null for the plan and extended profile. */
    val turn: Turn? = null,
    /** The legs with their own place in this view, where a leg isn't simply drawn from station to station. */
    private val placed: Map<Set<String>, FloatArray> = emptyMap(),
    /** With colouring by depth: the legs and the stations again, sorted into bands of height. */
    val deep: DeepNumbers? = null,
) {
    fun station(i: Int) = Offset(stations[2 * i], stations[2 * i + 1])

    private val index by lazy { HashMap<String, Int>(names.size * 2).also { for ((i, n) in names.withIndex()) it[n] = i } }

    /** Where the [legs], each between two stations, are drawn: four numbers for each that is. */
    fun placesOf(legs: Collection<Pair<String, String>>): FloatArray {
        val out = PointNumbers()
        for ((a, b) in legs) {
            val own = if (placed.isEmpty()) null else placed[setOf(a, b)]
            if (own != null) { out.add(own[0], own[1]); out.add(own[2], own[3]); continue }
            val i = index[a] ?: continue; val j = index[b] ?: continue
            out.add(stations[2 * i], stations[2 * i + 1]); out.add(stations[2 * j], stations[2 * j + 1])
        }
        return out.toArray()
    }
}

/** Collects points as plain numbers, the way the screen draws them, with nothing made per point. */
private class PointNumbers {
    private var numbers = FloatArray(256)
    private var size = 0
    fun add(x: Double, y: Double) = add(x.toFloat(), y.toFloat())
    fun add(x: Float, y: Float) {
        if (size + 2 > numbers.size) numbers = numbers.copyOf(numbers.size * 2)
        numbers[size++] = x; numbers[size++] = y
    }
    fun toArray(): FloatArray = numbers.copyOf(size)
}

/** Legs and stations by the band of depth they are in; a leg through several is cut between them. */
private class DeepNumbers(val bands: DepthBands) {
    private val lines = Array(bands.count) { PointNumbers() }
    private val points = Array(bands.count) { PointNumbers() }
    fun leg(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) = bands.split(z0, z1) { a, b, k ->
        lines[k].add(x0 + (x1 - x0) * a, y0 + (y1 - y0) * a); lines[k].add(x0 + (x1 - x0) * b, y0 + (y1 - y0) * b)
    }
    fun station(x: Double, y: Double, z: Double) = points[bands.of(z)].add(x, y)
    val legs: List<FloatArray> by lazy { lines.map { it.toArray() } }
    val stations: List<FloatArray> by lazy { points.map { it.toArray() } }
}

private class PlotData(val layout: Layout, val profile: Profile) {
    val names: List<String> = layout.stations.keys.toList()
    val bands: DepthBands = DepthBands.of(layout)
    /** How far the survey reaches from its middle, for keeping turning views on screen. */
    val reach: Reach = Reach.of(layout)
    /** The bearing that sees the cave broadside. */
    val bestFacing: Double = ProjectedProfile.bestFacing(layout)
}

/** The zoom of a drawing, for buttons that aren't on the drawing itself. */
class ViewControls {
    var zoomIn: () -> Unit = {}
    var zoomOut: () -> Unit = {}
    var fit: () -> Unit = {}
    /** Zooms to true paper size, where the drawing has one. */
    var paper: () -> Unit = {}
}

/** How a plot sits on the screen. */
enum class PlotFrame {
    /** A screen of its own, with a back button and the survey's name. */
    SCREEN,
    /** Beside something else: its toolbar and the drawing only. */
    PANE,
    /** Behind everything: the drawing fills the window and its controls are one small menu. */
    MAP,
    /** A screen of its own with no bars: the drawing fills it, and its controls are on a ring. */
    RING,
    /** A small plot to glance at: the drawing alone, always fitted. */
    GLANCE,
}

/** The lineplot's test tag, in whatever frame it is. */
internal const val PLOT_TAG = "plot"

/**
 * The lineplot: plan and extended profile of the survey's legs and splays. It only reads the
 * shots already in memory; nothing here can write to the survey folder.
 *
 * [method] places the stations. Today that is a simple traverse; Survex's cavern takes its
 * place in a later phase.
 */
@Composable
fun PlotScreen(
    model: AppModel,
    method: SurveyLayout = SimpleTraverse,
    initialView: PlotView = PlotView.PLAN,
    /** For the screen pictures: start at this bearing, and hold the swivel tipped as if being picked. */
    initialFacing: Double? = null,
    holdSwivel: Boolean = false,
    /** For the screen pictures: start with this station picked. */
    initialStation: String? = null,
    frame: PlotFrame = PlotFrame.SCREEN,
    /** With [PlotFrame.MAP], the room other things floating over the plot take at each edge. */
    clear: PaddingValues = PaddingValues(0.dp),
    /** Whether it answers the zoom keys; not when it only stands beside the drawing being worked on. */
    keys: Boolean = true,
) {
    val survey = model.survey ?: return
    // Keyed on the shots themselves, so typing an LRUD doesn't redraw the plot or move the view.
    val shots = remember(model.revision) { survey.shots }
    val many = shots.size >= MANY_SHOTS
    val data = rememberWorkedOut<Result<PlotData>?>(many, null, shots, method) {
        runCatching {
            val layout = method.layout(survey.info, shots)
            PlotData(layout, ExtendedProfile.unfold(layout, shots))
        }
    }
    var view by remember { mutableStateOf(initialView) }
    val ring = remember { RingState() }
    val controls = remember { ViewControls() }
    var showSplays by remember { mutableStateOf(true) }
    var showLabels by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf(initialStation) }
    val plot = data?.getOrNull()
    // Positions are in metres; lengths are shown in the survey's own unit.
    val unit = survey.info.lengthUnit
    // Passage sizes: as typed, or estimated from the splays.
    val typedLruds = remember(model.revision) { survey.typedLruds }
    val sizes = rememberWorkedOut<ExportData?>(many, null, shots, typedLruds) { runCatching { ExportData(survey.info, shots, typedLruds) }.getOrNull() }
    // The projected profile's bearing: the projected sketch's if one is saved, else broadside to
    // the cave. Changing it here is only a look; it is not saved (the sketch has its own Facing).
    val savedFacing = remember(survey.folder) { runCatching { ProjectedFacing.load(survey.folder) }.getOrNull() }
    var facing by remember { mutableStateOf(initialFacing ?: savedFacing) }
    val shownFacing = facing ?: savedFacing ?: plot?.bestFacing ?: 0.0
    // Picking a bearing tips the plot forward so it is seen swivelling, then it settles level.
    var picking by remember { mutableStateOf(holdSwivel) }
    var pickTouch by remember { mutableIntStateOf(0) }
    LaunchedEffect(pickTouch) {
        if (pickTouch > 0 && !holdSwivel) { delay(SWIVEL_SETTLE_MS); picking = false }
    }
    val swivelTilt by animateFloatAsState(if (picking) SWIVEL_TILT else 0f, tween(350), label = "swivel")
    // The 3D view: its own bearing and how far it looks down; it starts looking the same way as the projected profile.
    var turnFacing by remember { mutableStateOf<Double?>(initialFacing) }
    var turnTilt by remember { mutableDoubleStateOf(30.0) }
    var spin by remember { mutableStateOf(false) }
    val shownTurnFacing = turnFacing ?: shownFacing
    LaunchedEffect(spin, view) {
        if (!spin || view != PlotView.TURN) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            turnFacing = normalizeBearing((turnFacing ?: shownFacing) + (now - last) / 1e9 * 24.0)
            last = now
        }
    }
    val turn = when (view) {
        PlotView.PROJECTED -> Turn(shownFacing, swivelTilt.toDouble())
        PlotView.TURN -> Turn(shownTurnFacing, turnTilt)
        else -> null
    }
    val byDepth = model.depthColours
    val drawing = remember(plot, view, turn, byDepth) {
        plot?.let {
            val deep = if (byDepth) DeepNumbers(it.bands) else null
            when (view) {
                PlotView.PLAN -> planDrawing(it.layout, deep)
                PlotView.PROFILE -> profileDrawing(it, deep)
                PlotView.PROJECTED, PlotView.TURN -> turnDrawing(it, turn!!, view, deep)
            }
        }
    }

    // Every leg of a loop that closes badly stands out, and the one most likely wrong most of all.
    val bad = rememberBadLoops(model)
    val badLegs = remember(bad) { bad.flatMapTo(LinkedHashSet()) { it.legs } }
    val badLoops = remember(drawing, badLegs) { drawing?.takeIf { badLegs.isNotEmpty() }?.placesOf(badLegs) ?: FloatArray(0) }
    val toCheck = remember(bad) { bad.mapNotNull { it.suspects.firstOrNull() }.map { it.from to it.to } }
    val wrong = remember(drawing, toCheck) { drawing?.takeIf { toCheck.isNotEmpty() }?.placesOf(toCheck) ?: FloatArray(0) }

    BoxWithConstraints(Modifier.fillMaxSize().testTag(PLOT_TAG)) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            val toggles: @Composable (Modifier) -> Unit = { m ->
                ViewToggles(view, { view = it; selected = null }, showSplays, { showSplays = it }, showLabels, { showLabels = it }, byDepth, model::toggleDepthColours, m)
            }
            if (frame == PlotFrame.SCREEN) Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton({ model.closePlot() }, "Back to shots")
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(survey.info.name, style = MaterialTheme.typography.titleMedium, color = Field.text, maxLines = 1)
                    Text(summary(plot?.layout, unit), style = MaterialTheme.typography.bodySmall, color = Field.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (wide) {
                    Spacer(Modifier.size(8.dp))
                    toggles(Modifier)
                }
            }
            if (frame == PlotFrame.PANE) toggles(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp))
            if (frame == PlotFrame.SCREEN && !wide) {
                toggles(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 4.dp))
            }
            // On a map the controls below float under the menu instead.
            val bars = frame == PlotFrame.SCREEN || frame == PlotFrame.PANE
            if (bars && view == PlotView.PROJECTED && plot != null) {
                FacingPicker(shownFacing, plot.bestFacing, { facing = it }, { picking = true; pickTouch++ },
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp))
            }
            val onTop = { spin = false; turnFacing = 0.0; turnTilt = 90.0 }
            val onSide = { spin = false; turnTilt = 0.0 }
            val turned = "${facingLabel(shownTurnFacing)} · looking ${fmt(kotlin.math.abs(turnTilt), 0)}° ${if (turnTilt >= 0) "down" else "up"}"
            val turnControls: @Composable (Modifier) -> Unit = { m ->
                TurnControls(onTop, onSide, spin = spin, onSpin = { spin = !spin }, readout = turned, modifier = m)
            }
            fun face(b: Double) { picking = true; pickTouch++; facing = normalizeBearing(kotlin.math.round(b)) }
            if (bars) {
                if (view == PlotView.TURN && plot != null) turnControls(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp))
                HorizontalDivider(color = Field.line)
            }
            val body: @Composable BoxScope.() -> Unit = {
                val failure = data?.exceptionOrNull()
                when {
                    data == null -> Message("Drawing the survey…")
                    failure != null -> Message("The plot could not be drawn (${failure.message}). Your shots are not affected.")
                    drawing == null || drawing.names.isEmpty() ->
                        Message("No shots to draw yet. Add a leg on the shot list and it shows here.")
                    else -> PlotCanvas(drawing, view, showSplays, showLabels, selected, { selected = it }, unit, clear, frame, keys, controls, badLoops, wrong, toCheck.take(3).flatMap { listOf(it.first, it.second) },
                        onTurn = { dx, dy ->
                            spin = false
                            turnFacing = normalizeBearing((turnFacing ?: shownFacing) + dx)
                            turnTilt = (turnTilt + dy).coerceIn(-90.0, 90.0)
                        },
                        info = {
                            // Over a map only a picked station says anything: the hints would cover it.
                            if (bars || selected != null) InfoPanel(plot!!, view, selected, unit, bad.isNotEmpty() && selected == null, {
                                BadLoopNote(bad.first(), survey.info, others = false)
                            }) { station ->
                                LrudEditor(station, typedLruds[station], sizes?.estimated?.get(station), unit) {
                                    model.setLrud(station, it)
                                }
                            } else if (bad.isNotEmpty() && frame != PlotFrame.GLANCE) Column(
                                Modifier.background(Field.panel.copy(alpha = 0.92f), RoundedCornerShape(Field.corner)).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)) { BadLoopNote(bad.first(), survey.info, others = false) }
                        })
                }
                if (frame == PlotFrame.MAP) Column(Modifier.align(Alignment.TopStart).padding(clear).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ViewMenu(view, { view = it; selected = null }, showSplays, { showSplays = it }, showLabels, { showLabels = it }, byDepth, model::toggleDepthColours)
                    val float = Modifier.widthIn(max = 460.dp).background(Field.panel.copy(alpha = 0.9f), RoundedCornerShape(Field.corner)).padding(6.dp)
                    if (view == PlotView.PROJECTED && plot != null) FacingPicker(shownFacing, plot.bestFacing, { facing = it }, { picking = true; pickTouch++ }, float)
                    if (view == PlotView.TURN && plot != null) turnControls(float)
                }
                if (frame == PlotFrame.RING) Column(Modifier.align(Alignment.TopStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Clear of the north arrow in the other corner.
                    Row(Modifier.padding(end = 72.dp), verticalAlignment = Alignment.CenterVertically) {
                        BackButton({ model.closePlot() }, "Back to shots")
                        Spacer(Modifier.size(8.dp))
                        Column(Modifier.background(Field.background.copy(alpha = 0.78f), RoundedCornerShape(Field.corner)).padding(horizontal = 6.dp)) {
                            Text("${survey.info.name} · ${view.label}", style = MaterialTheme.typography.labelLarge, color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(summary(plot?.layout, unit), style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (view == PlotView.TURN && plot != null) Text(turned, style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (view == PlotView.PROJECTED && plot != null) FacingPicker(shownFacing, plot.bestFacing, { facing = it }, { picking = true; pickTouch++ },
                        Modifier.padding(end = 64.dp).widthIn(max = 460.dp).floating().padding(6.dp), steps = false)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                if (frame == PlotFrame.RING) RingLayer(ring, listOf(ringPuck("plot", "Plot menu")), here = "plot", rings = {
                    listOf(
                        closeRing(ring),
                        RingButton(Spot.N, "Plan", SketchIcons.plan, "Plan", on = view == PlotView.PLAN) { view = PlotView.PLAN; selected = null },
                        RingButton(Spot.NE, "Extended profile", SketchIcons.profile, "Profile", on = view == PlotView.PROFILE) { view = PlotView.PROFILE; selected = null },
                        RingButton(Spot.E, "Projected profile", SketchIcons.projected, "Projected", on = view == PlotView.PROJECTED) { view = PlotView.PROJECTED; selected = null },
                        RingButton(Spot.SE, "3D view", SketchIcons.facing, "3D", on = view == PlotView.TURN) { view = PlotView.TURN; selected = null },
                        RingButton(Spot.S, "Fit the drawing", SketchIcons.fit, "Fit") { controls.fit() },
                        RingButton(Spot.SW, if (showLabels) "Station names shown: tap to hide" else "Station names hidden: tap to show", glyph = "1a", name = "Names", tint = if (showLabels) Field.accent else null) { showLabels = !showLabels },
                        if (showSplays) RingButton(Spot.W, "Splays shown: tap to hide", ShotListIcons.splays, "Splays", tint = Field.accent) { showSplays = false }
                            else RingButton(Spot.W, "Splays hidden: tap to show", ShotListIcons.splaysHidden, "Splays") { showSplays = true },
                        RingButton(Spot.NW, "Sketch", ShotListIcons.sketch, "Sketch") { model.openSketch() },
                        RingButton(Spot(5, out = true), if (byDepth) "Colored by depth: tap for plain" else "Color by depth", ShotListIcons.depth, "Depth",
                            tint = if (byDepth) Field.accent else null) { model.toggleDepthColours() },
                        RingButton(Spot(13, out = true), "Zoom out", glyph = "−", stays = true) { controls.zoomOut() },
                        RingButton(Spot(15, out = true), "Zoom in", glyph = "+", stays = true) { controls.zoomIn() },
                    ) + when {
                        // What only this view has goes either side of the zoom, and the ring stays open for the next step.
                        plot == null -> emptyList()
                        view == PlotView.TURN -> listOf(
                            RingButton(Spot(11, out = true), "Look from the side", SketchIcons.fromSide, "Level", stays = true, pick = onSide),
                            RingButton(Spot(1, out = true), "Look straight down", SketchIcons.fromTop, "Top", stays = true, pick = onTop),
                            RingButton(Spot(3, out = true), if (spin) "Turning: tap to stop" else "Turn slowly", SketchIcons.spin, "Spin", tint = if (spin) Field.accent else null, stays = true) { spin = !spin },
                        )
                        view == PlotView.PROJECTED -> listOf(
                            RingButton(Spot(11, out = true), "Face 5° less", glyph = "−5°", stays = true) { face(shownFacing - 5) },
                            RingButton(Spot(1, out = true), "Face 5° more", glyph = "+5°", stays = true) { face(shownFacing + 5) },
                            RingButton(Spot(3, out = true), "Best: broadside to the cave", SketchIcons.facing, "Best", stays = true,
                                tint = if (kotlin.math.round(shownFacing) == kotlin.math.round(plot.bestFacing)) Field.accent else null) { face(plot.bestFacing) },
                        )
                        else -> emptyList()
                    }
                }) { Box(Modifier.fillMaxSize(), content = body) } else body()
            }
        }
    }
}

/** The plot's whole toolbar as one button with a menu, for a plot that fills the screen. */
@Composable
private fun ViewMenu(view: PlotView, onView: (PlotView) -> Unit, splays: Boolean, onSplays: (Boolean) -> Unit,
                     labels: Boolean, onLabels: (Boolean) -> Unit, depth: Boolean, onDepth: () -> Unit) {
    Box {
        var open by remember { mutableStateOf(false) }
        ToolButton("${view.label} ▾", { open = true })
        DropdownMenu(open, { open = false }, containerColor = Field.raised) {
            @Composable
            fun line(label: String, on: Boolean, pick: () -> Unit) = DropdownMenuItem(
                text = { Text(label + if (on) "  ✓" else "", style = MaterialTheme.typography.bodyLarge, color = if (on) Field.accent else Field.text) },
                onClick = pick, modifier = Modifier.heightIn(min = Field.touch))
            for (v in PlotView.entries) line(v.label, v == view) { open = false; onView(v) }
            HorizontalDivider(color = Field.line)
            line("Splays", splays) { onSplays(!splays) }
            line("Station names", labels) { onLabels(!labels) }
            line("Color by depth", depth, onDepth)
        }
    }
}

@Composable
private fun ViewToggles(
    view: PlotView, onView: (PlotView) -> Unit,
    splays: Boolean, onSplays: (Boolean) -> Unit,
    labels: Boolean, onLabels: (Boolean) -> Unit,
    depth: Boolean, onDepth: () -> Unit,
    modifier: Modifier,
) {
    // Plan and Profile fill amber when chosen; Splays and Labels are switches with an amber edge when on.
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (v in PlotView.entries) ToolButton(v.label, { onView(v) }, on = view == v)
        Spacer(Modifier.size(6.dp))
        ToolButton("Splays", { onSplays(!splays) }, on = splays, solid = false)
        ToolButton("Labels", { onLabels(!labels) }, on = labels, solid = false)
        ToolButton("Depth", onDepth, on = depth, solid = false)
    }
}

/** Under the 3D view's toolbar: look straight down or level, spin slowly, and which way it is turned. */
@Composable
private fun TurnControls(onTop: () -> Unit, onSide: () -> Unit, spin: Boolean, onSpin: () -> Unit, readout: String, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolButton("Top", onTop)
        ToolButton("Level", onSide)
        ToolButton("Spin", onSpin, on = spin, solid = false)
        Spacer(Modifier.size(4.dp))
        Text(readout, style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 2)
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Field.muted)
    }
}

@Composable
private fun PlotCanvas(
    drawing: Drawing,
    view: PlotView,
    showSplays: Boolean,
    showLabels: Boolean,
    selected: String?,
    onSelect: (String?) -> Unit,
    unit: String,
    clear: PaddingValues,
    frame: PlotFrame,
    keys: Boolean,
    controls: ViewControls,
    /** The legs of loops that close badly, four numbers each, and of those the ones most likely wrong. */
    badLoops: FloatArray,
    wrong: FloatArray,
    /** Stations whose names go on before the others', where there isn't room for all. */
    namedFirst: List<String>,
    /** Called as one finger drags the 3D view: degrees to turn the bearing and the tilt by. */
    onTurn: (Double, Double) -> Unit,
    info: @Composable () -> Unit,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) } // screen pixels per metre
    var fitScale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) } // where the world's 0,0 sits on screen
    var infoHeight by remember { mutableIntStateOf(0) }
    // Once the user pans or zooms, the view stays put when the notes or the keyboard change size.
    var userMoved by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density
    // Room for the scale bar's, north arrow's and compass axes' lettering, measured every frame.
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val look = Field.look
    val labelStyle = TextStyle(color = Field.text, fontSize = 15.sp * look.textScale, fontWeight = FontWeight.SemiBold)
    val smallStyle = TextStyle(color = Field.muted, fontSize = 14.sp * look.textScale)
    val axisStyle = remember(look) { smallStyle.copy(fontWeight = FontWeight.SemiBold) }
    // Station names look the same in every view and at every turn, so each is measured once.
    val labels = remember(density, look) { HashMap<String, TextLayoutResult>() }
    val paint = remember { Paint() }
    val current by rememberUpdatedState(drawing)
    val select by rememberUpdatedState(onSelect)
    val turnBy by rememberUpdatedState(onTurn)
    val turning by rememberUpdatedState(view == PlotView.TURN)

    val clearLeft = with(LocalDensity.current) { clear.calculateLeftPadding(LayoutDirection.Ltr).toPx() }
    val clearRight = with(LocalDensity.current) { clear.calculateRightPadding(LayoutDirection.Ltr).toPx() }
    val clearTop = with(LocalDensity.current) { clear.calculateTopPadding().toPx() }
    val clearBottom = with(LocalDensity.current) { clear.calculateBottomPadding().toPx() }

    /** Shows the whole survey in the part of the screen the buttons and notes leave clear. */
    fun fit() {
        val b = drawing.bounds ?: return
        if (canvasSize.width == 0 || canvasSize.height == 0) return
        // What floats over the plot: the window's own things, then the north arrow and the zoom buttons.
        val small = frame == PlotFrame.GLANCE
        val left = 24f * density + clearLeft
        val top = (if (small) 44f else 64f) * density + clearTop
        val right = canvasSize.width - (if (small) 40f else 104f) * density - clearRight
        val bottom = max(canvasSize.height - max(infoHeight.toFloat(), 0f) - clearBottom - 24f * density, top + canvasSize.height * 0.3f)
        val area = Rect(left, top, max(right, left + canvasSize.width * 0.3f), min(bottom, canvasSize.height.toFloat()))
        val w = max(b.width, 2f)
        val h = max(b.height, 2f)
        val s = min(area.width * 0.92f / w, area.height * 0.92f / h).coerceIn(0.05f, 2000f)
        scale = s
        fitScale = s
        pan = Offset(area.center.x - b.center.x * s, area.center.y + b.center.y * s)
    }

    fun zoomBy(factor: Float, around: Offset) {
        val next = (scale * factor).coerceIn(fitScale / 20f, max(fitScale * 400f, 3000f))
        val k = next / scale
        pan = around - (around - pan) * k
        scale = next
    }

    fun autoFit() { if (!userMoved) fit() }

    /**
     * The window changed size. A view someone chose keeps its scale, and when the window is turned
     * or made wider its middle too (the keyboard only takes height, and moves nothing);
     * otherwise the survey is fitted again.
     */
    fun resized(to: IntSize) {
        val from = canvasSize
        canvasSize = to
        if (!userMoved || from.width == 0) fit()
        else if (to.width != from.width) pan += Offset((to.width - from.width) / 2f, (to.height - from.height) / 2f)
    }

    LaunchedEffect(drawing.fitKey ?: drawing) { userMoved = false; fit() }
    LaunchedEffect(clear) { autoFit() }
    if (keys) OnShortcut { key ->
        val centre = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
        when (key) {
            Shortcut.ZOOM_IN -> { userMoved = true; zoomBy(1.6f, centre); true }
            Shortcut.ZOOM_OUT -> { userMoved = true; zoomBy(1 / 1.6f, centre); true }
            Shortcut.FIT -> { userMoved = false; fit(); true }
            else -> false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                // Fit as soon as the size is known, so the first frame drawn already shows the whole survey.
                .onSizeChanged { if (it != canvasSize) resized(it) }
                .wheelZoom { by, at -> userMoved = true; zoomBy(by, at) }
                .pointerInput(Unit) {
                    // Two fingers move and zoom. One finger moves the plot, or in the 3D view turns it:
                    // across turns it round, up and down tips it.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var moved = 0f
                        var zoomed = 1f
                        var started = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val down = event.changes.count { it.pressed }
                            if (down == 0 || event.changes.any { it.isConsumed }) break
                            val zoom = event.calculateZoom()
                            val move = event.calculatePan()
                            if (!started) {
                                moved += move.getDistance()
                                zoomed *= zoom
                                val span = event.calculateCentroidSize(useCurrent = false)
                                started = moved > viewConfiguration.touchSlop ||
                                    kotlin.math.abs(1 - zoomed) * span > viewConfiguration.touchSlop
                            }
                            if (started) {
                                userMoved = true
                                if (down == 1 && turning) {
                                    turnBy(move.x / density * 0.5, move.y / density * 0.5)
                                } else {
                                    val centroid = event.calculateCentroid(useCurrent = false)
                                    if (zoom != 1f) zoomBy(zoom, centroid)
                                    pan += move
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { userMoved = true; zoomBy(2f, it) },
                        onTap = { tap ->
                            val d = current
                            var best: String? = null
                            var bestDist = 36.dp.toPx()
                            for (i in d.names.indices) {
                                val p = d.station(i)
                                val dist = (Offset(pan.x + p.x * scale, pan.y - p.y * scale) - tap).getDistance()
                                if (dist < bestDist) { bestDist = dist; best = d.names[i] }
                            }
                            select(best)
                        },
                    )
                },
        ) {
            val px = density
            withTransform({
                translate(pan.x, pan.y)
                scale(scale, -scale, pivot = Offset.Zero)
            }) {
                val round = StrokeCap.Round
                // A broad band behind a badly closing loop, solid, so where its legs meet looks like the rest.
                drawNumbers(PointMode.Lines, badLoops, lerp(look.background, Field.danger, 0.55f), 12f * px / scale, round, paint)
                if (showSplays) drawNumbers(PointMode.Lines, drawing.splays, Field.muted.copy(alpha = 0.6f), 1.2f * px / scale, round, paint)
                val deep = drawing.deep
                if (deep != null) deep.legs.forEachIndexed { k, part -> drawNumbers(PointMode.Lines, part, look.depthAt(deep.bands.middle(k)), 3.2f * px / scale, round, paint) }
                else {
                    drawNumbers(PointMode.Lines, drawing.far, Field.text.copy(alpha = 0.42f), 2f * px / scale, round, paint)
                    drawNumbers(PointMode.Lines, drawing.legs, Field.text, 2.5f * px / scale, round, paint)
                }
                drawNumbers(PointMode.Lines, drawing.surface, Field.info, 2.5f * px / scale, round, paint)
                val dash = 8f * px / scale
                drawNumbers(PointMode.Lines, drawing.closers, Field.accent, 2f * px / scale, StrokeCap.Butt, paint,
                    PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
                drawNumbers(PointMode.Lines, wrong, Field.danger, 5f * px / scale, round, paint)
                if (deep != null) deep.stations.forEachIndexed { k, part -> drawNumbers(PointMode.Points, part, look.depthAt(deep.bands.middle(k)), 9f * px / scale, round, paint) }
                else drawNumbers(PointMode.Points, drawing.stations, Field.accent, 9f * px / scale, round, paint)
            }

            fun toScreen(p: Offset) = Offset(pan.x + p.x * scale, pan.y - p.y * scale)

            // The start station gets a ring, the chosen one a bigger ring.
            drawing.origin?.let { o ->
                val i = drawing.names.indexOf(o)
                if (i >= 0) drawCircle(Field.good, 9f * px, toScreen(drawing.station(i)), style = Stroke(2.5f * px))
            }
            selected?.let { sname ->
                val i = drawing.names.indexOf(sname)
                if (i >= 0) drawCircle(Field.accent, 16f * px, toScreen(drawing.station(i)), style = Stroke(3f * px))
            }

            if (showLabels) {
                // Labels that would overlap one already drawn are skipped, so a crowded plot
                // stays readable; zoom in to see them. The chosen station's label goes first, then those of a leg to check.
                val placed = LabelSpace(64f * px)
                var drawn = 0
                val first = (listOfNotNull(selected) + namedFirst).map { drawing.names.indexOf(it) }.filter { it >= 0 }
                for (k in -first.size until drawing.names.size) {
                    val i = if (k < 0) first[k + first.size] else k
                    if (drawn >= 400) break
                    val at = toScreen(drawing.station(i))
                    if (at.x < -40 || at.y < -40 || at.x > canvasSize.width + 40 || at.y > canvasSize.height + 40) continue
                    val name = drawing.names[i]
                    val text = labels.getOrPut(name) { measurer.measure(name, labelStyle) }
                    val topLeft = Offset(at.x + 7f * px, at.y - text.size.height - 3f * px)
                    val box = Rect(topLeft, androidx.compose.ui.geometry.Size(text.size.width.toFloat(), text.size.height.toFloat()))
                    if (!placed.tryPlace(box)) continue
                    drawText(text, topLeft = topLeft)
                    drawn++
                }
            }

            // Under the menu on a map, clear of whatever floats at the edges.
            translate(clearLeft, if (frame == PlotFrame.MAP || frame == PlotFrame.RING) size.height - clearBottom - infoHeight - 56f * px else clearTop) {
                scaleBar(scale, px, unit, measurer.measure(barLabel(scale, px, unit), smallStyle))
            }
            translate(-clearRight, clearTop) {
                if (view == PlotView.PLAN) northArrow(px, measurer.measure("N", labelStyle))
                drawing.turn?.let { turnGizmo(it, px, measurer, axisStyle, Offset(size.width - 44f * px, 52f * px)) }
                if (frame != PlotFrame.GLANCE) drawing.deep?.bands?.let { depthKey(it, drawing.origin, look, unit, px, measurer, smallStyle) }
            }
        }

        // Room at the right for the zoom buttons; on a wide screen the notes keep a readable line length.
        Box(Modifier.align(Alignment.BottomStart).padding(clear).padding(10.dp).padding(end = if (frame == PlotFrame.RING) 64.dp else Field.touch + 8.dp).widthIn(max = 560.dp).onSizeChanged {
            if (it.height != infoHeight) { infoHeight = it.height; autoFit() }
        }) { info() }

        val centre = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
        val zoomIn = { userMoved = true; zoomBy(1.6f, centre) }
        val zoomOut = { userMoved = true; zoomBy(1 / 1.6f, centre) }
        val whole = { userMoved = false; fit() }
        SideEffect { controls.zoomIn = zoomIn; controls.zoomOut = zoomOut; controls.fit = whole }
        if (frame != PlotFrame.GLANCE && frame != PlotFrame.RING) Column(
            Modifier.align(Alignment.BottomEnd).padding(clear).padding(8.dp),
        ) { ZoomButtons(zoomIn, zoomOut, whole) }
    }
}

@Composable
private fun InfoPanel(plot: PlotData, view: PlotView, selected: String?, unit: String,
                      /** A loop closes badly: [badLoop] says so in place of the plain line about the miss. */
                      bad: Boolean, badLoop: @Composable () -> Unit,
                      lrud: @Composable (String) -> Unit) {
    val layout = plot.layout
    val u = Lengths.short(unit)
    fun len(metres: Double, decimals: Int) = fmt(Lengths.fromMetres(metres, unit), decimals)
    val lines = buildList {
        val s = selected?.let { layout.stations[it] }
        if (s != null) {
            val o = layout.origin ?: ""
            add("Station ${s.name}: ${len(abs(s.at.x), 1)} $u ${if (s.at.x >= 0) "east" else "west"}, " +
                "${len(abs(s.at.y), 1)} $u ${if (s.at.y >= 0) "north" else "south"}, " +
                "${len(abs(s.at.z), 1)} $u ${if (s.at.z >= 0) "above" else "below"} station $o")
        }
        // The loop to check says enough at once, and takes the room.
        if (bad) return@buildList
        val worst = layout.misclosures.maxByOrNull { it.relative }
        if (worst != null) {
            val others = layout.misclosures.size - 1
            add("Loop ${worst.from}–${worst.to} misses by ${len(worst.error.length, 2)} $u " +
                "(${fmt(worst.relative * 100, 1)}%)" + if (others > 0) ", and ${plural(others, "other loop")}" else "")
        }
        addAll(layout.notes)
        if (s == null) add(when (view) {
            PlotView.PLAN -> "Tap a station to see where it is and its passage size."
            PlotView.PROFILE -> "Extended profile, unrolled left to right."
            // Kept the same at every bearing, so the panel doesn't change size (and refit the plot) while the bearing is picked.
            PlotView.PROJECTED -> "Projected profile: seen from the side, nothing unrolled. Passages running towards you are drawn shorter."
            PlotView.TURN -> "Drag to turn the cave, two fingers to move and zoom. Fainter legs are behind."
        })
        add(if (layout.method == SimpleTraverse.METHOD) "Simple traverse for now, loops not adjusted. Survex comes later."
            else "Positions: ${layout.method}.")
    }
    Column(
        Modifier.background(Field.panel.copy(alpha = 0.92f), RoundedCornerShape(Field.corner)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (bad) badLoop()
        lines.forEachIndexed { i, line ->
            Text(line, style = MaterialTheme.typography.bodySmall,
                color = if (i == 0 && selected != null) Field.text else Field.muted)
            // The chosen station's passage size, under its position.
            if (i == 0 && selected != null && layout.stations[selected] != null) {
                key(selected) { lrud(selected) }
            }
        }
    }
}

/**
 * Left, right, up and down at a station, each in a box to type in. A side typed in shows in
 * white; a side never typed shows the estimate from the splays in grey, or nothing when there
 * are no splays that way. Clearing a box goes back to the estimate. Saved when the keyboard's
 * Done is pressed, when another box is picked, or when the station is left.
 */
@Composable
private fun LrudEditor(station: String, typed: Lrud?, estimate: Lrud?, unit: String, onSave: (Lrud) -> Unit) {
    val texts = remember(station) {
        mutableStateListOf(*(typed ?: Lrud.NONE).sides.map { v -> v?.let { lrudText(it) } ?: "" }.toTypedArray())
    }
    val saved by rememberUpdatedState(typed ?: Lrud.NONE)
    val save by rememberUpdatedState(onSave)
    fun commit() {
        val now = Lrud.of(texts.map { t -> t.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } })
        if (now != saved) save(now)
    }
    DisposableEffect(station) { onDispose { commit() } }
    val focus = LocalFocusManager.current
    val est = estimate?.sides ?: List(4) { null }
    Row(Modifier.padding(top = 4.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom) {
        listOf("L", "R", "U", "D").forEachIndexed { k, label ->
            var focused by remember { mutableStateOf(false) }
            Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = Field.muted)
                BasicTextField(
                    value = texts[k],
                    onValueChange = { v ->
                        val c = v.replace(',', '.')
                        if (c.length <= 6 && c.count { it == '.' } <= 1 && c.all { it.isDigit() || it == '.' }) texts[k] = c
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Field.text, fontSize = 17.sp, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(Field.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal,
                        imeAction = if (k < 3) ImeAction.Next else ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
                    modifier = Modifier.widthIn(max = 58.dp).fillMaxWidth().height(Field.button.coerceAtLeast(44.dp))
                        .border(1.dp, if (focused) Field.accent else Field.line, RoundedCornerShape(6.dp))
                        .onFocusChanged { f -> if (focused && !f.isFocused) commit(); focused = f.isFocused },
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (texts[k].isEmpty()) est[k]?.let {
                                Text(fmt(it, 1), fontSize = 17.sp, color = Field.muted.copy(alpha = 0.75f))
                            }
                            inner()
                        }
                    },
                )
            }
        }
        Text(Lengths.short(unit), style = MaterialTheme.typography.bodySmall, color = Field.muted,
            modifier = Modifier.padding(bottom = 12.dp))
    }
    if (texts.indices.any { texts[it].isEmpty() && est[it] != null }) {
        Text("Grey: estimated from splays. Type to replace.", style = MaterialTheme.typography.labelSmall, color = Field.muted)
    }
}

/** A typed size as it reads back: 1.5, not 1.50. */
private fun lrudText(v: Double): String = fmt(v, 2).trimEnd('0').trimEnd('.')

/** Remembers where labels went, in buckets of screen, to find overlaps quickly. */
private class LabelSpace(private val cell: Float) {
    private val buckets = HashMap<Long, MutableList<Rect>>()
    private inline fun eachKey(r: Rect, use: (Long) -> Unit) {
        for (cx in floor(r.left / cell).toInt()..floor(r.right / cell).toInt())
            for (cy in floor(r.top / cell).toInt()..floor(r.bottom / cell).toInt())
                use((cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL))
    }

    fun tryPlace(r: Rect): Boolean {
        val padded = r.inflate(2f)
        eachKey(padded) { k -> buckets[k]?.let { near -> for (other in near) if (other.overlaps(padded)) return false } }
        eachKey(r) { k -> buckets.getOrPut(k) { ArrayList() } += r }
        return true
    }
}

/** Draws [numbers] (x, y, x, y...) as points or as lines between pairs of points. */
private fun DrawScope.drawNumbers(mode: PointMode, numbers: FloatArray, colour: Color, width: Float, cap: StrokeCap, paint: Paint,
                                  effect: PathEffect? = null) {
    if (numbers.isEmpty()) return
    paint.color = colour
    paint.strokeWidth = width
    paint.strokeCap = cap
    paint.pathEffect = effect
    drawIntoCanvas { it.drawRawPoints(mode, numbers, paint) }
}

private fun summary(layout: Layout?, unit: String): String {
    if (layout == null) return ""
    val stations = layout.stations.size
    val zs = layout.stations.values.map { it.at.z }
    val depth = if (zs.isEmpty()) 0.0 else zs.max() - zs.min()
    val u = Lengths.short(unit)
    return "${plural(stations, "station")} · ${fmt(Lengths.fromMetres(layout.totalLegLength, unit), 1)} $u surveyed · " +
        "${fmt(Lengths.fromMetres(depth, unit), 1)} $u deep"
}

private fun planDrawing(l: Layout, deep: DeepNumbers? = null): Drawing {
    val stations = PointNumbers()
    for (st in l.stations.values) stations.add(st.at.x, st.at.y)
    val legs = PointNumbers()
    val surface = PointNumbers()
    for (leg in l.legs) with(if (leg.surface) surface else legs) { add(leg.start.x, leg.start.y); add(leg.end.x, leg.end.y) }
    if (deep != null) {
        for (leg in l.legs) if (!leg.surface) deep.leg(leg.start.x, leg.start.y, leg.start.z, leg.end.x, leg.end.y, leg.end.z)
        for (st in l.stations.values) deep.station(st.at.x, st.at.y, st.at.z)
    }
    val splays = PointNumbers()
    for (s in l.splays) { splays.add(s.start.x, s.start.y); splays.add(s.end.x, s.end.y) }
    val at = stations.toArray(); val shots = splays.toArray()
    return Drawing(l.stations.keys.toList(), at, legs.toArray(), surface.toArray(), FloatArray(0), shots, bounds(at, shots), l.origin, deep = deep)
}

private fun profileDrawing(d: PlotData, deep: DeepNumbers? = null): Drawing {
    val p = d.profile
    val stations = PointNumbers()
    for (sz in p.stations.values) stations.add(sz.s, sz.z)
    val legs = PointNumbers()
    val closers = PointNumbers()
    for (leg in p.legs) with(if (leg.closesLoop) closers else legs) { add(leg.start.s, leg.start.z); add(leg.end.s, leg.end.z) }
    if (deep != null) {
        for (leg in p.legs) if (!leg.closesLoop) deep.leg(leg.start.s, leg.start.z, leg.start.z, leg.end.s, leg.end.z, leg.end.z)
        for (sz in p.stations.values) deep.station(sz.s, sz.z, sz.z)
    }
    val splays = PointNumbers()
    for (s in p.splays) { splays.add(s.start.s, s.start.z); splays.add(s.end.s, s.end.z) }
    val at = stations.toArray(); val shots = splays.toArray(); val loops = closers.toArray()
    return Drawing(p.stations.keys.toList(), at, legs.toArray(), FloatArray(0), loops, shots, bounds(at, shots, loops), d.layout.origin,
        placed = p.legs.filter { it.closesLoop }.associate { setOf(it.from, it.to) to floatArrayOf(it.start.s.toFloat(), it.start.z.toFloat(), it.end.s.toFloat(), it.end.z.toFloat()) }, deep = deep)
}

/**
 * The survey turned to [turn], centred on its middle. Its bounds are the same at every turn: for
 * the projected profile the horizontal reach across and the depth range up and down (exactly
 * what a level view needs at any bearing), for the 3D view the reach every way. So turning
 * never changes the zoom.
 */
private fun turnDrawing(d: PlotData, turn: Turn, view: PlotView, deep: DeepNumbers? = null): Drawing {
    val l = d.layout
    val r = d.reach
    val seen = DoubleArray(3)
    /** Adds [p] as seen, and gives how far away it is. */
    fun PointNumbers.see(p: Xyz): Double {
        turn.see(p.x - r.centre.x, p.y - r.centre.y, p.z - r.centre.z, seen)
        add(seen[0], seen[1])
        return seen[2]
    }
    val stations = PointNumbers()
    for (st in l.stations.values) stations.see(st.at)
    val depthCue = turn.tilt.let { kotlin.math.abs(it) > 0.5 && kotlin.math.abs(it) < 89.5 } || view == PlotView.TURN
    val legs = PointNumbers()
    val far = PointNumbers()
    val surface = PointNumbers()
    for (leg in l.legs) {
        fun depth(p: Xyz): Double { turn.see(p.x - r.centre.x, p.y - r.centre.y, p.z - r.centre.z, seen); return seen[2] }
        val target = when {
            leg.surface -> surface
            depthCue && (depth(leg.start) + depth(leg.end)) / 2 > r.radius * 0.05 -> far
            else -> legs
        }
        target.see(leg.start); target.see(leg.end)
        if (deep != null && !leg.surface) {
            depth(leg.start); val x = seen[0]; val y = seen[1]
            depth(leg.end); deep.leg(x, y, leg.start.z, seen[0], seen[1], leg.end.z)
        }
    }
    if (deep != null) for (st in l.stations.values) { turn.see(st.at.x - r.centre.x, st.at.y - r.centre.y, st.at.z - r.centre.z, seen); deep.station(seen[0], seen[1], st.at.z) }
    val splays = PointNumbers()
    for (s in l.splays) { splays.see(s.start); splays.see(s.end) }
    val bounds = if (view == PlotView.PROJECTED) {
        Rect(-r.horizontal.toFloat(), -r.below.toFloat(), r.horizontal.toFloat(), r.above.toFloat())
    } else {
        Rect(-r.radius.toFloat(), -r.radius.toFloat(), r.radius.toFloat(), r.radius.toFloat())
    }
    return Drawing(d.names, stations.toArray(), legs.toArray(), surface.toArray(), FloatArray(0), splays.toArray(), bounds, l.origin,
        far.toArray(), fitKey = d to view, turn = turn, deep = deep)
}

/** The box round every finite point in [lists] of numbers (x, y, x, y...), or null when there are none. */
private fun bounds(vararg lists: FloatArray): Rect? {
    var left = Float.MAX_VALUE; var top = Float.MAX_VALUE
    var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
    for (list in lists) for (i in list.indices step 2) {
        val x = list[i]; val y = list[i + 1]
        if (!x.isFinite() || !y.isFinite()) continue
        if (x < left) left = x
        if (x > right) right = x
        if (y < top) top = y
        if (y > bottom) bottom = y
    }
    return if (left > right) null else Rect(left, top, right, bottom)
}

/**
 * A round length in the survey's unit (1, 2 or 5 times a power of ten feet or metres) that
 * draws about 120 dp long. Returned in metres, the unit the plot is drawn in.
 */
private fun barMetres(scale: Float, px: Float, unit: String): Double {
    val target = Lengths.fromMetres(120.0 * px / scale, unit)
    val p = 10.0.pow(floor(log10(target)))
    val round = listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.lastOrNull { it <= target * 1.3 } ?: p
    return Lengths.toMetres(round, unit)
}

private fun barLabel(scale: Float, px: Float, unit: String): String {
    val m = barMetres(scale, px, unit)
    if (Lengths.isFeet(unit)) {
        val ft = Lengths.fromMetres(m, unit)
        return if (ft >= 1) "${fmt(ft, 0)} ft" else "${fmt(ft * 12, 0)} in"
    }
    return when {
        m >= 1000 -> "${fmt(m / 1000, 0)} km"
        m >= 1 -> "${fmt(m, 0)} m"
        m >= 0.01 -> "${fmt(m * 100, 0)} cm"
        else -> "${fmt(m * 1000, 0)} mm"
    }
}

private fun DrawScope.scaleBar(scale: Float, px: Float, unit: String, label: TextLayoutResult) {
    val length = (barMetres(scale, px, unit) * scale).toFloat()
    val left = 16f * px
    val y = 22f * px
    val c = Field.muted
    drawLine(c, Offset(left, y), Offset(left + length, y), strokeWidth = 3f * px)
    drawLine(c, Offset(left, y - 6 * px), Offset(left, y + 6 * px), strokeWidth = 3f * px)
    drawLine(c, Offset(left + length, y - 6 * px), Offset(left + length, y + 6 * px), strokeWidth = 3f * px)
    drawText(label, topLeft = Offset(left, y + 8f * px))
}

/** What the depth colours stand for: a strip from the highest station to the lowest, with their heights from the first station. */
private fun DrawScope.depthKey(d: DepthBands, origin: String?, look: Look, unit: String, px: Float, measurer: TextMeasurer, style: TextStyle) {
    val u = Lengths.short(unit)
    fun height(z: Double): String { val v = Lengths.fromMetres(z, unit); return (if (v >= 0.05) "+" else if (v <= -0.05) "−" else "") + fmt(abs(v), if (abs(v) < 100) 1 else 0) + " $u" }
    val wide = 10f * px; val tall = 120f * px
    val right = size.width - 14f * px; val top = 116f * px
    fun words(text: String, y: Float) { val t = measurer.measure(text, style); drawText(t, topLeft = Offset(right - wide - 6f * px - t.size.width, y - t.size.height / 2f)) }
    if (d.level) { words("All at one height", top); return }
    for (k in 0 until d.count) drawRect(look.depthAt(d.middle(k)), Offset(right - wide, top + tall * k / d.count), androidx.compose.ui.geometry.Size(wide, tall / d.count + 0.5f))
    words(height(d.top), top + 6f * px); words(height(d.bottom), top + tall - 6f * px)
    if (origin != null) words("from $origin", top + tall + 12f * px)
}

private fun DrawScope.northArrow(px: Float, label: TextLayoutResult) {
    val cx = size.width - 36f * px
    val top = 18f * px
    val arrow = Path().apply {
        moveTo(cx, top + 18f * px)
        lineTo(cx - 10f * px, top + 44f * px)
        lineTo(cx, top + 38f * px)
        lineTo(cx + 10f * px, top + 44f * px)
        close()
    }
    drawPath(arrow, Field.text)
    drawText(label, topLeft = Offset(cx - label.size.width / 2f, top - 4f * px))
}

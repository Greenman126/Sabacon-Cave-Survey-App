package cavesurvey.app

import kotlin.math.sign
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cavesurvey.core.Backsights
import cavesurvey.core.Lengths
import cavesurvey.app.instrument.InstrumentButton
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotRow
import cavesurvey.core.Stations
import cavesurvey.core.SurveyInfo
import cavesurvey.core.Extend
import cavesurvey.core.plot.ExtendedProfile
import cavesurvey.core.ShotExtend
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.CavernLayout

/** What a shot screen shows of the open survey, worked out once per change. */
class ShotView(
    val survey: SurveyFolder,
    val shots: List<Shot>,
    val pending: Int,
    val facts: ShotListFacts,
    /** Which way each leg runs on the extended profile. */
    val extends: Map<Long, ShotExtend>,
    val place: ShotPlace,
) {
    val unit: String get() = survey.info.lengthUnit
}

/**
 * Where someone is in the shot list. It is kept with the screen rather than in the list, so it is still there
 * when the device is turned and the list moves, or when the list was put away for a while.
 */
class ShotPlace {
    val list = LazyListState()
    /** The legs opened to show the shots behind them. */
    var open by mutableStateOf(setOf<Long>())
    /** How many shots there were, and whether splays showed, when the list last went to its end for them. */
    var wentFor: Pair<Int, Boolean>? = null
    /** Whether the newest shot was in view, and the height of the list then. */
    var atEnd = true
    var height = 0
}

@Composable
fun rememberShotView(model: AppModel, survey: SurveyFolder): ShotView {
    // Read the revision so the screen redraws after every save.
    val shots = remember(survey, model.revision) { survey.shots }
    val pending = remember(survey, model.revision) { survey.pendingCount }
    val many = shots.size >= MANY_SHOTS
    val facts = rememberWorkedOut(model.worked, "shot list", many, ShotListFacts.NONE, model.revision) { ShotListFacts.of(survey.info, shots) }
    // Which way each leg runs on the extended profile, worked out the way the sketch does it.
    val survex = model.survex
    val extends = rememberWorkedOut(model.worked, "extends", many, emptyMap<Long, ShotExtend>(), model.revision, survex) {
        runCatching {
            val layout = CavernLayout(survex).layout(survey.info, shots)
            ExtendedProfile.shotDirections(ExtendedProfile.unfold(layout, shots), shots)
        }.getOrDefault(emptyMap())
    }
    val place = remember(survey) { ShotPlace() }
    return remember(survey, shots, pending, facts, extends) { ShotView(survey, shots, pending, facts, extends, place) }
}

/** Which of the shot list's dialogs is open. Every look's shot screen has the same ones. */
class ShotDialogs {
    var adding by mutableStateOf(false)
    var editing by mutableStateOf<Shot?>(null)
    var renaming by mutableStateOf<ShotRow.Leg?>(null)
    var exporting by mutableStateOf(false)
    var details by mutableStateOf(false)
}

@Composable
fun ShowShotDialogs(model: AppModel, view: ShotView, open: ShotDialogs) {
    val survey = view.survey
    val next = view.facts.next
    if (open.exporting) ExportDialog(survey, model.survex) { open.exporting = false }
    if (open.details) DetailsDialog(survey.info, onDismiss = { open.details = false }) { info ->
        open.details = false
        model.updateDetails(info)
    }
    if (open.adding) {
        ShotDialog(initial = null, suggestedFrom = next.first, suggestedTo = next.second,
            onDismiss = { open.adding = false },
            onSave = { r -> open.adding = false; model.addManual(r.from, r.to, r.distance, r.azimuth, r.clino, r.comment) },
            lengthUnit = view.unit)
    }
    open.renaming?.let { leg ->
        LegRenameDialog(leg, onDismiss = { open.renaming = null }) { from, to ->
            open.renaming = null
            model.editAll(leg.shots.map { it.id }, mapOf("from" to from, "to" to to))
        }
    }
    open.editing?.let { shot ->
        ShotDialog(initial = shot, suggestedFrom = shot.from ?: "", suggestedTo = shot.to ?: "",
            onDismiss = { open.editing = null },
            onSave = { r -> open.editing = null; changesFor(shot, r).takeIf { it.isNotEmpty() }?.let { model.edit(shot.id, it) } },
            onDelete = { open.editing = null; model.delete(shot.id) },
            onRestore = { open.editing = null; model.restore(shot.id) },
            lengthUnit = view.unit)
    }
}

/** What went wrong or was just done, and changes the disk hasn't taken yet. */
@Composable
fun ShotNotices(model: AppModel, pending: Int, side: Dp = 12.dp) {
    model.notice?.let { msg ->
        Row(Modifier.padding(horizontal = side).clickable { model.notice = null }) { Notice(msg) }
    }
    if (pending > 0) {
        Row(Modifier.padding(horizontal = side)) {
            Notice("${plural(pending, "change")} on screen not saved yet. Free some space, then tap Retry saving.")
        }
        BigButton("Retry saving", { model.retry() }, modifier = Modifier.padding(horizontal = side), primary = true)
    }
}

/**
 * The classic shot list. On the Tab Active2 held sideways (about 960 dp wide) the list and the
 * controls sit side by side; held upright, or on a phone, the controls move below the list.
 */
@Composable
fun ShotListScreen(model: AppModel) {
    val survey = model.survey ?: return
    val v = rememberShotView(model, survey)
    val facts = v.facts
    val next = facts.next
    val dialogs = remember { ShotDialogs() }
    OnShortcut { if (it == Shortcut.NEW_SHOT) { dialogs.adding = true; true } else false }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val roomy = maxWidth >= 720.dp
        // Upright the shots have the whole width, on a large tablet too.
        val wide = roomy && !upright()
        val tools: @Composable () -> Unit = {
            // Icons in place of words; holding one shows its name.
            IconTool(ShotListIcons.addShot, "Add a shot", { dialogs.adding = true })
            IconTool(ShotListIcons.lineplot, "Lineplot", { model.openPlot() })
            IconTool(ShotListIcons.sketch, "Sketch", { model.openSketch() })
            IconTool(ShotListIcons.export, "Export", { dialogs.exporting = true })
            if (wide) IconTool(ShotListIcons.stats, "Statistics", { model.openSurveyStats() })
            SplayToggle(model.showSplays, facts.splays) { model.toggleSplays() }
        }
        // Upright Stats sits in the top bar, beside Details.
        val stats: @Composable () -> Unit = { IconTool(ShotListIcons.stats, "Statistics", { model.openSurveyStats() }) }
        Column(Modifier.fillMaxSize()) {
            Header(survey.info.name, facts, v.pending, onBack = { model.closeSurvey() }, onDetails = { dialogs.details = true },
                tools = if (wide) tools else stats, instrument = { InstrumentButton(model.instrument) })
            if (!wide) {
                // Upright the toolbar gets its own row, with the next leg at its end.
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(TOOL_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tools()
                    Spacer(Modifier.weight(1f))
                    Text("Next ${next.first} → ${next.second}", style = MaterialTheme.typography.labelLarge,
                        color = Field.text, maxLines = 1)
                }
                HorizontalDivider(color = Field.line)
            }
            ShotNotices(model, v.pending)
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxHeight(), wide = true)
                    Column(
                        Modifier.width(280.dp).fillMaxHeight().background(Field.panel)
                            .verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Next leg ${next.first} → ${next.second}", style = MaterialTheme.typography.titleMedium, color = Field.text)
                        SurvexStrip(model)
                    }
                }
            } else {
                ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxWidth(), wide = roomy)
                Column(Modifier.fillMaxWidth().background(Field.panel).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SurvexStrip(model)
                }
            }
        }
    }
    ShowShotDialogs(model, v, dialogs)
}

/** What the shot list shows that takes a pass over every shot, worked out together once per change. */
class ShotListFacts(
    /** How many shots there are, deleted ones too: it goes up only when one is taken. */
    val shots: Int,
    /** The next leg's stations. */
    val next: Pair<String, String>,
    val rows: List<ShotRow>,
    /** Backsights get a quiet blue row; one more than 2° off its foresight gets a red row. */
    val backsights: Map<Long, Backsights.Check>,
    /** Legs, each counted once: a BRIC4 leg is three shots between the same stations. */
    val legs: Int,
    val splays: Int,
) {
    companion object {
        val NONE = ShotListFacts(0, "" to "", emptyList(), emptyMap(), 0, 0)

        fun of(info: SurveyInfo, shots: List<Shot>): ShotListFacts {
            val legs = HashSet<Set<String?>>()
            var splays = 0
            for (s in shots) if (!s.deleted) { if (s.isLeg) legs += setOf(s.from, s.to) else if (s.isSplay) splays++ }
            return ShotListFacts(shots.size, nextStations(shots), ShotRow.of(shots), Backsights.checks(shots, info), legs.size, splays)
        }
    }
}

/**
 * The slim bar along the top: back, the survey's name and state, the toolbar when wide, and
 * the instrument button with its connected dot at the end.
 */
@Composable
private fun Header(name: String, facts: ShotListFacts, pending: Int, onBack: () -> Unit, onDetails: () -> Unit,
                   tools: (@Composable () -> Unit)?, instrument: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack, "Back to surveys")
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (pending == 0) Field.good else Field.accent)
                Spacer(Modifier.size(6.dp))
                Text(
                    (if (pending == 0) "All saved" else "$pending not saved") + " · ${plural(facts.legs, "leg")} · ${plural(facts.splays, "splay")}",
                    style = MaterialTheme.typography.bodySmall, color = Field.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TOOL_GAP), verticalAlignment = Alignment.CenterVertically) {
            // Cave, team and sketcher, for the survey sheet and exports.
            IconTool(ShotListIcons.details, "Survey details", onDetails)
            tools?.invoke()
            instrument()
        }
    }
    HorizontalDivider(color = Field.line)
}

/**
 * Shows or hides the splay rows. Shown is lit up in the accent colour, like the other buttons
 * that are switched on; hidden is plain white, struck through, with the hidden splays counted
 * in its corner so they aren't forgotten.
 */
@Composable
fun SplayToggle(shown: Boolean, splays: Int, onToggle: () -> Unit) {
    if (shown) IconTool(ShotListIcons.splays, "Splays shown: tap to hide", onToggle, on = true, solid = false)
    else IconTool(ShotListIcons.splaysHidden, "${plural(splays, "splay")} hidden: tap to show", onToggle,
        badge = if (splays == 0) null else if (splays > 99) "99+" else "$splays")
}

/**
 * Between toolbar icons. Each 40 dp icon already has a 48 dp tap area, so they sit 52 dp
 * apart: close, but no glove touches two.
 */
internal val TOOL_GAP = 4.dp

/** The shot numbers: smaller than body text, so more of the survey fits on the screen. */
@Composable
private fun shotText() = MaterialTheme.typography.bodyMedium.copy(fontSize = LocalFit.current.numbers)
/** Notes under a shot. */
@Composable
private fun noteText() = MaterialTheme.typography.bodySmall.copy(fontSize = Field.look.numbers * 0.8f)

/** The headings stay small in every look: they are read once, the numbers all day. */
@Composable
private fun headingText() = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp)

/** How the table fits its window: the columns' shares of the width, and the size of what is in them. */
private class TableFit(val columns: List<Float>, val numbers: TextUnit) { val sum = columns.sum() }
private val LocalFit = compositionLocalOf { TableFit(evenColumns, 15.sp) }
private val columns @Composable get() = LocalFit.current.columns

/**
 * The usual columns at the look's size where everything fits in them. Otherwise (long station
 * names, a small phone, large text) each column gets the share its longest entry needs, and
 * all of them get smaller together, so nothing is cut off or broken over two lines.
 */
@Composable
private fun tableFit(shots: List<Shot>, facts: ShotListFacts, width: Dp, wide: Boolean): TableFit {
    val size = Field.look.numbers
    val usual = if (size > 15.sp || width < 400.dp) largeColumns else evenColumns
    val longest = remember(facts) {
        fun name(of: (Shot) -> String?) = shots.maxOfOrNull { of(it)?.length ?: 1 }?.let { n -> shots.firstNotNullOf { s -> (of(s) ?: "?").takeIf { it.length == n } } } ?: "?"
        // A name like 1a.12 is as wide as its letters, so the numbers are the widest digits.
        listOf(name { it.from }, name { it.to }, fmt(shots.maxOfOrNull { it.distance } ?: 0.0, 2), "888.8", "-88.8") to
            (facts.rows.maxOfOrNull { (it as? ShotRow.Leg)?.shots?.size ?: 0 } ?: 0)
    }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val heading = headingText()
    // What each column needs at the look's size, or for its heading, with a gap before the next.
    val needs = remember(longest, size, style, density) {
        longest.first.mapIndexed { i, t ->
            val w = maxOf(measurer.measure(t, style.copy(fontSize = size, fontWeight = if (i < 2) FontWeight.SemiBold else null), maxLines = 1, softWrap = false).size.width,
                if (i < 2) measurer.measure(if (i == 0) "FROM" else "TO", heading, maxLines = 1, softWrap = false).size.width else 0)
            val badge = if (i == 1 && longest.second > 0) (30 + 7 * longest.second.toString().length).dp else 0.dp
            with(density) { w.toDp() } + badge + 6.dp
        }
    }
    val room = width - 32.dp - EXTEND_WIDTH
    val each = room / (usual.sum() + if (wide) NOTE_WEIGHT else 0f)
    if (needs.indices.all { needs[it] <= each * usual[it] }) return TableFit(usual, size)
    // The shots under an opened leg are set in by 12 dp.
    val sum = needs.fold(0.dp) { a, n -> a + n }
    val forNumbers = (if (wide) each * usual.sum() else room) - 12.dp
    val shares = needs.map { it / sum * usual.sum() }
    return TableFit(shares, size * (forNumbers / sum).coerceIn(0.6f, 1f))
}

private val evenColumns = listOf(0.9f, 0.9f, 1.1f, 1.1f, 1.0f)
/** With larger numbers the to-station needs more room for the ×3 beside it, and the from-station less. */
private val largeColumns = listOf(0.8f, 1.2f, 1.1f, 1.05f, 0.95f)
/** Sideways there is room for notes beside the numbers, which keeps rows short. */
private const val NOTE_WEIGHT = 2.6f
/** The extended profile arrow's column: narrow, but wide enough to tap with gloves. */
private val EXTEND_WIDTH = 44.dp
/** The numbers' height when a note follows on the line below. */
private val noteRow get() = Field.row * 0.75f

/** One line of the table: a shot or a whole leg, a shot under an opened leg, or the opened leg's Rename button. */
private sealed class TableLine(val key: Any) {
    class Row(val row: ShotRow) : TableLine(row.key)
    class InLeg(val shot: Shot) : TableLine(-shot.id)
    class Rename(val leg: ShotRow.Leg) : TableLine("rename-${leg.key}")
}

/** The shot table's test tag. */
internal const val SHOTS_TAG = "shots"

/**
 * The shots as a table, one row each: the stations, length, bearing, inclination and extended
 * profile arrow, and with [wide] the note beside them rather than under. The rows' height and the size
 * of the numbers are the look's.
 */
@Composable
fun ShotTable(model: AppModel, view: ShotView, dialogs: ShotDialogs, modifier: Modifier, wide: Boolean) {
    val facts = view.facts
    val unit = view.unit
    val extends = view.extends
    val noShots = view.shots.isEmpty()
    val ringed = Field.look.layout == Setout.RADIAL
    val showSplays = model.showSplays
    val onExtend: (Shot, Extend?) -> Unit = { shot, e -> model.setExtend(shot, e) }
    val onRenameLeg: (ShotRow.Leg) -> Unit = { dialogs.renaming = it }
    val onTap: (Shot) -> Unit = { dialogs.editing = it }
    val place = view.place
    val state = place.list
    val backsights = facts.backsights
    // A leg taken as several shots shows as one row; tap it to see the shots behind it.
    // Hidden splays are taken out after grouping, so the legs group just as they do with them shown.
    val rows = remember(facts, showSplays) {
        if (showSplays) facts.rows else facts.rows.filterNot { it is ShotRow.Single && it.shot.isSplay }
    }
    val open = place.open
    val lines = remember(rows, open) {
        val out = ArrayList<TableLine>(rows.size)
        for (r in rows) {
            out += TableLine.Row(r)
            if (r is ShotRow.Leg && r.key in open) {
                r.shots.mapTo(out) { TableLine.InLeg(it) }
                out += TableLine.Rename(r)
            }
        }
        out
    }
    BoxWithConstraints(modifier.testTag(SHOTS_TAG)) { CompositionLocalProvider(LocalFit provides tableFit(view.shots, facts, maxWidth, wide)) { Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
            val heading = headingText()
            listOf("FROM", "TO", "DIST ${Lengths.short(unit)}", "AZI °", "INC °").forEachIndexed { i, h ->
                Text(h, Modifier.weight(columns[i]), style = heading, maxLines = 1, softWrap = false, color = Field.muted,
                    textAlign = if (i >= 2) TextAlign.End else TextAlign.Start)
            }
            Text("EXT", Modifier.width(EXTEND_WIDTH), style = heading, color = Field.muted,
                textAlign = TextAlign.Center)
            if (wide) Text("NOTE", Modifier.weight(NOTE_WEIGHT).padding(start = 20.dp),
                style = MaterialTheme.typography.labelMedium, color = Field.muted)
        }
        if (noShots) {
            Text("No shots yet. Tap the instrument button to connect, or " +
                (if (ringed) "tap the round button and then Add to type one in." else "tap the + button to type one in."), Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyLarge, color = Field.muted)
        } else if (rows.isEmpty() && facts !== ShotListFacts.NONE) {
            Text("Only splays so far, and they are hidden. " + (if (ringed) "Tap the round button and then Splays to show them." else "Tap the splay button to show them."), Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyLarge, color = Field.muted)
        }
        // Go to the newest shot when one arrives; an edit or a delete leaves the list where it is. In here
        // with the list, not above: outside, it would run before the list had the new shot to go to.
        LaunchedEffect(facts.shots, showSplays) {
            if (lines.isEmpty() || place.wentFor == facts.shots to showSplays) return@LaunchedEffect
            place.wentFor = facts.shots to showSplays
            state.scrollToItem(lines.size - 1)
        }
        // A turned device or the keyboard makes the list shorter, from the bottom: if the newest shot was in view it stays in view.
        LaunchedEffect(place) {
            snapshotFlow { state.layoutInfo.viewportSize.height to state.canScrollForward }.collect { (height, more) ->
                if (height == 0) return@collect
                val shorter = height != place.height && place.atEnd && more
                place.height = height
                if (shorter) {
                    withFrameNanos { } // not while the list is still being laid out
                    state.scrollToItem(state.layoutInfo.totalItemsCount - 1)
                } else place.atEnd = !more
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            items(lines, key = { it.key }, contentType = { line -> if (line is TableLine.Row) line.row::class else line::class }) { line ->
                when (line) {
                    is TableLine.Row -> when (val r = line.row) {
                        is ShotRow.Single -> ShotLine(r.shot, wide, backsights[r.shot.id]?.agrees, extend = extends[r.shot.id],
                            onExtend = { e -> onExtend(r.shot, e) }) { onTap(r.shot) }
                        is ShotRow.Leg -> {
                            val expanded = r.key in open
                            LegLine(r, wide, unit, expanded, Backsights.agree(r.shots.mapNotNull { backsights[it.id] }),
                                extends[r.shots.first().id], { e -> onExtend(r.shots.first(), e) }) { place.open = if (expanded) open - r.key else open + r.key }
                        }
                    }
                    is TableLine.InLeg -> ShotLine(line.shot, wide, backsights[line.shot.id]?.agrees, inLeg = true) { onTap(line.shot) }
                    is TableLine.Rename -> Row(Modifier.fillMaxWidth().background(Field.panel).padding(start = 28.dp, end = 16.dp, top = 2.dp, bottom = 6.dp)) {
                        BigButton("Rename leg", { onRenameLeg(line.leg) })
                    }
                }
            }
        }
    } } }
}

/** A leg taken as several shots: their average, with how many shots and a marker to open them. */
@Composable
private fun LegLine(leg: ShotRow.Leg, wide: Boolean, unit: String, expanded: Boolean, backsight: Boolean?,
                    extend: ShotExtend?, onExtend: (Extend?) -> Unit, onTap: () -> Unit) {
    val (dd, da, dc) = leg.spread
    val note = buildList {
        if (leg.unsaved) add("not saved yet")
        // Upright the ×3 says enough; the spread shows when the leg is opened.
        if (wide || expanded) add("${leg.shots.size} shots, within ${fmt(dd, 2)} ${Lengths.short(unit)}, ${fmt(da, 1)}°, ${fmt(dc, 1)}°")
        if (ShotFlag.DUPLICATE in leg.shots[0].flags) add("duplicate")
        if (ShotFlag.SURFACE in leg.shots[0].flags) add("surface")
        leg.shots.mapNotNull { it.comment }.distinct().forEach { add(it) }
    }.joinToString(" · ")
    val noteColor = if (leg.unsaved) Field.accent else if (backsight == false) Field.backsightNote else Field.muted
    val rowBg = backsightBackground(backsight)
    ShotRowLayout(wide, note, noteColor, Field.row, rowBg, onTap, Modifier.padding(horizontal = 16.dp),
        extend = { h -> ExtendCell(leg.shots.first(), extend, onExtend, h) }) {
        val plain = shotText()
        val name = plain.copy(fontWeight = FontWeight.SemiBold)
        Text(leg.from, color = Field.text, style = name)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(leg.to, color = Field.text, style = name)
            Spacer(Modifier.size(6.dp))
            // "×3", and an arrow showing whether the shots are open.
            Text("×${leg.shots.size} ${if (expanded) "▾" else "▸"}",
                Modifier.background(Field.surface, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = fixed(12)), color = Field.accent, maxLines = 1, softWrap = false)
        }
        Text(fmt(leg.distance, 2), color = Field.text, style = plain, textAlign = TextAlign.End)
        Text(fmt(leg.azimuth, 1), color = Field.text, style = plain, textAlign = TextAlign.End)
        Text(fmt(leg.clino, 1), color = Field.text, style = plain, textAlign = TextAlign.End)
    }
}

@Composable
private fun ShotLine(s: Shot, wide: Boolean, backsight: Boolean?, inLeg: Boolean = false,
                     extend: ShotExtend? = null, onExtend: (Extend?) -> Unit = {}, onTap: () -> Unit) {
    val dim = s.deleted || ShotFlag.EXCLUDED in s.flags
    // On a red row grey text would be hard to read, so it keeps full brightness.
    val color = if (dim || ((s.isSplay || inLeg) && backsight != false)) Field.muted else Field.text
    val deco = if (s.deleted) TextDecoration.LineThrough else TextDecoration.None
    val note = buildList {
        if (s.unsaved) add("not saved yet")
        if (s.deleted) add("deleted, tap to restore")
        if (ShotFlag.DUPLICATE in s.flags) add("duplicate")
        if (ShotFlag.SURFACE in s.flags) add("surface")
        if (ShotFlag.EXCLUDED in s.flags) add("excluded")
        s.comment?.let { add(it) }
    }.joinToString(" · ")
    // backsight: null for an ordinary shot, true when it agrees with its foresight, false when not.
    val noteColor = if (s.unsaved) Field.accent else if (backsight == false) Field.backsightNote else Field.muted
    val rowBg = backsightBackground(backsight)
    ShotRowLayout(wide, note, noteColor, if (s.isSplay || inLeg) Field.splayRow else Field.row, rowBg, onTap,
        (if (inLeg && backsight == null) Modifier.background(Field.panel) else Modifier).padding(start = if (inLeg) 28.dp else 16.dp, end = 16.dp),
        // The shots under an opened leg share its arrow, so they show none.
        extend = { h -> ExtendCell(s, if (inLeg) null else extend, onExtend, h) }) {
        val plain = shotText().copy(fontWeight = FontWeight.Normal, textDecoration = deco)
        val name = if (!s.isSplay && !inLeg) plain.copy(fontWeight = FontWeight.SemiBold) else plain
        Text(s.from ?: "?", color = color, style = name)
        Text(if (s.isSplay) "–" else s.to ?: "?", color = color, style = name)
        Text(fmt(s.distance, 2), color = color, style = plain, textAlign = TextAlign.End)
        Text(fmt(s.azimuth, 1), color = color, style = plain, textAlign = TextAlign.End)
        Text(fmt(s.clino, 1), color = color, style = plain, textAlign = TextAlign.End)
    }
}

/**
 * One row of the shot list: the numbers, the EXT arrow, and the note. Sideways the note sits
 * in its own column; upright it goes straight under the numbers, and the arrow's tap area
 * runs the full height of both so it stays easy to hit with gloves.
 *
 * [numbers] is five things, one for each column. They are placed here, in one layout, rather than by rows in
 * rows: twenty of these are made at once whenever the list comes up, and more at every flick through it.
 */
@Composable
private fun ShotRowLayout(wide: Boolean, note: String, noteColor: androidx.compose.ui.graphics.Color, minHeight: Dp,
                          back: Modifier, onTap: () -> Unit, modifier: Modifier, extend: @Composable (arrowHeight: Dp) -> Unit, numbers: @Composable () -> Unit) {
    val noteBelow = !wide && note.isNotEmpty()
    val fit = LocalFit.current
    val line = Field.line
    Layout(
        content = {
            numbers()
            // With a note below, the arrow lines up with the numbers rather than the middle of the row.
            extend(if (noteBelow) noteRow else minHeight)
            if (noteBelow) Text(note, Modifier.padding(bottom = 3.dp), style = noteText(), color = noteColor)
            else if (wide) Text(note, Modifier.padding(start = 20.dp), color = noteColor, style = noteText(), maxLines = 2)
        },
        modifier = Modifier.fillMaxWidth().then(back).clickable(onClick = onTap)
            .drawBehind { drawRect(line, size = Size(size.width, 1.dp.toPx())) }.padding(top = 1.dp).then(modifier),
    ) { parts, room ->
        val arrow = EXTEND_WIDTH.roundToPx()
        val all = (room.maxWidth - arrow).coerceAtLeast(0)
        val sides = if (wide) shareOut(all, listOf(fit.sum, NOTE_WEIGHT)) else listOf(all)
        val widths = shareOut(sides[0], fit.columns)
        val cells = List(5) { parts[it].measure(Constraints(minWidth = widths[it], maxWidth = widths[it])) }
        // With a note under them the numbers need less height; the note makes up the rest.
        val numbersHigh = maxOf((if (noteBelow) noteRow else minHeight).roundToPx(), cells.maxOf { it.height })
        val words = parts.getOrNull(6)?.measure(if (wide) Constraints(minWidth = sides[1], maxWidth = sides[1]) else Constraints(maxWidth = all))
        val left = numbersHigh + if (noteBelow) words!!.height else 0
        val ext = parts[5].measure(Constraints(minWidth = arrow, maxWidth = arrow, minHeight = maxOf(left, if (wide) words?.height ?: 0 else 0)))
        val high = ext.height
        layout(room.maxWidth, high) {
            val top = ((high - left) / 2f).roundToInt()
            var x = 0
            cells.forEachIndexed { i, c -> c.placeRelative(x, top + ((numbersHigh - c.height) / 2f).roundToInt()); x += widths[i] }
            ext.placeRelative(sides[0], 0)
            if (noteBelow) words?.placeRelative(0, top + numbersHigh)
            else words?.placeRelative(sides[0] + arrow, ((high - words.height) / 2f).roundToInt())
        }
    }
}

/** [whole] pixels shared out by [weights], with none left over: as a Row does it, so the columns stand under their headings. */
private fun shareOut(whole: Int, weights: List<Float>): List<Int> {
    val each = whole / weights.sum()
    var over = whole - weights.sumOf { (each * it).roundToInt() }
    return weights.map { w -> (each * w).roundToInt() + over.sign.also { over -= it } }
}

/** Backsight rows: null for an ordinary shot, quiet blue when it agrees with its foresight, red when not. */
private fun backsightBackground(backsight: Boolean?): Modifier = when (backsight) {
    true -> Modifier.background(Field.backsightGood)
    false -> Modifier.background(Field.backsight)
    null -> Modifier
}

/**
 * The leg's arrow on the extended profile: → right, ← left, ↕ vertical, seen from its
 * from-station. Grey when it just follows the passage, white and bold when someone set it.
 * Tapping it offers the four choices. Splays and deleted shots have none.
 */
@Composable
private fun ExtendCell(s: Shot, extend: ShotExtend?, onExtend: (Extend?) -> Unit, arrowHeight: androidx.compose.ui.unit.Dp = Field.row) {
    if (extend == null || s.deleted) {
        Spacer(Modifier.width(EXTEND_WIDTH))
        return
    }
    var open by remember { mutableStateOf(false) }
    Box(Modifier.width(EXTEND_WIDTH).heightIn(min = Field.row).clickable { open = true },
        contentAlignment = Alignment.TopCenter) {
        Text(arrow(extend.extend), Modifier.heightIn(min = arrowHeight).wrapContentHeight(), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp,
            fontWeight = if (extend.chosen) FontWeight.Bold else FontWeight.Normal),
            color = if (extend.chosen) Field.text else Field.muted)
        if (open) DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Field.raised) {
            ExtendChoices(s.from ?: "", s.to ?: "", extend) { e -> open = false; onExtend(e) }
        }
    }
}

/** The extended profile choices for one leg; [onPick] gets null for "follow the passage". */
@Composable
fun ExtendChoices(from: String, to: String, extend: ShotExtend, onPick: (Extend?) -> Unit) {
    Column {
        Text("Extended profile, $from → $to", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = Field.muted)
        val choices = listOf(Extend.RIGHT to "Right", Extend.LEFT to "Left", Extend.VERTICAL to "Vertical", null to "Follow the passage")
        for ((e, label) in choices) {
            val current = if (extend.chosen) extend.extend == e else e == null
            DropdownMenuItem(
                text = {
                    Text((e?.let { arrow(it) + "  " } ?: "") + label + (if (current) "  ✓" else ""),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal),
                        color = Field.text)
                },
                onClick = { onPick(e) },
                modifier = Modifier.heightIn(min = Field.touch),
            )
        }
    }
}

private fun arrow(e: Extend) = when (e) {
    Extend.RIGHT -> "→"
    Extend.LEFT -> "←"
    Extend.VERTICAL -> "↕"
}

/**
 * [v] with [decimals] places. The same text as String.format(Locale.ROOT, "%.Nf"), from the
 * libraries' own formatter, which is many times quicker on Android (every row of the shot list uses it).
 */
fun fmt(v: Double, decimals: Int): String = cavesurvey.core.Decimals.fixed(v, decimals)

/** The next leg's stations. Instrument shots use the same rule (see [Stations]). */
fun nextStations(shots: List<Shot>): Pair<String, String> = Stations.next(shots)

/** "7" gives "8", "A12" gives "A13", "A15a" gives "A15b"; skips names already used (see [Stations.nextName]). */
fun nextName(name: String, shots: List<Shot>): String = Stations.nextName(name, shots)

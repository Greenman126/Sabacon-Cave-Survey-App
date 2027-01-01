package cavesurvey.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cavesurvey.app.instrument.InstrumentButton
import cavesurvey.core.Backsights
import cavesurvey.core.Lengths
import cavesurvey.core.ShotRow
import kotlin.math.ceil
import kotlin.math.roundToInt

/** A picture with its name under it, on one button: the main buttons of the big, side and night looks. */
@Composable
fun NamedTool(
    icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    on: Boolean = false, primary: Boolean = false, plain: Boolean = false, height: Dp = 72.dp,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = height),
        shape = RoundedCornerShape(Field.corner),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
        border = if (on) BorderStroke(2.dp, Field.accent) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = when { primary -> Field.accent; plain -> Field.panel; else -> Field.raised },
            contentColor = when { primary -> Field.onAccent; on -> Field.accent; else -> Field.text },
        ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(Field.look.icon))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What is used now and then, behind one More button: [content] draws the button and gets what opens the menu. */
@Composable
fun MoreMenu(items: List<Pair<String, () -> Unit>>, content: @Composable (open: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        content { open = true }
        DropdownMenu(open, { open = false }, containerColor = Field.raised) {
            for ((label, pick) in items) DropdownMenuItem(
                text = { Text(label, style = MaterialTheme.typography.bodyLarge, color = Field.text) },
                onClick = { open = false; pick() }, modifier = Modifier.heightIn(min = Field.touch))
        }
    }
}

/** The menu every look's shot screen has for what isn't used at every station. */
fun shotMenu(model: AppModel, view: ShotView, dialogs: ShotDialogs, stats: Boolean = true): List<Pair<String, () -> Unit>> = buildList {
    add("Survey details" to { dialogs.details = true })
    if (stats) add("Statistics" to { model.openSurveyStats() })
    add("Export" to { dialogs.exporting = true })
    add((if (model.showSplays) "Hide splays" else "Show splays (${view.facts.splays})") to { model.toggleSplays() })
}

/** The survey's name, and under it whether everything is saved. Always two short lines. */
@Composable
fun SurveyTitle(view: ShotView, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(view.survey.info.name, style = MaterialTheme.typography.titleMedium, color = Field.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (view.pending == 0) Field.good else Field.accent)
            Spacer(Modifier.size(6.dp))
            Text((if (view.pending == 0) "Saved" else "${view.pending} not saved") + " · ${plural(view.facts.legs, "leg")}",
                style = MaterialTheme.typography.bodySmall, color = Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The newest shot, or null before there is one. A deleted shot is passed over. */
fun lastRow(view: ShotView): ShotRow? = view.facts.rows.lastOrNull { !(it is ShotRow.Single && it.shot.deleted) }

/**
 * The last shot in large numbers, read back to the person at the instrument: stations, length,
 * bearing and inclination, and in words whether a backsight agrees.
 */
@Composable
fun LastShot(view: ShotView, size: TextUnit, modifier: Modifier = Modifier) {
    val row = lastRow(view)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (row == null) {
            Text("No shots yet", style = MaterialTheme.typography.titleMedium, color = Field.text)
            Text("Connect an instrument with the button at the top right, or type a shot in.",
                style = MaterialTheme.typography.bodyMedium, color = Field.muted)
            return@Column
        }
        val checks = when (row) {
            is ShotRow.Leg -> Backsights.agree(row.shots.mapNotNull { view.facts.backsights[it.id] })
            is ShotRow.Single -> view.facts.backsights[row.shot.id]?.agrees
        }
        val (name, d, az, inc) = when (row) {
            is ShotRow.Leg -> Four("${row.from} → ${row.to}", row.distance, row.azimuth, row.clino)
            is ShotRow.Single -> row.shot.let { s -> Four(if (s.isSplay) "Splay at ${s.from}" else "${s.from ?: "?"} → ${s.to ?: "?"}", s.distance, s.azimuth, s.clino) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Last  $name", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = Field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (checks) {
                true -> Text("  backsight agrees", style = MaterialTheme.typography.bodyMedium, color = Field.good, maxLines = 1)
                false -> Text("  backsight is off", style = MaterialTheme.typography.titleMedium, color = Field.danger, maxLines = 1)
                null -> if (row is ShotRow.Leg) Text("  ×${row.shots.size}", style = MaterialTheme.typography.titleMedium, color = Field.accent, maxLines = 1)
            }
        }
        val unit = Lengths.short(view.unit)
        val length = fmt(d, 2); val bearing = fmt(az, 1); val slope = (if (inc > 0) "+" else "") + fmt(inc, 1).replace('-', '−')
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val style = MaterialTheme.typography.titleLarge.copy(fontSize = size, fontWeight = FontWeight.Bold)
            // All three get smaller together where a small phone or large text leaves too little room.
            val fits = size * shrinkToFit("$length $unit $bearing° $slope°", style, maxWidth)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                BigNumber(length, unit, fits)
                BigNumber(bearing, "°", fits)
                BigNumber(slope, "°", fits)
            }
        }
    }
}

/** How much smaller [text] has to be to go on one line of [room]: 1 when it fits as it is, and never under a half. */
@Composable
fun shrinkToFit(text: String, style: TextStyle, room: Dp): Float {
    val measurer = rememberTextMeasurer()
    val space = with(LocalDensity.current) { room.toPx() }
    val takes = remember(text, style, LocalDensity.current) { measurer.measure(text, style, maxLines = 1, softWrap = false).size.width }
    return if (takes <= space) 1f else (0.98f * space / takes).coerceAtLeast(0.5f)
}

/** One line that gets smaller rather than breaking or being cut off. */
@Composable
fun FitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    // Measured once at its full size and drawn smaller where it has to be: these are on every screen, in every button of the
    // bar, and composing them only once their room is known made each screen slower to show.
    Text(text, modifier.layout { words, room ->
        val p = words.measure(Constraints(maxWidth = if (room.hasBoundedWidth) room.maxWidth * 2 else Constraints.Infinity))
        val scale = if (!room.hasBoundedWidth || p.width <= room.maxWidth) 1f else (0.98f * room.maxWidth / p.width).coerceAtLeast(0.5f)
        val w = room.constrainWidth(ceil(p.width * scale).toInt()); val h = room.constrainHeight(ceil(p.height * scale).toInt())
        layout(w, h, mapOf<AlignmentLine, Int>(FirstBaseline to (p[FirstBaseline] * scale).roundToInt(), LastBaseline to (p[LastBaseline] * scale).roundToInt())) {
            if (scale == 1f) p.place(0, 0) else p.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
        }
    }, style = style, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

private data class Four(val name: String, val d: Double, val az: Double, val inc: Double)

@Composable
private fun BigNumber(value: String, unit: String, size: TextUnit) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, Modifier.alignByBaseline(), color = Field.text, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = size, fontWeight = FontWeight.Bold))
        // A degree sign stands as high as the numbers; a unit is small beside them.
        Text(if (unit == "°") unit else " $unit", Modifier.alignByBaseline(), color = Field.muted, maxLines = 1,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = if (unit == "°") size else (size.value * 0.5f).sp))
    }
}

/** "Next 3 → 4", where the next leg will go. */
@Composable
fun NextLeg(view: ShotView, modifier: Modifier = Modifier) {
    val (from, to) = view.facts.next
    Text(if (from.isEmpty()) "" else "Next  $from → $to", modifier, style = MaterialTheme.typography.titleMedium,
        color = Field.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * A form in a dialog: what is typed scrolls, and the buttons under it stay in sight, also while
 * the keyboard covers half the screen. Where that leaves hardly any room (a phone sideways with
 * its keyboard up) the buttons scroll with the rest.
 */
@Composable
fun FormFrame(
    modifier: Modifier = Modifier, maxWidth: Dp, inner: Dp = 20.dp, gap: Dp = 10.dp,
    buttons: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val pinned = this.maxHeight >= 300.dp
        val row: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
        }
        Column(Modifier.widthIn(max = maxWidth).fillMaxWidth().background(Field.surface, RoundedCornerShape(Field.corner + 4.dp)).padding(inner),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap)) {
                content()
                if (!pinned) row()
            }
            if (pinned) row()
        }
    }
}

/** A panel that floats over a drawing. */
fun Modifier.floating(): Modifier = background(Field.panel.copy(alpha = 0.93f), RoundedCornerShape(Field.corner))

/** Shares a row's width out evenly between [count] buttons, however each is wrapped. */
@Composable
fun EvenRow(count: Int, gap: Dp = 8.dp, content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints {
        val each = (maxWidth - gap * (count - 1)) / count
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) { content(Modifier.width(each)) }
    }
}

/** The instrument button for the open survey. */
@Composable
fun InstrumentButtonFor(model: AppModel) = InstrumentButton(model.instrument)

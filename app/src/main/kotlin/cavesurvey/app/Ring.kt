package cavesurvey.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The open ring's test tag. */
internal const val RING_TAG = "ring"

/** One button on a ring. */
class RingButton(
    val spot: Spot,
    /** What it does, for screen readers, and in the ring's middle while a finger is on it. */
    val label: String,
    val icon: ImageVector? = null,
    /** A short name under the picture. */
    val name: String? = null,
    /** A letter or sign in place of a picture. */
    val glyph: String? = null,
    val on: Boolean = false,
    /** Whether it fills when on; a symbol only gets an edge, so its own colours still show. */
    val fills: Boolean = true,
    val enabled: Boolean = true,
    val tint: Color? = null,
    /** The ring stays open after it, to be used again: zoom, undo, the next row. */
    val stays: Boolean = false,
    /** The ring it leads to, in the same place. */
    val leads: String? = null,
    val picture: (@Composable () -> Unit)? = null,
    val pick: () -> Unit = {},
)

/** A small round button in a bottom corner, which [ring] opens from. */
class Puck(
    val ring: String,
    val left: Boolean,
    val label: String,
    /** Filled, when what it stands for isn't the usual thing: any tool but Draw. */
    val on: Boolean = false,
    val picture: @Composable () -> Unit,
)

/** Which ring is open, where it was asked for, and what a finger is on. */
class RingState {
    /** The open ring, or null. */
    var open by mutableStateOf<String?>(null)
        private set
    /** Where it was asked for, in the window's pixels. */
    var asked by mutableStateOf(Offset.Zero)
        private set
    /** The button under the finger now. */
    var lit by mutableStateOf<Spot?>(null)
    /** The ring a flick is going to pick from, before the finger lifts, and which way. */
    var flying by mutableStateOf<Pair<String, Spot>?>(null)
    /** What a flick just picked, shown beside the round button for a moment. */
    var said by mutableStateOf<Pair<String, String>?>(null)
    /** The button just used on a ring that stays open: the middle says what it did, for a moment. */
    var told by mutableStateOf<Spot?>(null)

    fun show(ring: String, at: Offset) { open = ring; asked = at; lit = null; flying = null; said = null; told = null }
    fun lead(ring: String) { open = ring; lit = null; told = null }
    fun close() { open = null; lit = null; flying = null; told = null }
}

/** How long a finger rests on a round button before its ring comes up under it. A flick is over by then. */
private const val REST_MS = 330L
/** Two fingers put down and lifted within this ask for a ring; any longer is a zoom. */
private const val TWO_FINGER_TAP_MS = 300L
/** A round button's box, and how much of it is drawn. */
private val PUCK_BOX = 56.dp
private val PUCK = 44.dp
private val PUCK_EDGE = 8.dp
/** What a flick picks shows this far above the round button's middle, clear of the finger that flicks. */
private val SAID_ABOVE = 128.dp

/**
 * [content] over the whole window, with [pucks] in its bottom corners and the open ring over it.
 * [rings] gives the buttons of the ring with a name. A ring opens
 * - from its round button: a tap opens it, a quick flick picks without opening it, and resting on
 *   the button brings the ring up under the finger, to slide to a button and lift;
 * - where the hand is, when [here] names one: a tap with two fingers, a click with a mouse's right
 *   button, or a tap with the pen's side button held.
 * A touch outside an open ring closes it, and still draws if it goes on to draw.
 */
@Composable
fun RingLayer(
    state: RingState, pucks: List<Puck>, rings: @Composable (String) -> List<RingButton>, modifier: Modifier = Modifier,
    here: String? = null,
    /** Fades the round buttons while someone draws, so the drawing shows through them. */
    faded: () -> Boolean = { false },
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = maxWidth; val h = maxHeight
        BackHandler(enabled = state.open != null) { state.close() }
        // A turn of the device moves the round buttons, so a ring open from one shuts.
        LaunchedEffect(w, h) { state.close() }
        Box(Modifier.fillMaxSize().asksForRing(state, here)) { content() }
        val open = state.open
        val buttons = open?.let { rings(it) }
        val spots = buttons?.map { it.spot }
        val middle = spots?.let { s -> with(density) { RingShape.middle(state.asked.x.toDp().value, state.asked.y.toDp().value, w.value, h.value, s) } }
        for (p in pucks) {
            val x = if (p.left) PUCK_EDGE + PUCK_BOX / 2 else w - PUCK_EDGE - PUCK_BOX / 2
            val y = h - PUCK_EDGE - PUCK_BOX / 2
            // An open ring over a round button takes its place.
            val under = middle != null && listOf(-24f to 0f, 24f to 0f, 0f to -24f, 0f to 24f, 17f to 17f, -17f to -17f, 17f to -17f, -17f to 17f)
                .any { (a, b) -> RingShape.covers(x.value + a - middle.x, y.value + b - middle.y, spots) }
            PuckButton(state, p, rings(p.ring), x, y, w, h, faded, hidden = under)
        }
        if (open != null && buttons != null && middle != null) RingDisc(state, buttons, middle)
    }
}

/** Picks [b] from a ring: does it, then closes the ring, keeps it, or goes on to the next one. */
private fun RingState.pick(b: RingButton) {
    if (!b.enabled) return
    b.pick()
    when { b.leads != null -> lead(b.leads); !b.stays -> close(); b.spot != Spot.MIDDLE -> told = b.spot }
}

@Composable
private fun PuckButton(state: RingState, puck: Puck, buttons: List<RingButton>, x: Dp, y: Dp, w: Dp, h: Dp, faded: () -> Boolean, hidden: Boolean) {
    val now by rememberUpdatedState(buttons)
    val density = LocalDensity.current
    val at = with(density) { Offset(x.toPx(), y.toPx()) }
    val place by rememberUpdatedState(at)
    val window by rememberUpdatedState(w.value to h.value)
    fun toggle() { if (state.open == puck.ring) state.close() else state.show(puck.ring, place) }
    // While hidden it stays in the tree, since the finger that opened the ring may still be on it.
    Box(
        Modifier.offset(x - PUCK_BOX / 2, y - PUCK_BOX / 2).size(PUCK_BOX).alpha(if (hidden) 0f else if (faded()) 0.35f else 1f)
            .then(if (hidden) Modifier else Modifier.semantics(mergeDescendants = true) {
                role = Role.Button; contentDescription = puck.label; onClick { toggle(); true }
            })
            // A flick inward starts near the screen's edge, where Android would take it for its Back swipe.
            .systemGestureExclusion()
            .pointerInput(puck.ring) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val wasOpen = state.open == puck.ring
                    if (state.open != null && !wasOpen) state.close()
                    val corner = Offset(size.width / 2f, size.height / 2f)
                    val slop = viewConfiguration.touchSlop
                    var last = down.position
                    var rest = down.position
                    var restSince = down.uptimeMillis
                    var time = down.uptimeMillis
                    var shown = false
                    fun flick(p: Offset) = (p - down.position).let { RingShape.flicked(it.x.toDp().value, it.y.toDp().value) }
                    fun under(p: Offset): Spot? {
                        val spots = now.map { it.spot }
                        val m = RingShape.middle(place.x.toDp().value, place.y.toDp().value, window.first, window.second, spots)
                        val q = place + (p - corner)
                        return RingShape.under(q.x.toDp().value - m.x, q.y.toDp().value - m.y, spots)
                    }
                    while (true) {
                        val event = if (shown || wasOpen) awaitPointerEvent()
                            else withTimeoutOrNull((REST_MS - (time - restSince)).coerceAtLeast(1)) { awaitPointerEvent() }
                        if (event == null) {
                            // Resting: the ring comes up, and from here on what counts is the button the finger is on.
                            state.show(puck.ring, place); shown = true
                            if ((last - down.position).getDistance() > slop) state.lit = under(last)
                            continue
                        }
                        val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                        ch.consume()
                        last = ch.position; time = ch.uptimeMillis
                        if ((last - rest).getDistance() > slop) { rest = last; restSince = time }
                        val moved = (last - down.position).getDistance() > slop
                        if (shown) state.lit = if (moved) under(last) else null
                        else if (!wasOpen) state.flying = flick(last)?.let { puck.ring to it }
                        if (ch.pressed) continue
                        if (shown) {
                            // Lifted on a button picks it; lifted where it was put down leaves the ring open to tap.
                            val b = state.lit?.let { s -> now.firstOrNull { it.spot == s } }
                            if (b != null) state.pick(b) else if (moved) state.close()
                            state.lit = null
                        } else {
                            val way = if (wasOpen) null else flick(last)
                            state.flying = null
                            if (way == null) toggle()
                            else now.firstOrNull { it.spot == way && it.enabled }?.let { b ->
                                if (b.leads != null) { b.pick(); state.show(b.leads, place) }
                                else { b.pick(); state.said = puck.ring to (b.name ?: b.label) }
                            }
                        }
                        break
                    }
                    state.flying = null
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(PUCK).background(if (puck.on) Field.accent else Field.raised.copy(alpha = 0.94f), CircleShape).border(1.5.dp, Field.accent, CircleShape), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides if (puck.on) Field.onAccent else Field.text) { puck.picture() }
        }
    }
    // What a flick is about to pick, and for a moment what it picked: nothing else shows it.
    val flying = state.flying?.takeIf { it.first == puck.ring }?.let { f -> buttons.firstOrNull { it.spot == f.second && it.enabled }?.let { it.name ?: it.label } }
    val said = state.said?.takeIf { it.first == puck.ring }?.second
    LaunchedEffect(state.said) { if (state.said?.first == puck.ring) { delay(1200); state.said = null } }
    val words = flying ?: said
    if (words != null && state.open == null) Box(Modifier.offset(if (puck.left) PUCK_EDGE else w - PUCK_EDGE - 200.dp, y - SAID_ABOVE).width(200.dp),
        contentAlignment = if (puck.left) Alignment.CenterStart else Alignment.CenterEnd) {
        Text(words, Modifier.background(Field.raised, RoundedCornerShape(16.dp)).border(1.dp, Field.accent, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelLarge, color = Field.text, maxLines = 1)
    }
}

/** The open ring itself. A finger can tap a button, or slide over them and lift on one; its name shows in the middle. */
@Composable
private fun RingDisc(state: RingState, buttons: List<RingButton>, middle: RingShape.At) {
    val now by rememberUpdatedState(buttons)
    val spots = buttons.map { it.spot }
    val far = if (spots.any { it.out }) RingShape.BAND else RingShape.DISC
    val shape = RingGround(RingShape.band(spots))
    Box(
        Modifier.offset((middle.x - far).dp, (middle.y - far).dp).requiredSize((2 * far).dp).testTag(RING_TAG).clip(shape)
            .background(Field.panel, shape).border(1.dp, Field.line, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun under(p: Offset) = RingShape.under((p.x - size.width / 2f).toDp().value, (p.y - size.height / 2f).toDp().value, now.map { it.spot })
                    state.lit = under(down.position)
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val gone = ch.isConsumed
                        ch.consume()
                        state.lit = if (gone) null else under(ch.position)
                        if (ch.pressed) continue
                        state.lit?.let { s -> now.firstOrNull { it.spot == s } }?.let { state.pick(it) }
                        break
                    }
                    state.lit = null
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val lit = state.lit?.let { s -> buttons.firstOrNull { it.spot == s } }
        val told = state.told?.let { s -> buttons.firstOrNull { it.spot == s } }
        LaunchedEffect(told?.label, state.lit) { if (state.told != null && state.lit == null) { delay(1200); state.told = null } }
        val named = if (state.lit != null) lit else told
        for (b in buttons) {
            val p = RingShape.place(b.spot)
            val half = (if (b.spot.out) RingShape.OUTER_BUTTON else RingShape.BUTTON).dp
            Box(Modifier.offset(p.x.dp, p.y.dp)) { OnRing(b, half, lit === b, state) }
        }
        // While a finger is on a button its whole name takes the middle.
        if (named != null && named.spot != Spot.MIDDLE) Box(Modifier.size(100.dp).background(Field.panel, CircleShape), contentAlignment = Alignment.Center) {
            Text(named.label, Modifier.widthIn(max = 92.dp), style = MaterialTheme.typography.labelLarge.copy(fontSize = fixed(13), lineHeight = fixed(15)), color = if (named.enabled) Field.text else Field.muted,
                textAlign = TextAlign.Center, maxLines = 4)
        }
    }
}

@Composable
private fun OnRing(b: RingButton, size: Dp, lit: Boolean, state: RingState) {
    val fill = when { b.on && b.fills -> Field.accent; b.enabled -> Field.raised; else -> Field.raised.copy(alpha = 0.45f) }
    val ink = when { !b.enabled -> Field.muted.copy(alpha = 0.5f); b.tint != null -> b.tint; b.on && b.fills -> Field.onAccent; else -> Field.text }
    Box(
        Modifier.size(size).semantics(mergeDescendants = true) {
            role = Role.Button; contentDescription = b.label; selected = b.on
            if (!b.enabled) disabled()
            onClick { state.pick(b); true }
        }.background(fill, CircleShape).then(if (lit || b.on) Modifier.border(if (lit) 2.5.dp else 1.5.dp, Field.accent, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                when {
                    b.picture != null -> b.picture.invoke()
                    b.icon != null -> Icon(b.icon, contentDescription = null, modifier = Modifier.size(if (b.name != null) 20.dp else 24.dp))
                    b.glyph != null -> Text(b.glyph, style = MaterialTheme.typography.labelLarge.copy(fontSize = fixed(if (b.name != null) 16 else 22), lineHeight = fixed(if (b.name != null) 19 else 26), fontWeight = FontWeight.Bold), maxLines = 1)
                }
                // The name stays one size, as a picture does: the ring has no room to grow with the text.
                if (b.name != null) FitText(b.name, MaterialTheme.typography.labelMedium.copy(fontSize = fixed(11), lineHeight = fixed(12)), ink, Modifier.widthIn(max = 44.dp))
            }
        }
    }
}

/** A ring's ground: a disc behind its eight buttons, and an arc round the outside behind the outer ones. */
private class RingGround(private val band: Pair<Int, Int>?) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val c = Offset(size.width / 2, size.height / 2)
        val disc = RingShape.DISC.dp.toPx()
        if (band == null) return Outline.Rounded(androidx.compose.ui.geometry.RoundRect(Rect(c, disc), androidx.compose.ui.geometry.CornerRadius(disc)))
        val out = RingShape.OUTER.dp.toPx(); val half = RingShape.BAND.dp.toPx() - out
        val (from, to) = band
        var ground = Path().apply { addOval(Rect(c, disc)) }
        fun add(p: Path) { ground = Path().apply { op(ground, p, PathOperation.Union) } }
        // The arc behind the outer buttons, with a round end past the first and the last.
        add(Path().apply { moveTo(c.x, c.y); arcTo(Rect(c, out + half), from * 22.5f - 90, (to - from) * 22.5f, false); close() })
        for (turn in setOf(from, to)) RingShape.place(Spot(turn, out = true)).let { p -> add(Path().apply { addOval(Rect(c + Offset(p.x.dp.toPx(), p.y.dp.toPx()), half)) }) }
        Outline.Generic(ground)
    }
    override fun equals(other: Any?) = other is RingGround && other.band == band
    override fun hashCode() = band.hashCode()
}

/**
 * Watches for the ways to ask for a ring where the hand is, without getting in the way of
 * drawing, scrolling or tapping: it only takes the lift of a press it has answered. Nothing opens
 * on a press held still, since people also rest before they draw.
 */
private fun Modifier.asksForRing(state: RingState, ring: String?): Modifier = pointerInput(state, ring) {
    awaitEachGesture {
        // Any press at all, whichever of a mouse's buttons it is.
        var down: PointerInputChange? = null
        while (down == null) down = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.changedToDownIgnoreConsumed() }
        val wasOpen = state.open != null
        if (wasOpen) state.close()
        val buttons = currentEvent.buttons
        val side = when (down.type) {
            PointerType.Mouse -> buttons.isSecondaryPressed && !buttons.isPrimaryPressed
            PointerType.Stylus -> currentEvent.penButton
            else -> false
        }
        val from = LinkedHashMap<PointerId, Offset>()
        from[down.id] = down.position
        var fingers = down.type == PointerType.Touch
        var moved = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            for (c in event.changes) {
                val began = from.getOrPut(c.id) { c.position }
                if ((c.position - began).getDistance() > viewConfiguration.touchSlop) moved = true
                if (c.type != PointerType.Touch) fingers = false
            }
            if (event.changes.any { it.pressed }) continue
            val quick = event.changes.first().uptimeMillis - down.uptimeMillis <= TWO_FINGER_TAP_MS
            val asks = ring != null && !moved && ((side && from.size == 1) || (fingers && from.size == 2 && quick))
            if (asks) state.show(ring!!, from.values.fold(Offset.Zero) { a, b -> a + b } / from.size.toFloat())
            // A tap that only opened or closed a ring does nothing to what is under it.
            if (asks || (wasOpen && !moved)) event.changes.forEach { it.consume() }
            break
        }
    }
}

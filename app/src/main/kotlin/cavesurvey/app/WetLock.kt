package cavesurvey.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * The wet screen lock. Drips and wet gloves press buttons on their own, so while this is [on] the
 * screen takes no touch but one: a finger that takes the knob of the slider and pulls it all the way along.
 * Water doesn't do that. It lands and lifts, or jumps from place to place, and a touch that jumps lets the knob go.
 * Shots still come in and show, and a pen or a mouse still works, since water doesn't move those.
 *
 * It is told of touches in the window's pixels and knows nothing of Android.
 */
class WetLock {
    var on by mutableStateOf(false)
        private set
    /** How far along the knob is, 0 to 1. */
    var slid by mutableFloatStateOf(0f)
        private set

    /** The knob's middle at rest, how far it can go, and how near a finger must land to take it; set by the slider. */
    private var rest = Offset.Unspecified
    private var way = 0f
    private var near = 0f

    private var finger: Int? = null
    private var began = 0f
    private var last = 0f

    fun lock() { letGo(); on = true }
    fun unlock() { letGo(); on = false }

    fun laidOut(rest: Offset, way: Float, near: Float) { this.rest = rest; this.way = way; this.near = near }

    /** A finger lands. True when it takes the knob. */
    fun down(id: Int, at: Offset): Boolean {
        if (!on || finger != null || rest == Offset.Unspecified || way <= 0f || (at - rest).getDistance() > near) return false
        finger = id; began = at.x; last = at.x
        return true
    }

    fun move(id: Int, at: Offset) {
        if (id != finger) return
        // Off the slider, or somewhere else at once: not a finger pulling it.
        if (abs(at.y - rest.y) > near * 2 || abs(at.x - last) > way * JUMP) { letGo(); return }
        last = at.x
        slid = ((at.x - began) / way).coerceIn(0f, 1f)
        if (slid >= FAR_ENOUGH) unlock()
    }

    /** A finger lifts: short of the end, the knob goes back. */
    fun up(id: Int) { if (id == finger) letGo() }

    fun letGo() { finger = null; slid = 0f }

    companion object {
        /** Pulled this much of the way along, it opens. */
        const val FAR_ENOUGH = 0.9f
        /** A finger gets no further than this part of the way between two looks at it, even in a hurry. */
        const val JUMP = 0.45f
        /** A volume key held this long opens it too, for a screen too wet to slide. */
        const val HOLD_MS = 1500L
    }
}

/** The lock's test tag. */
internal const val LOCK_TAG = "wet-lock"

/**
 * The slider along the bottom while the screen is locked. [narrow] leaves the corners free: the sketch's round buttons
 * are there, for the pen.
 */
@Composable
fun WetLockSlider(lock: WetLock, narrow: Boolean) {
    // Back is a swipe from the edge: water does that too.
    BackHandler(enabled = true) {}
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = if (narrow) 70.dp else 8.dp, vertical = 6.dp), contentAlignment = Alignment.BottomCenter) {
        val shape = RoundedCornerShape(30.dp)
        Box(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().height(56.dp).background(Field.raised, shape).border(1.5.dp, Field.accent, shape)
                .testTag(LOCK_TAG)
                // A screen reader's double tap is deliberate.
                .semantics { contentDescription = "Screen locked against water. Unlock"; onClick { lock.unlock(); true } }
                .onGloballyPositioned { c ->
                    val at = c.positionInWindow()
                    val h = c.size.height / 2f
                    lock.laidOut(at + Offset(h, h), c.size.width - 2 * h, h * 1.25f)
                },
        ) {
            Column(Modifier.align(Alignment.Center).padding(start = 60.dp, end = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Slide to unlock", style = MaterialTheme.typography.titleMedium, color = Field.text.copy(alpha = 1f - lock.slid * 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("or hold a volume key", style = MaterialTheme.typography.bodySmall, color = Field.muted.copy(alpha = 1f - lock.slid * 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val way = constraints.maxWidth - constraints.maxHeight
                Box(Modifier.offset { IntOffset((way * lock.slid).toInt(), 0) }.size(56.dp).padding(5.dp).background(Field.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(ShotListIcons.lock, contentDescription = null, modifier = Modifier.size(24.dp), tint = Field.onAccent)
                }
            }
        }
    }
}

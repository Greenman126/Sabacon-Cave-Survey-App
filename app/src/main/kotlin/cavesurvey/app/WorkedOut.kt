package cavesurvey.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * From this many shots on, working through the whole survey takes longer than a frame on a
 * Tab Active2 (about 0.02 ms a shot for the shot list's own figures).
 */
const val MANY_SHOTS = 800

/**
 * What was last worked out for the open survey, kept from one screen to the next: the loops, the figures, the
 * stations' places. Without it every tap on Shots, Plot or Sketch would work them all out again before the screen shows.
 *
 * One answer for each name, and only for the very keys it was worked out with. On the screen's thread only.
 */
class WorkedOut {
    private class Kept(val keys: List<Any?>, val value: Any?)
    private val kept = HashMap<String, Kept>()

    /** The answer kept under [name] for these [keys], or null. */
    @Suppress("UNCHECKED_CAST")
    internal fun <T> find(name: String, keys: List<Any?>): Answer<T>? = kept[name]?.takeIf { it.keys == keys }?.let { Answer(it.value as T) }
    internal fun keep(name: String, keys: List<Any?>, value: Any?) { kept[name] = Kept(keys, value) }

    /** Another survey is opened, or none: nothing kept is of use. */
    fun clear() = kept.clear()
}

/**
 * What [work] gives, worked out again whenever one of [keys] changes. For a small survey
 * (not [many]) that is done on the spot. For a big one it is done off the screen's thread, and
 * the last answer ([start] to begin with) stays up meanwhile, so a shot arriving from the
 * instrument never freezes the screen.
 *
 * The answer is kept in [store] under [name], so the next screen that asks the same has it at once. Two
 * screens may share a name only where they work out the same thing.
 */
@Composable
fun <T> rememberWorkedOut(store: WorkedOut, name: String, many: Boolean, start: T, vararg keys: Any?, work: () -> T): T {
    val known = remember(store, name, *keys) { store.find<T>(name, keys.asList()) }
    var last by remember { mutableStateOf(if (known != null) known.value else start) }
    val now by rememberUpdatedState(work)
    val here = known ?: if (many) null else remember(store, name, *keys) { Answer(work()).also { store.keep(name, keys.asList(), it.value) } }
    LaunchedEffect(here, *keys) {
        // Kept for a survey that grows past the limit while it is open.
        last = if (here != null) here.value else withContext(Dispatchers.Default) { now() }.also { store.keep(name, keys.asList(), it) }
    }
    return if (here != null) here.value else last
}

internal class Answer<T>(val value: T)

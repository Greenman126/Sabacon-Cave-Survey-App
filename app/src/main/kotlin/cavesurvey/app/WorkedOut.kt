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
 * What [work] gives, worked out again whenever one of [keys] changes. For a small survey
 * (not [many]) that is done on the spot. For a big one it is done off the screen's thread, and
 * the last answer ([start] to begin with) stays up meanwhile, so a shot arriving from the
 * instrument never freezes the screen.
 */
@Composable
fun <T> rememberWorkedOut(many: Boolean, start: T, vararg keys: Any?, work: () -> T): T {
    var last by remember { mutableStateOf(start) }
    val now by rememberUpdatedState(work)
    val here = if (many) null else remember(*keys) { Answer(work()) }
    LaunchedEffect(here, *keys) {
        // Kept for a survey that grows past the limit while it is open.
        last = here?.value ?: withContext(Dispatchers.Default) { now() }
    }
    return if (here != null) here.value else last
}

private class Answer<T>(val value: T)

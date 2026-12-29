package cavesurvey.app

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The ring on the shot list. */
private const val LIST_RING = "list"

/** The one round button of a screen that has a single ring, on the side of the thumb most people use. */
@Composable
fun ringPuck(ring: String, label: String) = Puck(ring, left = false, label) { Icon(ShotListIcons.ring, contentDescription = null, modifier = Modifier.size(24.dp)) }

/** The middle of a ring that leads nowhere else: it closes the ring. A touch outside does too. */
fun closeRing(state: RingState) = RingButton(Spot.MIDDLE, "Close", glyph = "×", pick = { state.close() })

internal const val SURVEYS_RING = "surveys"

/**
 * The ring on the Surveys screen. A new survey is straight up, where adding a shot is on the shot list, and
 * stats and files are where they are there too.
 */
internal fun surveysRing(
    ring: RingState, home: HomeActions, new: () -> Unit, stats: () -> Unit, importFile: () -> Unit,
    /** What to say while a file is being read, when no other can be picked. */
    importLabel: String?,
    look: () -> Unit, card: () -> Unit,
): List<RingButton> = listOf(
    closeRing(ring),
    RingButton(Spot.N, "New survey", ShotListIcons.addShot, "New", pick = new),
    RingButton(Spot.E, "SD card backup", ShotListIcons.card, "SD card", pick = card),
    // Orange while the screen may turn, as a switch that is on.
    RingButton(Spot.SE, if (home.sideways) "Sideways allowed: tap to keep upright" else "Kept upright: tap to allow sideways", ShotListIcons.sideways, "Sideways",
        tint = if (home.sideways) Field.accent else null) { home.setSideways(!home.sideways) },
    RingButton(Spot.S, "Statistics", ShotListIcons.stats, "Stats", pick = stats),
    RingButton(Spot.SW, importLabel ?: "Import a file", ShotListIcons.importFile, "Import", enabled = importLabel == null, pick = importFile),
    RingButton(Spot.W, "Look", ShotListIcons.look, "Look", pick = look),
)

/**
 * The Radial shot list: the survey's name and the instrument along the top, the list, and one
 * round button. Its ring has everything the toolbar has, adding a shot straight up.
 */
@Composable
fun RadialShotScreen(model: AppModel) {
    val survey = model.survey ?: return
    val v = rememberShotView(model, survey)
    val dialogs = remember { ShotDialogs() }
    val ring = remember { RingState() }
    OnShortcut { if (it == Shortcut.NEW_SHOT) { dialogs.adding = true; true } else false }
    RingLayer(ring, listOf(ringPuck(LIST_RING, "Shot menu")), here = LIST_RING, rings = { listRing(model, v, dialogs, ring) }) {
        BoxWithConstraints {
            val wide = maxWidth >= 720.dp
            val nextWidth = maxWidth * 0.36f
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackButton({ model.closeSurvey() }, "Back to surveys")
                    Spacer(Modifier.size(10.dp))
                    SurveyTitle(v, Modifier.weight(1f))
                    NextLeg(v, Modifier.widthIn(max = nextWidth).padding(horizontal = 8.dp))
                    InstrumentButtonFor(model)
                }
                HorizontalDivider(color = Field.line)
                ShotNotices(model, v.pending)
                ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxWidth(), wide = wide)
                // The survey's length and Survex's verdict, beside the round button, so no shot is ever under it.
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 72.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    SurvexStrip(model, Modifier.widthIn(max = 480.dp))
                }
            }
        }
    }
    ShowShotDialogs(model, v, dialogs)
}

private fun listRing(model: AppModel, v: ShotView, dialogs: ShotDialogs, ring: RingState): List<RingButton> = listOf(
    closeRing(ring),
    RingButton(Spot.N, "Add a shot", ShotListIcons.addShot, "Add") { dialogs.adding = true },
    RingButton(Spot.NE, "Sketch", ShotListIcons.sketch, "Sketch") { model.openSketch() },
    RingButton(Spot.E, "Lineplot", ShotListIcons.lineplot, "Plot") { model.openPlot() },
    // Orange while they show, plain while they are hidden, as on the classic toolbar.
    if (model.showSplays) RingButton(Spot.SE, "Splays shown: tap to hide", ShotListIcons.splays, "Splays", tint = Field.accent) { model.toggleSplays() }
        else RingButton(Spot.SE, "${plural(v.facts.splays, "splay")} hidden: tap to show", ShotListIcons.splaysHidden, "Splays") { model.toggleSplays() },
    RingButton(Spot.S, "Statistics", ShotListIcons.stats, "Stats") { model.openSurveyStats() },
    RingButton(Spot.SW, "Export", ShotListIcons.export, "Export") { dialogs.exporting = true },
    RingButton(Spot.W, "Survey details", ShotListIcons.details, "Details") { dialogs.details = true },
    RingButton(Spot.NW, "Lock the screen against water", ShotListIcons.lock, "Lock") { model.lock.lock() },
)

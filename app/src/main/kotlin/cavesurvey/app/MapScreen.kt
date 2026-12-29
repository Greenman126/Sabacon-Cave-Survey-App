package cavesurvey.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The Night look's open survey: the lineplot fills the screen, and the last shot, the buttons and
 * the shot list float over it. The list opens over the lower half (upright) or down the left side
 * (sideways) with a tap, so the map is never more than a tap away.
 */
@Composable
fun MapScreen(model: AppModel) {
    val survey = model.survey ?: return
    val v = rememberShotView(model, survey)
    val dialogs = remember { ShotDialogs() }
    OnShortcut { if (it == Shortcut.NEW_SHOT) { dialogs.adding = true; true } else false }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        var list by rememberSaveable(wide) { mutableStateOf(wide) }
        val side = if (maxWidth >= 1200.dp) 440.dp else 360.dp
        val listHeight = maxHeight * 0.42f
        val header: @Composable (Modifier) -> Unit = { m ->
            Row(m, verticalAlignment = Alignment.CenterVertically) {
                BackButton({ model.closeSurvey() }, "Back to surveys")
                Spacer(Modifier.size(10.dp))
                SurveyTitle(v, Modifier.weight(1f))
                InstrumentButtonFor(model)
            }
        }
        val buttons: @Composable () -> Unit = {
            EvenRow(4, 6.dp) { m ->
                NamedTool(ShotListIcons.addShot, "Add", { dialogs.adding = true }, m, primary = true, height = 58.dp)
                NamedTool(ShotListIcons.sketch, "Sketch", { model.openSketch() }, m, height = 58.dp)
                NamedTool(ShotListIcons.shots, "Shots", { list = !list }, m, on = list, height = 58.dp)
                MoreMenu(shotMenu(model, v, dialogs)) { open -> NamedTool(ShotListIcons.menu, "More", open, m, height = 58.dp) }
            }
        }
        val last: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().clickable { list = !list }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                LastShot(v, 28.sp)
                NextLeg(v)
            }
        }
        if (wide) {
            // The panel at the left; the map keeps everything to the right of it.
            PlotScreen(model, method = survexLayout(model), frame = PlotFrame.MAP, clear = PaddingValues(start = side + 16.dp))
            val short = maxHeight < 480.dp
            Column(Modifier.padding(8.dp).width(side).then(if (list) Modifier.fillMaxHeight() else Modifier).floating().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                header(Modifier.fillMaxWidth())
                ShotNotices(model, v.pending, 0.dp)
                last()
                if (list) ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxWidth(), wide = false)
                if (!short) SurvexStrip(model)
                buttons()
            }
        } else {
            // The map leaves clear what the panel over its foot really takes, which goes with the text size.
            var foot by remember { mutableStateOf(170.dp) }
            val density = LocalDensity.current
            PlotScreen(model, method = survexLayout(model), frame = PlotFrame.MAP, clear = PaddingValues(top = 72.dp, bottom = foot))
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
                header(Modifier.fillMaxWidth().floating().padding(4.dp))
                ShotNotices(model, v.pending, 0.dp)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { foot = with(density) { it.height.toDp() } }
                .padding(8.dp).floating().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                last()
                if (list) {
                    ShotTable(model, v, dialogs, Modifier.height(listHeight - 60.dp).fillMaxWidth(), wide = false)
                    SurvexStrip(model)
                }
                buttons()
            }
        }
    }
    ShowShotDialogs(model, v, dialogs)
}

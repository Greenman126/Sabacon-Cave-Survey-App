package cavesurvey.app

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The Big buttons shot list, for wet gloves and moving about. The last shot is read back in
 * large numbers; the five things done at every station are 10 mm buttons with their names, along the
 * bottom edge upright and down the right edge sideways, where the thumbs of the hand holding
 * the tablet are. Everything else is behind More.
 */
@Composable
fun BigShotScreen(model: AppModel) {
    val survey = model.survey ?: return
    val v = rememberShotView(model, survey)
    val dialogs = remember { ShotDialogs() }
    OnShortcut { if (it == Shortcut.NEW_SHOT) { dialogs.adding = true; true } else false }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        // Upright the shots have the whole width, on a large tablet too.
        val wide = width >= 720.dp && !upright()
        val narrow = width < 480.dp * LocalDensity.current.fontScale
        val roomy = width >= 1200.dp
        val low = maxHeight < 480.dp
        val buttons: @Composable (Modifier) -> Unit = { m ->
            NamedTool(ShotListIcons.addShot, "Add", { dialogs.adding = true }, m, primary = true)
            NamedTool(ShotListIcons.lineplot, "Plot", { model.openPlot() }, m)
            NamedTool(ShotListIcons.sketch, "Sketch", { model.openSketch() }, m)
            MoreMenu(shotMenu(model, v, dialogs)) { open -> NamedTool(ShotListIcons.menu, "More", open, m) }
        }
        val header: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton({ model.closeSurvey() }, "Back to surveys")
                Spacer(Modifier.size(12.dp))
                SurveyTitle(v, Modifier.weight(1f))
                InstrumentButtonFor(model)
            }
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                header()
                HorizontalDivider(color = Field.line)
                ShotNotices(model, v.pending)
                Row(Modifier.fillMaxSize()) {
                    ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxHeight(), wide = roomy)
                    Column(Modifier.width(if (roomy) 420.dp else 300.dp).fillMaxHeight().background(Field.panel).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        LastShot(v, if (roomy) 44.sp else 30.sp)
                        NextLeg(v)
                        SurvexStrip(model)
                        // Where that shot went. A tap anywhere on it opens the plot itself.
                        if (!low && v.shots.isNotEmpty()) Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(Field.corner)).background(Field.background)) {
                            PlotScreen(model, method = survexLayout(model), frame = PlotFrame.GLANCE, keys = false)
                            Box(Modifier.fillMaxSize().clickable(onClickLabel = "Open the plot") { model.openPlot() })
                        }
                    }
                }
            }
            Column(Modifier.width(112.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, if (low) Alignment.Top else Alignment.CenterVertically)) {
                buttons(Modifier.fillMaxWidth())
            }
        } else Column(Modifier.fillMaxSize()) {
            header()
            HorizontalDivider(color = Field.line)
            ShotNotices(model, v.pending)
            Column(Modifier.fillMaxWidth().background(Field.panel).padding(horizontal = 16.dp, vertical = 10.dp)) {
                LastShot(v, if (width < 400.dp) 32.sp else 36.sp)
            }
            ShotTable(model, v, dialogs, Modifier.weight(1f).fillMaxWidth(), wide = width >= 720.dp)
            Column(Modifier.fillMaxWidth().background(Field.panel).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Under each other on a small phone, or with large text, rather than squeezed.
                if (narrow) { NextLeg(v, Modifier.padding(start = 8.dp)); SurvexStrip(model) }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    NextLeg(v, Modifier.padding(start = 8.dp, end = 12.dp))
                    SurvexStrip(model, Modifier.weight(1f))
                }
                EvenRow(4) { buttons(it) }
            }
        }
    }
    ShowShotDialogs(model, v, dialogs)
}

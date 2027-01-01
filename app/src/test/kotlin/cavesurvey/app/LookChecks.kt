package cavesurvey.app

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.ShotRow
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.time.LocalDate

internal const val WINDOW = "window"

/** One screen of one look in one window. */
data class LookCase(val look: Look, val window: String, val w: Int, val h: Int, val screen: String, val fontScale: Float = 1f,
    /** Something else to draw than one of the app's screens. */
    val content: (@Composable () -> Unit)? = null)

/** The windows every look is tried in, in dp: phones, tablets either way up, a laptop. */
val WINDOWS = listOf(
    Triple("small phone", 360, 640), Triple("phone", 411, 891), Triple("phone sideways", 891, 411),
    Triple("tablet upright", 600, 960), Triple("tablet sideways", 960, 600), Triple("large tablet", 1280, 800),
    Triple("laptop", 1920, 1080), Triple("half a laptop", 960, 1080),
    Triple("10-inch tablet upright", 800, 1280), Triple("13-inch tablet upright", 924, 1480),
)

/**
 * Draws each screen of each look in each window and checks what a picture would only show by
 * eye: nothing to tap is off the screen, too small, or under something else, and no button's name
 * is cut off. It uses nothing of Android's, so it runs wherever Compose does.
 */
class LookChecks(
    private val compose: ComposeContentTestRule, private val model: AppModel,
    /** What goes round the screens, such as a stand-in for Android's context. */
    private val around: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    private var case by mutableStateOf<LookCase?>(null)
    /** The window's size now, and the height the keyboard takes of it: a turned window is still the same one. */
    private var size by mutableStateOf(Triple(0, 0, 0))

    /** How often a button asked for the screen to be turned. */
    var turns = 0
        private set

    fun start() {
        compose.setContent {
            val c = case ?: return@setContent
            val (w, h, keyboard) = size
            // What Android says of the window, which the keyboard doesn't change.
            val window = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = w; screenHeightDp = h
                orientation = if (h >= w) Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
            }
            // One density for all, so a dp is a pixel and every window fits the test's screen.
            around { CompositionLocalProvider(LocalDensity provides Density(1f, c.fontScale), LocalConfiguration provides window) {
                FieldTheme {
                    key(c) {
                        Box(Modifier.requiredSize(w.dp, (h - keyboard).dp).testTag(WINDOW).background(Field.background), contentAlignment = Alignment.TopStart) {
                            Box(Modifier.fillMaxSize()) { c.content?.invoke() ?: if (c.screen == "surveys") SurveyListScreen(model) else AppRoot(model, {}, HomeActions(turn = { turns++ })) }
                        }
                    }
                }
            } }
        }
    }

    fun show(c: LookCase) {
        compose.runOnUiThread {
            Field.look = c.look
            when (c.screen) {
                "shots" -> model.goToShots()
                "plot" -> model.openPlot()
                "sketch" -> model.openSketch()
                "stats" -> model.openSurveyStats()
            }
            size = Triple(c.w, c.h, 0)
            case = c
        }
        compose.waitForIdle()
    }

    /** Turns the device, or resizes the window: the screen now showing goes on in [w] x [h], less what a [keyboard] takes. */
    fun resize(w: Int, h: Int, keyboard: Int = 0) {
        compose.runOnUiThread { size = Triple(w, h, keyboard) }
        compose.waitForIdle()
    }

    /** Does what a tap on the button whose description begins with [name] does. */
    fun press(name: String) {
        compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().first { it.name().startsWith(name) }.config[SemanticsActions.OnClick].action!!.let { a -> compose.runOnUiThread { a() } }
        compose.waitForIdle()
    }

    /** The rings of the Radial look on the screen now showing, each opened in turn, and what is wrong on them. */
    fun ringProblems(): List<String> {
        val c = case!!
        val ways = when (c.screen) {
            "surveys" -> listOf(listOf("Surveys menu"))
            "shots" -> listOf(listOf("Shot menu"))
            "plot" -> listOf(listOf("Plot menu"), listOf("Plot menu", "3D view", "Plot menu"), listOf("Plot menu", "Projected profile", "Plot menu"))
            "sketch" -> listOf(listOf("Tools: "), listOf("Tools: ", "Views, scraps"), listOf("Symbols: "), listOf("Symbols: ", "Symbols: Row A"))
            else -> return emptyList()
        }
        return ways.flatMap { way ->
            show(c.copy(window = c.window + way)) // the screen afresh, with no ring open
            way.forEach(::press)
            // Eight buttons and a middle, or nearly (six on the Surveys screen): a ring that never opened would have nothing wrong with it.
            val least = if (c.screen == "surveys") 7 else 8
            val shown = compose.onNodeWithTag(RING_TAG).fetchSemanticsNode().let { r -> compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().count { r.isAbove(it) } }
            problems().map { "ring ${way.last()}: $it" } + if (shown < least) listOf("ring ${way.last()} shows only $shown buttons") else emptyList()
        }.also { show(c) }
    }

    /** What is wrong on the screen now showing, in words; empty when all is well. An open ring is on top, so it is looked at alone. */
    fun problems(): List<String> {
        val c = case!!
        val out = ArrayList<String>()
        val ring = compose.onAllNodes(hasTestTag(RING_TAG)).fetchSemanticsNodes().firstOrNull()
        fun counts(n: SemanticsNode) = ring == null || ring.isAbove(n)
        val nodes = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter(::counts)
        // A window larger than the test's screen hangs over its edges, so its own place is asked for.
        val window = compose.onNodeWithTag(WINDOW).fetchSemanticsNode().whole()
        val fixed = nodes.filter { n -> generateSequence(n.parent) { it.parent }.none { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) || it.config.contains(SemanticsProperties.HorizontalScrollAxisRange) } }
        for (n in fixed) {
            val b = n.whole()
            if (b.left < window.left - 1 || b.top < window.top - 1 || b.right > window.right + 1 || b.bottom > window.bottom + 1)
                out += "${n.name()} is partly off the screen: ${b.translate(-window.left, -window.top)}"
        }
        for (n in nodes) {
            val t = n.touchBoundsInRoot
            // A row right across a list is hit by its height alone, so it can be lower than a button.
            val low = if (n.size.width >= 240) 26 else 47
            if (n.size.height > 0 && n in fixed && (n.touchHeight() < low || n.size.width.coerceAtLeast(t.width.toInt()) < 44)) out += "${n.name()} is small to tap: ${n.size}, ${t.width} x ${t.height}"
            for (text in n.texts()) if (text.isCut())
                out += "\"${text.layoutInput.text}\" is cut off on ${n.name()}"
        }
        // Any words at all: none run past their space, and no word is broken in two to fit.
        for (n in compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes().filter(::counts)) for (text in n.texts()) {
            val words = text.layoutInput.text.text
            if (text.isCut()) out += "\"$words\" is cut off"
            for (line in 0 until text.lineCount - 1) {
                val end = text.getLineEnd(line)
                if (end in 1 until words.length && words[end - 1].isLetterOrDigit() && words[end].isLetterOrDigit()) out += "\"$words\" is broken inside a word"
            }
        }
        for ((i, a) in fixed.withIndex()) for (b in fixed.drop(i + 1)) {
            if (a.isAbove(b) || b.isAbove(a)) continue
            val x = a.whole().intersect(b.whole())
            if (x.width > 1 && x.height > 1) out += "${a.name()} and ${b.name()} overlap by ${x.width.toInt()} x ${x.height.toInt()}"
        }
        return out.distinct()
    }

    /** How close together the middles of two buttons get, and the narrowest side of one, in dp. */
    fun tightest(): Pair<Float, Float> {
        val b = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.size.width in 20..200 && it.size.height in 20..100 }.map { it.whole() }
        var near = Float.MAX_VALUE
        for (i in b.indices) for (j in i + 1 until b.size) {
            val dx = kotlin.math.abs(b[i].center.x - b[j].center.x); val dy = kotlin.math.abs(b[i].center.y - b[j].center.y)
            if (b[i].overlaps(b[j]).not()) near = minOf(near, maxOf(dx, dy))
        }
        return near to (b.minOfOrNull { minOf(it.width, it.height) } ?: 0f)
    }

    private fun SemanticsNode.whole() = Rect(positionInRoot.x, positionInRoot.y, positionInRoot.x + size.width, positionInRoot.y + size.height)

    /** Letters that run past the space the words were given, by more than rounding. */
    private fun TextLayoutResult.isCut() = (0 until lineCount).any { getLineRight(it) > size.width + 1.5f } ||
        lastBaseline > size.height + 1.5f

    private fun SemanticsNode.touchHeight() = maxOf(size.height.toFloat(), touchBoundsInRoot.height)
    private fun SemanticsNode.isAbove(o: SemanticsNode) = generateSequence(o.parent) { it.parent }.any { it.id == id }
    private fun SemanticsNode.name(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "node $id"

    private fun SemanticsNode.texts(): List<TextLayoutResult> {
        val list = ArrayList<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(list)
        return list
    }
}

/** Surveys that strain a layout: an everyday one in feet, and one where every word and number is long. */
object LookSurveys {
    fun everyday(dir: File): SurveyFolder = SurveyFolder.create(dir, SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), lengthUnit = "feet")).apply {
        var from = 1
        for ((d, a, c) in listOf(Triple(6.2, 95.0, -4.0), Triple(5.4, 120.0, -8.0), Triple(7.9, 88.0, 2.0), Triple(4.1, 10.0, 21.5))) {
            repeat(3) { record(ShotKind.MANUAL, d + it * 0.01, a, c, from = "$from", to = "${from + 1}") }
            repeat(4) { record(ShotKind.SCAN, 1.2 + it, 90.0 * it, 4.0, from = "${from + 1}") }
            from++
        }
        record(ShotKind.MANUAL, 9.0, 260.0, -3.0, from = "$from", to = "2", comment = "closes loop to 2")
    }

    /** A list longer than any screen: a leg, then two splays, sixty times over. */
    fun long(dir: File): SurveyFolder = SurveyFolder.create(dir, SurveyInfo("Long Crawl", LocalDate.parse("2026-12-21"), lengthUnit = "feet")).apply {
        for (i in 1..60) {
            record(ShotKind.MANUAL, 5.0 + i * 0.1, (i * 7.0) % 360, -3.0, from = "$i", to = "${i + 1}")
            repeat(2) { record(ShotKind.SCAN, 1.5 + it, 90.0 * it, 4.0, from = "${i + 1}") }
        }
    }

    fun strained(dir: File): SurveyFolder = SurveyFolder.create(dir,
        SurveyInfo("Lower Streamway beyond the Second Sump, north side", LocalDate.parse("2026-12-21"), lengthUnit = "feet")).apply {
        var from = "main.1099"
        for (i in 1..12) {
            val to = "main.${1099 + i}"
            repeat(3) { record(ShotKind.MANUAL, 98.76 + it * 0.01, 359.9 - 30 * i, -89.5 + 10 * i, from = from, to = to, comment = if (i % 4 == 0) "a long note about a low wet crawl on the left that nobody has pushed" else null) }
            repeat(3) { record(ShotKind.SCAN, 45.67 + it, 123.4 * it % 360, -45.6, from = to) }
            from = to
        }
    }
}

/** What opens over the screens, as it is inside its dialog. */
fun lookForms(model: AppModel): List<Pair<String, @Composable () -> Unit>> {
    val survey = model.survey!!
    val leg = ShotListFacts.of(survey.info, survey.shots).rows.first { it is ShotRow.Leg } as ShotRow.Leg
    // The narrow ones get what Android gives a dialog: the window less a margin.
    fun narrow(form: @Composable () -> Unit): @Composable () -> Unit = { Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) { form() } }
    return listOf(
        "looks" to narrow { LookPanel({}, {}) },
        "a new survey" to narrow { NewSurveyForm({}, {}) },
        "a new shot" to { ShotForm(null, "12", "13", {}, {}) },
        "a shot" to { ShotForm(leg.shots.first(), leg.from, leg.to, {}, {}, onDelete = {}) },
        "renaming a leg" to narrow { LegRenameForm(leg, {}) { _, _ -> } },
        "details" to { DetailsForm(survey.info, {}, {}) },
        "export" to { ExportForm(survey.info.name, false, null, {}, {}, {}) },
        "Survex" to { model.survex?.let { SurvexDetails(it, survey.shots, {}, Modifier.padding(16.dp), survey.info.lengthUnit) } ?: Text("Survex isn't here") },
    )
}

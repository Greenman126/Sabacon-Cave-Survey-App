package cavesurvey.core.export

import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.AppName
import cavesurvey.core.geom.Affine
import cavesurvey.core.geom.Box
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg
import cavesurvey.core.sketch.Mark
import cavesurvey.core.sketch.SketchScale
import cavesurvey.core.sketch.SketchSvg
import cavesurvey.core.sketch.SketchView
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** What a [MapPicture] is painted with, in pixels from the top left, y down. The app has one for the device; this library needs no screen. */
interface PicturePainter {
    fun fill(path: Path2, argb: Int)
    fun line(path: Path2, argb: Int, width: Double, dash: DoubleArray? = null)
    /** [at] is on the lettering's middle line: its left end, its middle or its right end ([side] -1, 0 or 1). */
    fun text(text: String, at: P2, size: Double, argb: Int, side: Int = -1, bold: Boolean = false, angle: Double = 0.0)
    /** How wide [text] comes out. */
    fun width(text: String, size: Double, bold: Boolean = false): Double
}

/** Makes a PNG file of a picture. Only the device can: this is the app's. */
fun interface PictureMaker { fun png(picture: MapPicture): ByteArray }

/**
 * A view of the sketch as an ordinary picture, to send to someone or to trace.
 *
 * [page] is a finished sheet: the drawing with its stations, on white, and under it the survey's name, the view, the date,
 * a scale bar and, on a plan, north. [trace] is the drawing alone, its edges tight, for putting behind another program's
 * drawing; [toPixel] says where each place in it is.
 */
class MapPicture private constructor(
    val drawing: SketchDrawing, val width: Int, val height: Int,
    /** Pixels per page metre. */
    val scale: Double,
    private val area: Box, private val origin: P2,
    private val sheet: Sheet?,
) {
    private class Sheet(val title: String, val under: String, val made: String, val text: Double, val pad: Double, val drawn: Double)

    private val t = Affine.translate(origin.x - area.left * scale, origin.y - area.top * scale).after(Affine.scale(scale))

    /** Where a place on the sketch's page (metres, y down) is in the picture. */
    fun toPixel(p: P2): P2 = t.map(p)

    fun paint(to: PicturePainter) {
        to.fill(rect(0.0, 0.0, width.toDouble(), height.toDouble()), WHITE)
        val d = drawing
        // Hairlines still show on a picture made small.
        fun wide(mm: Double, least: Double = 1.0) = max(d.mm(mm) * scale, least)
        for ((a, b) in d.centreline.splays) to.line(line(toPixel(a), toPixel(b)), SketchDrawing.SPLAY_COLOUR, wide(SketchDrawing.SPLAY_MM))
        for ((a, b) in d.centreline.legs) to.line(line(toPixel(a), toPixel(b)), SketchDrawing.LEG_COLOUR, wide(SketchDrawing.LEG_MM, 1.5))
        for (m in d.marks) when (m) {
            is Mark.Fill -> to.fill(m.path.transform(t), onPaper(m.color))
            is Mark.Stroke -> to.line(m.path.transform(t), onPaper(m.color), max(m.width * scale, 0.8), m.dash?.let { x -> DoubleArray(x.size) { x[it] * scale } })
            is Mark.Text -> to.text(m.text, toPixel(m.at), m.size * scale, onPaper(m.color), side = 0, bold = true, angle = m.angle)
        }
        val r = max(d.mm(SketchDrawing.STATION_MM / 2) * scale, 3.0)
        val names = max(d.mm(SketchDrawing.NAME_MM) * scale, 11.0)
        for ((name, at) in d.centreline.stations) {
            val c = toPixel(at)
            to.line(circle(c, r), SketchDrawing.STATION_COLOUR, wide(SketchDrawing.STATION_LINE_MM))
            to.text(name, P2(c.x + r * 1.5 + names * 0.12, c.y - r - names * 0.5), names, SketchDrawing.STATION_COLOUR)
        }
        sheet?.let { foot(to, it) }
    }

    /** The survey's name and the rest under the drawing, with the scale bar and north at the right. */
    private fun foot(to: PicturePainter, s: Sheet) {
        val x0 = s.pad; val x1 = width - s.pad; val y = s.drawn; val h = s.text
        to.line(line(P2(x0, y), P2(x1, y)), INK, max(h / 14, 1.0))
        // The scale bar is a round length about a quarter of the width, and its words fit beside the title or go under it.
        val bar = SketchScale.bar(scale, drawing.lengthUnit, (x1 - x0) * 0.24)
        val long = bar.metres * scale
        val label = to.width(bar.label, h * 0.62)
        val right = x1 - label / 2
        val left = right - long
        val by = y + h * 1.7
        val units = bar.metres / SketchScale.unitMetres(drawing.lengthUnit)
        val parts = if ((units / 10.0.pow(floor(log10(units) + 1e-9))).roundToInt() == 2) 4 else 5
        for (i in 0 until parts) if (i % 2 == 0) to.fill(rect(left + long * i / parts, by, left + long * (i + 1) / parts, by + h * 0.34), INK)
        to.line(rect(left, by, right, by + h * 0.34), INK, max(h / 18, 1.0))
        to.text("0", P2(left, by + h * 0.95), h * 0.62, INK, side = 0); to.text(bar.label, P2(right, by + h * 0.95), h * 0.62, INK, side = 0)
        var room = left - h * 1.2
        if (drawing.view == SketchView.PLAN) {
            val c = P2(left - h * 1.5, by + h * 0.2)
            to.fill(Path2(listOf(Seg.MoveTo(P2(c.x, c.y - h * 0.8)), Seg.LineTo(P2(c.x + h * 0.4, c.y + h * 0.7)), Seg.LineTo(P2(c.x, c.y + h * 0.4)), Seg.LineTo(P2(c.x - h * 0.4, c.y + h * 0.7)), Seg.Close)), INK)
            to.text("N", P2(c.x, c.y + h * 1.15), h * 0.62, INK, side = 0, bold = true)
            room = c.x - h * 1.0
        }
        fun fit(text: String, size: Double, at: Double, bold: Boolean = false) {
            val w = to.width(text, size, bold)
            to.text(text, P2(x0, y + at), if (w > room - x0) size * max((room - x0) / w, 0.35) else size, INK, bold = bold)
        }
        fit(s.title, h, h * 1.1, bold = true); fit(s.under, h * 0.68, h * 2.15); fit(s.made, h * 0.55, h * 3.0)
    }

    companion object {
        private const val WHITE = 0xffffffff.toInt()
        private const val INK = 0xff141414.toInt()
        /** The longest side of a sheet, small enough for any phone to open and any chat to take. */
        const val MOST = 3000
        /** The longest side of a picture to trace: XTherion gets slow and hungry over about this. */
        const val MOST_TRACE = 4000
        private const val LEAST = 1200
        /** Pixels per inch of the paper scale, when the drawing is neither too big nor too small for it. */
        private const val FINE = 220.0

        /** The view as a finished sheet, as many pixels as suits its size, [MOST] at the longest. */
        fun page(d: SketchDrawing, info: SurveyInfo, appVersion: String): MapPicture {
            val b = room(d)
            val foot = 0.16
            val scale = scaleFor(d, b, MOST / (1 + foot + 0.08))
            val w0 = b.width * scale; val h0 = b.height * scale
            val text = (max(w0, h0) * 0.026).coerceIn(22.0, 60.0)
            val pad = text * 1.2
            // Room for the title, the scale bar and north side by side.
            val w = max(w0 + 2 * pad, text * 24).coerceAtMost(MOST.toDouble())
            val title = "${info.name} · ${d.title}"
            val under = (listOf(info.date.toString()) + listOfNotNull(info.cave.trim().takeIf { it.isNotEmpty() && it != info.name }, info.team.trim().takeIf { it.isNotEmpty() })).joinToString(" · ")
            val drawn = h0 + 2 * pad
            return MapPicture(d, w.roundToInt(), (drawn + text * 3.7).roundToInt(), scale, b, P2((w - w0) / 2, pad),
                Sheet(title, under, "Made with ${AppName.NAME} $appVersion", text, pad, drawn))
        }

        /** The drawing alone, for tracing over. */
        fun trace(d: SketchDrawing): MapPicture {
            val b = room(d)
            val scale = scaleFor(d, b, MOST_TRACE.toDouble())
            return MapPicture(d, ceil(b.width * scale - 1e-6).toInt().coerceAtLeast(1), ceil(b.height * scale - 1e-6).toInt().coerceAtLeast(1), scale, b, P2.ZERO, null)
        }

        /** What is drawn, the splays with it, and a little round it. */
        private fun room(d: SketchDrawing): Box {
            var b = d.bounds ?: Box(-1.0, -1.0, 1.0, 1.0)
            for ((p, q) in d.centreline.splays) b = b.include(p).include(q)
            require(b.width.isFinite() && b.height.isFinite()) { "The drawing has a place that isn't a number." }
            val more = max(d.mm(3.0), max(b.width, b.height) * 0.02)
            return b.inset(-more)
        }

        private fun scaleFor(d: SketchDrawing, b: Box, most: Double): Double {
            val long = max(b.width, b.height)
            val paper = FINE / 25.4 * 1000.0 / d.ratio
            return min(max(paper, LEAST / long), most / long)
        }

        /** Ink that is white on the dark screen is black on paper, as in the other sketch files; see-through stays see-through. */
        private fun onPaper(argb: Int): Int = (argb and 0xff000000.toInt()) or SketchSvg.hex(argb).removePrefix("#").toInt(16)

        private fun line(a: P2, b: P2) = Path2(listOf(Seg.MoveTo(a), Seg.LineTo(b)))
        private fun rect(l: Double, t: Double, r: Double, b: Double) = Path2(listOf(Seg.MoveTo(P2(l, t)), Seg.LineTo(P2(r, t)), Seg.LineTo(P2(r, b)), Seg.LineTo(P2(l, b)), Seg.Close))
        private fun circle(c: P2, r: Double): Path2 {
            val k = r * 0.5522847498
            return Path2(listOf(Seg.MoveTo(P2(c.x + r, c.y)),
                Seg.CubicTo(P2(c.x + r, c.y + k), P2(c.x + k, c.y + r), P2(c.x, c.y + r)), Seg.CubicTo(P2(c.x - k, c.y + r), P2(c.x - r, c.y + k), P2(c.x - r, c.y)),
                Seg.CubicTo(P2(c.x - r, c.y - k), P2(c.x - k, c.y - r), P2(c.x, c.y - r)), Seg.CubicTo(P2(c.x + k, c.y - r), P2(c.x + r, c.y - k), P2(c.x + r, c.y)), Seg.Close))
        }
    }
}

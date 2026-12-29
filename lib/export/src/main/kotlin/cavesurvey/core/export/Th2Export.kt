package cavesurvey.core.export

import cavesurvey.core.Decimals
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.AppName
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.SketchView

/**
 * A Therion drawing file (.th2) to start a map from: one scrap with the survey's stations where they belong and the
 * right scale, and the sketch as a picture behind it to trace. The sketch's own lines aren't turned into Therion's.
 *
 * One drawing unit is one pixel of the picture, from its bottom left corner with y up, as Therion counts. The picture's
 * line is the one XTherion writes, which Mapiah reads too: its left and top edge, shown, at ordinary brightness.
 */
object Th2Export {
    /** [image] is the picture's file name, beside the .th2. */
    fun write(picture: MapPicture, image: String, info: SurveyInfo, appVersion: String): String {
        val d = picture.drawing
        val w = picture.width; val h = picture.height
        fun n(v: Double) = Decimals.trimmed(v, 2)
        fun up(p: P2) = picture.toPixel(p).let { P2(it.x, h - it.y) }
        // Two places on the drawing and in the cave: its bottom corners, in metres east and north (or along and up) of the first station.
        val zero = picture.toPixel(P2.ZERO)
        val left = -zero.x / picture.scale; val bottom = (zero.y - h) / picture.scale
        val wide = w / picture.scale
        val sb = StringBuilder()
        sb.append("encoding  utf-8\n")
        sb.append("##XTHERION## xth_me_area_adjust -100 -100 ${w + 100} ${h + 100}\n")
        sb.append("##XTHERION## xth_me_area_zoom_to 50\n")
        sb.append("##XTHERION## xth_me_image_insert {0.0 1 1.0} {$h.0 {}} $image 0 {}\n\n")
        sb.append("# ${info.name}, ${d.title.lowercase()}, ${info.date}. Made with ${AppName.NAME} $appVersion.\n".replace('\n', ' ').trimEnd()).append("\n")
        sb.append("# ${Decimals.fixed(picture.scale, 2)} pixels to the metre. The picture behind is the sketch, to trace.\n\n")
        sb.append("scrap ${id(info.name)}-${d.view.word.lowercase()}-1 -projection ${projection(d)}")
        sb.append(" -scale [0 0 $w 0 ${m(left)} ${m(bottom)} ${m(left + wide)} ${m(bottom)} m]\n\n")
        for ((name, p) in d.centreline.stations) { val q = up(p); sb.append("point ${n(q.x)} ${n(q.y)} station -name ${station(name)}\n") }
        sb.append("\nendscrap\n")
        return sb.toString()
    }

    private fun m(v: Double) = Decimals.trimmed(v, 4)

    private fun projection(d: SketchDrawing) = when (d.view) {
        SketchView.PLAN -> "plan"
        SketchView.PROFILE -> "extended"
        SketchView.PROJECTED -> "[elevation ${Decimals.trimmed(cavesurvey.core.plot.normalizeBearing(d.facing ?: 0.0), 1)}]"
    }

    /** A name Therion takes for a scrap: letters, digits, _ and -, starting with neither sign. */
    internal fun id(name: String): String = name.trim().map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-') it else '_' }
        .joinToString("").replace(Regex("_+"), "_").trim('_', '-').take(40).ifEmpty { "survey" }

    /** A station's name with only what Therion allows in one. */
    internal fun station(name: String): String = name.trim().mapIndexed { i, c ->
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "_-/" || (i > 0 && c in "+*.,'")) c else '_' }.joinToString("").ifEmpty { "_" }
}

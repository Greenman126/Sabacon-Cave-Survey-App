package cavesurvey.core.sketch

import cavesurvey.core.FormatException
import kotlin.math.max
import cavesurvey.core.geom.Box
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg

/**
 * A sketch as an SVG file that opens in any browser or Inkscape.
 *
 * Each item is one `<g>` element. Its `cs:item` attribute holds the app's own record of it
 * (symbol, weight, points and the legs they are tied to, written by [ItemCodec]); inside are
 * the shapes the renderer drew, pit ticks, stamps, dashes and area patterns included, so every
 * program shows the sketch as the app does. When the app opens the file it reads only the
 * `cs:item` records and redraws the shapes itself.
 *
 * The page is in metres at 1:100 (one metre is one centimetre on paper), y down. White ink is
 * written black so the file prints on white paper.
 */
object SketchSvg {
    /** Names the app's own records in the file. It is in every sketch saved so far, so it stays as it is. */
    const val NS = "https://github.com/Greenman126/cave-survey/sketch"
    const val END_MARK = "<!-- cs:end -->"

    data class Centreline(val legs: List<Pair<P2, P2>>, val splays: List<Pair<P2, P2>>, val stations: List<Pair<String, P2>>)

    data class Read(val items: List<SketchItem>, val seq: Long, val nextId: Long, val view: SketchView?)

    fun write(
        view: SketchView, items: Collection<SketchItem>, renderer: SketchRenderer,
        seq: Long, nextId: Long, centreline: Centreline? = null, title: String? = null,
    ): String {
        val drawn = items.map { it to renderer.render(it) }
        var box: Box? = null
        fun grow(b: Box?) { if (b != null) box = box?.union(b) ?: b }
        for ((_, marks) in drawn) for (m in marks) grow(markBounds(m))
        centreline?.legs?.forEach { (a, b) -> grow(Box(a.x, a.y, a.x, a.y).include(b)) }
        val b = (box ?: Box(-5.0, -5.0, 5.0, 5.0)).inset(-1.0)
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" xmlns:cs="$NS" """)
        sb.append("""cs:version="1" cs:view="${view.word}" cs:seq="$seq" cs:next-id="$nextId" """)
        sb.append("""width="${n(b.width * 10)}mm" height="${n(b.height * 10)}mm" """)
        sb.append("""viewBox="${n(b.left)} ${n(b.top)} ${n(b.width)} ${n(b.height)}">""").append('\n')
        title?.let { sb.append("<title>").append(esc(it)).append(" (").append(view.label.lowercase()).append(")</title>\n") }
        sb.append("""<rect x="${n(b.left)}" y="${n(b.top)}" width="${n(b.width)}" height="${n(b.height)}" fill="#ffffff"/>""").append('\n')
        if (centreline != null) {
            sb.append("""<g id="centreline" cs:role="centreline" fill="none" stroke-linecap="round">""").append('\n')
            for ((p, q) in centreline.splays) sb.append("""<line x1="${n(p.x)}" y1="${n(p.y)}" x2="${n(q.x)}" y2="${n(q.y)}" stroke="#9a9a9a" stroke-width="0.01"/>""").append('\n')
            for ((p, q) in centreline.legs) sb.append("""<line x1="${n(p.x)}" y1="${n(p.y)}" x2="${n(q.x)}" y2="${n(q.y)}" stroke="#d26b00" stroke-width="0.03"/>""").append('\n')
            for ((name, p) in centreline.stations) {
                sb.append("""<text x="${n(p.x + 0.15)}" y="${n(p.y - 0.15)}" font-size="0.35" font-family="sans-serif" fill="#d26b00" stroke="none">""")
                sb.append(esc(name)).append("</text>\n")
            }
            sb.append("</g>\n")
        }
        for ((item, marks) in drawn) {
            sb.append("<g id=\"item-").append(item.id).append("\" ").append(ITEM_MARK).append(esc(ItemCodec.encode(item))).append("\">\n")
            for (m in marks) { mark(sb, m); sb.append('\n') }
            sb.append("</g>\n")
        }
        sb.append("</svg>\n").append(END_MARK).append('\n')
        return sb.toString()
    }

    /** Reads the app's records back. Throws [FormatException] for a file that is cut short or not one of ours. */
    fun read(text: String): Read {
        if (!text.trimEnd().endsWith(END_MARK)) throw FormatException("the file is cut short")
        val root = Regex("<svg\\b[^>]*>").find(text) ?: throw FormatException("no svg element")
        fun attr(name: String) = Regex("\\b${Regex.escape(name)}=\"([^\"]*)\"").find(root.value)?.groupValues?.get(1)
        val seq = attr("cs:seq")?.toLongOrNull() ?: throw FormatException("no cs:seq")
        val nextId = attr("cs:next-id")?.toLongOrNull() ?: throw FormatException("no cs:next-id")
        val view = attr("cs:view")?.let { SketchView.of(it) }
        val items = ArrayList<SketchItem>()
        // The records are found by plain search: a regular expression over a file of several
        // megabytes, nearly all of it drawn shapes, took as long as reading the records.
        var at = text.indexOf(ITEM_MARK)
        while (at >= 0) {
            val from = at + ITEM_MARK.length
            val end = text.indexOf('"', from)
            if (end < 0) break
            // Another program's attribute that only ends in our name isn't ours.
            if (at == 0 || !isWordChar(text[at - 1])) items += ItemCodec.decode(unesc(text.substring(from, end)))
            at = text.indexOf(ITEM_MARK, from)
        }
        return Read(items, seq, max(nextId, (items.maxOfOrNull { it.id } ?: 0) + 1), view)
    }

    private const val ITEM_MARK = "cs:item=\""
    private fun isWordChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    fun markBounds(m: Mark): Box? = when (m) {
        is Mark.Fill -> m.path.bounds()
        is Mark.Stroke -> m.path.bounds()?.inset(-m.width / 2)
        is Mark.Text -> Box(m.at.x - m.size * m.text.length * 0.3, m.at.y - m.size / 2, m.at.x + m.size * m.text.length * 0.3, m.at.y + m.size / 2)
    }

    /** Adds one mark as an SVG element. Appended piece by piece: a big sketch is megabytes of these. */
    private fun mark(sb: StringBuilder, m: Mark) {
        when (m) {
            is Mark.Fill -> {
                path(sb.append("<path d=\""), m.path)
                sb.append("\" fill=\"").append(hex(m.color)).append('"').append(opacity("fill", m.color)).append(" stroke=\"none\"/>")
            }
            is Mark.Stroke -> {
                path(sb.append("<path d=\""), m.path)
                sb.append("\" fill=\"none\" stroke=\"").append(hex(m.color)).append('"').append(opacity("stroke", m.color))
                number(sb.append(" stroke-width=\""), m.width)
                sb.append("\" stroke-linecap=\"round\" stroke-linejoin=\"round\"")
                m.dash?.let { sb.append(it.joinToString(" ", " stroke-dasharray=\"", "\"") { v -> n(v) }) }
                sb.append("/>")
            }
            is Mark.Text -> {
                sb.append("""<text x="${n(m.at.x)}" y="${n(m.at.y)}" font-size="${n(m.size)}" font-family="sans-serif" text-anchor="middle" dominant-baseline="central" fill="${hex(m.color)}"${opacity("fill", m.color)}""")
                if (m.angle != 0.0) sb.append(""" transform="rotate(${n(m.angle)} ${n(m.at.x)} ${n(m.at.y)})"""")
                sb.append(">").append(esc(m.text)).append("</text>")
            }
        }
    }

    /** [p] as an SVG path's `d`. */
    fun d(p: Path2): String = StringBuilder().also { path(it, p) }.toString()

    private fun path(sb: StringBuilder, p: Path2) {
        fun place(q: P2) { number(sb, q.x); number(sb.append(' '), q.y) }
        for ((i, s) in p.segs.withIndex()) {
            if (i > 0) sb.append(' ')
            when (s) {
                is Seg.MoveTo -> { sb.append('M'); place(s.p) }
                is Seg.LineTo -> { sb.append('L'); place(s.p) }
                is Seg.CubicTo -> { sb.append('C'); place(s.c1); sb.append(' '); place(s.c2); sb.append(' '); place(s.p) }
                Seg.Close -> sb.append('Z')
            }
        }
    }

    /** White and near-white ink, and the detail line's off white, are drawn black on paper. */
    fun hex(argb: Int): String {
        val rgb = argb and 0xffffff
        val r = (rgb shr 16) and 0xff; val g = (rgb shr 8) and 0xff; val b = rgb and 0xff
        if (rgb == SymbolCatalog.DETAIL_INK and 0xffffff) return "#000000"
        return if (r > 0xe8 && g > 0xe8 && b > 0xe8) "#000000" else "#" + cavesurvey.core.LineCodec.hex(rgb.toLong(), 6)
    }

    /** An SVG opacity attribute for [what] ("fill" or "stroke") when [argb] is see-through; empty when solid. */
    fun opacity(what: String, argb: Int): String {
        val a = (argb ushr 24) and 0xff
        return if (a >= 0xff) "" else """ $what-opacity="${n(a / 255.0)}""""
    }

    private fun n(v: Double) = ItemCodec.num(if (v.isFinite()) v else 0.0, 3)
    private fun number(sb: StringBuilder, v: Double) = ItemCodec.appendNum(sb, if (v.isFinite()) v else 0.0, 3)

    /**
     * Escapes text for XML. Control characters XML doesn't allow at all (a pasted label can
     * hold them) are left out, or browsers refuse to show the whole file.
     */
    fun esc(s: String): String {
        val clean = if (s.none { it < ' ' && it != '\t' && it != '\n' && it != '\r' }) s
            else s.filter { it >= ' ' || it == '\t' || it == '\n' || it == '\r' }
        return clean.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
    fun unesc(s: String): String = if ('&' !in s) s else s.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'").replace("&amp;", "&")
}

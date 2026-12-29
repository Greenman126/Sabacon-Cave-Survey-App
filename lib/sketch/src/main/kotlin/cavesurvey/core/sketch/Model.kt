package cavesurvey.core.sketch

import cavesurvey.core.FormatException
import cavesurvey.core.Decimals
import cavesurvey.core.fastDoubleOrNull
import cavesurvey.core.LineCodec
import kotlin.math.abs
import kotlin.math.round
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg

/**
 * Plan, extended profile or projected profile. Each view of a survey is drawn in one or more
 * scraps, kept in sketches/plan-1, plan-2 and so on (profile-1 for the extended profile,
 * projected-1 for the projected profile). Scrap 1 is the sketch a survey had before scraps came.
 * The projected profile faces the bearing in sketches/projected-facing.txt ([ProjectedFacing]).
 */
enum class SketchView(val word: String, val label: String) {
    PLAN("plan", "Plan"), PROFILE("profile", "Profile"), PROJECTED("projected", "Projected");

    /** A side view (either profile), where height runs up the page. */
    val isProfile: Boolean get() = this != PLAN

    val fileBase: String get() = fileBase(1)

    /** The file name, without its ending, of scrap [scrap] of this view. */
    fun fileBase(scrap: Int): String = "$word-$scrap"

    companion object { fun of(w: String) = entries.firstOrNull { it.word == w } }
}

/**
 * Ties a sketch point to a leg, by the leg's permanent shot id (never a station name):
 * [t] is how far along the leg (0 at its from-station, 1 at its to-station, beyond for points
 * past an end), [offset] is the distance in metres to the right of the leg on the page, and
 * [weight] its share when a point near a junction is tied to two or three legs.
 */
data class LegAnchor(val shot: Long, val t: Double, val offset: Double, val weight: Double)

/**
 * One point of a line or area outline. [c1] and [c2] are the control points of a curved
 * piece arriving at [p] (from the Smooth line style); null for a straight piece.
 * [anchors] tie it to the survey; empty when the sketch has no legs to tie to.
 */
data class Node(val p: P2, val c1: P2? = null, val c2: P2? = null, val anchors: List<LegAnchor> = emptyList())

/** Weight (ink thickness in weight units, 2 for a standard pen line), opacity and an optional colour. */
data class Ink(val weight: Double = 2.0, val opacity: Double = 1.0, val color: Int? = null)

/** One drawn thing: a line, an area or a point symbol. */
sealed class SketchItem {
    abstract val id: Long
    abstract val symbol: String
    abstract val ink: Ink
    /** Set when its leg was deleted and it was tied to the nearest other leg; shown for a look. */
    abstract val review: Boolean
    abstract val kind: SymbolKind

    abstract fun withId(id: Long): SketchItem
    abstract fun withInk(ink: Ink): SketchItem
    abstract fun withReview(review: Boolean): SketchItem
}

data class LineItem(
    override val id: Long,
    override val symbol: String,
    override val ink: Ink,
    val nodes: List<Node>,
    val reversed: Boolean = false,
    val closed: Boolean = false,
    /** Slope-fan only: how long the middle hachures are. */
    val peak: Double? = null,
    override val review: Boolean = false,
) : SketchItem() {
    override val kind get() = SymbolKind.LINE
    override fun withId(id: Long) = copy(id = id)
    override fun withInk(ink: Ink) = copy(ink = ink)
    override fun withReview(review: Boolean) = copy(review = review)
}

data class AreaItem(
    override val id: Long,
    override val symbol: String,
    override val ink: Ink,
    val nodes: List<Node>,
    override val review: Boolean = false,
) : SketchItem() {
    override val kind get() = SymbolKind.AREA
    override fun withId(id: Long) = copy(id = id)
    override fun withInk(ink: Ink) = copy(ink = ink)
    override fun withReview(review: Boolean) = copy(review = review)
}

data class PointItem(
    override val id: Long,
    override val symbol: String,
    override val ink: Ink,
    val at: Node,
    /** Degrees, clockwise on the page from the symbol's own up. Turns with its leg. */
    val angle: Double = 0.0,
    /** Size, 1 for the symbol's own size. */
    val scale: Double = 1.0,
    val text: String? = null,
    override val review: Boolean = false,
    /** The direction of its leg on the page when [angle] was set, so the symbol turns with the leg. */
    val legAngle: Double? = null,
) : SketchItem() {
    override val kind get() = SymbolKind.POINT
    override fun withId(id: Long) = copy(id = id)
    override fun withInk(ink: Ink) = copy(ink = ink)
    override fun withReview(review: Boolean) = copy(review = review)
}

/** The points of a line or area, curves included, as one path. */
fun nodesPath(nodes: List<Node>, closed: Boolean): Path2 {
    if (nodes.isEmpty()) return Path2.EMPTY
    val segs = ArrayList<Seg>(nodes.size + 1)
    segs += Seg.MoveTo(nodes[0].p)
    for (i in 1 until nodes.size) {
        val n = nodes[i]
        segs += if (n.c1 != null && n.c2 != null) Seg.CubicTo(n.c1, n.c2, n.p) else Seg.LineTo(n.p)
    }
    if (closed) segs += Seg.Close
    return Path2(segs)
}

/**
 * Writes an item as `key=value` words for the stroke log and the SVG file, and reads it back.
 * Coordinates are kept to the millimetre; [normalize] rounds a new item the same way, so what
 * is on screen is exactly what a replay of the files gives back.
 *
 *     kind=line id=7 sym=pit w=2 rev=1 pts=12.345,-3.2@41:0.25:-0.8:1;12.9,-3.1,12.5,-3.2,12.8,-3.1@41:0.31:-0.7:1
 *
 * A point is `x,y` or `x,y,c1x,c1y,c2x,c2y`, then `@` and its anchors `shot:t:offset:weight`
 * joined by `|`. Points are joined by `;`.
 */
object ItemCodec {
    fun encode(item: SketchItem): String = StringBuilder(64 + 24 * item.nodeCount).also { encode(item, it) }.toString()

    /** Adds the item's text to [sb]. */
    fun encode(item: SketchItem, sb: StringBuilder) {
        fun key(k: String): StringBuilder = sb.append(' ').append(k).append('=')
        fun number(k: String, v: Double, decimals: Int) { appendNum(key(k), v, decimals) }
        sb.append("kind=").append(item.kind.word)
        key("id").append(item.id)
        key("sym").append(LineCodec.encodeValue(item.symbol))
        number("w", item.ink.weight, 3)
        if (item.ink.opacity != 1.0) number("op", item.ink.opacity, 3)
        item.ink.color?.let { key("col").append(LineCodec.hex((it and 0xffffff).toLong(), 6)) }
        if (item.review) key("review").append('1')
        when (item) {
            is LineItem -> {
                if (item.reversed) key("rev").append('1')
                if (item.closed) key("closed").append('1')
                item.peak?.let { number("peak", it, 3) }
                appendNodes(key("pts"), item.nodes)
            }
            is AreaItem -> appendNodes(key("pts"), item.nodes)
            is PointItem -> {
                if (item.angle != 0.0) number("ang", item.angle, 2)
                if (item.scale != 1.0) number("sc", item.scale, 3)
                item.text?.let { key("txt").append(LineCodec.encodeValue(it)) }
                item.legAngle?.let { number("la", it, 3) }
                appendNodes(key("pts"), listOf(item.at))
            }
        }
    }

    private val SketchItem.nodeCount: Int
        get() = when (this) { is LineItem -> nodes.size; is AreaItem -> nodes.size; is PointItem -> 1 }

    fun decode(text: String): SketchItem {
        val m = HashMap<String, String>()
        val t = text.trim()
        var from = 0
        while (from < t.length) {
            val end = t.find(' ', from, t.length)
            if (end > from) {
                val eq = t.find('=', from, end)
                if (eq == from || eq == end) throw FormatException("bad word ${t.substring(from, end)}")
                m[t.substring(from, eq)] = LineCodec.decodeValue(t.substring(eq + 1, end))
            }
            from = end + 1
        }
        fun need(k: String) = m[k] ?: throw FormatException("missing $k")
        fun dbl(k: String) = need(k).fastDoubleOrNull()?.takeIf { it.isFinite() } ?: throw FormatException("bad $k")
        // An optional number: one that can't be read falls back as it always has, but NaN or
        // infinity is refused, since it could never be written again and every save would fail.
        fun opt(k: String): Double? = m[k]?.fastDoubleOrNull()?.also { if (!it.isFinite()) throw FormatException("bad $k") }
        val id = need("id").toLongOrNull() ?: throw FormatException("bad id")
        val sym = need("sym")
        val ink = Ink(
            weight = dbl("w"),
            opacity = opt("op") ?: 1.0,
            color = m["col"]?.let { (it.toLongOrNull(16) ?: throw FormatException("bad col")).toInt() or (0xff shl 24) },
        )
        val review = m["review"] == "1"
        val pts = parseNodes(need("pts"))
        return when (SymbolKind.of(need("kind"))) {
            SymbolKind.LINE -> LineItem(id, sym, ink, pts, m["rev"] == "1", m["closed"] == "1",
                opt("peak"), review).also { if (pts.size < 2) throw FormatException("line with ${pts.size} points") }
            SymbolKind.AREA -> AreaItem(id, sym, ink, pts, review).also { if (pts.size < 3) throw FormatException("area with ${pts.size} points") }
            SymbolKind.POINT -> PointItem(id, sym, ink, pts.firstOrNull() ?: throw FormatException("point with no place"),
                opt("ang") ?: 0.0, opt("sc") ?: 1.0, m["txt"], review, opt("la"))
            null -> throw FormatException("unknown kind ${m["kind"]}")
        }
    }

    /**
     * The item exactly as writing it and reading it back gives it: numbers rounded to the
     * places the files keep. Done with arithmetic, not by building and parsing the text, since
     * every commit and every relayout does it to every item it touches. The two agree exactly:
     * a number printed to d places and read back is the nearest double to k / 10^d, which is
     * what the division gives (SketchFuzzTest checks it on random items).
     */
    fun normalize(item: SketchItem): SketchItem {
        fun r3(v: Double) = round(v, 3)
        fun node(n: Node): Node {
            val curve = n.c1 != null && n.c2 != null
            return Node(P2(r3(n.p.x), r3(n.p.y)),
                if (curve) P2(r3(n.c1!!.x), r3(n.c1.y)) else null,
                if (curve) P2(r3(n.c2!!.x), r3(n.c2.y)) else null,
                if (n.anchors.isEmpty()) emptyList() else n.anchors.map { a ->
                    LegAnchor(a.shot, round(a.t, 5), r3(a.offset), r3(a.weight))
                })
        }
        val ink = Ink(
            weight = r3(item.ink.weight),
            opacity = if (item.ink.opacity != 1.0) r3(item.ink.opacity) else 1.0,
            color = item.ink.color?.let { (it and 0xffffff) or (0xff shl 24) },
        )
        val sym = text(item.symbol)
        return when (item) {
            is LineItem -> {
                if (item.nodes.size < 2) throw FormatException("line with ${item.nodes.size} points")
                LineItem(item.id, sym, ink, item.nodes.map(::node), item.reversed, item.closed, item.peak?.let(::r3), item.review)
            }
            is AreaItem -> {
                if (item.nodes.size < 3) throw FormatException("area with ${item.nodes.size} points")
                AreaItem(item.id, sym, ink, item.nodes.map(::node), item.review)
            }
            is PointItem -> PointItem(item.id, sym, ink, node(item.at),
                if (item.angle != 0.0) round(item.angle, 2) else 0.0,
                if (item.scale != 1.0) r3(item.scale) else 1.0,
                item.text?.let(::text), item.review, item.legAngle?.let(::r3))
        }
    }

    /** A word as writing and reading it back gives it. */
    private fun text(v: String) = LineCodec.decodeValue(LineCodec.encodeValue(v))

    private val POW10 = DoubleArray(10) { var f = 1.0; repeat(it) { f *= 10 }; f }

    /**
     * [v] rounded to [decimals] places (to the nearest, halves to even) as the files keep it:
     * what reading [num]'s text back gives.
     */
    fun round(v: Double, decimals: Int): Double {
        val f = POW10[decimals]
        val r = round(v * f) / f
        if (!r.isFinite()) throw FormatException("not a number")
        return if (abs(r) < 0.5 / f) 0.0 else r
    }

    private fun appendNodes(sb: StringBuilder, list: List<Node>) {
        fun place(p: P2) { appendNum(sb, p.x, 3); sb.append(','); appendNum(sb, p.y, 3) }
        for ((i, n) in list.withIndex()) {
            if (i > 0) sb.append(';')
            place(n.p)
            if (n.c1 != null && n.c2 != null) { sb.append(','); place(n.c1); sb.append(','); place(n.c2) }
            for ((j, a) in n.anchors.withIndex()) {
                sb.append(if (j == 0) '@' else '|').append(a.shot)
                sb.append(':'); appendNum(sb, a.t, 5)
                sb.append(':'); appendNum(sb, a.offset, 3)
                sb.append(':'); appendNum(sb, a.weight, 3)
            }
        }
    }

    /** Where [c] is in this text from [from], or [to] if it isn't there before [to]. */
    private fun String.find(c: Char, from: Int, to: Int): Int {
        var i = from
        while (i < to && this[i] != c) i++
        return i
    }

    /** Runs [part] on each piece of this text between [from] and [to] cut at [c]; empty pieces are skipped. */
    private inline fun String.pieces(c: Char, from: Int, to: Int, part: (Int, Int) -> Unit) {
        var i = from
        while (i < to) {
            val end = find(c, i, to)
            if (end > i) part(i, end)
            i = end + 1
        }
    }

    private fun number(s: String, from: Int, to: Int): Double =
        Decimals.parse(s, from, to)?.takeIf { it.isFinite() } ?: throw FormatException("bad number ${s.substring(from, to)}")

    // Reads straight from the text: cutting every number out first made opening a big sketch slow.
    private fun parseNodes(s: String): List<Node> {
        val nodes = ArrayList<Node>()
        val xy = DoubleArray(6)
        s.pieces(';', 0, s.length) { from, to ->
            val at = s.find('@', from, to)
            var count = 0
            var i = from
            while (i <= at) {
                val end = s.find(',', i, at)
                if (count == 6) throw FormatException("bad point ${s.substring(from, to)}")
                xy[count++] = number(s, i, end)
                i = end + 1
            }
            var anchors: List<LegAnchor> = emptyList()
            if (at < to) {
                val list = ArrayList<LegAnchor>(3)
                s.pieces('|', at + 1, to) { a, b -> list += parseAnchor(s, a, b) }
                if (list.isNotEmpty()) anchors = list
            }
            nodes += when (count) {
                2 -> Node(P2(xy[0], xy[1]), anchors = anchors)
                6 -> Node(P2(xy[0], xy[1]), P2(xy[2], xy[3]), P2(xy[4], xy[5]), anchors)
                else -> throw FormatException("bad point ${s.substring(from, to)}")
            }
        }
        return nodes
    }

    private fun parseAnchor(s: String, from: Int, to: Int): LegAnchor {
        val c1 = s.find(':', from, to); val c2 = s.find(':', c1 + 1, to); val c3 = s.find(':', c2 + 1, to)
        val shot = s.substring(from, c1).toLongOrNull()
        if (shot == null || c3 >= to || s.find(':', c3 + 1, to) < to) throw FormatException("bad anchor ${s.substring(from, to)}")
        return LegAnchor(shot, number(s, c1 + 1, c2), number(s, c2 + 1, c3), number(s, c3 + 1, to))
    }

    /** [v] as the files write it. Rounded once, by [round], so decode(encode(x)) is stable. */
    fun num(v: Double, decimals: Int): String = Decimals.trimmed(round(v, decimals), decimals)

    /** Adds [num]'s text to [sb]. */
    fun appendNum(sb: StringBuilder, v: Double, decimals: Int) = Decimals.appendTrimmed(sb, round(v, decimals), decimals)
}

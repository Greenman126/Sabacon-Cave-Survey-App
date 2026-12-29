package cavesurvey.core.plot

import cavesurvey.core.Decimals
import cavesurvey.core.Lengths
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** What about a leg would have to be wrong for its loop to miss as it does. */
enum class Slip { LENGTH, BEARING, SLOPE, BACKWARDS, STATION }

/**
 * A leg that, read another way, would close a loop that now misses badly. [from] and [to] are as it was
 * shot; [was] is what it reads and [would] what would close the loop, in the survey's own unit or in degrees.
 */
data class Suspect(
    val from: String, val to: String, val shotIds: List<Long>, val slip: Slip,
    val was: Double = 0.0, val would: Double = 0.0,
    /** With [Slip.STATION]: the station it would have to go [from] or [to] instead, and which of the two. */
    val station: String? = null, val atFrom: Boolean = false,
    /** What the loop would still miss by, in metres. */
    val left: Double = 0.0,
    /** How poorly the loops still close, against what the instruments' usual errors explain: about 1 is ordinary. */
    internal val strain: Double = 0.0,
) {
    /** What is wrong with it, in words that follow the leg's name: "bearing reads 102.6°, 12.6° would close the loop". */
    fun inWords(info: SurveyInfo): String {
        val unit = Lengths.short(info.lengthUnit); val angle = if (info.angleUnit == "grads") " grads" else "°"
        val half = if (info.angleUnit == "grads") 200.0 else 180.0
        fun one(v: Double) = Decimals.fixed(v, 1)
        return when (slip) {
            Slip.LENGTH -> "length reads ${one(was)} $unit, ${one(would)} $unit would close the loop"
            Slip.BEARING -> "bearing reads ${one(was)}$angle, ${one(would)}$angle would close the loop" +
                if (abs(abs(was - would) - half) < half / 60) ", as if shot back" else ""
            Slip.SLOPE -> "slope reads ${one(was)}$angle, ${one(would)}$angle would close the loop" +
                if (abs(was) > 3 && abs(was + would) < 2.5) ", up for down" else ""
            Slip.BACKWARDS -> "it closes the loop if named backwards, $to to $from"
            Slip.STATION -> if (atFrom) "it closes the loop if it starts at $station, not $from" else "it closes the loop if it ends at $station, not $to"
        }
    }
}

/** A loop that misses by more than the instruments' usual errors explain, worst suspect first. */
data class BadLoop(
    val stations: List<String>, val length: Double, val miss: Double,
    val suspects: List<Suspect>,
    /** The first suspect explains it clearly better than the next one does. */
    val clear: Boolean,
) {
    val percent: Double get() = if (length > 0) miss / length * 100 else 0.0

    /** Its legs, each from station to station: [stations] ends where it began. */
    val legs: List<Pair<String, String>> get() = stations.zipWithNext()

    /** "Loop 4–9–10–2–3 misses by 12.3 ft (8.2%)"; a long loop only by where it starts and how many legs it has. */
    fun inWords(info: SurveyInfo): String {
        val around = stations.dropLast(1)
        val name = if (around.size <= 6) around.joinToString("–") else "of ${around.size} legs through ${around.first()}"
        return "Loop $name misses by ${Decimals.fixed(Lengths.fromMetres(miss, info.lengthUnit), 1)} ${Lengths.short(info.lengthUnit)} (${Decimals.fixed(percent, 1)}%)"
    }
}

/**
 * Finds the leg most likely wrong where a loop closes badly.
 *
 * A single mistake leaves its mark in the miss: a wrong length pushes the end along that leg, a wrong
 * bearing swings it sideways, a wrong slope lifts it, a leg named backwards doubles it, and a leg tied to the wrong
 * station leaves it exactly at another one. So each leg of a bad loop is tried each way, and the question is how
 * nearly the loop would then close. A leg shared with a loop that closes well can't be far wrong,
 * and one shared by two bad loops can explain both; judging every loop the leg is in, each by what it should
 * miss by, covers both. Two mistakes in one loop can't be told apart this way, and then nothing is named.
 */
object Blunders {
    /** The usual errors: a bearing or slope, a length, and the instrument not quite at the station. */
    private const val ANGLE = 0.7 * PI / 180
    private const val LENGTH_M = 0.03
    private const val STATION_M = 0.05
    /** A loop is bad when it misses by this many times what those errors would give it. */
    const val BAD = 3.0
    /** And good enough again when what is left is within this. */
    private const val CLOSES = 2.0
    private const val MOST = 3

    /** All the readings between two stations, as one leg from [a] to [b], the way it was first shot. */
    private class Leg(val a: String, val b: String) {
        val ids = ArrayList<Long>()
        var sum = Xyz.ZERO
        val vec: Xyz get() = sum * (1.0 / ids.size)
        val spread: Double get() { val l = vec.length; return LENGTH_M * LENGTH_M + STATION_M * STATION_M + 2 * (l * ANGLE) * (l * ANGLE) }
        fun other(s: String) = if (s == a) b else a
        /** +1 walked the way it was shot, -1 the other way. */
        fun way(from: String) = if (from == a) 1.0 else -1.0
    }

    private class Loop(val legs: List<Pair<Leg, Double>>, val stations: List<String>) {
        val error: Xyz = legs.fold(Xyz.ZERO) { e, (l, way) -> e + l.vec * way }
        /** The square of what it should miss by. */
        val spread: Double = legs.sumOf { it.first.spread }
        val length: Double = legs.sumOf { it.first.vec.length }
        fun strain(e: Xyz) = e.length / sqrt(spread)
    }

    fun find(info: SurveyInfo, shots: List<Shot>): List<BadLoop> {
        val toMetres = if (info.lengthUnit == "feet") 0.3048 else 1.0
        val toDegrees = if (info.angleUnit == "grads") 0.9 else 1.0
        val turned = info.declination ?: 0.0
        val legs = legs(shots, toMetres, toDegrees, turned)
        val near = HashMap<String, MutableList<Leg>>()
        for (l in legs) { near.getOrPut(l.a) { ArrayList() } += l; near.getOrPut(l.b) { ArrayList() } += l }
        val loops = loops(near)
        val bad = loops.filter { it.strain(it.error) > BAD }.sortedByDescending { it.strain(it.error) }
        if (bad.isEmpty()) return emptyList()
        val through = HashMap<Leg, MutableList<Pair<Loop, Double>>>()
        for (loop in loops) for ((l, way) in loop.legs) through.getOrPut(l) { ArrayList() } += loop to way

        return bad.mapIndexed { rank, loop ->
            // Looking for another station walks the whole survey for each leg, so it is kept to the worst loops, and to those a person would look through.
            val tied = rank < 5 && loop.legs.size <= 150
            val found = ArrayList<Suspect>()
            for ((l, _) in loop.legs) {
                val all = through.getValue(l)
                // First as the one mistake behind every loop it is in; failing that, behind this one, with the other bad ones left to a mistake of their own.
                var tried = slips(l, all, loop, toMetres, toDegrees, turned)
                if (tried.isEmpty() && all.size > 1) tried = slips(l, all.filter { it.first === loop || it.first !in bad }, loop, toMetres, toDegrees, turned)
                found += tried
                if (tied) found += stations(l, near)
            }
            // One line for a leg: the way it is explained best.
            val best = found.sortedBy { it.strain }.distinctBy { it.from to it.to }.take(MOST)
            BadLoop(loop.stations, loop.length, loop.error.length, best,
                clear = best.isNotEmpty() && (best.size == 1 || best[1].strain > best[0].strain * 2 + 0.3))
        }
    }

    private fun legs(shots: List<Shot>, toMetres: Double, toDegrees: Double, turned: Double): List<Leg> {
        val out = LinkedHashMap<Pair<String, String>, Leg>()
        for (s in shots) {
            if (s.deleted || !s.isLeg || ShotFlag.EXCLUDED in s.flags) continue
            if (!s.distance.isFinite() || !s.azimuth.isFinite() || !s.clino.isFinite()) continue
            val a = s.from!!.trim(); val b = s.to!!.trim()
            if (a == b) continue
            val l = out.getOrPut(if (a < b) a to b else b to a) { Leg(a, b) }
            val v = vector(s.distance * toMetres, s.azimuth * toDegrees + turned, s.clino * toDegrees)
            l.sum += if (a == l.a) v else v * -1.0
            l.ids += s.id
        }
        return out.values.filter { it.vec.length > 1e-6 }
    }

    private fun vector(d: Double, azimuth: Double, slope: Double): Xyz {
        val az = Math.toRadians(azimuth); val inc = Math.toRadians(slope)
        return Xyz(d * cos(inc) * sin(az), d * cos(inc) * cos(az), d * sin(inc))
    }

    /** One loop for each leg that isn't on the tree walked out from the first station: together they cover every loop there is. */
    private fun loops(near: Map<String, List<Leg>>): List<Loop> {
        val up = HashMap<String, Leg?>()
        val depth = HashMap<String, Int>()
        val closers = LinkedHashSet<Leg>()
        val onTree = HashSet<Leg>()
        for (start in near.keys) {
            if (start in up) continue
            up[start] = null; depth[start] = 0
            val queue = ArrayDeque(listOf(start))
            while (queue.isNotEmpty()) {
                val at = queue.removeFirst()
                for (l in near.getValue(at)) {
                    if (l in onTree) continue
                    val next = l.other(at)
                    if (next in up) closers += l else { up[next] = l; depth[next] = depth.getValue(at) + 1; onTree += l; queue += next }
                }
            }
        }
        return closers.map { c ->
            // From the far end of the closing leg back to its start, up the tree from both ends to where they meet.
            var x = c.b; var y = c.a
            val out = ArrayList<Pair<Leg, Double>>(); val back = ArrayList<Pair<Leg, Double>>()
            val there = arrayListOf(c.a, c.b); val home = ArrayList<String>()
            while (x != y) {
                if (depth.getValue(x) >= depth.getValue(y)) { val l = up.getValue(x)!!; out += l to l.way(x); x = l.other(x); there += x }
                else { val l = up.getValue(y)!!; back += l to -l.way(y); home += y; y = l.other(y) }
            }
            // The meeting station is on [there] already; what is left of the way home follows it, and the loop ends where it began.
            Loop(listOf(c to 1.0) + out + back.asReversed(), there + home.asReversed())
        }
    }

    /**
     * [l] read another way. Each loop asks for the leg to be moved by its own miss; weighted by how well each
     * is known, together they ask for one vector, and the nearest the leg can come to it by changing only its length, only its
     * bearing or only its slope is the best that one mistake can do.
     */
    private fun slips(l: Leg, through: List<Pair<Loop, Double>>, loop: Loop, toMetres: Double, toDegrees: Double, turned: Double): List<Suspect> {
        val v = l.vec
        val weight = through.sumOf { (o, _) -> 1 / o.spread }
        val want = v - through.fold(Xyz.ZERO) { a, (o, way) -> a + o.error * (way / o.spread) } * (1 / weight)
        val length = v.length; val flat = v.horizontal
        val azimuth = Math.toDegrees(atan2(v.x, v.y)); val slope = Math.toDegrees(atan2(v.z, flat))
        val out = ArrayList<Suspect>()
        fun consider(slip: Slip, now: Xyz, was: Double = 0.0, would: Double = 0.0) {
            val strains = through.map { (o, way) -> o.strain(o.error + (now - v) * way) }
            if (strains.any { it > CLOSES }) return
            val left = through.first { it.first === loop }.let { (o, way) -> (o.error + (now - v) * way).length }
            out += Suspect(l.a, l.b, l.ids, slip, was, would, left = left, strain = strains.max())
        }
        val along = (want.x * v.x + want.y * v.y + want.z * v.z) / length
        if (along > 0.1) consider(Slip.LENGTH, v * (along / length), length / toMetres, along / toMetres)
        if (flat > 0.1) {
            val az = Math.toDegrees(atan2(want.x, want.y))
            consider(Slip.BEARING, vector(length, az, slope), normalizeBearing(azimuth - turned) / toDegrees, normalizeBearing(az - turned) / toDegrees)
            val ahead = (want.x * v.x + want.y * v.y) / flat
            if (ahead > 0) { val inc = Math.toDegrees(atan2(want.z, ahead)); consider(Slip.SLOPE, vector(length, azimuth, inc), slope / toDegrees, inc / toDegrees) }
        }
        consider(Slip.BACKWARDS, v * -1.0)
        return out
    }

    /** [l] tied to the wrong station: without it, does it end (or start) at some other one? */
    private fun stations(l: Leg, near: Map<String, List<Leg>>): List<Suspect> {
        val out = ArrayList<Suspect>()
        for (fromEnd in listOf(false, true)) {
            // Everywhere as it lies from the end that is taken as right, walked without this leg.
            val base = if (fromEnd) l.b else l.a
            val v = if (fromEnd) l.vec * -1.0 else l.vec
            val at = HashMap<String, Pair<Xyz, Double>>()
            at[base] = Xyz.ZERO to 0.0
            val queue = ArrayDeque(listOf(base))
            while (queue.isNotEmpty()) {
                val s = queue.removeFirst()
                val (p, spread) = at.getValue(s)
                for (o in near.getValue(s)) if (o !== l) o.other(s).let { n -> if (n !in at) { at[n] = p + o.vec * o.way(s) to spread + o.spread; queue += n } }
            }
            val named = if (fromEnd) l.a else l.b
            for ((name, where) in at) {
                if (name == named || name == base) continue
                val miss = (where.first - v).length
                val strain = miss / sqrt(where.second + l.spread)
                // In a small survey some station is always near by chance, so this has to fit well, and counts a little behind a misreading that fits as well.
                if (strain < 1.0) out += Suspect(l.a, l.b, l.ids, Slip.STATION, station = name, atFrom = fromEnd, left = miss, strain = strain + 0.25)
            }
        }
        return out
    }
}

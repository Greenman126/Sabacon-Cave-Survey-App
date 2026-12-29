package cavesurvey.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Backsights, and whether each agrees with its foresight.
 *
 * A leg shot is a backsight of an earlier leg when it is taken from that leg's to-station and
 * either names the leg's from-station (3 to 2 after 2 to 3), or points back along the leg
 * within a loose window ([FIND_DEGREES], [FIND_LENGTH_FRACTION]). The second case is there
 * because a BRIC4 backsight is named as the next leg forward (3 to 4 rather than 3 to 2).
 *
 * It agrees when it points within [AGREE_DEGREES] of straight back along the foresight (the mean of
 * that leg's earlier shots), up or down and sideways, as BCRA grade 5 asks. Sideways is the azimuth's
 * difference times the cosine of the inclination: the steeper a leg, the more degrees of azimuth
 * the same small error in pointing makes, so 2 degrees of azimuth is a real mistake on the flat and
 * ordinary noise on a 60 degree pitch. (Judged on azimuth alone, a third of good backsights at 70
 * degrees were marked red: BacksightSteepTest.) Length is only used to find backsights, not to
 * judge them. When both are within 5 degrees of plumb ([PLUMB_DEGREES]) only inclination is judged.
 *
 * Splays are left alone: a wall shot back down the passage can look like a loose backsight.
 */
object Backsights {
    const val AGREE_DEGREES = 2.0
    const val FIND_DEGREES = 15.0
    const val FIND_LENGTH_FRACTION = 0.10
    const val FIND_MIN_LENGTH_M = 0.3
    /** From here up a backsight is found by its inclination and length alone. */
    const val STEEP_DEGREES = 75.0
    /** From here up a compass bearing says nothing, so only the inclination is judged. */
    const val PLUMB_DEGREES = 85.0
    /** How close in length a backsight must be to be named as one when shot: 3%, or 0.1 m on a short leg. */
    const val NAME_LENGTH_FRACTION = 0.03
    const val NAME_MIN_LENGTH_M = 0.1

    /**
     * How far a backsight is off its foresight, in degrees. [azimuthOff] is the compass's difference and
     * null on a plumb leg; [sidewaysOff] is how far that makes it point to the side, which is what counts.
     */
    data class Check(val foreFrom: String, val foreTo: String, val azimuthOff: Double?, val inclinationOff: Double,
                     val sidewaysOff: Double = azimuthOff ?: 0.0) {
        val agrees: Boolean
            get() = abs(sidewaysOff) <= AGREE_DEGREES + 1e-9 && abs(inclinationOff) <= AGREE_DEGREES + 1e-9
    }

    /** Every backsight in [shots] (oldest first), with how far it is off. */
    fun checks(shots: List<Shot>, info: SurveyInfo): Map<Long, Check> {
        val toDeg = if (info.angleUnit == "grads") 0.9 else 1.0
        val minLength = if (info.lengthUnit == "feet") FIND_MIN_LENGTH_M / 0.3048 else FIND_MIN_LENGTH_M
        // Earlier leg shots by (from, to), as written.
        val legs = LinkedHashMap<Pair<String, String>, MutableList<Shot>>()
        // The same (from, to) keys by to-station, in the order first seen, so finding the legs
        // that end where a shot starts doesn't look through every leg (which made this slow on big surveys).
        val endingAt = HashMap<String, MutableList<Pair<String, String>>>()
        val out = LinkedHashMap<Long, Check>()
        val looseLegs = HashMap<Pair<String, String>, MutableList<Shot>>()
        for (s in shots) {
            if (!usable(s)) continue
            val a = s.from!!.trim()
            val b = s.to!!.trim()
            if (a == b) continue
            val d = s.distance; val az = s.azimuth * toDeg; val inc = s.clino * toDeg
            // A shot named back along a leg is checked against that leg's own shots; when the only
            // shots with that name were themselves taken for a loose backsight (a real leg that
            // happened to turn back down the passage), against those.
            val named = legs[b to a] ?: looseLegs[b to a]
            val check = if (named != null) {
                offBy(az, inc, mean(named, toDeg), b, a)
            } else {
                endingAt[a].orEmpty().mapNotNull { key ->
                    val fore = mean(legs.getValue(key), toDeg)
                    if (!looselyReverses(d, az, inc, fore, minLength)) null else offBy(az, inc, fore, key.first, key.second)
                }.minByOrNull { abs(it.sidewaysOff) + abs(it.inclinationOff) }
            }
            if (check != null) out[s.id] = check
            // A loose backsight (a BRIC4 one named as the next leg, 3 to 4 when it was shot back
            // along 2 to 3) is not a shot of the leg its name gives. Kept out, it can't be
            // averaged into that leg's real foresight later, which made a good backsight from 4
            // to 3 look several degrees off, or hid it.
            val loose = check != null && named == null
            if (loose) looseLegs.getOrPut(a to b) { ArrayList() } += s
            else legs.getOrPut(a to b) { endingAt.getOrPut(b) { ArrayList() } += (a to b); ArrayList() } += s
        }
        return out
    }

    /**
     * The leg that [readings] (shots just taken from one station, not yet named) were shot back
     * along, as (its from-station, its to-station), or null. A leg counts when it ends where the
     * readings start and every reading reverses it closely: within [AGREE_DEGREES] sideways
     * and up or down, and [NAME_LENGTH_FRACTION] in length, so a real new leg that happens to
     * turn back down the passage is not taken for one. With [marked] (the instrument says the
     * shot is a backsight) the loose window used to find backsights is enough.
     * The instrument link uses this to name a backsight 3 to 2 rather than 3 to 4.
     */
    fun reversedLeg(shots: List<Shot>, info: SurveyInfo, station: String,
                    readings: List<Triple<Double, Double, Double>>, marked: Boolean = false): Pair<String, String>? {
        if (readings.isEmpty()) return null
        val toDeg = if (info.angleUnit == "grads") 0.9 else 1.0
        val minLength = if (info.lengthUnit == "feet") FIND_MIN_LENGTH_M / 0.3048 else FIND_MIN_LENGTH_M
        val nameMin = if (info.lengthUnit == "feet") NAME_MIN_LENGTH_M / 0.3048 else NAME_MIN_LENGTH_M
        val st = station.trim()
        val legs = LinkedHashMap<Pair<String, String>, MutableList<Shot>>()
        for (s in shots) {
            if (!usable(s)) continue
            val a = s.from!!.trim(); val b = s.to!!.trim()
            if (b != st || a == b) continue
            legs.getOrPut(a to b) { ArrayList() } += s
        }
        var best: Pair<String, String>? = null
        var bestOff = Double.MAX_VALUE
        for ((key, list) in legs) {
            val fore = mean(list, toDeg)
            var off = 0.0
            val all = readings.all { (d, rawAz, rawInc) ->
                val az = rawAz * toDeg; val inc = rawInc * toDeg
                val ok = if (marked) looselyReverses(d, az, inc, fore, minLength) else {
                    offBy(az, inc, fore, key.first, key.second).agrees &&
                        abs(d - fore.distance) <= maxOf(NAME_LENGTH_FRACTION * (d + fore.distance) / 2, nameMin)
                }
                if (ok) offBy(az, inc, fore, key.first, key.second).let { off += abs(it.sidewaysOff) + abs(it.inclinationOff) }
                ok
            }
            if (all && off < bestOff) { bestOff = off; best = key }
        }
        return best
    }

    /**
     * For a leg shown as one row: null when none of its shots is a backsight, else whether the
     * average of how far they are off is within [AGREE_DEGREES].
     */
    fun agree(checks: List<Check>): Boolean? {
        if (checks.isEmpty()) return null
        val az = checks.mapNotNull { it.azimuthOff }
        return Check(checks[0].foreFrom, checks[0].foreTo, if (az.isEmpty()) null else az.average(),
            checks.map { it.inclinationOff }.average(), checks.map { it.sidewaysOff }.average()).agrees
    }

    /** Ids of backsights that don't agree with their foresight: these get a red row. */
    fun disagreeing(shots: List<Shot>, info: SurveyInfo): Set<Long> =
        checks(shots, info).filterValues { !it.agrees }.keys

    private fun usable(s: Shot) = !s.deleted && s.isLeg && s.kind != ShotKind.SCAN && ShotFlag.EXCLUDED !in s.flags &&
        s.distance.isFinite() && s.azimuth.isFinite() && s.clino.isFinite() && s.distance > 0

    private class Fore(val distance: Double, val azimuth: Double, val inclination: Double)

    private fun mean(list: List<Shot>, toDeg: Double): Fore {
        var x = 0.0; var y = 0.0
        for (s in list) { val r = Math.toRadians(s.azimuth * toDeg); x += sin(r); y += cos(r) }
        val az = if (hypot(x, y) < 1e-9) list.first().azimuth * toDeg else Math.toDegrees(atan2(x, y))
        return Fore(list.map { it.distance }.average(), az, list.map { it.clino * toDeg }.average())
    }

    private fun turn(az: Double, foreAz: Double) = ((az - foreAz - 180.0) % 360.0 + 540.0) % 360.0 - 180.0

    private fun steep(inc: Double, fore: Fore) = abs(inc) >= STEEP_DEGREES && abs(fore.inclination) >= STEEP_DEGREES

    private fun offBy(az: Double, inc: Double, fore: Fore, from: String, to: String): Check {
        val up = inc + fore.inclination
        if (abs(inc) >= PLUMB_DEGREES && abs(fore.inclination) >= PLUMB_DEGREES) return Check(from, to, null, up)
        val turned = turn(az, fore.azimuth)
        return Check(from, to, turned, up, turned * cos(Math.toRadians((abs(inc) + abs(fore.inclination)) / 2)))
    }

    private fun looselyReverses(d: Double, az: Double, inc: Double, fore: Fore, minLength: Double): Boolean {
        if (abs(d - fore.distance) > maxOf(FIND_LENGTH_FRACTION * (d + fore.distance) / 2, minLength)) return false
        if (abs(inc + fore.inclination) > FIND_DEGREES) return false
        return steep(inc, fore) || abs(turn(az, fore.azimuth)) <= FIND_DEGREES
    }
}

package cavesurvey.core.plot

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlundersTest {
    private val info = SurveyInfo("S", LocalDate.parse("2026-12-29"), lengthUnit = "feet")
    private var id = 0L
    private fun shot(a: String, b: String?, d: Double, az: Double, inc: Double) =
        Shot(++id, Instant.EPOCH, ShotKind.SHOT, a, b, d, (az + 720) % 360, inc, null, null, null, null, emptySet(), null, false)

    /** The shot that joins two places given in feet, with the small errors a real one has. */
    private fun between(a: String, p: Xyz, b: String, q: Xyz, r: Random): Shot {
        val v = q - p
        return shot(a, b, v.length + r.nextDouble(-0.05, 0.05), Math.toDegrees(atan2(v.x, v.y)) + r.nextDouble(-0.4, 0.4), Math.toDegrees(atan2(v.z, v.horizontal)) + r.nextDouble(-0.4, 0.4))
    }

    /** A passage of [n] legs that wanders, with side ways joining it back, so there are [extra] + 1 loops. */
    private fun cave(r: Random, n: Int, extra: Int): Pair<List<Shot>, Map<String, Xyz>> {
        val at = LinkedHashMap<String, Xyz>()
        at["1"] = Xyz.ZERO
        for (i in 2..n) {
            val turn = 2 * Math.PI * i / n + r.nextDouble(-0.5, 0.5); val d = r.nextDouble(12.0, 45.0)
            val p = at.getValue("${i - 1}")
            at["$i"] = Xyz(p.x + d * kotlin.math.cos(turn), p.y + d * kotlin.math.sin(turn), p.z + r.nextDouble(-8.0, 8.0))
        }
        val shots = ArrayList<Shot>()
        for (i in 1 until n) shots += between("$i", at.getValue("$i"), "${i + 1}", at.getValue("${i + 1}"), r)
        shots += between("$n", at.getValue("$n"), "1", at.getValue("1"), r)
        repeat(extra) { k -> val a = 1 + (k * 5 + 2) % n; val b = 1 + (a + n / 2 - 1) % n
            if (shots.none { setOf(it.from, it.to) == setOf("$a", "$b") }) shots += between("$a", at.getValue("$a"), "$b", at.getValue("$b"), r) }
        return shots to at
    }

    @Test
    fun loopsThatCloseAsTheyShouldSayNothing() {
        val r = Random(7)
        repeat(200) { val (shots, _) = cave(r, 5 + it % 12, it % 3); assertEquals(emptyList(), Blunders.find(info, shots)) }
    }

    @Test
    fun aWrongBearingIsNamedWithTheOneThatWouldCloseIt() {
        val (shots, _) = cave(Random(3), 9, 0)
        val wrong = shots.map { if (it.from == "4") it.copy(azimuth = (it.azimuth + 100) % 360) else it }
        val bad = Blunders.find(info, wrong).single()
        val s = bad.suspects.first()
        assertEquals("4" to "5", s.from to s.to); assertEquals(Slip.BEARING, s.slip)
        assertEquals(wrong[3].azimuth, s.was, 0.01); assertEquals(shots[3].azimuth, s.would, 5.0)
        assertTrue(s.left < bad.miss / 5)
        assertEquals(bad.stations.first(), bad.stations.last()); assertEquals(10, bad.stations.size)
        // Every leg of the loop and no other, each a leg that was shot: these stand out on the plot.
        assertEquals(shots.filter { it.isLeg }.map { setOf(it.from!!, it.to!!) }.toSet(), bad.legs.map { setOf(it.first, it.second) }.toSet())
    }

    @Test
    fun aLegNamedBackwardsOrTiedToTheWrongStation() {
        val (shots, at) = cave(Random(11), 8, 0)
        val back = shots.map { if (it.from == "3") it.copy(from = "4", to = "3") else it }
        Blunders.find(info, back).single().suspects.first().let { assertEquals(Slip.BACKWARDS, it.slip); assertEquals(setOf("3", "4"), setOf(it.from, it.to)) }
        // The last leg really came back to 2, and was typed as 1.
        val r = Random(5)
        val tied = shots.dropLast(1) + between("8", at.getValue("8"), "2", at.getValue("2"), r).copy(to = "1")
        // (That 2 to 3 started at 1 instead would fit just as well, and is named too.)
        assertTrue(Blunders.find(info, tied).single().suspects.any { it.slip == Slip.STATION && it.from == "8" && it.station == "2" && !it.atFrom })
    }

    @Test
    fun aLegInALoopThatClosesIsNotBlamed() {
        // Two loops side by side. Only the left one is bad, so the leg they share isn't it.
        val r = Random(2)
        val p = mapOf("1" to Xyz(0.0, 0.0, 0.0), "2" to Xyz(0.0, 40.0, 0.0), "3" to Xyz(-35.0, 40.0, 3.0), "4" to Xyz(-35.0, 0.0, 2.0), "5" to Xyz(33.0, 38.0, -4.0), "6" to Xyz(30.0, 0.0, -2.0))
        fun leg(a: String, b: String) = between(a, p.getValue(a), b, p.getValue(b), r)
        val shots = listOf(leg("1", "2"), leg("2", "3"), leg("3", "4"), leg("4", "1"), leg("2", "5"), leg("5", "6"), leg("6", "1"))
        // 3 to 4 runs beside 1 to 2, so by this loop alone either could be 10 ft long.
        val bad = Blunders.find(info, shots.map { if (it.from == "3") it.copy(distance = it.distance + 10) else it }).single()
        val s = bad.suspects.first()
        assertEquals("3" to "4", s.from to s.to); assertEquals(Slip.LENGTH, s.slip); assertEquals(40.0, s.would, 1.5)
        assertTrue(bad.suspects.none { it.from == "1" && it.to == "2" }); assertTrue(bad.clear)
    }

    @Test
    fun deletedExcludedAndSplayShotsAreLeftOut() {
        val (shots, _) = cave(Random(3), 9, 0)
        val wrong = shots[3].copy(id = 900, azimuth = (shots[3].azimuth + 90) % 360)
        assertEquals(emptyList(), Blunders.find(info, shots + wrong.copy(deleted = true) + wrong.copy(id = 901, flags = setOf(ShotFlag.EXCLUDED)) + shot("4", null, 5.0, 10.0, 0.0)))
        assertEquals(1, Blunders.find(info, shots - shots[3] + wrong).size)
        assertEquals(emptyList(), Blunders.find(info, emptyList()))
    }

    @Test
    fun wordsToReadInTheCave() {
        fun said(slip: Slip, was: Double = 0.0, would: Double = 0.0, station: String? = null, atFrom: Boolean = false, of: SurveyInfo = info) =
            Suspect("4", "9", listOf(1), slip, was, would, station, atFrom).inWords(of)
        assertEquals("bearing reads 102.6°, 12.6° would close the loop", said(Slip.BEARING, 102.6, 12.6))
        assertEquals("bearing reads 192.6°, 12.5° would close the loop, as if shot back", said(Slip.BEARING, 192.6, 12.5))
        assertEquals("length reads 26.3 ft, 36.0 ft would close the loop", said(Slip.LENGTH, 26.3, 36.04))
        assertEquals("length reads 26.3 m, 36.0 m would close the loop", said(Slip.LENGTH, 26.3, 36.04, of = info.copy(lengthUnit = "metres")))
        assertEquals("slope reads 21.5°, -21.0° would close the loop, up for down", said(Slip.SLOPE, 21.5, -21.0))
        assertEquals("it closes the loop if named backwards, 9 to 4", said(Slip.BACKWARDS))
        assertEquals("it closes the loop if it ends at 7, not 9", said(Slip.STATION, station = "7"))
        assertEquals("it closes the loop if it starts at 7, not 4", said(Slip.STATION, station = "7", atFrom = true))
        val loop = BadLoop(listOf("4", "9", "10", "2", "3", "4"), 45.0, 3.0, emptyList(), false)
        assertEquals("Loop 4–9–10–2–3 misses by 9.8 ft (6.7%)", loop.inWords(info))
        assertEquals("Loop of 9 legs through 1 misses by 9.8 ft (6.7%)", loop.copy(stations = (1..9).map { "$it" } + "1").inWords(info))
    }

    /** One mistake of a random kind in a random leg, five hundred times: how often is the right leg named? */
    @Test
    fun mostPlantedMistakesAreFound() {
        val r = Random(41)
        var first = 0; var named = 0; var bad = 0; var clear = 0; var clearRight = 0
        for (round in 0 until 500) {
            val (shots, _) = cave(r, 5 + r.nextInt(14), r.nextInt(3))
            val k = r.nextInt(shots.size); val s = shots[k]
            val wrong = when (round % 4) {
                0 -> s.copy(azimuth = (s.azimuth + listOf(10.0, -10.0, 20.0, 90.0, 100.0, -100.0).random(r) + 360) % 360)
                1 -> s.copy(distance = (s.distance + listOf(10.0, 20.0, 9.0, 100.0).random(r)))
                2 -> s.copy(clino = if (abs(s.clino) > 6) -s.clino else s.clino + 20)
                else -> s.copy(from = s.to, to = s.from)
            }
            val found = Blunders.find(info, shots.mapIndexed { i, o -> if (i == k) wrong else o })
            if (found.isEmpty()) continue // too small a mistake to tell from ordinary errors
            bad++
            val best = found.first()
            fun right(x: Suspect) = setOf(x.from, x.to) == setOf(s.from, s.to)
            if (best.suspects.firstOrNull()?.let(::right) == true) first++
            if (best.suspects.any(::right)) named++
            if (best.clear) { clear++; if (right(best.suspects.first())) clearRight++ }
        }
        println("bad $bad of 500, first $first, among three $named, called clear $clear of which right $clearRight")
        assertTrue(bad > 350, "$bad"); assertTrue(first > bad * 0.6, "$first of $bad"); assertTrue(named > bad * 0.85, "$named of $bad"); assertTrue(clearRight > clear * 0.9, "$clearRight of $clear")
    }

    @Test
    fun aBigSurveyIsQuick() {
        val (shots, _) = cave(Random(1), 3000, 60)
        val wrong = shots.mapIndexed { i, s -> if (i == 700) s.copy(distance = 9000.0) else s }
        val t = System.nanoTime(); val bad = Blunders.find(info, wrong); val ms = (System.nanoTime() - t) / 1_000_000
        println("3000 legs, 60 loops, ${bad.size} of them bad, the longest ${bad.maxOfOrNull { it.stations.size }}: $ms ms")
        assertTrue(bad.isNotEmpty()); assertTrue(ms < 4000, "$ms ms")
    }
}

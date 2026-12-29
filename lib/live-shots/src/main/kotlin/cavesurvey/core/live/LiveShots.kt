package cavesurvey.core.live

import cavesurvey.core.store.RecordResult
import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.store.SurveyFolder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import cavesurvey.core.Stations
import cavesurvey.core.Backsights
import cavesurvey.core.instrument.Bric4
import cavesurvey.core.instrument.Bric4Assembler
import cavesurvey.core.instrument.InstrumentHost
import cavesurvey.core.instrument.InstrumentReading
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.instrument.NewestReading
import cavesurvey.core.instrument.SaveOutcome

/**
 * Turns instrument readings into shots: every reading is saved first as a
 * splay from the current station; when [LEG_SHOTS] normal shots in a row agree, they become
 * the next leg. Scan shots are always splays.
 *
 * The reading itself is stored before anything else, so if the app stops between that and
 * naming the leg, the reading is still there, as a splay that can be renamed.
 */
class LiveShots(private val survey: SurveyFolder) {

    /** What happened to one reading, for the screen. */
    data class Result(val outcome: SaveOutcome, val shot: Shot? = null, val madeLeg: Pair<String, String>? = null,
                      val notSavedReason: String? = null)

    fun record(reading: InstrumentReading): Result {
        val r = inSurveyUnits(reading, survey.info.lengthUnit, survey.info.angleUnit)
        val shots = survey.shots
        keptWithoutNumber(shots, r)?.let { kept ->
            // The whole shot again, from the instrument's memory: give the copy kept when the
            // link dropped its number, roll and packets, so it is complete and counts as that
            // reading from now on. Nothing new is stored.
            val changes = LinkedHashMap<String, String?>()
            changes["idx"] = r.index.toString()
            r.roll?.let { changes["roll"] = cavesurvey.core.LineCodec.num(it) }
            changes["raw"] = r.raw
            return if (survey.edit(kept.id, changes) == null) Result(SaveOutcome.ALREADY_HAD)
            else Result(SaveOutcome.NOT_SAVED_YET, kept, notSavedReason = "the shot's number couldn't be saved yet")
        }
        val (station, nextStation) = Stations.next(shots)
        val comment = commentFor(r)
        val run = if (r.scan) emptyList() else matchingRun(shots, station, r)
        val makesLeg = run.size == LEG_SHOTS - 1
        // Three agreeing shots that closely reverse the leg ending here (or that the instrument
        // marks as a backsight) are a backsight: named 3 to 2 after 2 to 3, so Survex, the
        // exports and the next station all see it as that leg, not as a new station 4 on top of 2.
        val legTo = if (!makesLeg) nextStation else
            Backsights.reversedLeg(shots, survey.info, station,
                run.map { Triple(it.distance, it.azimuth, it.clino) } + Triple(r.distance, r.azimuth, r.clino),
                marked = r.notes.any { it.equals("Backsight", ignoreCase = true) })
                ?.first ?: nextStation
        val res = survey.record(
            kind = if (r.scan) ShotKind.SCAN else ShotKind.SHOT,
            distance = r.distance, azimuth = r.azimuth, clino = r.clino,
            from = station, to = if (makesLeg) legTo else null,
            source = r.source, index = r.index, roll = r.roll, dip = r.dip, comment = comment, raw = r.raw,
        )
        return when (res) {
            is RecordResult.Duplicate -> Result(SaveOutcome.ALREADY_HAD)
            is RecordResult.Pending -> Result(SaveOutcome.NOT_SAVED_YET, res.shot, notSavedReason = res.error.message)
            is RecordResult.Saved -> {
                if (makesLeg) {
                    // The earlier shots of the leg get its to-station too, in one append with one
                    // sync; the readings are already safe either way.
                    survey.editAll(run.map { it.id to mapOf<String, String?>("to" to legTo) })
                }
                Result(SaveOutcome.SAVED, res.shot, if (makesLeg) station to legTo else null)
            }
        }
    }

    /** The instrument's notes (a mark picked on it), then its warnings: "Backsight; Cavway warning: …". */
    private fun commentFor(r: InstrumentReading): String? {
        val parts = r.notes.toMutableList()
        if (r.problems.isNotEmpty()) parts += r.problems.joinToString("; ", prefix = "${r.instrument} warning: ")
        return parts.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    /**
     * Whether [r] is a shot already saved without its number: when the link drops after a
     * shot's first packet, what arrived is kept (so nothing is lost), but without the shot
     * number, which comes in the second packet. The memory catch-up then sends the whole shot
     * again with its number; it is the same measurement (the same first packet: clock stamp
     * and readings), so it is not stored a second time. A copy deleted meanwhile counts too, and
     * stays deleted: the catch-up must not bring back what someone threw away. Returns the copy
     * kept, or null.
     */
    private fun keptWithoutNumber(shots: List<Shot>, r: InstrumentReading): Shot? {
        if (r.index == null) return null
        val first = r.raw.substringBefore(cavesurvey.core.instrument.Bric4Assembler.RAW_SEPARATOR)
        if (first.isEmpty()) return null
        return shots.firstOrNull { s ->
            s.index == null && s.source == r.source &&
                s.raw?.substringBefore(cavesurvey.core.instrument.Bric4Assembler.RAW_SEPARATOR) == first
        }
    }

    /**
     * The newest shots, up to [LEG_SHOTS] - 1, that could make a leg with [r]: normal
     * instrument splays from [station], in a row at the end of the list, each agreeing with
     * [r]. Empty if the run is broken by anything else.
     */
    private fun matchingRun(shots: List<Shot>, station: String, r: InstrumentReading): List<Shot> {
        val k = if (survey.info.angleUnit == "grads") 360.0 / 400.0 else 1.0
        val recent = shots.filter { !it.deleted }.takeLast(LEG_SHOTS - 1)
        if (recent.size < LEG_SHOTS - 1) return emptyList()
        val ok = recent.all { s ->
            s.kind == ShotKind.SHOT && s.isSplay && s.from == station && s.source == r.source &&
                agree(s.distance, s.azimuth * k, s.clino * k, r.distance, r.azimuth * k, r.clino * k)
        }
        return if (ok) recent else emptyList()
    }

    companion object {
        const val METRES_PER_FOOT = 0.3048

        /**
         * Instruments send metres and degrees. Shots are stored in the survey's own units
         * (survey.svx tells Survex which), so a feet survey gets feet. The packets in `raw`
         * keep the instrument's original values.
         */
        fun inSurveyUnits(r: InstrumentReading, lengthUnit: String, angleUnit: String): InstrumentReading {
            val d = if (lengthUnit == "feet") r.distance / METRES_PER_FOOT else r.distance
            val k = if (angleUnit == "grads") 400.0 / 360.0 else 1.0
            return r.copy(distance = d, azimuth = r.azimuth * k, clino = r.clino * k)
        }

        /** Three agreeing shots make a leg, the usual practice with a BRIC4 or DistoX. */
        const val LEG_SHOTS = 3
        /** How close they must be: the shots' vectors differ by under 5% of their length. */
        const val CLOSENESS = 0.05

        fun agree(d1: Double, a1: Double, c1: Double, d2: Double, a2: Double, c2: Double): Boolean {
            val v1 = vector(d1, a1, c1); val v2 = vector(d2, a2, c2)
            val diff = sqrt((0..2).sumOf { (v1[it] - v2[it]).let { d -> d * d } })
            val len = (d1 + d2) / 2
            return len > 0 && diff / len < CLOSENESS
        }

        private fun vector(d: Double, az: Double, cl: Double): DoubleArray {
            val a = Math.toRadians(az); val c = Math.toRadians(cl)
            return doubleArrayOf(d * cos(c) * sin(a), d * cos(c) * cos(a), d * sin(c))
        }
    }
}

/**
 * The [InstrumentHost] for an open survey: saves readings through [LiveShots] and finds the
 * newest saved reading for the memory catch-up. Screens hear about changes through the
 * callbacks.
 */
class SurveyInstrumentHost(
    private val survey: SurveyFolder,
    private val onRecorded: (LiveShots.Result) -> Unit,
    private val stateChanged: (LinkState) -> Unit,
    private val notice: (String) -> Unit,
    /** Which survey each device last sent readings into; null in tests that don't need it. */
    private val ledger: InstrumentLedger? = null,
) : InstrumentHost {
    private val live = LiveShots(survey)

    override fun record(reading: InstrumentReading): SaveOutcome {
        val r = live.record(reading)
        if (r.outcome == SaveOutcome.SAVED) ledger?.noteReading(reading.source, survey.folder)
        onRecorded(r)
        return r.outcome
    }

    /**
     * Catching up is safe when this survey is the last one the device sent readings into.
     * If the ledger has never seen the device (a new install), the survey's own shots from it
     * are the only guide, so it is allowed.
     */
    private fun mayCatchUp(source: String): Boolean {
        val l = ledger ?: return true
        return !l.knows(source) || l.lastSurvey(source) == survey.folder.path
    }

    override fun lastSavedIndex(source: String): Long? =
        if (!mayCatchUp(source)) null
        else survey.shots.filter { it.source == source && !it.unsaved }.mapNotNull { it.index }.maxOrNull()

    override fun lastSavedTime(source: String, beforeIndex: Long?): ByteArray? =
        survey.shots.asSequence()
            .filter { it.source == source && !it.unsaved }
            .filter { s -> beforeIndex == null || (s.index?.let { it < beforeIndex } == true) }
            .mapNotNull { Bric4Assembler.timeFromRaw(it.raw) }
            .maxWithOrNull { a, b -> Bric4.compareTimes(a, b) }

    /**
     * Looks for missing shot numbers among the newest [GAP_WINDOW] saved readings from
     * [source]. A gap there is most likely a shot lost just before the app stopped, so the
     * catch-up starts before it. Older gaps were dealt with while the link was up.
     */
    override fun catchUpTime(source: String): ByteArray? {
        if (!mayCatchUp(source)) return null
        val saved = survey.shots.filter { it.source == source && !it.unsaved }.mapNotNull { it.index }.toSortedSet()
        val recent = saved.toList().takeLast(GAP_WINDOW)
        val gap = if (recent.isEmpty()) null else (recent.first()..recent.last()).firstOrNull { it !in saved }
        return if (gap != null) lastSavedTime(source, gap) else lastSavedTime(source)
    }

    /**
     * The newest reading from [source], for spotting one the instrument sent again. Readings
     * that could not be written yet are tried again first, so a repeat of one that has since
     * reached the disk is acknowledged.
     */
    override fun newestReading(source: String): NewestReading? {
        if (survey.shots.any { it.unsaved }) survey.retryPending()
        val s = survey.shots.lastOrNull { it.source == source } ?: return null
        return NewestReading(s.raw, onDisk = !s.unsaved)
    }

    override fun onState(state: LinkState) = stateChanged(state)
    override fun onNotice(text: String) = notice(text)

    companion object {
        const val GAP_WINDOW = 20
    }
}

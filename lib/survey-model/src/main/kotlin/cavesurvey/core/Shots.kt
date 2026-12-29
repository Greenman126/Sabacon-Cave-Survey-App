package cavesurvey.core

import java.time.Instant

/** A shot as it stands now, worked out from its reading and every later edit. */
data class Shot(
    /** The sequence number of the original reading; stays the same through edits. */
    val id: Long,
    val time: Instant,
    val kind: ShotKind,
    val from: String?,
    val to: String?,
    val distance: Double,
    val azimuth: Double,
    val clino: Double,
    val roll: Double?,
    val source: String?,
    val index: Long?,
    val comment: String?,
    val flags: Set<ShotFlag>,
    val extend: String?,
    val deleted: Boolean,
    /** True while the reading is held in memory because it could not be saved yet. */
    val unsaved: Boolean = false,
    /** The instrument's packets as hex, as stored in shots.log; null for shots typed by hand. */
    val raw: String? = null,
) {
    /** A splay has a from-station and no to-station. Scan shots are always splays. */
    val isSplay: Boolean get() = from != null && to.isNullOrEmpty()
    val isLeg: Boolean get() = !from.isNullOrEmpty() && !to.isNullOrEmpty()
}

/**
 * The instrument readings a survey holds, by instrument and shot number, to tell a reading that
 * was sent twice from a new one. The number alone isn't enough: an instrument whose numbers start
 * again (after a reset, or another one with the same name) gives new shots the numbers of old
 * ones, and those must be kept.
 */
class SeenReadings {
    private val byKey = HashMap<String, LogEntry.Reading>()

    /** The number of readings held. */
    val size: Int get() = byKey.size

    /** The reading already held that [r] repeats, or null when [r] is new. */
    fun repeatOf(r: LogEntry.Reading, key: String? = r.dedupeKey): LogEntry.Reading? {
        if (key == null) return null
        var k: String = key
        var n = 1
        while (true) {
            val held = byKey[k] ?: return null
            if (sameMeasurement(held, r)) return held
            k = "$key~${++n}"
        }
    }

    /** Holds [r]; false when it is one already held. */
    fun add(r: LogEntry.Reading, key: String? = r.dedupeKey): Boolean {
        if (key == null) return true
        var k: String = key
        var n = 1
        while (true) {
            val held = byKey.putIfAbsent(k, r) ?: return true
            if (sameMeasurement(held, r)) return false
            k = "$key~${++n}"
        }
    }

    private fun sameMeasurement(a: LogEntry.Reading, b: LogEntry.Reading): Boolean =
        a.distance == b.distance && a.azimuth == b.azimuth && a.clino == b.clino ||
            clock(a).let { it != null && it == clock(b) }

    /** The instrument's own clock stamp, which opens the packets a reading keeps; null when there is none. */
    private fun clock(r: LogEntry.Reading): String? = r.raw?.takeIf { it.length >= CLOCK_HEX }?.substring(0, CLOCK_HEX)

    private companion object {
        /** 8 bytes, as hex. */
        const val CLOCK_HEX = 16
    }
}

data class ReplayWarning(val seq: Long, val message: String)

/** Works out the current shot list from the log, oldest first. */
object ShotReducer {
    data class Result(
        val shots: List<Shot>,
        val warnings: List<ReplayWarning>,
        /** The numbered instrument readings among them, for spotting one that is sent again. */
        val seen: SeenReadings,
        /** Passage sizes typed in, by station. Sides not typed are null. */
        val lruds: Map<String, Lrud> = emptyMap(),
    )

    fun reduce(entries: List<LogEntry>, unsavedSeqs: Set<Long> = emptySet()): Result {
        val byId = LinkedHashMap<Long, Shot>()
        val warnings = ArrayList<ReplayWarning>()
        val seen = SeenReadings()
        /** Readings kept without their instrument number, which an edit may give one. */
        val unnumbered = HashMap<Long, LogEntry.Reading>()
        val lruds = LinkedHashMap<String, Lrud>()
        for (e in entries.sortedBy { it.seq }) {
            when (e) {
                is LogEntry.Reading -> {
                    if (!seen.add(e)) {
                        warnings += ReplayWarning(e.seq, "reading ${e.dedupeKey} was sent twice; the second copy is ignored")
                        continue
                    }
                    if (e.source != null && e.index == null) unnumbered[e.seq] = e
                    byId[e.seq] = Shot(
                        id = e.seq, time = e.time, kind = e.kind,
                        from = e.from, to = if (e.kind == ShotKind.SCAN) null else e.to,
                        distance = e.distance, azimuth = e.azimuth, clino = e.clino, roll = e.roll,
                        source = e.source, index = e.index, comment = e.comment,
                        flags = emptySet(), extend = null, deleted = false,
                        unsaved = e.seq in unsavedSeqs, raw = e.raw,
                    )
                }
                is LogEntry.Edit -> {
                    val s = byId[e.target]
                    if (s == null) { warnings += ReplayWarning(e.seq, "edit of unknown shot ${e.target}"); continue }
                    val edited = applyEdit(s, e)
                    // A reading first kept without its instrument number (the link dropped part
                    // way through) gets it here, and from then on counts as that reading.
                    if (edited.index != null && s.index == null && edited.source != null) {
                        unnumbered[e.target]?.let { seen.add(it, "${edited.source}#${edited.index}") }
                    }
                    byId[e.target] = edited
                }
                is LogEntry.Delete -> {
                    val s = byId[e.target]
                    if (s == null) warnings += ReplayWarning(e.seq, "delete of unknown shot ${e.target}")
                    else byId[e.target] = s.copy(deleted = true)
                }
                is LogEntry.Restore -> {
                    val s = byId[e.target]
                    if (s == null) warnings += ReplayWarning(e.seq, "restore of unknown shot ${e.target}")
                    else byId[e.target] = s.copy(deleted = false)
                }
                is LogEntry.StationLrud -> {
                    // A station with every side cleared goes back to splays alone.
                    val st = e.station.trim()
                    if (e.lrud.isEmpty) lruds.remove(st) else lruds[st] = e.lrud
                }
            }
        }
        return Result(byId.values.toList(), warnings, seen, lruds)
    }

    private fun finite(v: String?): Double? = v?.fastDoubleOrNull()?.takeIf { it.isFinite() }

    private fun applyEdit(s: Shot, e: LogEntry.Edit): Shot {
        val completing = s.index == null && s.source != null && "idx" in e.changes
        var r = s
        for ((k, v) in e.changes) {
            r = when (k) {
                "from" -> r.copy(from = v)
                "to" -> r.copy(to = v)
                // A number that can't be read, or isn't one (NaN, infinity), leaves the shot as it was,
                // as a reading with such a number is never stored in the first place.
                "dist" -> finite(v)?.let { r.copy(distance = it) } ?: r
                "az" -> finite(v)?.let { r.copy(azimuth = it) } ?: r
                "inc" -> finite(v)?.let { r.copy(clino = it) } ?: r
                // Completing a reading kept without its instrument number: only then, since an
                // instrument's number and packets never change once a reading has them.
                "idx" -> if (completing) v?.toLongOrNull()?.takeIf { it >= 0 }?.let { r.copy(index = it) } ?: r else r
                "roll" -> if (completing) finite(v)?.let { r.copy(roll = it) } ?: r else r
                "raw" -> if (completing && v != null) r.copy(raw = v) else r
                "comment" -> r.copy(comment = v)
                "flags" -> r.copy(flags = try { ShotFlag.parseSet(v ?: "") } catch (_: FormatException) { r.flags })
                "extend" -> r.copy(extend = v)
                else -> r
            }
        }
        return r
    }
}

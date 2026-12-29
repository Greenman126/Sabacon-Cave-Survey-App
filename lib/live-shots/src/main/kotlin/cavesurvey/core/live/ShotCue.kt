package cavesurvey.core.live

import cavesurvey.core.instrument.SaveOutcome

/**
 * What the person at the instrument is told without looking: a buzz, a sound or both. It is only ever
 * given for a reading that has been dealt with, so [SHOT] and [LEG] mean "it is on disk".
 */
enum class ShotCue {
    /** A shot is saved. */
    SHOT,
    /** That shot made a leg: the next one starts from the new station. */
    LEG,
    /** A shot arrived but isn't saved yet. The instrument's memory still has it. */
    NOT_SAVED;

    companion object {
        /** The cue for one reading, or null for one the survey already had or doesn't keep. */
        fun of(r: LiveShots.Result): ShotCue? = when (r.outcome) {
            SaveOutcome.SAVED -> if (r.madeLeg != null) LEG else SHOT
            SaveOutcome.NOT_SAVED_YET -> NOT_SAVED
            SaveOutcome.ALREADY_HAD, SaveOutcome.SKIPPED -> null
        }
    }
}

/**
 * Keeps cues apart. When the instrument sends its memory after the link was down, a dozen shots
 * arrive in a second; played one on top of the other they would be noise. A cue within [gapMs] of the last
 * is left out, unless it says something more important (a leg after a shot, trouble after either).
 */
class CueGate(private val gapMs: Long = 500) {
    private var last: ShotCue? = null
    private var at = 0L

    /** Whether to play [cue] at [now], in milliseconds of any clock that only goes forward. */
    @Synchronized
    fun lets(cue: ShotCue, now: Long): Boolean {
        val before = last
        if (before != null && now - at < gapMs && cue <= before) return false
        last = cue
        at = now
        return true
    }
}

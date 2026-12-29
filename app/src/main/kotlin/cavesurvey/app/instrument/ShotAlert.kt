package cavesurvey.app.instrument

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cavesurvey.core.live.CueGate
import cavesurvey.core.live.ShotCue
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** One note of a cue: [hz] for [ms] milliseconds; 0 Hz is a silence. */
class Note(val hz: Double, val ms: Int)

/** What each cue feels and sounds like. Told apart by length and count, which come through a case, a glove and a waterfall. */
object CueShape {
    const val RATE = 22_050

    /** Milliseconds off, on, off, on... as Android's vibrator takes them. */
    fun buzz(cue: ShotCue): LongArray = when (cue) {
        ShotCue.SHOT -> longArrayOf(0, 70)
        ShotCue.LEG -> longArrayOf(0, 70, 90, 420)
        ShotCue.NOT_SAVED -> longArrayOf(0, 200, 120, 200, 120, 200, 120, 200)
    }

    /** A shot is one short high note, a leg two that rise, trouble three low ones. */
    fun notes(cue: ShotCue): List<Note> = when (cue) {
        ShotCue.SHOT -> listOf(Note(1760.0, 90))
        ShotCue.LEG -> listOf(Note(1760.0, 90), Note(0.0, 50), Note(2637.0, 260))
        ShotCue.NOT_SAVED -> listOf(Note(440.0, 220), Note(0.0, 80), Note(440.0, 220), Note(0.0, 80), Note(330.0, 420))
    }

    /** The notes as sound, each eased in and out so none of them clicks. */
    fun sound(cue: ShotCue, rate: Int = RATE): ShortArray {
        val out = ArrayList<Short>()
        for (n in notes(cue)) {
            val count = rate * n.ms / 1000
            val ease = rate * 6 / 1000
            for (i in 0 until count) {
                val edge = min(1.0, min(i, count - 1 - i) / ease.toDouble())
                // An overtone makes it carry better from a tablet's small speaker than a pure tone does.
                val v = if (n.hz == 0.0) 0.0 else 0.8 * sin(2 * PI * n.hz * i / rate) + 0.2 * sin(4 * PI * n.hz * i / rate)
                out += (v * edge * 0.9 * Short.MAX_VALUE).toInt().toShort()
            }
        }
        return out.toShortArray()
    }
}

/**
 * Buzzes or sounds when a shot from the instrument is saved, so nobody has to look at the screen. It is called
 * after the reading is on disk and works on a thread of its own: nothing that goes wrong here can
 * hold up or lose a shot.
 */
class ShotAlert(private val context: Context) {
    private val prefs = context.getSharedPreferences("instruments", Context.MODE_PRIVATE)
    private val gate = CueGate()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "shot-alert").apply { isDaemon = true } }

    var buzz by mutableStateOf(prefs.getBoolean("alert_buzz", true))
        private set
    /** Off until it is switched on: the buzz is enough for whoever holds the phone, and it keeps the cave quiet. */
    var sound by mutableStateOf(prefs.getBoolean("alert_sound", false))
        private set

    private val vibrator get() = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    /** Some tablets have nothing to buzz with. */
    val canBuzz: Boolean by lazy { runCatching { vibrator?.hasVibrator() }.getOrNull() ?: false }

    /** Turns the buzz on or off; turning it on lets it be felt. */
    fun switchBuzz(on: Boolean) { buzz = on; prefs.edit().putBoolean("alert_buzz", on).apply(); if (on) play(ShotCue.LEG, sounds = false) }
    fun switchSound(on: Boolean) { sound = on; prefs.edit().putBoolean("alert_sound", on).apply(); if (on) play(ShotCue.LEG, buzzes = false) }

    /** A reading has been dealt with: [cue] says how it went. */
    fun tell(cue: ShotCue) {
        if (buzz || sound) if (gate.lets(cue, System.nanoTime() / 1_000_000)) play(cue)
    }

    private fun play(cue: ShotCue, buzzes: Boolean = true, sounds: Boolean = true) {
        val feel = buzzes && buzz; val hear = sounds && sound
        worker.execute {
            if (feel) runCatching { vibrate(cue) }
            if (hear) runCatching { play(CueShape.sound(cue)) }
        }
    }

    private fun vibrate(cue: ShotCue) {
        val v = vibrator ?: return
        val effect = VibrationEffect.createWaveform(CueShape.buzz(cue), -1)
        // As an alarm: Android drops an ordinary buzz from an app that isn't the one on the screen.
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else @Suppress("DEPRECATION") v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    }

    /** Plays [pcm] at the media volume, which the volume keys set, and waits for it to end. */
    private fun play(pcm: ShortArray) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(CueShape.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep(pcm.size * 1000L / CueShape.RATE + 80)
        } finally { track.release() }
    }
}

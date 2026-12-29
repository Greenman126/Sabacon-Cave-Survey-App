package cavesurvey.app

import android.content.Context
import android.os.Looper
import android.os.Vibrator
import cavesurvey.app.instrument.CueShape
import cavesurvey.app.instrument.FoundInstrument
import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.live.ShotCue
import cavesurvey.core.store.SurveyFolder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.abs

/** A saved shot buzzes, a leg differently from a shot, and only while it is switched on. The sound is there to switch on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ShotAlertTest {
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp
    private val vibrator get() = shadowOf(app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        assertTrue(what, done())
    }

    private fun connected(): AppModel {
        val m = AppModel(app) { cavesurvey.core.survex.Cavern(File(""), File(""), Files.createTempDirectory("cavern").toFile()) }
        m.showSurvey(SurveyFolder.create(File(Files.createTempDirectory("alert").toFile(), "Alert"), SurveyInfo("Alert", LocalDate.parse("2026-12-29"))))
        m.instrument.connect(FoundInstrument("BRIC4_PRACTICE", "practice", simulated = true))
        waitFor("the practice instrument connects") { m.instrument.state is LinkState.Connected }
        return m
    }

    @Test
    fun aShotBuzzesShortAndALegBuzzesLong() {
        val m = connected()
        assertTrue("it buzzes from the start", m.instrument.alert.buzz); assertTrue("and makes no sound", !m.instrument.alert.sound)
        m.instrument.send(Command.SHOT)
        waitFor("one shot, one short buzz") { m.survey!!.shots.size == 1 && vibrator.pattern?.contentEquals(CueShape.buzz(ShotCue.SHOT)) == true }
        m.instrument.send(Command.SHOT); m.instrument.send(Command.SHOT)
        waitFor("the leg's own buzz") { vibrator.pattern?.contentEquals(CueShape.buzz(ShotCue.LEG)) == true }
        assertEquals("the buzz is for a leg that is in the survey", 3, m.survey!!.shots.count { it.isLeg })
        m.instrument.disconnect()
    }

    @Test
    fun switchedOffItStaysOffAndTheShotIsStillSaved() {
        val m = connected()
        m.instrument.alert.switchBuzz(false)
        m.instrument.send(Command.SHOT)
        waitFor("the shot is saved all the same") { m.survey!!.shots.size == 1 }
        Thread.sleep(100)
        assertEquals("nothing buzzed", null, vibrator.pattern)
        assertTrue("it is remembered", !cavesurvey.app.instrument.ShotAlert(app).buzz)
        m.instrument.alert.switchBuzz(true)
        m.instrument.disconnect()
    }

    @Test
    fun eachCueIsToldFromTheOthersByLengthAlone() {
        val long = ShotCue.entries.map { c -> CueShape.notes(c).sumOf { it.ms } }
        assertTrue("$long", long[1] > long[0] * 3 && long[2] > long[1] * 2)
        val buzz = ShotCue.entries.map { CueShape.buzz(it).sum() }
        assertTrue("$buzz", buzz[1] > buzz[0] * 3 && buzz[2] > buzz[1] * 3 / 2)
        for (c in ShotCue.entries) CueShape.sound(c).let { pcm ->
            assertTrue("silent at both ends, so it never clicks", abs(pcm.first().toInt()) < 200 && abs(pcm.last().toInt()) < 200)
            assertTrue("loud, and never past the top", pcm.maxOf { abs(it.toInt()) } in 20_000..Short.MAX_VALUE.toInt())
        }
        assertArrayEquals("a shot is one buzz", longArrayOf(0, 70), CueShape.buzz(ShotCue.SHOT))
    }
}

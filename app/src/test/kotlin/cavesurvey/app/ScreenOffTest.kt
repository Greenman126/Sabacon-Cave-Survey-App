package cavesurvey.app

import android.os.Looper
import cavesurvey.app.instrument.FoundInstrument
import cavesurvey.app.instrument.InstrumentController
import cavesurvey.app.instrument.InstrumentService
import cavesurvey.app.instrument.LinkNote
import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Command
import cavesurvey.core.instrument.LinkState
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.store.SurveyLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.time.LocalDate

/** Shots go on being taken with the app off the screen, and coming back shows the same survey. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ScreenOffTest {
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp
    private val c: InstrumentController get() = app.model.instrument

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < until) { idle(); Thread.sleep(5) }
        assertTrue(what, done())
    }

    private fun open(): SurveyFolder {
        app.surveyRoot.deleteRecursively()
        val s = SurveyLibrary(app.surveyRoot).create(SurveyInfo("Night Trip", LocalDate.parse("2026-12-29"), lengthUnit = "feet"))
        app.model.showSurvey(s)
        return s
    }

    private fun connect() {
        c.connect(FoundInstrument("BRIC4_PRACTICE", "practice", simulated = true))
        waitFor("connected") { c.state is LinkState.Connected }
    }

    @After fun end() { if (app.model.survey != null) app.model.closeSurvey(); c.switchScreenOff(true); idle() }

    @Test
    fun connectingStartsItAndDisconnectingEndsIt() {
        open(); connect()
        val started = shadowOf(app).nextStartedService
        assertEquals(InstrumentService::class.java.name, started.component!!.className)
        val service = Robolectric.buildService(InstrumentService::class.java, started).create().startCommand(0, 1)
        val shadow = shadowOf(service.get())
        assertEquals("BRIC4_PRACTICE · Night Trip", shadowOf(shadow.lastForegroundNotification).contentTitle)
        assertTrue("the processor stays awake for the next shot", ShadowPowerManager.getLatestWakeLock().isHeld)

        c.send(Command.SHOT); waitFor("a shot") { app.model.survey!!.shots.size == 1 }; idle()
        waitFor("the notification says so") { c.linkNote!!.text.startsWith("Shot from 0 saved") }
        repeat(2) { c.send(Command.SHOT) }
        waitFor("then the leg") { c.linkNote!!.text.startsWith("0 → 1 saved") }

        c.disconnect(); idle()
        assertNull(c.linkNote)
        service.destroy()
        assertFalse("nothing keeps it awake any more", ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    @Test
    fun switchedOffNothingIsKeptGoing() {
        open(); c.switchScreenOff(false)
        while (shadowOf(app).nextStartedService != null) Unit
        connect()
        assertNull("no service", shadowOf(app).nextStartedService)
        assertNull(c.linkNote)
        c.switchScreenOff(true)
        assertNotNull("switching it on while connected starts it", shadowOf(app).nextStartedService)
    }

    @Test
    fun theWindowSwipedAwayComesBackToTheSameSurvey() {
        val s = open(); connect()
        // A new window with no saved state, as after the app was swiped away and opened from its icon.
        val window = Robolectric.buildActivity(MainActivity::class.java).create()
        idle()
        assertSame("the survey is the one the instrument writes to", s, app.model.survey)
        assertEquals(Screen.Shots, app.model.screen)
        c.send(Command.SHOT)
        waitFor("and its shots show") { app.model.survey!!.shots.size == 1 }
        window.destroy()
        assertEquals("the link outlives the window", LinkState.Connected("BRIC4_PRACTICE"), c.state)
    }

    @Test
    fun theNotificationTellsWhereThingsStand() {
        assertNull(LinkNote.of(LinkState.Off, "S", "1 → 2"))
        assertNull(LinkNote.of(LinkState.Failed("B", "no"), "S", null))
        val lost = LinkNote.of(LinkState.Reconnecting("BRIC4_1", "out of range"), "S", "1 → 2 saved")!!
        assertFalse(lost.connected); assertEquals("Out of touch, trying again. Last: 1 → 2 saved", lost.text)
    }
}

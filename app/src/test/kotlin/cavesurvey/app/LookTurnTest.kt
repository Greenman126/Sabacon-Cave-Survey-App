package cavesurvey.app

import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.survex.Cavern
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/** Phones and tablets held upright, and turned one way and back, in each look. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class LookTurnTest {
    @get:Rule val compose = createComposeRule()

    private fun open(): LookTurn {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val model = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(LookSurveys.long(File(Files.createTempDirectory("turn").toFile(), "Turn")))
        val deadline = System.currentTimeMillis() + 20_000
        while ((model.survexBusy || model.survex == null) && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        return LookTurn(compose, model, LookChecks(compose, model).also { it.start() }) { shadowOf(Looper.getMainLooper()).idle() }
    }

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    // Not Night: its shot screen is the map, with the list over it.
    @Test fun uprightIsOnlyTheShotsSideBySide() = open().uprightIsOnlyTheShots(Looks.SIDE)
    @Test fun uprightIsOnlyTheShotsInRadial() = open().uprightIsOnlyTheShots(Looks.RADIAL)
    @Test fun uprightIsOnlyTheShotsInClassic() = open().uprightIsOnlyTheShots(Looks.CLASSIC)
    @Test fun uprightIsOnlyTheShotsInBig() = open().uprightIsOnlyTheShots(Looks.BIG)

    @Test fun panesComeAndGo() = open().panesComeAndGo()
    @Test fun everyPhoneSidewaysHasTwoPanes() = open().everyPhoneSidewaysHasTwoPanes()
    @Test fun theOtherScreensStayAsTheyWere() = open().theOtherScreensStayAsTheyWere()
    @Test fun aListPutAwayKeepsItsPlace() = open().aListPutAwayKeepsItsPlace()
    @Test fun aTurnShutsTheRing() = open().aTurnShutsTheRing()

    @Test fun thePlaceInTheListStaysSideBySide() = open().thePlaceInTheListStays(Looks.SIDE)
    @Test fun thePlaceInTheListStaysInRadial() = open().thePlaceInTheListStays(Looks.RADIAL)
    @Test fun thePlaceInTheListStaysInClassic() = open().thePlaceInTheListStays(Looks.CLASSIC)
    @Test fun thePlaceInTheListStaysInBig() = open().thePlaceInTheListStays(Looks.BIG)

    @Test fun theNewestShotStaysInViewSideBySide() = open().theNewestShotStaysInView(Looks.SIDE)
    @Test fun theNewestShotStaysInViewInRadial() = open().theNewestShotStaysInView(Looks.RADIAL)
    @Test fun theNewestShotStaysInViewInClassic() = open().theNewestShotStaysInView(Looks.CLASSIC)
    @Test fun theNewestShotStaysInViewInBig() = open().theNewestShotStaysInView(Looks.BIG)
}

package cavesurvey.app

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import cavesurvey.core.survex.Cavern
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/** Pictures of the new looks as Android draws them, on a phone, a tablet and a laptop's screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class LookPictureTest {
    private fun draw(window: String, looks: List<Look> = listOf(Looks.BIG, Looks.SIDE, Looks.NIGHT, Looks.RADIAL), screens: List<String> = listOf("shots", "plot", "sketch")) {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val model = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(LookSurveys.everyday(File(Files.createTempDirectory("look").toFile(), "Look")))
        val deadline = System.currentTimeMillis() + 20_000
        while ((model.survexBusy || model.survex == null) && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        for (look in looks) for (screen in screens) {
            Field.look = look
            when (screen) { "shots" -> model.goToShots(); "plot" -> model.openPlot(); "stats" -> model.openSurveyStats(); "sketch" -> model.openSketch() }
            captureRoboImage("build/screenshots/look-${look.id}-$window-$screen.png") {
                FieldTheme { Box(Modifier.fillMaxSize().background(Field.background)) { if (screen == "surveys") SurveyListScreen(model) else AppRoot(model, {}) } }
            }
        }
    }

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun phone() { draw("phone"); draw("phone", listOf(Looks.RADIAL), listOf("surveys", "stats")) }
    @Test @Config(qualifiers = "w600dp-h960dp-port-tvdpi") fun tabletUpright() = draw("tablet-upright", listOf(Looks.SIDE, Looks.RADIAL), listOf("shots"))
    @Test @Config(qualifiers = "w924dp-h1480dp-port-mdpi") fun largeTabletUpright() = draw("large-tablet-upright", listOf(Looks.SIDE, Looks.RADIAL), listOf("shots"))
    @Test @Config(qualifiers = "w960dp-h600dp-land-tvdpi") fun tablet() = draw("tablet")
    @Test @Config(qualifiers = "w1920dp-h1080dp-land-mdpi") fun laptop() = draw("laptop")
}

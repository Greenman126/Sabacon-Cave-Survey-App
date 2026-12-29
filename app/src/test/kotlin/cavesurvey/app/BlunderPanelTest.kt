package cavesurvey.app

import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyFolder
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** A loop that closes badly says which leg to check, on the shot list and on the plot, until it is put right. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class BlunderPanelTest {
    @get:Rule val compose = createComposeRule()

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    /** Four legs round a pillar; 3 to 4 was read 270.5° where it is 170.5°. */
    private fun pillar(dir: File) = SurveyFolder.create(dir, SurveyInfo("Pillar", LocalDate.parse("2026-12-29"), lengthUnit = "feet")).apply {
        for ((leg, d, az) in listOf(Triple("1" to "2", 30.0, 0.0), Triple("2" to "3", 26.9, 68.2), Triple("3" to "4", 36.5, 270.5), Triple("4" to "1", 31.3, 262.6)))
            record(ShotKind.MANUAL, d, az, 0.0, from = leg.first, to = leg.second)
        record(ShotKind.SCAN, 4.0, 20.0, 0.0, from = "3")
    }

    @Test
    fun theLegToCheckIsNamedUntilItIsPutRight() {
        val phone = OnAPhone(compose, ::pillar)
        assertTrue(phone.shows("Check 3 → 4"))
        phone.ring("Shot menu", "Lineplot")
        assertTrue(phone.shows("Check 3 → 4: bearing reads 270.5°, 170."))
        for (view in listOf("Extended profile", "Projected profile", "3D view", "Plan")) {
            phone.ring("Plot menu", view)
            assertTrue(view, phone.shows("Check 3 → 4"))
        }
        val wrong = phone.survey.shots.single { it.from == "3" && it.isLeg }
        phone.survey.edit(wrong.id, mapOf("az" to "170.5"))
        compose.runOnUiThread { phone.model.showSurvey(phone.survey) }
        phone.settle()
        assertFalse(phone.shows("Check 3"))
        phone.ring("Shot menu", "Lineplot")
        assertFalse(phone.shows("Check 3"))
    }
}

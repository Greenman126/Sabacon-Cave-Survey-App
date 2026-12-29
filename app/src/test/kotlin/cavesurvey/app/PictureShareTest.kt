package cavesurvey.app

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.export.SurveyExport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Picture on the sketch's ring makes the view's picture and hands it to Android's share sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class PictureShareTest {
    @get:Rule val compose = createComposeRule()

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    @Test
    fun theViewOnTheScreenIsShared() {
        val phone = OnAPhone(compose, LookSurveys::everyday)
        compose.runOnUiThread { phone.model.openSketch() }; phone.settle()
        while (shadowOf(phone.app).nextStartedActivity != null) Unit
        phone.press("Tools: "); phone.press("Views, scraps"); phone.press("Share this view as a picture")
        var chooser: Intent? = null
        phone.waitFor("the share sheet") { chooser = chooser ?: shadowOf(phone.app).nextStartedActivity; chooser != null }
        assertEquals(Intent.ACTION_CHOOSER, chooser!!.action)
        @Suppress("DEPRECATION") val send = chooser!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action); assertEquals("image/png", send.type)
        @Suppress("DEPRECATION") val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("Upper Series 2026-12-21 plan.png", uri.lastPathSegment)
        val saved = File(File(phone.survey.folder, SurveyExport.FOLDER), "Upper Series 2026-12-21 plan.png")
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(saved.path, it) }
        assertTrue("a picture of ${size.outWidth} by ${size.outHeight}", size.outWidth in 1000..3000 && size.outHeight in 300..3000)
    }
}

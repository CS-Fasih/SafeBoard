package io.github.csfasih.safeboard

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.csfasih.safeboard.settings.SettingsActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Opens every settings screen and draws it to `app/build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = SafeBoardApp::class)
class SettingsTest {
    @get:Rule val compose = createAndroidComposeRule<SettingsActivity>()
    private val folder = File("build/screenshots").apply { mkdirs() }

    private fun shoot(name: String) {
        // The home screen polls the keyboard state forever, so the clock is advanced by hand.
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(800)
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(folder, "settings_$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun open(title: String) {
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText(title).performClick()
        compose.mainClock.advanceTimeBy(1000)
    }

    @Test fun home() = shoot("home")
    @Test fun languages() { open("Languages"); shoot("languages") }
    @Test fun preferences() { open("Preferences"); shoot("preferences") }
    @Test fun theme() { open("Theme"); shoot("theme") }

    @Test fun togglesChangePreferences() {
        val prefs = SafeBoardApp.of(compose.activity).prefs
        assertFalse(prefs.numberRow)
        open("Preferences")
        open("Number row")
        assertTrue(prefs.numberRow)
    }

    @Test fun lowerScreens() {
        for (title in listOf("Text correction", "Glide typing", "Dictionary", "Clipboard", "Toolbar", "Privacy", "About")) {
            compose.mainClock.autoAdvance = false
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title))
            open(title)
            shoot(title.lowercase().replace(' ', '_'))
            compose.onNodeWithContentDescription("Back").performClick()
            compose.mainClock.advanceTimeBy(1000)
        }
    }
}

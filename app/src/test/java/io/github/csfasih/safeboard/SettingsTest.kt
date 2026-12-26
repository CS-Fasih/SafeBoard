package io.github.csfasih.safeboard

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
    /** The app opens its settings only once it is the active keyboard. */
    @get:Rule(order = 0) val active = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<SafeBoardApp>()
            val service = app.packageManager.resolveService(android.content.Intent("android.view.InputMethod").setPackage(app.packageName), 0)!!
            val method = android.view.inputmethod.InputMethodInfo(app.packageName, service.serviceInfo.name, "SafeBoard", null)
            org.robolectric.Shadows.shadowOf(app.getSystemService(android.view.inputmethod.InputMethodManager::class.java)).setEnabledInputMethodInfoList(listOf(method))
            android.provider.Settings.Secure.putString(app.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD, method.id)
            app.prefs.screenshotsAsked = true
        }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<SettingsActivity>()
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
    @Test fun setup() {
        SafeBoardApp.of(compose.activity).prefs.screenshotsAsked = false
        shoot("setup_screenshots")
        android.provider.Settings.Secure.putString(compose.activity.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD, "other/.Keyboard")
        org.robolectric.Shadows.shadowOf(compose.activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)).setEnabledInputMethodInfoList(emptyList())
        compose.mainClock.advanceTimeBy(1500)
        shoot("setup")
    }

    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    @Test fun homeDark() = shoot("home_dark")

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

    // Tall enough to show every entry, because scrolling would wait for the clock that is held here.
    @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    @Test fun lowerScreens() {
        for (title in listOf("Text correction", "Glide typing", "Dictionary", "Clipboard and screenshots", "Toolbar", "Privacy", "About")) {
            compose.mainClock.autoAdvance = false
            open(title)
            shoot(title.lowercase().replace(' ', '_'))
            compose.onNodeWithContentDescription("Back").performClick()
            compose.mainClock.advanceTimeBy(1000)
        }
    }

    /** Delivers changed settings to the page; with the clock held they would wait otherwise. */
    private fun settle() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeBy(500)
    }

    @Config(qualifiers = "w411dp-h3000dp-xhdpi")
    @Test fun slidersShowTheirNewValue() {
        open("Preferences")
        compose.onNodeWithText("100 %").assertExists()
        SafeBoardApp.of(compose.activity).prefs.heightPercent = 120
        settle()
        compose.onNodeWithText("120 %").assertExists()
    }

    /** Saving is not enough: the switch on the screen has to move as well. */
    @Config(qualifiers = "w411dp-h3000dp-xhdpi")
    @Test fun everySwitchShowsItsNewState() {
        val app = SafeBoardApp.of(compose.activity)
        org.robolectric.Shadows.shadowOf(app).grantPermissions(app.images.permission)
        val stuck = ArrayList<String>()
        var checked = 0
        for (title in listOf("Preferences", "Theme", "Text correction", "Glide typing", "Clipboard and screenshots", "Languages", "Privacy")) {
            open(title)
            fun switches() = compose.onAllNodes(isToggleable())
            fun state(i: Int) = switches().fetchSemanticsNodes()[i].config[SemanticsProperties.ToggleableState]
            fun name(i: Int) = title + " > " + switches().fetchSemanticsNodes()[i].config[SemanticsProperties.Text].first()
            var i = 0
            while (i < switches().fetchSemanticsNodes().size) {
                if (SemanticsProperties.Disabled !in switches().fetchSemanticsNodes()[i].config) {
                    val name = name(i)
                    val before = state(i)
                    repeat(2) { round ->
                        switches()[i].performClick()
                        settle()
                        if ((state(i) == before) != (round == 1)) stuck.add(name)
                    }
                    checked++
                }
                i++
            }
            compose.onNodeWithContentDescription("Back").performClick()
            compose.mainClock.advanceTimeBy(1000)
        }
        println("switches checked: $checked")
        assertTrue("only $checked switches found", checked >= 15)
        assertTrue("These do not show their new state: ${stuck.distinct()}", stuck.isEmpty())
    }
}

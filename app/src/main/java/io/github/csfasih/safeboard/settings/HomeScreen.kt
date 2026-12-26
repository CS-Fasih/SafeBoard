package io.github.csfasih.safeboard.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.SafeBoardApp
import io.github.csfasih.safeboard.data.Languages
import kotlinx.coroutines.delay

private fun isEnabled(context: Context) =
    context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == context.packageName }

private fun isSelected(context: Context) =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(context.packageName + "/") == true

private enum class Stage { TURN_ON, CHOOSE, SCREENSHOTS, READY }

@Composable
internal fun HomeScreen(open: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = rememberPrefs()
    val images = SafeBoardApp.of(context).images
    var enabled by remember { mutableStateOf(isEnabled(context)) }
    var selected by remember { mutableStateOf(isSelected(context)) }
    // The system offers no callback for these two, so look again while the screen is open.
    LaunchedEffect(Unit) {
        while (true) {
            enabled = isEnabled(context)
            selected = isSelected(context)
            delay(500)
        }
    }
    val stage = when {
        !enabled -> Stage.TURN_ON
        !selected -> Stage.CHOOSE
        images.screenshotsPossible && !images.permitted && !prefs.screenshotsAsked -> Stage.SCREENSHOTS
        else -> Stage.READY
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { prefs.screenshotsAsked = true }
    AnimatedContent(
        stage, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), label = "stage",
        transitionSpec = {
            (slideInHorizontally(tween(380, easing = Transitions.emphasized)) { it / 9 } + fadeIn(tween(220, delayMillis = 70))) togetherWith
                (slideOutHorizontally(tween(380, easing = Transitions.emphasized)) { -it / 9 } + fadeOut(tween(90)))
        },
    ) { s ->
        when (s) {
            Stage.TURN_ON -> Setup(
                "Turn on SafeBoard", "Find SafeBoard in the list and switch it on. Android shows a warning about collecting text for every keyboard. SafeBoard has no internet access.",
                "Open settings", { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            )
            Stage.CHOOSE -> Setup("Switch to SafeBoard", "Choose SafeBoard as your keyboard.", "Choose keyboard", { context.getSystemService(InputMethodManager::class.java).showInputMethodPicker() })
            Stage.SCREENSHOTS -> Setup(
                "Send screenshots faster", "Take a screenshot and it appears above the keys, ready to send. This needs access to your photos." +
                    if (Build.VERSION.SDK_INT >= 34) " Choose “Allow all”, otherwise new screenshots stay hidden." else "",
                "Continue", { ask.launch(images.permission) }, "Not now", { prefs.screenshotsAsked = true },
            )
            Stage.READY -> Settings(open)
        }
    }
}

/** One step, one button. */
@Composable
private fun Setup(title: String, text: String, action: String, onAction: () -> Unit, skip: String? = null, onSkip: () -> Unit = {}) {
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Image(painterResource(R.drawable.ic_mark), null, Modifier.size(132.dp))
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1.4f))
            Button(onAction, Modifier.fillMaxWidth().height(50.dp)) { Text(action) }
            Box(Modifier.height(52.dp), contentAlignment = Alignment.Center) { if (skip != null) TextButton(onSkip) { Text(skip) } }
        }
    }
}

@Composable
private fun Settings(open: (String) -> Unit) {
    val prefs = rememberPrefs()
    SettingsPage("SafeBoard", null) {
        item {
            var text by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp), placeholder = { Text("Try your keyboard") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), shape = RoundedCornerShape(8.dp),
            )
        }
        item {
            Group {
                Entry("Languages", prefs.languages.joinToString { Languages[it].englishName }, R.drawable.ic_language) { open(Screens.LANGUAGES) }
                Entry("Preferences", icon = R.drawable.ic_settings) { open(Screens.PREFERENCES) }
                Entry("Theme", icon = R.drawable.ic_palette) { open(Screens.THEME) }
                Entry("Text correction", icon = R.drawable.ic_spellcheck) { open(Screens.CORRECTION) }
                Entry("Glide typing", icon = R.drawable.ic_gesture) { open(Screens.GLIDE) }
                Entry("Clipboard and screenshots", icon = R.drawable.ic_content_paste) { open(Screens.CLIPBOARD) }
                Entry("Dictionary", icon = R.drawable.ic_menu_book) { open(Screens.DICTIONARY) }
                Entry("Toolbar", icon = R.drawable.ic_grid_view) { open(Screens.TOOLBAR) }
            }
        }
        item {
            Group(line = false) {
                Entry("Privacy", icon = R.drawable.ic_shield) { open(Screens.PRIVACY) }
                Entry("About", icon = R.drawable.ic_info) { open(Screens.ABOUT) }
            }
        }
    }
}

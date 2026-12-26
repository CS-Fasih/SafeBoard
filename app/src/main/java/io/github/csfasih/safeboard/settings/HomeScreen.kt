package io.github.csfasih.safeboard.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.data.Languages
import kotlinx.coroutines.delay

private fun isEnabled(context: Context) =
    context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == context.packageName }

private fun isSelected(context: Context) =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(context.packageName + "/") == true

@Composable
internal fun HomeScreen(open: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = rememberPrefs()
    var enabled by remember { mutableStateOf(isEnabled(context)) }
    var selected by remember { mutableStateOf(isSelected(context)) }
    // The system offers no callback for these two, so look again while the screen is open.
    LaunchedEffect(Unit) {
        while (true) {
            enabled = isEnabled(context)
            selected = isSelected(context)
            delay(700)
        }
    }
    SettingsPage("SafeBoard", null) {
        if (!enabled || !selected) item {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Set up SafeBoard", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Step(1, "Turn it on in your phone's keyboard settings", enabled, true) { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                    Step(2, "Choose it as your keyboard", selected, enabled) { context.getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
                    Text(
                        "Android warns that any keyboard could collect what you type. SafeBoard cannot send it anywhere: it has no permission to use the internet.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        } else item {
            var text by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("Try it out here") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), shape = RoundedCornerShape(24.dp))
        }
        item {
            Group {
                Entry("Languages", prefs.languages.joinToString { Languages[it].englishName }, R.drawable.ic_language) { open(Screens.LANGUAGES) }
                Entry("Preferences", "Number row, keys, sound and vibration", R.drawable.ic_keyboard) { open(Screens.PREFERENCES) }
                Entry("Theme", "Colours, key borders, photo background", R.drawable.ic_palette) { open(Screens.THEME) }
                Entry("Toolbar", "Choose the shortcuts above the keys", R.drawable.ic_grid_view) { open(Screens.TOOLBAR) }
            }
        }
        item {
            Group {
                Entry("Text correction", "Suggestions, autocorrect, capitals", R.drawable.ic_spellcheck) { open(Screens.CORRECTION) }
                Entry("Glide typing", "Type by sliding from letter to letter", R.drawable.ic_gesture) { open(Screens.GLIDE) }
                Entry("Dictionary", "Your words and shortcuts", R.drawable.ic_menu_book) { open(Screens.DICTIONARY) }
                Entry("Clipboard", if (prefs.clipboardHistory) "History is on" else "History is off", R.drawable.ic_content_paste) { open(Screens.CLIPBOARD) }
            }
        }
        item {
            Group {
                Entry("Privacy", "What is stored and how to erase it", R.drawable.ic_shield) { open(Screens.PRIVACY) }
                Entry("About", "Version, source code, licences", R.drawable.ic_info) { open(Screens.ABOUT) }
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String, done: Boolean, available: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(ink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            if (done) Icon(painterResource(R.drawable.ic_check), "Done", Modifier.size(20.dp), tint = ink) else Text("$number", color = ink, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.size(14.dp))
        Text(text, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyLarge)
        if (!done) {
            Spacer(Modifier.size(10.dp))
            Button(onClick, enabled = available) { Text(if (number == 1) "Turn on" else "Choose") }
        }
    }
}

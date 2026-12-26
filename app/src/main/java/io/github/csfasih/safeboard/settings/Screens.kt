package io.github.csfasih.safeboard.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.csfasih.safeboard.BuildConfig
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.SafeBoardApp
import io.github.csfasih.safeboard.data.Language
import io.github.csfasih.safeboard.data.Languages
import io.github.csfasih.safeboard.data.PersonalDictionary
import io.github.csfasih.safeboard.layout.Layouts
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes
import io.github.csfasih.safeboard.view.Tools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---- Languages ----------------------------------------------------------------------------------------------

@Composable
internal fun LanguagesScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Language?>(null) }
    val enabled = prefs.languages
    SettingsPage("Languages", back, floating = {
        ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(painterResource(R.drawable.ic_add), null) }, text = { Text("Add language") })
    }) {
        item {
            Group("Your languages") {
                enabled.forEachIndexed { i, tag ->
                    val l = Languages[tag]
                    Entry(l.name, listOf(l.englishName, Layouts[prefs.layoutOf(l)].name).distinct().joinToString(" · "), onClick = { editing = l }, trailing = {
                        Row {
                            if (i > 0) IconButton({ prefs.languages = enabled.toMutableList().also { it.removeAt(i); it.add(i - 1, tag) } }) { Icon(painterResource(R.drawable.ic_keyboard_arrow_up), "Move up") }
                            if (enabled.size > 1) IconButton({ prefs.languages = enabled - tag }) { Icon(painterResource(R.drawable.ic_delete), "Remove ${l.englishName}") }
                        }
                    })
                }
            }
        }
        item {
            Group {
                Toggle("Multilingual typing", "Suggest words from all languages that share an alphabet", prefs.multilingual) { prefs.multilingual = it }
                Toggle("Use the script's own digits", "For Urdu, Arabic, Persian, Hindi and Bengali", prefs.nativeDigits) { prefs.nativeDigits = it }
            }
        }
        item { Note("Tap a language to choose its layout. Switch while typing with the globe key, or hold the space bar.") }
        item { Box(Modifier.height(72.dp)) }
    }
    if (adding) {
        val chosen = remember { androidx.compose.runtime.mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add languages") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn {
                    items(Languages.all.filter { it.tag !in enabled }) { l ->
                        Row(Modifier.fillMaxWidth().clickable { if (l.tag in chosen) chosen.remove(l.tag) else chosen.add(l.tag) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(l.tag in chosen, null, Modifier.padding(10.dp))
                            Column { Text(l.name, style = MaterialTheme.typography.bodyLarge); if (l.name != l.englishName) Text(l.englishName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ prefs.languages = enabled + chosen; adding = false }, enabled = chosen.isNotEmpty()) { Text("Add") } },
            dismissButton = { TextButton({ adding = false }) { Text("Cancel") } },
        )
    }
    editing?.let { l ->
        ChoiceDialog("Layout for ${l.englishName}", l.layouts.map { it to Layouts[it].name }, prefs.layoutOf(l), { editing = null }) { prefs.setLayout(l.tag, it); editing = null }
    }
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, current: T, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, confirmButton = { TextButton(onDismiss) { Text("Close") } }, text = {
        Column {
            for ((value, label) in options) Row(Modifier.fillMaxWidth().clickable { onPick(value) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(value == current, null, Modifier.padding(12.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    })
}

// ---- Preferences ----------------------------------------------------------------------------------------------

@Composable
internal fun PreferencesScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    SettingsPage("Preferences", back) {
        item {
            Group("Keys") {
                Toggle("Number row", null, prefs.numberRow) { prefs.numberRow = it }
                Toggle("Emoji key", "Hidden while the language key is shown", prefs.emojiKey) { prefs.emojiKey = it }
                Toggle("Language switch key", null, prefs.languageKey) { prefs.languageKey = it }
                Toggle("Show symbols on keys", "Hold a key to type its symbol", prefs.symbolHints) { prefs.symbolHints = it }
            }
        }
        item {
            Group("Size and position") {
                Slide("Height", prefs.heightPercent, 70..140, 5, { "$it %" }) { prefs.heightPercent = it }
                Slide("Space below the keys", prefs.bottomPadding, 0..80, 4, { "$it dp" }) { prefs.bottomPadding = it }
                val modes = listOf("normal" to "Full width", "left" to "Left hand", "right" to "Right hand", "floating" to "Floating")
                var picking by remember { mutableStateOf(false) }
                Entry("Position", modes.first { it.first == prefs.mode }.second) { picking = true }
                if (picking) ChoiceDialog("Position", modes, prefs.mode, { picking = false }) { prefs.mode = it; picking = false }
                Toggle("Split on tablets", "Two halves in landscape on large screens", prefs.splitLandscape) { prefs.splitLandscape = it }
            }
        }
        item {
            Group("Key press") {
                Toggle("Vibrate", checked = prefs.haptic) { prefs.haptic = it }
                if (prefs.haptic) Slide("Vibration strength", prefs.hapticStrength, 0..60, 5, { if (it == 0) "Phone default" else "$it ms" }) { prefs.hapticStrength = it }
                Toggle("Sound", checked = prefs.sound) { prefs.sound = it }
                if (prefs.sound) Slide("Volume", prefs.soundVolume, 5..100, 5, { "$it %" }) { prefs.soundVolume = it }
                Toggle("Pop-up on key press", null, prefs.popup) { prefs.popup = it }
                Slide("Long press delay", prefs.longPressDelay, 150..700, 50, { "$it ms" }) { prefs.longPressDelay = it }
            }
        }
    }
}

// ---- Theme ------------------------------------------------------------------------------------------------------

@Composable
internal fun ThemeScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { storeBackground(context, uri) }
            if (ok) { prefs.theme = "light"; prefs.theme = "image" } else Toast.makeText(context, "This picture could not be opened", Toast.LENGTH_SHORT).show()
        }
    }
    SettingsPage("Theme", back) {
        item {
            Group {
                Toggle("Key borders", null, prefs.keyBorders) { prefs.keyBorders = it }
                Entry("Photo background", if (prefs.theme == "image") "On. Tap to choose another picture." else "Choose a picture from your phone", trailing = { Icon(painterResource(R.drawable.ic_image), null) }) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (prefs.theme == "image") Slide("Darken picture", prefs.backgroundDim, 0..80, 5, { "$it %" }) { prefs.backgroundDim = it }
            }
        }
        val rows = Themes.presets.chunked(3)
        items(rows) { row ->
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (preset in row) {
                    val night = androidx.compose.foundation.isSystemInDarkTheme()
                    val theme = remember(preset.id, prefs.keyBorders, night) { Themes.of(context, preset, prefs.keyBorders) }
                    val on = prefs.theme == preset.id
                    val edge by animateDpAsState(if (on) 3.dp else 1.dp, label = "edge")
                    val colour by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "colour")
                    Column(Modifier.weight(1f).clickable { prefs.theme = preset.id }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(10.dp)).background(Color(theme.background))
                                .border(edge, colour, RoundedCornerShape(10.dp)),
                        ) { ThemePreview(theme) }
                        Text(preset.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ThemePreview(theme: KeyboardTheme) {
    Canvas(Modifier.fillMaxWidth().height(76.dp).padding(9.dp)) {
        val gap = 3.dp.toPx()
        val h = (size.height - 3 * gap) / 4
        fun key(x: Float, y: Float, w: Float, colour: Int, round: Float = 2.5.dp.toPx()) = drawRoundRect(Color(colour), Offset(x, y), Size(w, h), CornerRadius(round))
        val face = if (theme.borders) theme.key else Themes.withAlpha(theme.keyText, 0.12f)
        val unit = (size.width + gap) / 10
        for (i in 0 until 10) key(i * unit, 0f, unit - gap, face)
        for (i in 0 until 9) key((i + 0.5f) * unit, h + gap, unit - gap, face)
        key(0f, 2 * (h + gap), 1.5f * unit - gap, theme.special)
        for (i in 0 until 7) key((i + 1.5f) * unit, 2 * (h + gap), unit - gap, face)
        key(8.5f * unit, 2 * (h + gap), 1.5f * unit - gap, theme.special)
        key(0f, 3 * (h + gap), 1.5f * unit - gap, theme.special, h / 2)
        key(1.5f * unit, 3 * (h + gap), 7 * unit - gap, face)
        key(8.5f * unit, 3 * (h + gap), 1.5f * unit - gap, theme.accent, h / 2)
    }
}

/** Copies the picture into private storage, scaled down to what a keyboard needs. */
private fun storeBackground(context: android.content.Context, uri: Uri): Boolean = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 1080) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    if (bitmap == null) false else {
        Themes.imageFile(context).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }
} catch (e: Exception) {
    false
}

// ---- Correction --------------------------------------------------------------------------------------------------

@Composable
internal fun CorrectionScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    SettingsPage("Text correction", back) {
        item {
            Group("Suggestions") {
                Toggle("Show suggestions", null, prefs.suggestions) { prefs.suggestions = it }
                Toggle("Next-word suggestions", null, prefs.nextWord, prefs.suggestions) { prefs.nextWord = it }
                Toggle("Emoji suggestions", checked = prefs.emojiSuggestions, enabled = prefs.suggestions) { prefs.emojiSuggestions = it }
                Toggle("Block offensive words", null, prefs.blockOffensive, prefs.suggestions) { prefs.blockOffensive = it }
                Toggle("Learn from my typing", "Kept on this phone", prefs.learn) { prefs.learn = it }
            }
        }
        item {
            Group("Corrections") {
                Toggle("Auto-correction", null, prefs.autocorrect, prefs.suggestions) { prefs.autocorrect = it }
                if (prefs.autocorrect && prefs.suggestions) Slide("Strength", prefs.autocorrectLevel, 0..2, 1, { listOf("Gentle", "Normal", "Strong")[it] }) { prefs.autocorrectLevel = it }
                Toggle("Undo with backspace", null, prefs.undoOnBackspace, prefs.autocorrect) { prefs.undoOnBackspace = it }
                Toggle("Auto-capitalisation", null, prefs.autoCapitalize) { prefs.autoCapitalize = it }
                Toggle("Space after a suggestion", checked = prefs.autoSpace) { prefs.autoSpace = it }
                Toggle("Double-space full stop", null, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it }
            }
        }
        item {
            Group("Spell check") {
                Toggle("Spell checker", "Underline unknown words in other apps", prefs.spellCheck) { prefs.spellCheck = it }
                Note("Select “SafeBoard spell checker” under your phone's language settings to use it.")
                Box(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
internal fun GlideScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    SettingsPage("Glide typing", back) {
        item {
            Group {
                Toggle("Glide typing", null, prefs.glide) { prefs.glide = it }
                Toggle("Show trail", checked = prefs.glideTrail, enabled = prefs.glide) { prefs.glideTrail = it }
            }
        }
        item {
            Group("Gestures") {
                Toggle("Slide to delete", "Slide left from the delete key", prefs.glideDelete) { prefs.glideDelete = it }
                Toggle("Slide to move the cursor", "Slide along the space bar", prefs.glideCursor) { prefs.glideCursor = it }
            }
        }
    }
}

// ---- Clipboard, dictionary, toolbar --------------------------------------------------------------------------------

@Composable
internal fun ClipboardScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    val app = SafeBoardApp.of(LocalContext.current)
    val store = app.clipboard
    var permitted by remember { mutableStateOf(app.images.permitted) }
    // The permission can also change in Android's settings while this page is open.
    LifecycleResumeEffect(Unit) {
        permitted = app.images.permitted
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permitted = app.images.permitted
        prefs.screenshots = permitted
        if (!permitted) Toast.makeText(app, "SafeBoard needs access to all photos to notice new screenshots. You can allow it in the app's permissions.", Toast.LENGTH_LONG).show()
    }
    SettingsPage("Clipboard and screenshots", back) {
        if (app.images.screenshotsPossible) item {
            Group {
                Toggle("Suggest new screenshots", "Send the one you just took with a tap", prefs.screenshots && permitted) { on ->
                    if (on && !permitted) ask.launch(app.images.permission) else prefs.screenshots = on
                }
            }
        }
        item {
            Group {
                Toggle("Clipboard history", "Kept for one hour. Pinned clips stay.", prefs.clipboardHistory) { prefs.clipboardHistory = it; if (!it) store.clear() }
                Toggle("Suggest copied text and pictures", null, prefs.clipboardSuggestion) { prefs.clipboardSuggestion = it }
            }
        }
        item { Note("Clips are stored only on this phone. Anything an app marks as sensitive, such as a password, is never kept.") }
    }
}

@Composable
internal fun DictionaryScreen(back: () -> Unit) {
    val context = LocalContext.current
    val app = SafeBoardApp.of(context)
    val dictionary = remember { PersonalDictionary(context) }
    var entries by remember { mutableStateOf(dictionary.entries()) }
    var learned by remember { mutableStateOf<List<String>>(emptyList()) }
    var adding by remember { mutableStateOf(false) }
    fun reload() { entries = dictionary.entries(); app.engine.reloadPersonalDictionary() }
    LaunchedEffect(Unit) { app.engine.learnedWords { learned = it } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/tab-separated-values")) { uri ->
        if (uri != null) try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(PersonalDictionary.format(entries).toByteArray()) }
            Toast.makeText(context, "Dictionary saved", Toast.LENGTH_SHORT).show()
        } catch (e: java.io.IOException) { Toast.makeText(context, "The file could not be written", Toast.LENGTH_SHORT).show() }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val added = dictionary.import(text)
            reload()
            Toast.makeText(context, "$added words added", Toast.LENGTH_SHORT).show()
        } catch (e: java.io.IOException) { Toast.makeText(context, "The file could not be read", Toast.LENGTH_SHORT).show() }
    }
    SettingsPage("Dictionary", back, floating = {
        ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(painterResource(R.drawable.ic_add), null) }, text = { Text("Add word") })
    }) {
        item {
            Group("Your words") {
                if (entries.isEmpty()) Entry("No words yet", "Add names, places or phrases. A shortcut such as “omw” can stand for “on my way”.")
                for (e in entries) Entry(e.word, e.shortcut.ifEmpty { null }?.let { "Shortcut: $it" }, trailing = {
                    IconButton({ dictionary.remove(e); reload() }) { Icon(painterResource(R.drawable.ic_delete), "Delete ${e.word}") }
                })
            }
        }
        item {
            Group {
                Entry("Export", "Save your words to a file", R.drawable.ic_file_upload, enabled = entries.isNotEmpty()) { export.launch("safeboard-dictionary.tsv") }
                Entry("Import", "Add words from a file", R.drawable.ic_file_download) { import.launch(arrayOf("text/*", "application/octet-stream")) }
            }
        }
        if (learned.isNotEmpty()) item {
            Group("Learned from your typing") {
                for (w in learned.take(200)) Entry(w, trailing = {
                    IconButton({ app.engine.forget(w) { learned = learned - w } }) { Icon(painterResource(R.drawable.ic_close), "Forget $w") }
                })
            }
        }
        item { Box(Modifier.height(72.dp)) }
    }
    if (adding) {
        var word by remember { mutableStateOf("") }
        var shortcut by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add word") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(word, { word = it }, label = { Text("Word or phrase") }, singleLine = true)
                    OutlinedTextField(shortcut, { shortcut = it.filter { c -> !c.isWhitespace() } }, label = { Text("Shortcut (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({ dictionary.add(PersonalDictionary.Entry(word.trim(), shortcut.trim())); reload(); adding = false }, enabled = word.isNotBlank() && (' ' !in word.trim() || shortcut.isNotBlank())) { Text("Add") }
            },
            dismissButton = { TextButton({ adding = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun ToolbarScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    val current = prefs.toolbar
    SettingsPage("Toolbar", back) {
        item {
            Group("Shown above the keys") {
                current.forEachIndexed { i, id ->
                    val tool = Tools[id] ?: return@forEachIndexed
                    Entry(stringResource(tool.title), icon = tool.icon, trailing = {
                        Row {
                            if (i > 0) IconButton({ prefs.toolbar = current.toMutableList().also { it.removeAt(i); it.add(i - 1, id) } }) { Icon(painterResource(R.drawable.ic_keyboard_arrow_up), "Move up") }
                            IconButton({ prefs.toolbar = current - id }) { Icon(painterResource(R.drawable.ic_close), "Remove") }
                        }
                    })
                }
            }
        }
        val rest = Tools.all.filter { it.id !in current }
        if (rest.isNotEmpty()) item {
            Group("More tools") {
                for (tool in rest) Entry(stringResource(tool.title), icon = tool.icon, enabled = current.size < 7, onClick = { prefs.toolbar = current + tool.id }, trailing = { Icon(painterResource(R.drawable.ic_add), "Add") })
            }
        }
        item { Note("Up to seven tools fit. All of them are always available from the grid button.") }
    }
}

// ---- Privacy and about ----------------------------------------------------------------------------------------------

@Composable
internal fun PrivacyScreen(back: () -> Unit) {
    val prefs = rememberPrefs()
    val context = LocalContext.current
    val app = SafeBoardApp.of(context)
    var confirm by remember { mutableStateOf(false) }
    SettingsPage("Privacy", back) {
        item {
            Group {
                Entry("No internet access", "SafeBoard does not ask for the internet permission, so Android blocks every connection. You can check this under App info › Permissions.", R.drawable.ic_shield)
                if (app.images.screenshotsPossible) Entry("Photos are used only for screenshots", "If you allow it, SafeBoard looks for screenshots from the last two minutes to suggest them. Nothing else is opened or kept.", R.drawable.ic_image)
                Entry("Everything stays on this phone", "Learned words, your dictionary and clips are stored in the app's private folder. They are left out of cloud backups.", R.drawable.ic_keyboard)
                Entry("Passwords are never learned", "Nothing is learned from password fields or private browsing tabs, and password fields show no suggestions.", R.drawable.ic_visibility_off)
            }
        }
        item {
            Group {
                Toggle("Incognito mode", "Stop learning and pause clipboard history until you turn it off", prefs.incognito) { prefs.incognito = it }
                Toggle("Learn from my typing", checked = prefs.learn) { prefs.learn = it }
                Entry("Erase learned words", "Forget everything SafeBoard has learned from your typing", R.drawable.ic_delete) { confirm = true }
            }
        }
        item {
            Note("Voice typing uses the speech recogniser built into your phone, and only if it works offline. The microphone permission is optional.")
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Erase learned words?") },
        text = { Text("Suggestions go back to how they were on the first day. Words you added to the dictionary yourself are kept.") },
        confirmButton = { TextButton({ confirm = false; app.engine.clearLearned { Toast.makeText(context, "Learned words erased", Toast.LENGTH_SHORT).show() } }) { Text("Erase") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun AboutScreen(back: () -> Unit) {
    val links = LocalUriHandler.current
    val context = LocalContext.current
    val licences = remember { context.assets.open("NOTICE.txt").bufferedReader().readText() }
    SettingsPage("About", back) {
        item {
            Group {
                Entry("SafeBoard", "Version ${BuildConfig.VERSION_NAME}", R.drawable.ic_keyboard)
                Entry("Source code", "github.com/CS-Fasih/SafeBoard", R.drawable.ic_code) { links.openUri("https://github.com/CS-Fasih/SafeBoard") }
                Entry("Licence", "Free software under the GNU GPL, version 3", R.drawable.ic_info) { links.openUri("https://www.gnu.org/licenses/gpl-3.0.html") }
            }
        }
        item {
            Group("Data and libraries") {
                Text(licences, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Visible)
            }
        }
    }
}

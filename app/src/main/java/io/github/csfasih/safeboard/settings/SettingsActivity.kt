package io.github.csfasih.safeboard.settings

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

class SettingsActivity : ComponentActivity() {
    private var requested by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requested = intent.getStringExtra("screen")
        setContent {
            SafeBoardTheme {
                val nav = rememberNavController()
                LaunchedEffect(requested) {
                    requested?.let { target -> if (target in Screens.all) nav.navigate(target) { launchSingleTop = true } }
                    requested = null
                }
                val open: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
                val back: () -> Unit = { if (!nav.popBackStack()) finish() }
                NavHost(nav, startDestination = "home") {
                    composable("home") { HomeScreen(open) }
                    composable(Screens.LANGUAGES) { LanguagesScreen(back) }
                    composable(Screens.PREFERENCES) { PreferencesScreen(back) }
                    composable(Screens.THEME) { ThemeScreen(back) }
                    composable(Screens.CORRECTION) { CorrectionScreen(back) }
                    composable(Screens.GLIDE) { GlideScreen(back) }
                    composable(Screens.CLIPBOARD) { ClipboardScreen(back) }
                    composable(Screens.DICTIONARY) { DictionaryScreen(back) }
                    composable(Screens.TOOLBAR) { ToolbarScreen(back) }
                    composable(Screens.PRIVACY) { PrivacyScreen(back) }
                    composable(Screens.ABOUT) { AboutScreen(back) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requested = intent.getStringExtra("screen")
    }
}

object Screens {
    const val LANGUAGES = "languages"
    const val PREFERENCES = "preferences"
    const val THEME = "theme"
    const val CORRECTION = "correction"
    const val GLIDE = "glide"
    const val CLIPBOARD = "clipboard"
    const val DICTIONARY = "dictionary"
    const val TOOLBAR = "toolbar"
    const val PRIVACY = "privacy"
    const val ABOUT = "about"
    val all = setOf(LANGUAGES, PREFERENCES, THEME, CORRECTION, GLIDE, CLIPBOARD, DICTIONARY, TOOLBAR, PRIVACY, ABOUT)
}

@Composable
private fun SafeBoardTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colours = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFFB1C5FF), onPrimary = Color(0xFF162E60), primaryContainer = Color(0xFF2F4578), onPrimaryContainer = Color(0xFFDAE2FF))
        else -> lightColorScheme(primary = Color(0xFF3558B8), onPrimary = Color.White, primaryContainer = Color(0xFFDAE2FF), onPrimaryContainer = Color(0xFF001847))
    }
    MaterialTheme(colorScheme = colours, content = content)
}

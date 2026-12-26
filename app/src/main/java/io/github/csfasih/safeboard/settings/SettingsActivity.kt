package io.github.csfasih.safeboard.settings

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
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
                NavHost(
                    nav, startDestination = "home", modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                    enterTransition = { Transitions.enter(this, 1) }, exitTransition = { Transitions.exit(this, -1) },
                    popEnterTransition = { Transitions.enter(this, -1) }, popExitTransition = { Transitions.exit(this, 1) },
                ) {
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

/** Pages move a short way sideways while they cross-fade, the way Android's own settings do. */
internal object Transitions {
    private const val TIME = 380
    val emphasized = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private fun distance(width: Int) = width / 9

    @Suppress("UNUSED_PARAMETER")
    fun enter(scope: AnimatedContentTransitionScope<NavBackStackEntry>, side: Int): EnterTransition =
        slideInHorizontally(tween(TIME, easing = emphasized)) { side * distance(it) } + fadeIn(tween(220, delayMillis = 70))

    @Suppress("UNUSED_PARAMETER")
    fun exit(scope: AnimatedContentTransitionScope<NavBackStackEntry>, side: Int): ExitTransition =
        slideOutHorizontally(tween(TIME, easing = emphasized)) { side * distance(it) } + fadeOut(tween(90))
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

/** Neutral greys and the keyboard's blue. */
private val Light = lightColorScheme(
    primary = Color(0xFF1A73E8), onPrimary = Color.White, primaryContainer = Color(0xFFD2E3FC), onPrimaryContainer = Color(0xFF174EA6),
    secondaryContainer = Color(0xFFE8EAED), onSecondaryContainer = Color(0xFF202124),
    background = Color.White, onBackground = Color(0xFF202124), surface = Color.White, onSurface = Color(0xFF202124), onSurfaceVariant = Color(0xFF5F6368),
    surfaceVariant = Color(0xFFE8EAED), surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF8F9FA),
    surfaceContainerHigh = Color(0xFFF1F3F4), surfaceContainerHighest = Color(0xFFE8EAED), surfaceBright = Color.White,
    outline = Color(0xFF80868B), outlineVariant = Color(0xFFDADCE0), surfaceTint = Color.Transparent,
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8AB4F8), onPrimary = Color(0xFF202124), primaryContainer = Color(0xFF394457), onPrimaryContainer = Color(0xFFD2E3FC),
    secondaryContainer = Color(0xFF3C4043), onSecondaryContainer = Color(0xFFE8EAED),
    background = Color(0xFF1B1C1E), onBackground = Color(0xFFE8EAED), surface = Color(0xFF1B1C1E), onSurface = Color(0xFFE8EAED), onSurfaceVariant = Color(0xFF9AA0A6),
    surfaceVariant = Color(0xFF3C4043), surfaceContainerLowest = Color(0xFF17181A), surfaceContainerLow = Color(0xFF1B1C1E), surfaceContainer = Color(0xFF222427),
    surfaceContainerHigh = Color(0xFF2A2C2F), surfaceContainerHighest = Color(0xFF35373A), surfaceBright = Color(0xFF2A2C2F),
    outline = Color(0xFF80868B), outlineVariant = Color(0xFF3C4043), surfaceTint = Color.Transparent,
)

private val Type = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Normal),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Normal),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
)

@Composable
private fun SafeBoardTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)

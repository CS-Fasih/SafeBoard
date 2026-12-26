package io.github.csfasih.safeboard.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import io.github.csfasih.safeboard.data.Prefs
import java.io.File
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Colours of the keyboard. */
data class KeyboardTheme(
    val dark: Boolean,
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val keyText: Int,
    val hint: Int,
    val special: Int,
    val specialText: Int,
    val accent: Int,
    val onAccent: Int,
    val popup: Int,
    val popupText: Int,
    val popupSelected: Int,
    val popupSelectedText: Int,
    val strip: Int,
    val stripText: Int,
    /** Tool icons are quieter than text, so an idle keyboard stays calm. */
    val stripIcon: Int,
    val divider: Int,
    val trail: Int,
    val borders: Boolean,
    val image: Bitmap? = null,
    val imageDim: Int = 0,
)

/** A ready-made choice in the theme picker. */
class ThemePreset(val id: String, val label: String, val seed: Int?, val dark: Boolean?, val black: Boolean = false)

object Themes {
    val presets: List<ThemePreset> = buildList {
        add(ThemePreset("system", "Automatic", null, null))
        add(ThemePreset("light", "Light", null, false))
        add(ThemePreset("dark", "Dark", null, true))
        add(ThemePreset("black", "Black", null, true, black = true))
        if (Build.VERSION.SDK_INT >= 31) add(ThemePreset(WALLPAPER, "Wallpaper", null, null))
        val seeds = listOf(
            "Teal" to 0xFF00897B, "Green" to 0xFF43A047, "Olive" to 0xFF8D8B2A, "Amber" to 0xFFE0A000, "Orange" to 0xFFEF6C00,
            "Red" to 0xFFD84343, "Pink" to 0xFFD6438A, "Purple" to 0xFF8E4EC6, "Indigo" to 0xFF5560D8, "Grey" to 0xFF7A7F87,
        )
        for ((name, seed) in seeds) add(ThemePreset("${name.lowercase()}_light", name, seed.toInt(), false))
        for ((name, seed) in seeds) add(ThemePreset("${name.lowercase()}_dark", "$name dark", seed.toInt(), true))
    }

    /** Takes its colours from the phone's wallpaper. */
    private const val WALLPAPER = "wallpaper"

    /** The default look: neutral greys and one blue. */
    private val plainDark = Tones(
        background = 0xFF292E33.toInt(), key = 0xFF484C4F.toInt(), text = 0xFFFFFFFF.toInt(), hint = 0xFFB6B7B9.toInt(),
        special = 0xFF373C41.toInt(), specialText = 0xFFC4C7CA.toInt(), accent = 0xFF5E97F6.toInt(), onAccent = 0xFFFFFFFF.toInt(),
    )
    private val plainBlack = Tones(
        background = 0xFF000000.toInt(), key = 0xFF26282A.toInt(), text = 0xFFFFFFFF.toInt(), hint = 0xFFA6A8AB.toInt(),
        special = 0xFF17191B.toInt(), specialText = 0xFFC4C7CA.toInt(), accent = 0xFF5E97F6.toInt(), onAccent = 0xFFFFFFFF.toInt(),
    )
    private val plainLight = Tones(
        background = 0xFFE8EAED.toInt(), key = 0xFFFFFFFF.toInt(), text = 0xFF202124.toInt(), hint = 0xFF70757A.toInt(),
        special = 0xFFCCD0D5.toInt(), specialText = 0xFF3C4043.toInt(), accent = 0xFF1A73E8.toInt(), onAccent = 0xFFFFFFFF.toInt(),
    )

    fun imageFile(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "keyboard_background.jpg")

    fun current(context: Context, prefs: Prefs): KeyboardTheme {
        if (prefs.theme == "image") {
            val file = imageFile(context)
            val bitmap = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
            if (bitmap != null) return overImage(bitmap, prefs)
        }
        return of(context, presets.firstOrNull { it.id == prefs.theme } ?: presets.first(), prefs.keyBorders)
    }

    fun of(context: Context, preset: ThemePreset, borders: Boolean): KeyboardTheme {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = preset.dark ?: night
        if (preset.id == WALLPAPER && Build.VERSION.SDK_INT >= 31) {
            fun c(id: Int) = context.getColor(id)
            val tones = if (dark) Tones(
                background = c(android.R.color.system_neutral1_900), key = c(android.R.color.system_neutral1_800), text = c(android.R.color.system_neutral1_50),
                hint = c(android.R.color.system_neutral2_300), special = c(android.R.color.system_accent2_700), specialText = c(android.R.color.system_accent2_100),
                accent = c(android.R.color.system_accent1_200), onAccent = c(android.R.color.system_accent1_800),
            ) else Tones(
                background = c(android.R.color.system_neutral2_100), key = c(android.R.color.system_neutral1_10), text = c(android.R.color.system_neutral1_900),
                hint = c(android.R.color.system_neutral2_600), special = c(android.R.color.system_accent2_200), specialText = c(android.R.color.system_accent2_900),
                accent = c(android.R.color.system_accent1_600), onAccent = c(android.R.color.system_accent1_0),
            )
            return assemble(tones, dark, borders)
        }
        val seed = preset.seed ?: return assemble(if (preset.black) plainBlack else if (dark) plainDark else plainLight, dark, borders)
        val p = Palette(seed)
        val tones = if (dark) Tones(
            background = p.soft(17f), key = p.soft(32f), text = Color.WHITE,
            hint = p.neutral(74f), special = p.soft(24f), specialText = p.neutral(80f),
            accent = p.vivid(80f), onAccent = p.vivid(20f),
        ) else Tones(
            background = p.neutral(92f), key = p.neutral(99.5f), text = p.neutral(10f),
            hint = p.neutral(46f), special = p.soft(82f), specialText = p.soft(25f),
            accent = p.vivid(42f), onAccent = Color.WHITE,
        )
        return assemble(tones, dark, borders)
    }

    private class Tones(val background: Int, val key: Int, val text: Int, val hint: Int, val special: Int, val specialText: Int, val accent: Int, val onAccent: Int)

    private fun assemble(t: Tones, dark: Boolean, borders: Boolean) = KeyboardTheme(
        dark = dark,
        background = t.background,
        key = t.key,
        keyPressed = blend(t.key, t.text, if (dark) 0.18f else 0.14f),
        keyText = t.text,
        hint = t.hint,
        special = t.special,
        specialText = t.specialText,
        accent = t.accent,
        onAccent = t.onAccent,
        popup = if (dark) blend(t.key, t.text, 0.08f) else t.key,
        popupText = t.text,
        popupSelected = t.accent,
        popupSelectedText = t.onAccent,
        strip = t.background,
        stripText = t.text,
        stripIcon = if (dark) blend(t.background, t.text, 0.62f) else blend(t.background, t.text, 0.66f),
        divider = withAlpha(t.text, 0.12f),
        trail = t.accent,
        borders = borders,
    )

    private fun overImage(bitmap: Bitmap, prefs: Prefs): KeyboardTheme {
        val white = Color.WHITE
        return KeyboardTheme(
            dark = true, background = Color.BLACK, key = withAlpha(white, 0.20f), keyPressed = withAlpha(white, 0.45f), keyText = white,
            hint = withAlpha(white, 0.75f), special = withAlpha(white, 0.12f), specialText = white, accent = withAlpha(white, 0.85f), onAccent = Color.BLACK,
            popup = 0xFF33363B.toInt(), popupText = white, popupSelected = white, popupSelectedText = Color.BLACK, strip = Color.TRANSPARENT, stripText = white, stripIcon = withAlpha(white, 0.8f),
            divider = withAlpha(white, 0.25f), trail = white, borders = prefs.keyBorders, image = bitmap, imageDim = prefs.backgroundDim,
        )
    }

    fun withAlpha(color: Int, alpha: Float) = (color and 0xFFFFFF) or ((alpha * 255).roundToInt() shl 24)

    fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(x: Int, y: Int) = (x + (y - x) * t).roundToInt()
        return Color.argb(mix(Color.alpha(a), Color.alpha(b)), mix(Color.red(a), Color.red(b)), mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)))
    }

    /** Tones of one hue in the OKLCH colour space, lightness given on the familiar 0..100 L* scale. */
    private class Palette(seed: Int) {
        private val hue: Double
        private val chroma: Double

        init {
            val r = toLinear(Color.red(seed)); val g = toLinear(Color.green(seed)); val b = toLinear(Color.blue(seed))
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val ca = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
            val cb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
            hue = Math.atan2(cb, ca)
            chroma = Math.hypot(ca, cb)
        }

        fun neutral(tone: Float) = tone(tone, minOf(chroma, 0.012))
        fun soft(tone: Float) = tone(tone, minOf(chroma, 0.045))
        fun vivid(tone: Float) = tone(tone, minOf(chroma, 0.15))

        private fun tone(lightness: Float, wanted: Double): Int {
            // L* to linear luminance, then to OKLab lightness for a neutral of that luminance.
            val y = if (lightness > 8f) ((lightness + 16.0) / 116.0).pow(3.0) else lightness / 903.3
            val okL = cbrt(y)
            var c = wanted
            repeat(24) {
                convert(okL, c)?.let { return it }
                c *= 0.88
            }
            return convert(okL, 0.0) ?: Color.GRAY
        }

        private fun convert(okL: Double, c: Double): Int? {
            val ca = c * cos(hue); val cb = c * sin(hue)
            val l = (okL + 0.3963377774 * ca + 0.2158037573 * cb).pow(3.0)
            val m = (okL - 0.1055613458 * ca - 0.0638541728 * cb).pow(3.0)
            val s = (okL - 0.0894841775 * ca - 1.2914855480 * cb).pow(3.0)
            val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
            val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
            val b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
            for (v in doubleArrayOf(r, g, b)) if (v < -0.0005 || v > 1.0005) return null
            return Color.rgb(fromLinear(r), fromLinear(g), fromLinear(b))
        }

        private fun toLinear(v: Int): Double { val x = v / 255.0; return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        private fun fromLinear(v: Double): Int {
            val x = abs(v.coerceIn(0.0, 1.0))
            return (255 * if (x <= 0.0031308) x * 12.92 else 1.055 * x.pow(1 / 2.4) - 0.055).roundToInt().coerceIn(0, 255)
        }
    }
}

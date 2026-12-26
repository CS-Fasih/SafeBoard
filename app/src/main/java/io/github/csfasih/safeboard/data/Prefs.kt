package io.github.csfasih.safeboard.data

import android.content.Context
import android.content.SharedPreferences
import android.os.LocaleList
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * All settings. They live in device protected storage, because the keyboard must work on the lock
 * screen before the phone is unlocked for the first time. Nothing personal is kept here.
 */
class Prefs(context: Context) {
    val store: SharedPreferences = context.createDeviceProtectedStorageContext().getSharedPreferences("settings", Context.MODE_PRIVATE)

    // Languages
    var languages: List<String>
        get() = store.getString("languages", null)?.split(',')?.filter { Languages.find(it) != null }?.ifEmpty { null } ?: defaults
        set(v) = store.edit { putString("languages", v.joinToString(",")) }
    var currentLanguage: String
        get() = store.getString("currentLanguage", null)?.takeIf { it in languages } ?: languages.first()
        set(v) = store.edit { putString("currentLanguage", v) }
    private val defaults: List<String> by lazy {
        val l = LocaleList.getDefault()
        Languages.defaultsFor(List(l.size()) { l[it] })
    }

    fun layoutOf(language: Language): String =
        store.getString("layout_${language.tag}", null)?.takeIf { it in language.layouts } ?: language.layouts.first()

    fun setLayout(tag: String, layout: String) = store.edit { putString("layout_$tag", layout) }
    var multilingual by bool("multilingual", true)

    // Look
    var theme by string("theme", "system")
    var keyBorders by bool("keyBorders", true)
    var backgroundDim by int("backgroundDim", 30)
    var heightPercent by int("heightPercent", 100)
    var bottomPadding by int("bottomPadding", 0)
    var numberRow by bool("numberRow", false)
    var nativeDigits by bool("nativeDigits", false)
    var symbolHints by bool("symbolHints", false)
    var languageKey by bool("languageKey", true)
    var emojiKey by bool("emojiKey", true)
    var splitLandscape by bool("splitLandscape", true)

    /** "normal", "left", "right" or "floating" */
    var mode by string("mode", "normal")
    var floatX by int("floatX", -1)
    var floatY by int("floatY", -1)
    var toolbar: List<String>
        get() = store.getString("toolbar", null)?.split(',')?.filter { it.isNotEmpty() } ?: DEFAULT_TOOLBAR
        set(v) = store.edit { putString("toolbar", v.joinToString(",")) }

    // Key press
    var sound by bool("sound", false)
    var soundVolume by int("soundVolume", 40)
    var haptic by bool("haptic", true)
    /** 0 uses the system's keyboard vibration, otherwise milliseconds. */
    var hapticStrength by int("hapticStrength", 0)
    var popup by bool("popup", true)
    var longPressDelay by int("longPressDelay", 300)

    // Text correction
    var suggestions by bool("suggestions", true)
    var nextWord by bool("nextWord", true)
    var emojiSuggestions by bool("emojiSuggestions", true)
    var autocorrect by bool("autocorrect", true)
    /** 0 gentle, 1 normal, 2 strong */
    var autocorrectLevel by int("autocorrectLevel", 1)
    var undoOnBackspace by bool("undoOnBackspace", true)
    var blockOffensive by bool("blockOffensive", true)
    var autoCapitalize by bool("autoCapitalize", true)
    var doubleSpacePeriod by bool("doubleSpacePeriod", true)
    var autoSpace by bool("autoSpace", true)
    var spellCheck by bool("spellCheck", true)

    // Glide
    var glide by bool("glide", true)
    var glideTrail by bool("glideTrail", true)
    var glideDelete by bool("glideDelete", true)
    var glideCursor by bool("glideCursor", true)

    // Clipboard
    var clipboardHistory by bool("clipboardHistory", false)
    var clipboardSuggestion by bool("clipboardSuggestion", true)

    /** Offer new screenshots. Needs the photo permission. */
    var screenshots by bool("screenshots", true)
    /** The user has answered the question about screenshots. */
    var screenshotsAsked by bool("screenshotsAsked", false)

    // Privacy
    var learn by bool("learn", true)
    var incognito by bool("incognito", false)

    // Emoji
    var recentEmoji: List<String>
        get() = store.getString("recentEmoji", null)?.split('\u0001')?.filter { it.isNotEmpty() }.orEmpty()
        set(v) = store.edit { putString("recentEmoji", v.take(48).joinToString("\u0001")) }

    /** Preferred skin tone per emoji, stored as "base=variant". */
    fun emojiVariant(base: String): String? = store.getString("tone_$base", null)
    fun setEmojiVariant(base: String, variant: String) = store.edit { putString("tone_$base", variant) }

    private inline fun SharedPreferences.edit(block: SharedPreferences.Editor.() -> Unit) = edit().apply(block).apply()

    private fun bool(key: String, default: Boolean) = object : ReadWriteProperty<Prefs, Boolean> {
        override fun getValue(thisRef: Prefs, property: KProperty<*>) = store.getBoolean(key, default)
        override fun setValue(thisRef: Prefs, property: KProperty<*>, value: Boolean) = store.edit { putBoolean(key, value) }
    }

    private fun int(key: String, default: Int) = object : ReadWriteProperty<Prefs, Int> {
        override fun getValue(thisRef: Prefs, property: KProperty<*>) = store.getInt(key, default)
        override fun setValue(thisRef: Prefs, property: KProperty<*>, value: Int) = store.edit { putInt(key, value) }
    }

    private fun string(key: String, default: String) = object : ReadWriteProperty<Prefs, String> {
        override fun getValue(thisRef: Prefs, property: KProperty<*>) = store.getString(key, default)!!
        override fun setValue(thisRef: Prefs, property: KProperty<*>, value: String) = store.edit { putString(key, value) }
    }

    companion object {
        val DEFAULT_TOOLBAR = listOf("clipboard", "edit")
    }
}

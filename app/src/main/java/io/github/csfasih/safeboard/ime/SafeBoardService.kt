package io.github.csfasih.safeboard.ime

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Region
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Size
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.SafeBoardApp
import io.github.csfasih.safeboard.data.EmojiData
import io.github.csfasih.safeboard.data.Language
import io.github.csfasih.safeboard.data.Languages
import io.github.csfasih.safeboard.data.Prefs
import io.github.csfasih.safeboard.data.RecentImages
import io.github.csfasih.safeboard.engine.GlidePath
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.engine.SuggestEngine
import io.github.csfasih.safeboard.engine.SuggestOptions
import io.github.csfasih.safeboard.engine.Suggestion
import io.github.csfasih.safeboard.engine.Suggestions
import io.github.csfasih.safeboard.engine.Tokenizer
import io.github.csfasih.safeboard.layout.Code
import io.github.csfasih.safeboard.layout.FieldKind
import io.github.csfasih.safeboard.layout.Key
import io.github.csfasih.safeboard.layout.Keyboard
import io.github.csfasih.safeboard.layout.KeyboardBuilder
import io.github.csfasih.safeboard.layout.KeyboardConfig
import io.github.csfasih.safeboard.layout.KeyboardMetrics
import io.github.csfasih.safeboard.layout.Page
import io.github.csfasih.safeboard.layout.ShiftState
import io.github.csfasih.safeboard.settings.MicPermissionActivity
import io.github.csfasih.safeboard.settings.SettingsActivity
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes
import io.github.csfasih.safeboard.view.ClipboardPanel
import io.github.csfasih.safeboard.view.EditPanel
import io.github.csfasih.safeboard.view.EmojiPanel
import io.github.csfasih.safeboard.view.EmojiSearchBar
import io.github.csfasih.safeboard.view.InputRoot
import io.github.csfasih.safeboard.view.KeyboardView
import io.github.csfasih.safeboard.view.LanguagePicker
import io.github.csfasih.safeboard.view.StripItem
import io.github.csfasih.safeboard.view.SuggestionStrip
import io.github.csfasih.safeboard.view.ToolGrid
import io.github.csfasih.safeboard.view.VoicePanel
import java.util.concurrent.Executors

/** The keyboard itself: connects the views, the text logic and the suggestion engine. */
class SafeBoardService : InputMethodService() {
    private lateinit var prefs: Prefs
    private lateinit var host: EngineHost
    private lateinit var feedback: Feedback
    private lateinit var voice: VoiceInput
    private val logic by lazy { InputLogic(suggester) }
    private val clipboard get() = SafeBoardApp.of(this).clipboard
    private val images get() = SafeBoardApp.of(this).images
    private val background = Executors.newSingleThreadExecutor()

    private var root: InputRoot? = null
    private lateinit var theme: KeyboardTheme
    private var language: Language = Languages.all.first()
    private var info = EditorInfo()
    private var fieldKind = FieldKind.TEXT
    private var private = false

    private var page = Page.LETTERS
    private var shift = ShiftState.OFF
    private var shiftByUser = false
    private var lastShiftAt = 0L
    private var typedOnSymbols = false
    private var momentary = false
    private var repeats = 0

    private var emojiWords: Map<String, List<String>> = emptyMap()
    private var emojiQuery: StringBuilder? = null
    private var searchBar: EmojiSearchBar? = null
    private var voicePanel: VoicePanel? = null
    private var slideFrom = -1
    private var themeKey: Any? = null

    // ---- Life cycle ---------------------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        val app = SafeBoardApp.of(this)
        prefs = app.prefs
        host = app.engine
        feedback = Feedback(this, prefs)
        voice = VoiceInput(this, voiceListener)
        host.listener = results
        prefs.store.registerOnSharedPreferenceChangeListener(prefsChanged)
        clipboard.start()
        clipboard.onChange = { if (isInputViewShown) idleStrip() }
        images.onChange = { if (isInputViewShown) idleStrip() }
        selectLanguage(prefs.currentLanguage)
        background.execute { EmojiData.load(this) }
    }

    override fun onDestroy() {
        prefs.store.unregisterOnSharedPreferenceChangeListener(prefsChanged)
        clipboard.stop()
        clipboard.onChange = null
        images.onChange = null
        images.stop()
        voice.stop()
        host.listener = null
        host.flush()
        background.shutdown()
        super.onDestroy()
    }

    private val prefsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "languages" || key == "currentLanguage" || key == "multilingual" || key?.startsWith("layout_") == true) selectLanguage(prefs.currentLanguage)
        if (key != "recentEmoji" && root != null && resizing == null) { applySettings(); render() }
    }

    private fun selectLanguage(tag: String) {
        language = Languages[tag]
        val enabled = prefs.languages.map { Languages[it] }
        // Languages of the same script are considered together, so mixed sentences work.
        val others = if (prefs.multilingual) enabled.filter { it.tag != tag && it.hasCase == language.hasCase && it.rtl == language.rtl && sameScript(it, language) } else emptyList()
        val used = (listOf(language) + others).take(3)
        host.setLanguages(used)
        background.execute {
            val words = EmojiData.suggestions(this, used)
            mainExecutor(words)
        }
    }

    private fun mainExecutor(words: Map<String, List<String>>) = root?.post { emojiWords = words } ?: run { emojiWords = words }

    private fun sameScript(a: Language, b: Language): Boolean {
        fun script(l: Language) = when (l.tag) { "ru", "uk" -> "Cyrl"; "el" -> "Grek"; "ur", "ar", "fa" -> "Arab"; "he" -> "Hebr"; "hi" -> "Deva"; "bn" -> "Beng"; else -> "Latn" }
        return script(a) == script(b)
    }

    @SuppressLint("InflateParams")
    override fun onCreateInputView(): View {
        val view = InputRoot(this)
        root = view
        view.keyboard.listener = keys
        view.strip.listener = strip
        view.listener = frame
        view.setOnApplyWindowInsetsListener { _, insets ->
            // Includes the "caption bar" in which Android draws its hide and switch buttons with gesture navigation.
            view.setBottomInset(if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars()).bottom else 0)
            insets
        }
        view.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ -> if (right - left != oldRight - oldLeft) view.post { if (root === view) render() } }
        themeKey = null
        applySettings()
        return view
    }

    override fun setInputView(view: View) {
        super.setInputView(view)
        // Let the window span the screen height; the root decides how much of it to use.
        view.layoutParams = view.layoutParams?.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
    }

    private fun applySettings() {
        val view = root ?: return
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val key = listOf(prefs.theme, prefs.keyBorders, prefs.backgroundDim, night, Themes.imageFile(this).lastModified())
        if (key != themeKey) {
            themeKey = key
            theme = Themes.current(this, prefs)
        }
        view.keyboard.behaviour = KeyboardView.Behaviour(
            glide = prefs.glide && suggestionsAllowed, trail = prefs.glideTrail, slideDelete = prefs.glideDelete, slideCursor = prefs.glideCursor,
            preview = prefs.popup && fieldKind != FieldKind.PASSWORD, longPressMs = prefs.longPressDelay,
        )
        view.keyboard.commaMenu = listOf(
            "emoji" to R.drawable.ic_sentiment_satisfied_alt, "settings" to R.drawable.ic_settings, "one_handed" to R.drawable.ic_back_hand, "language" to R.drawable.ic_language,
        )
        view.strip.toolIds = prefs.toolbar
        view.strip.incognito = private
        view.strip.showVoice = fieldKind == FieldKind.TEXT || fieldKind == FieldKind.URL || fieldKind == FieldKind.EMAIL
        val mode = when (prefs.mode) { "left" -> InputRoot.Mode.LEFT; "right" -> InputRoot.Mode.RIGHT; "floating" -> InputRoot.Mode.FLOATING; else -> InputRoot.Mode.NORMAL }
        val metrics = resources.displayMetrics
        val x = if (prefs.floatX >= 0) prefs.floatX else (metrics.widthPixels - view.floatingWidth()) / 2
        val y = if (prefs.floatY >= 0) prefs.floatY else metrics.heightPixels / 2
        view.apply(theme, mode, x.coerceAtMost(maxOf(0, metrics.widthPixels - view.floatingWidth())), y)
        window?.window?.let { w ->
            @Suppress("DEPRECATION")
            w.navigationBarColor = if (mode == InputRoot.Mode.FLOATING) 0 else theme.background
            if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            val flags = w.decorView.systemUiVisibility
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = if (theme.dark) flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        host.setOptions(
            SuggestOptions(
                autocorrect = prefs.autocorrect, caution = when (prefs.autocorrectLevel) { 0 -> 2.5f; 2 -> -1.5f; else -> 0f }, blockOffensive = prefs.blockOffensive,
            ),
        )
        logic.rules = rules()
    }

    private val suggestionsAllowed: Boolean
        get() = prefs.suggestions && fieldKind != FieldKind.PASSWORD && fieldKind != FieldKind.NUMBER && fieldKind != FieldKind.PHONE && !noSuggestions

    private var noSuggestions = false

    private fun rules() = InputRules(
        suggest = suggestionsAllowed,
        autocorrect = prefs.autocorrect,
        learn = prefs.learn && !private && !prefs.incognito,
        autoSpace = prefs.autoSpace && fieldKind == FieldKind.TEXT,
        doubleSpacePeriod = prefs.doubleSpacePeriod && fieldKind == FieldKind.TEXT,
        undoOnBackspace = prefs.undoOnBackspace,
        fullStop = language.fullStop,
    )

    // ---- Text fields ----------------------------------------------------------------------------------

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        info = attribute
        fieldKind = kindOf(attribute.inputType)
        val variation = attribute.inputType and InputType.TYPE_MASK_VARIATION
        val isText = attribute.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
        noSuggestions = attribute.inputType == InputType.TYPE_NULL ||
            isText && attribute.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 && variation != InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT ||
            isText && variation == InputType.TYPE_TEXT_VARIATION_FILTER
        private = attribute.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 || prefs.incognito
        if (!restarting) {
            page = startPage()
            typedOnSymbols = false
        }
    }

    private fun startPage() = when (fieldKind) { FieldKind.NUMBER -> Page.NUMPAD; FieldKind.PHONE -> Page.PHONE; else -> Page.LETTERS }

    private fun kindOf(type: Int): FieldKind = when (type and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> FieldKind.NUMBER
        InputType.TYPE_CLASS_PHONE -> FieldKind.PHONE
        InputType.TYPE_CLASS_TEXT -> when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> FieldKind.PASSWORD
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> FieldKind.EMAIL
            InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URL
            else -> FieldKind.TEXT
        }
        else -> FieldKind.TEXT
    }

    override fun onStartInputView(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInputView(attribute, restarting)
        if (!restarting) closePanels()
        host.wake()
        applySettings()
        shiftByUser = false
        if (shift != ShiftState.LOCKED || !restarting) shift = ShiftState.OFF
        logic.start(ConnectionEditor({ currentInputConnection }, attribute), rules(), if (attribute.initialSelStart == attribute.initialSelEnd) attribute.initialSelStart else -1)
        images.start()
        updateShift()
        render()
        idleStrip()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        voice.stop()
        images.stop()
        logic.stop()
        host.cancel()
        closePanels()
        host.flush()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (!isInputViewShown || slideFrom >= 0) return
        if (logic.onSelectionChanged(oldSelStart, newSelStart, newSelEnd, candidatesStart, candidatesEnd)) shiftByUser = false
        updateShift()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val view = root ?: return
        if (!view.isShown || view.height == 0) return
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val top = location[1] + view.visibleTop
        outInsets.contentTopInsets = top
        outInsets.visibleTopInsets = top
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        val area = Rect()
        view.touchableArea(area)
        area.offset(location[0], location[1])
        // The navigation bar strip below the keys belongs to us as well.
        if (prefs.mode != "floating") area.bottom = maxOf(area.bottom, window?.window?.decorView?.height ?: area.bottom)
        outInsets.touchableRegion.set(Region(area))
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val view = root
        if (keyCode == KeyEvent.KEYCODE_BACK && isInputViewShown && view != null && (view.panelOpen || emojiQuery != null || resizing != null)) {
            closePanels()
            idleStrip()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---- Rendering --------------------------------------------------------------------------------------

    private var shown: Pair<KeyboardConfig, KeyboardMetrics>? = null
    private var geometryFor: Any? = null
    private var laidOut: Keyboard? = null

    private fun metrics(view: InputRoot): KeyboardMetrics {
        val d = resources.displayMetrics.density
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val tablet = resources.configuration.smallestScreenWidthDp >= 600
        val floating = view.mode == InputRoot.Mode.FLOATING
        val scale = (resizing?.first ?: prefs.heightPercent) / 100f
        val numbers = prefs.numberRow || fieldKind == FieldKind.PASSWORD
        val base = when { floating -> 44f; tablet -> 56f; landscape -> 38f; numbers -> 46f; else -> 50.5f }
        val row = base * scale * d
        val gap = if (theme.borders) 5f else 3f
        val width = view.keyboardWidth()
        val split = if (landscape && prefs.splitLandscape && tablet && view.mode == InputRoot.Mode.NORMAL) width * 0.22f else 0f
        return KeyboardMetrics(
            width = width, rowHeight = row, numberRowHeight = row * 0.93f, gapX = gap * d, gapY = (if (landscape) 5f else if (numbers) 8f else 9.5f) * d * minOf(1f, scale),
            paddingX = 2f * d, paddingTop = 0f, paddingBottom = (if (floating) 2f else 6f) * d + (if (floating) 0 else resizing?.second ?: prefs.bottomPadding) * d, split = split,
        )
    }

    /** Lays out and draws the keys for the current state. */
    private fun render() {
        val view = root ?: return
        val searching = emojiQuery != null
        val config = KeyboardConfig(
            languageTag = language.tag, layoutId = prefs.layoutOf(language), page = page, shifted = shift.active && page == Page.LETTERS,
            field = if (searching) FieldKind.TEXT else fieldKind, numberRow = prefs.numberRow || fieldKind == FieldKind.PASSWORD, symbolHints = prefs.symbolHints,
            showLanguageKey = prefs.languageKey && prefs.languages.size > 1, showEmojiKey = prefs.emojiKey && !(prefs.languageKey && prefs.languages.size > 1) && !searching && fieldKind != FieldKind.PASSWORD, nativeDigits = prefs.nativeDigits,
        )
        val key = config to metrics(view)
        val kb = laidOut?.takeIf { shown == key } ?: KeyboardBuilder.build(config, language, key.second).also { laidOut = it; shown = key }
        val (icon, label) = enterLook()
        view.keyboard.show(kb, theme, shift, icon, label, if (prefs.languages.size > 1) language.name else "")
        // Letter positions do not depend on shift, so the engine keeps its caches while capitals are typed.
        val geometryKey = listOf(config.copy(shifted = false), key.second)
        if (page == Page.LETTERS && geometryKey != geometryFor && !config.shifted || page == Page.LETTERS && geometryFor == null) {
            geometryFor = geometryKey
            kb.geometry?.let(host::setGeometry)
        }
    }

    private fun enterLook(): Pair<Int, String?> {
        if (emojiQuery != null) return R.drawable.ic_check to null
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return R.drawable.ic_keyboard_return to null
        info.actionLabel?.let { if (it.isNotBlank()) return R.drawable.ic_keyboard_return to it.toString() }
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> R.drawable.ic_arrow_forward
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_search
            EditorInfo.IME_ACTION_SEND -> R.drawable.ic_send
            EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_arrow_forward
            EditorInfo.IME_ACTION_DONE -> R.drawable.ic_check
            EditorInfo.IME_ACTION_PREVIOUS -> R.drawable.ic_arrow_back
            else -> R.drawable.ic_keyboard_return
        } to null
    }

    private fun enterAction(): Int? {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
        if (info.actionLabel?.isNotBlank() == true && info.actionId != 0) return info.actionId
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        return action.takeIf { it != EditorInfo.IME_ACTION_NONE && it != EditorInfo.IME_ACTION_UNSPECIFIED }
    }

    private fun updateShift() {
        if (shift == ShiftState.LOCKED || emojiQuery != null) return
        val always = info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && info.inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0
        val next = when {
            shiftByUser -> shift
            !language.hasCase -> ShiftState.OFF
            always || prefs.autoCapitalize && logic.wantsCapital() -> ShiftState.AUTO
            else -> ShiftState.OFF
        }
        if (next != shift) {
            shift = next
            render()
        }
    }

    // ---- Suggestions ----------------------------------------------------------------------------------------

    private val suggester = object : Suggester {
        override fun requestSuggestions(textBefore: String, presses: List<Press>, word: String) = host.suggest(textBefore, presses, word)
        override fun requestPredictions(textBefore: String) {
            if (prefs.nextWord && textBefore.isNotBlank()) host.predict(textBefore) else { host.cancel(); idleStrip() }
        }

        override fun requestGlide(textBefore: String, path: GlidePath) = host.glide(textBefore, path, true)
        override fun awaitSuggestions(textBefore: String, presses: List<Press>, word: String) = host.suggestNow(textBefore, presses, word)
        override fun learn(textBefore: String, word: String, weight: Float) = host.learn(textBefore, word, weight)
        override fun unlearn(textBefore: String, word: String) = host.unlearn(textBefore, word)
    }

    private val results = object : EngineHost.Listener {
        override fun onSuggestions(result: Suggestions) {
            logic.onSuggestions(result)
            showSuggestions(result)
        }

        override fun onPredictions(result: List<Suggestion>) {
            val view = root ?: return
            if (logic.isComposing || emojiQuery != null) return
            if (result.isEmpty() || freshImage() != null) { idleStrip(); return }
            val words = result.take(3).map { StripItem(shape(it.text), kind = StripItem.Kind.WORD) }.toMutableList()
            val last = currentInputConnection?.getTextBeforeCursor(40, 0)?.trimEnd()?.takeLastWhile { Tokenizer.isWordChar(it) }?.toString()
            if (last != null) emojiFor(last)?.let { e -> if (words.size == 3) words[2] = emojiItem(e) else words.add(emojiItem(e)) }
            view.strip.showWords(words)
        }

        override fun onGlide(result: List<Suggestion>, final: Boolean) {
            val view = root ?: return
            val words = result.map { it.text }
            if (final) {
                logic.onGlideResult(words, shift == ShiftState.ON || shift == ShiftState.AUTO, shift == ShiftState.LOCKED)
                shiftByUser = false
                updateShift()
                val all = logic.currentGlide
                if (all.isNotEmpty()) view.strip.showWords(all.take(3).mapIndexed { i, w -> StripItem(w, kind = StripItem.Kind.WORD, bold = i == 0) })
            } else if (words.isNotEmpty()) {
                view.strip.showWords(words.take(3).mapIndexed { i, w -> StripItem(shape(w), kind = StripItem.Kind.WORD, bold = i == 0) })
            }
        }
    }

    private fun shape(word: String) = when (shift) {
        ShiftState.LOCKED -> word.uppercase()
        ShiftState.OFF -> word
        else -> SuggestEngine.capitalise(word)
    }

    private fun emojiItem(e: String) = StripItem(e, kind = StripItem.Kind.EMOJI)

    private fun emojiFor(word: String): String? = if (!prefs.emojiSuggestions) null else emojiWords[word.lowercase()]?.firstOrNull()

    /** The middle slot always shows what the space bar will insert. */
    private fun showSuggestions(result: Suggestions) {
        val view = root ?: return
        if (emojiQuery != null || view.panelOpen) return
        val typed = result.typed
        val items = result.items.filter { it.text != typed }.map { StripItem(it.text, kind = StripItem.Kind.WORD) }
        val auto = result.autocorrect
        val literal = StripItem(typed, if (result.typedKnown) typed else "“$typed”", StripItem.Kind.LITERAL)
        val list = when {
            auto != null -> listOf(StripItem(auto.text, kind = StripItem.Kind.WORD, bold = true), literal) + items.filter { it.text != auto.text }.take(1)
            result.typedKnown || items.isEmpty() -> listOf(StripItem(typed, kind = if (result.typedKnown) StripItem.Kind.WORD else StripItem.Kind.LITERAL, bold = true)) + items.take(2)
            else -> listOf(items[0], literal) + items.drop(1).take(1)
        }.toMutableList()
        val emoji = emojiFor(typed) ?: if (auto != null) emojiFor(auto.text) else null
        if (emoji != null) if (list.size == 3) list[2] = emojiItem(emoji) else list.add(emojiItem(emoji))
        view.strip.showWords(list)
    }

    /** A new screenshot or copied picture, if the text field can take it. */
    private fun freshImage(): RecentImages.Item? {
        val image = images.current() ?: return null
        if (private || fieldKind == FieldKind.PASSWORD || emojiQuery != null) return null
        return image.takeIf { EditorInfoCompat.getContentMimeTypes(info).any { type -> ClipDescription.compareMimeTypes(image.mime, type) } }
    }

    private fun insertImage(image: RecentImages.Item) {
        val ic = currentInputConnection ?: return
        logic.release()
        val content = InputContentInfoCompat(image.uri, ClipDescription(getString(R.string.chip_image), arrayOf(image.mime)), null)
        InputConnectionCompat.commitContent(ic, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        images.dismiss()
        logic.refresh()
        idleStrip()
    }

    /** What the strip shows when there is nothing to suggest: a fresh clip or the tools. */
    private fun idleStrip() {
        val view = root ?: return
        if (logic.isComposing || view.strip.showsInline) return
        val image = freshImage()
        if (image != null && !view.panelOpen) {
            view.strip.showClip(getString(if (image.screenshot) R.string.chip_screenshot else R.string.chip_image), image.thumbnail) { insertImage(image) }
            return
        }
        val clip = clipboard.takeFresh()
        if (clip != null && fieldKind != FieldKind.PASSWORD && !view.panelOpen) {
            view.strip.showClip(clip.text) {
                clipboard.clearFresh()
                logic.insertText(clip.text)
                idleStrip()
            }
        } else {
            view.strip.showTools()
        }
    }

    // ---- Keys ------------------------------------------------------------------------------------------------

    private val keys = object : KeyboardView.Listener {
        override fun onPress(key: Key) {
            root?.keyboard?.let { feedback.press(it, key.code) }
            repeats = 0
            if (key.code == Code.SHIFT) pressShift()
        }

        override fun onKey(key: Key, press: Press?) {
            when (key.code) {
                Code.SHIFT -> Unit
                Code.DELETE -> delete()
                Code.ENTER -> enter()
                Code.SYMBOLS -> switchPage(Page.SYMBOLS)
                Code.MORE_SYMBOLS -> switchPage(Page.MORE_SYMBOLS)
                Code.LETTERS -> switchPage(Page.LETTERS)
                Code.NUMPAD -> switchPage(Page.NUMPAD)
                Code.LANGUAGE -> nextLanguage()
                Code.EMOJI -> openEmoji()
                else -> type(key.text, press)
            }
            if (momentary && key.code >= Code.TEXT) { momentary = false; if (page != Page.LETTERS) switchPage(Page.LETTERS) }
        }

        override fun onText(text: String) = type(text, null)

        override fun onRepeat(key: Key) {
            root?.keyboard?.let { feedback.tick(it) }
            // After a while whole words disappear.
            if (++repeats > 22 && emojiQuery == null) { if (repeats % 3 == 0) logic.deleteWord() } else delete()
            updateShift()
        }

        override fun onLongPress(key: Key): Boolean = when (key.code) {
            Code.SPACE, Code.LANGUAGE -> { openLanguages(); true }
            Code.ENTER -> if (emojiQuery == null) { openEmoji(); true } else false
            Code.SHIFT -> { shift = ShiftState.LOCKED; render(); true }
            else -> false
        }

        override fun onGlideStart() { root?.keyboard?.let { feedback.tick(it) } }

        override fun onGlide(path: GlidePath, finished: Boolean) {
            if (emojiQuery != null) return
            if (finished) logic.glide(path) else host.glide(currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty() + if (logic.isComposing) " " else "", path, false)
        }

        override fun onModifierSlide() {
            if (page == Page.LETTERS) { momentary = true; switchPage(Page.SYMBOLS) }
        }

        override fun onCursorSlide(steps: Int) = moveCursor(if (language.rtl) -steps else steps)
        override fun onCursorSlideEnd() {
            slideFrom = -1
            logic.refresh()
            updateShift()
        }

        override fun onDeleteSlide(words: Int) {
            val ic = currentInputConnection ?: return
            if (slideFrom < 0) { logic.release(); slideFrom = cursor() }
            if (slideFrom < 0) return
            // Measured from where the slide started, so going back un-selects words again.
            ic.setSelection(slideFrom, slideFrom)
            val n = logic.lengthOfWords(words)
            ic.setSelection(slideFrom - n, slideFrom)
            root?.keyboard?.let { feedback.tick(it) }
        }

        override fun onDeleteSlideEnd(words: Int) {
            if (slideFrom >= 0 && words > 0) currentInputConnection?.commitText("", 1)
            slideFrom = -1
            logic.start(ConnectionEditor({ currentInputConnection }, info), rules(), cursor())
            updateShift()
        }

        override fun onMenuItem(id: String) = strip.onTool(id)
    }

    private fun cursor(): Int {
        val text = currentInputConnection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return -1
        return text.startOffset + text.selectionEnd
    }

    private fun moveCursor(steps: Int) {
        val ic = currentInputConnection ?: return
        if (slideFrom < 0) { logic.release(); slideFrom = cursor() }
        if (slideFrom < 0) {
            repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) }
            return
        }
        if (steps < 0) {
            var left = -steps
            while (left-- > 0) slideFrom -= InputLogic.lastCharacterLength(ic.getTextBeforeCursor(16, 0) ?: "").also { if (it == 0) left = 0 }
        } else {
            val after = ic.getTextAfterCursor(steps * 2, 0) ?: ""
            slideFrom += after.toString().let { s -> if (s.isEmpty()) 0 else s.offsetByCodePoints(0, minOf(steps, s.codePointCount(0, s.length))) }
        }
        slideFrom = maxOf(0, slideFrom)
        ic.setSelection(slideFrom, slideFrom)
        root?.keyboard?.let { feedback.tick(it) }
    }

    private fun type(text: String, press: Press?) {
        emojiQuery?.let { q -> q.append(text); showSearch(); return }
        images.dismiss()
        clipboard.clearFresh()
        logic.type(text, press)
        if (page == Page.SYMBOLS || page == Page.MORE_SYMBOLS) {
            if (text == " " && typedOnSymbols || text == "'") switchPage(Page.LETTERS)
            typedOnSymbols = text != " " && page != Page.LETTERS
        }
        if (shift == ShiftState.ON) shift = ShiftState.OFF.also { render() }
        shiftByUser = false
        updateShift()
    }

    private fun delete() {
        emojiQuery?.let { q -> if (q.isEmpty()) closePanels() else { q.setLength(q.length - InputLogic.lastCharacterLength(q)); showSearch() }; return }
        logic.backspace()
        shiftByUser = false
        updateShift()
    }

    private fun enter() {
        if (emojiQuery != null) { closePanels(); idleStrip(); return }
        logic.enter(enterAction())
        typedOnSymbols = false
        if (page == Page.SYMBOLS || page == Page.MORE_SYMBOLS) switchPage(Page.LETTERS)
        updateShift()
    }

    private fun pressShift() {
        if (logic.recase()) return
        val now = SystemClock.uptimeMillis()
        val double = now - lastShiftAt < 320
        lastShiftAt = now
        shift = when {
            !language.hasCase -> if (shift == ShiftState.OFF) ShiftState.ON else ShiftState.OFF
            double && shift != ShiftState.LOCKED -> ShiftState.LOCKED
            shift == ShiftState.OFF -> ShiftState.ON
            else -> ShiftState.OFF
        }
        shiftByUser = true
        render()
    }

    private fun switchPage(next: Page) {
        page = next
        typedOnSymbols = false
        if (next != Page.LETTERS && shift != ShiftState.LOCKED) shift = ShiftState.OFF
        render()
        if (next == Page.LETTERS) updateShift()
    }

    private fun nextLanguage() {
        val list = prefs.languages
        if (list.size < 2) { showPicker(); return }
        useLanguage(list[(list.indexOf(language.tag) + 1) % list.size])
    }

    private fun useLanguage(tag: String) {
        logic.release()
        page = Page.LETTERS
        shift = ShiftState.OFF
        shiftByUser = false
        prefs.currentLanguage = tag
        updateShift()
        logic.refresh()
    }

    // ---- Strip and panels ----------------------------------------------------------------------------------------

    private val strip = object : SuggestionStrip.Listener {
        override fun onPick(item: StripItem) {
            root?.let { feedback.press(it.strip, 0) }
            when (item.kind) {
                StripItem.Kind.EMOJI -> logic.pickEmoji(item.text)
                else -> logic.pick(item.text, item.kind == StripItem.Kind.LITERAL)
            }
            shiftByUser = false
            updateShift()
        }

        override fun onHold(item: StripItem) {
            if (item.kind != StripItem.Kind.WORD) return
            root?.strip?.confirm(getString(R.string.suggestion_remove, item.text), getString(R.string.suggestion_remove_action), { logic.refresh() }) {
                host.block(item.text) { logic.refresh() }
            }
        }

        override fun onToolsToggle() {
            val view = root ?: return
            if (view.panelOpen) { closePanels(); logic.refresh(); return }
            val active = buildSet {
                if (prefs.mode == "left" || prefs.mode == "right") add("one_handed")
                if (prefs.mode == "floating") add("floating")
                if (prefs.incognito) add("incognito")
                if (prefs.numberRow) add("number_row")
            }
            view.openPanel(ToolGrid(this@SafeBoardService, theme, active, ::onTool))
            view.strip.toolsOpen = true
            view.strip.refreshButtons()
            view.strip.showTools()
        }

        override fun onTool(id: String) {
            val view = root ?: return
            closePanels()
            when (id) {
                "clipboard" -> openClipboard()
                "edit" -> { logic.release(); view.openPanel(EditPanel(this@SafeBoardService, theme, edit), coverStrip = true) }
                "theme" -> openSettings("theme")
                "settings" -> openSettings(null)
                "one_handed" -> prefs.mode = if (prefs.mode == "left" || prefs.mode == "right") "normal" else "right"
                "floating" -> prefs.mode = if (prefs.mode == "floating") "normal" else "floating"
                "resize" -> startResize()
                "emoji" -> openEmoji()
                "incognito" -> { prefs.incognito = !prefs.incognito; private = prefs.incognito || info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0; applySettings() }
                "undo" -> { logic.release(); currentInputConnection?.performContextMenuAction(android.R.id.undo) }
                "redo" -> { logic.release(); currentInputConnection?.performContextMenuAction(android.R.id.redo) }
                "number_row" -> prefs.numberRow = !prefs.numberRow
                "language" -> openLanguages()
            }
            if (!view.panelOpen) idleStrip()
        }

        override fun onVoice() = startVoice()
    }

    private fun closePanels() {
        val view = root ?: return
        voice.stop()
        voicePanel = null
        if (emojiQuery != null) {
            emojiQuery = null
            searchBar = null
            view.showHeader(null)
            render()
        }
        if (resizing != null) endResize(true)
        view.closePanel()
        if (view.strip.toolsOpen) { view.strip.toolsOpen = false; view.strip.refreshButtons() }
    }

    private fun openSettings(screen: String?) {
        requestHideSelf(0)
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("screen", screen))
    }

    private fun openLanguages() {
        val view = root ?: return
        val list = prefs.languages.map { Languages[it] }
        view.openPanel(
            LanguagePicker(this, theme, list, language.tag, { closePanels(); useLanguage(it) }, { openSettings("languages") }, { closePanels(); showPicker() }), coverStrip = true,
        )
    }

    private fun showPicker() = getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    private fun openClipboard() {
        val view = root ?: return
        view.openPanel(ClipboardPanel(this, theme, prefs, clipboard, { logic.insertText(it) }, { closePanels(); idleStrip() }), coverStrip = true)
    }

    private fun openEmoji() {
        val view = root ?: return
        closePanels()
        view.openPanel(EmojiPanel(this, prefs, theme, emoji), coverStrip = true)
    }

    private val emoji = object : EmojiPanel.Listener {
        override fun onEmoji(text: String) {
            root?.let { feedback.press(it, 0) }
            logic.insertText(text)
        }

        override fun onEmojiSearch() {
            val view = root ?: return
            closePanels()
            logic.release()
            host.cancel()
            emojiQuery = StringBuilder()
            page = Page.LETTERS
            shift = ShiftState.OFF
            val bar = EmojiSearchBar(this@SafeBoardService, theme, { e ->
                prefs.recentEmoji = listOf(e) + prefs.recentEmoji.filter { it != e }
                logic.insertText(e)
                host.cancel()
            }, { closePanels(); openEmoji() })
            searchBar = bar
            view.showHeader(bar)
            render()
            showSearch()
        }

        override fun onEmojiClose() { closePanels(); logic.refresh(); updateShift() }
        override fun onEmojiDelete() {
            root?.let { feedback.press(it, Code.DELETE) }
            logic.backspace()
        }
    }

    private fun showSearch() {
        val q = emojiQuery?.toString() ?: return
        val found = if (q.isBlank()) prefs.recentEmoji.ifEmpty { listOf("😂", "❤️", "😍", "🙏", "👍", "😭", "🔥", "🎉", "😊", "🥰") } else EmojiData.search(this, q, emojiWords)
        searchBar?.show(q, found)
    }

    private val edit = object : EditPanel.Listener {
        override fun onEdit(action: EditPanel.Action, selecting: Boolean) {
            val ic = currentInputConnection ?: return
            root?.let { feedback.tick(it) }
            val e = ConnectionEditor({ currentInputConnection }, info)
            val meta = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
            when (action) {
                EditPanel.Action.LEFT -> e.sendKey(KeyEvent.KEYCODE_DPAD_LEFT, meta)
                EditPanel.Action.RIGHT -> e.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT, meta)
                EditPanel.Action.UP -> e.sendKey(KeyEvent.KEYCODE_DPAD_UP, meta)
                EditPanel.Action.DOWN -> e.sendKey(KeyEvent.KEYCODE_DPAD_DOWN, meta)
                EditPanel.Action.HOME -> e.sendKey(KeyEvent.KEYCODE_MOVE_HOME, meta)
                EditPanel.Action.END -> e.sendKey(KeyEvent.KEYCODE_MOVE_END, meta)
                EditPanel.Action.DELETE -> e.sendKey(KeyEvent.KEYCODE_DEL)
                EditPanel.Action.SELECT_ALL -> ic.performContextMenuAction(android.R.id.selectAll)
                EditPanel.Action.COPY -> ic.performContextMenuAction(android.R.id.copy)
                EditPanel.Action.CUT -> ic.performContextMenuAction(android.R.id.cut)
                EditPanel.Action.PASTE -> ic.performContextMenuAction(android.R.id.paste)
            }
        }

        override fun onEditClose() { closePanels(); logic.refresh() }
    }

    // ---- Size and position ----------------------------------------------------------------------------------------

    /** Height in percent and bottom gap in dp while the user is resizing. */
    private var resizing: Pair<Int, Int>? = null

    private fun startResize() {
        if (prefs.mode == "floating") prefs.mode = "normal"
        resizing = prefs.heightPercent to prefs.bottomPadding
        root?.startResize(prefs.heightPercent, prefs.bottomPadding)
    }

    private fun endResize(keep: Boolean) {
        val (height, bottom) = resizing ?: return
        resizing = null
        root?.stopResize()
        if (keep) { prefs.heightPercent = height; prefs.bottomPadding = bottom }
        render()
    }

    private val frame = object : InputRoot.Listener {
        override fun onModeSide(left: Boolean) { prefs.mode = if (left) "left" else "right" }
        override fun onModeNormal() { prefs.mode = "normal" }
        override fun onFloatMoved(x: Int, y: Int) { prefs.floatX = x; prefs.floatY = y }
        override fun onFloatDocked() { prefs.floatY = -1; prefs.mode = "normal" }
        override fun onHeight(percent: Int, bottom: Int) { resizing = percent to bottom; render() }
        override fun onHeightReset() {
            resizing = 100 to 0
            render()
            root?.startResize(100, 0)
        }

        override fun onResizeDone() { endResize(true); idleStrip() }
    }

    // ---- Voice ----------------------------------------------------------------------------------------------------

    private fun startVoice() {
        if (!voice.available) {
            if (!switchToVoiceKeyboard()) Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        if (!voice.permitted) {
            startActivity(Intent(this, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val view = root ?: return
        closePanels()
        logic.release()
        val panel = VoicePanel(this, theme, { if (voice.active) voice.finish() else listen() }, { closePanels(); idleStrip() })
        voicePanel = panel
        view.openPanel(panel, coverStrip = true)
        listen()
    }

    private fun listen() {
        voicePanel?.show(getString(R.string.voice_listening), true)
        voice.start(when (language.tag) { "ur_Latn" -> "ur-PK"; "pt" -> "pt-BR"; "tl" -> "fil-PH"; "en" -> java.util.Locale.getDefault().takeIf { it.language == "en" }?.toLanguageTag() ?: "en-US"; else -> language.tag })
    }

    /** Hands over to an installed voice keyboard, if there is one. */
    private fun switchToVoiceKeyboard(): Boolean {
        val manager = getSystemService(InputMethodManager::class.java)
        for (method in manager.enabledInputMethodList) {
            if (method.packageName == packageName) continue
            for (subtype in manager.getEnabledInputMethodSubtypeList(method, true)) {
                if (subtype.mode == "voice") {
                    if (Build.VERSION.SDK_INT >= 28) switchInputMethod(method.id, subtype) else switchInputMethod(method.id)
                    return true
                }
            }
        }
        return false
    }

    private val voiceListener = object : VoiceInput.Listener {
        override fun onVoicePartial(text: String) { voicePanel?.show(text, true) }
        override fun onVoiceLevel(level: Float) { voicePanel?.level(level) }
        override fun onVoiceError(message: String) { voicePanel?.show(message, false) }
        override fun onVoiceFinal(text: String) {
            val before = currentInputConnection?.getTextBeforeCursor(1, 0)?.lastOrNull()
            val spaced = if (before != null && !before.isWhitespace()) " $text" else text
            logic.insertText(if (logic.wantsCapital()) spaced.replaceFirstChar { it.titlecase() } else spaced)
            closePanels()
        }
    }

    // ---- Autofill suggestions in the strip ----------------------------------------------------------------------------

    @RequiresApi(30)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        val view = root ?: return null
        val versions = UiVersions.newStylesBuilder()
        @SuppressLint("RestrictedApi")
        val style = InlineSuggestionUi.newStyleBuilder().build()
        versions.addStyle(style)
        val height = view.stripHeight
        val spec = InlinePresentationSpec.Builder(Size(height, height * 3 / 4), Size(resources.displayMetrics.widthPixels * 2 / 3, height)).setStyle(versions.build()).build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(6).build()
    }

    @RequiresApi(30)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val view = root ?: return false
        val list = response.inlineSuggestions
        if (list.isEmpty()) {
            if (view.strip.showsInline) { view.strip.showTools(); idleStrip() }
            return false
        }
        val size = Size(ViewGroup.LayoutParams.WRAP_CONTENT, view.stripHeight)
        val views = arrayOfNulls<View>(list.size)
        var waiting = list.size
        list.forEachIndexed { i, s ->
            s.inflate(this, size, mainExecutor) { v ->
                views[i] = v
                if (--waiting == 0) root?.strip?.showInline(views.filterNotNull())
            }
        }
        return true
    }
}

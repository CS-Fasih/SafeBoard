package io.github.csfasih.safeboard.ime

import android.view.KeyEvent
import io.github.csfasih.safeboard.engine.GlidePath
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.engine.SuggestEngine
import io.github.csfasih.safeboard.engine.Suggestions
import io.github.csfasih.safeboard.engine.Tokenizer

/** Settings and field properties that steer [InputLogic]. */
data class InputRules(
    val suggest: Boolean = true,
    val autocorrect: Boolean = true,
    val learn: Boolean = true,
    val autoSpace: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val undoOnBackspace: Boolean = true,
    val fullStop: String = ".",
    /** Characters like `،` that attach to the previous word. */
    val attaching: String = ".,!?;:)]}…،؟؛۔।'\"",
)

/**
 * Turns key presses into text: keeps track of the word being typed, applies corrections when a word
 * ends, inserts and removes automatic spaces, and undoes corrections on backspace.
 *
 * Runs on the main thread.
 */
class InputLogic(private val suggester: Suggester, private val clock: () -> Long = System::currentTimeMillis) {
    var editor: Editor? = null
    var rules = InputRules()

    private val word = StringBuilder()
    private val presses = ArrayList<Press>()
    private var latest: Suggestions? = null

    /** The word on screen came from a swipe and is replaced or deleted as a whole. */
    private var glided = false
    private var glideAlternatives: List<String> = emptyList()

    /** The last space was added by us and yields to punctuation. */
    private var automaticSpace = false
    private var lastSpaceAt = 0L
    private var correction: Correction? = null

    /** Words the user has restored after a correction; they are left alone from then on. */
    private val respected = HashSet<String>()

    /** Expected selection, to tell our own edits from the user moving the cursor. */
    private var expected = -1

    private class Correction(val typed: String, val presses: List<Press>, val replacement: String, val separator: String, val textBefore: String)

    val composingText: String get() = word.toString()
    val isComposing: Boolean get() = word.isNotEmpty()

    // ---- Life cycle -----------------------------------------------------------------------------

    fun start(newEditor: Editor, rules: InputRules, selection: Int) {
        editor = newEditor
        this.rules = rules
        reset()
        expected = selection
        respected.clear()
        refresh()
    }

    fun stop() {
        if (word.isNotEmpty()) {
            editor?.finishComposing()
        }
        reset()
        editor = null
    }

    private fun reset() {
        word.setLength(0)
        presses.clear()
        latest = null
        glided = false
        glideAlternatives = emptyList()
        automaticSpace = false
        correction = null
    }

    /** Called when the text field reports a new cursor position. */
    fun onSelectionChanged(oldStart: Int, start: Int, end: Int, composeStart: Int, composeEnd: Int): Boolean {
        val ours = start == end && (start == expected || expected >= 0 && (start - oldStart).toLong() * (expected - start) > 0)
        if (ours) return false
        expected = if (start == end) start else -1
        if (word.isNotEmpty() && start == end && composeEnd >= 0 && start == composeEnd) return false
        if (word.isNotEmpty()) {
            editor?.finishComposing()
        }
        reset()
        refresh()
        return true
    }

    /** Asks for suggestions that fit the current state. */
    fun refresh() {
        val e = editor ?: return
        if (!rules.suggest) return
        if (word.isNotEmpty()) {
            if (!glided) suggester.requestSuggestions(before(word.length), presses.toList(), word.toString())
            return
        }
        val before = e.before(CONTEXT).toString()
        val at = wordAtCursor(before)
        if (at != null) suggester.requestSuggestions(before.dropLast(at.beforeLength), at.text.map { Press(it) }, at.text)
        else suggester.requestPredictions(before)
    }

    /** Text before the cursor without the last [drop] characters. */
    private fun before(drop: Int = 0): String = editor?.before(CONTEXT + drop)?.toString()?.dropLast(drop).orEmpty()

    class WordAt(val text: String, val beforeLength: Int, val afterLength: Int)

    /** The complete word the cursor touches, if nothing is being typed. */
    private fun wordAtCursor(before: String): WordAt? {
        val e = editor ?: return null
        val left = before.takeLastWhile { isWordPart(it) }
        val right = e.after(48).toString().takeWhile { isWordPart(it) }
        val text = (left + right).trim { Tokenizer.isApostrophe(it) }
        if (left.isEmpty() || text.isEmpty() || left.length > 40 || right.length > 40) return null
        return WordAt(left + right, left.length, right.length)
    }

    // ---- Results ----------------------------------------------------------------------------------

    fun onSuggestions(result: Suggestions) {
        if (word.isEmpty() || result.typed == word.toString()) latest = result
    }

    // ---- Typing -----------------------------------------------------------------------------------

    fun type(text: String, press: Press?) {
        val e = editor ?: return
        val single = text.length == 1
        if (single && isWordChar(text[0]) || single && Tokenizer.isApostrophe(text[0]) && word.isNotEmpty()) {
            typeLetter(e, text[0], press)
        } else if (!single && text.all { isWordChar(it) }) {
            for (c in text) typeLetter(e, c, null)
        } else {
            typeSeparator(e, text)
        }
    }

    private fun typeLetter(e: Editor, c: Char, press: Press?) {
        e.beginBatch()
        correction = null
        if (glided) {
            commitWord(e, "", learn = true)
            if (rules.autoSpace) insert(e, " ")
        }
        if (!rules.suggest) {
            insert(e, c.toString())
            e.endBatch()
            return
        }
        if (word.isEmpty()) {
            if (c.isLetter() || isWordChar(c)) resumeWord(e)
        }
        word.append(c)
        presses.add(press?.copy(char = c) ?: Press(c))
        compose(e, word.toString(), word.length - 1)
        automaticSpace = false
        e.endBatch()
        refresh()
    }

    /** Continues an existing word when typing right after it. */
    private fun resumeWord(e: Editor) {
        val before = e.before(CONTEXT).toString()
        val left = before.takeLastWhile { isWordPart(it) }
        if (left.isEmpty() || left.length > 40 || expected < left.length || e.after(1).firstOrNull()?.let(::isWordPart) == true) return
        e.composeRegion(expected - left.length, expected)
        word.append(left)
        left.mapTo(presses) { Press(it) }
    }

    private fun compose(e: Editor, text: String, previousLength: Int) {
        e.setComposing(text)
        if (expected >= 0) expected += text.length - previousLength
    }

    private fun insert(e: Editor, text: String) {
        e.commit(text)
        if (expected >= 0) expected += text.length
    }

    private fun typeSeparator(e: Editor, text: String) {
        e.beginBatch()
        val hadWord = word.isNotEmpty()
        val attaches = text.length == 1 && text[0] in rules.attaching && text != "'" && text != "\""
        if (hadWord) {
            finishWord(e, text)
        } else if (attaches && automaticSpace && e.before(1).toString() == " ") {
            // "word |" + "." becomes "word. |"
            e.delete(1, 0)
            if (expected >= 0) expected--
            insert(e, "$text ")
            automaticSpace = true
            e.endBatch()
            refresh()
            return
        }
        if (text == " ") {
            space(e, hadWord)
        } else {
            insert(e, text)
            automaticSpace = false
        }
        e.endBatch()
        refresh()
    }

    private fun space(e: Editor, hadWord: Boolean) {
        val now = clock()
        if (!hadWord && rules.doubleSpacePeriod && now - lastSpaceAt < DOUBLE_SPACE_MS && !automaticSpace) {
            val before = e.before(2).toString()
            if (before.length == 2 && before[1] == ' ' && (before[0].isLetterOrDigit() || isWordChar(before[0]) || before[0] in ")'\"")) {
                e.delete(1, 0)
                if (expected >= 0) expected--
                insert(e, rules.fullStop + " ")
                correction = null
                lastSpaceAt = 0
                return
            }
        }
        lastSpaceAt = now
        insert(e, " ")
        automaticSpace = false
    }

    /** Ends the current word before [separator], correcting it if the engine is confident. */
    private fun finishWord(e: Editor, separator: String) {
        val typed = word.toString()
        if (glided) {
            commitWord(e, "", learn = true)
            return
        }
        val textBefore = before(word.length)
        val current = if (typed in respected) null else {
            latest?.takeIf { it.typed == typed } ?: suggester.awaitSuggestions(textBefore, presses.toList(), typed)
        }
        val replacement = current?.autocorrect?.text
        val known = presses.toList()
        // A likely mistake that stays, because corrections are off or came too late, is not worth learning yet.
        val sure = replacement != null || typed in respected || current?.typedKnown == true || current?.doubtful == false
        commitWord(e, replacement ?: typed, learn = true, weight = if (sure) 1f else 0.3f)
        correction = if (replacement != null && replacement != typed && rules.undoOnBackspace) Correction(typed, known, replacement, separator, textBefore) else null
    }

    /** Replaces the composing word by [text] (or keeps it when empty) and starts a new one. */
    private fun commitWord(e: Editor, text: String, learn: Boolean, weight: Float = 1f) {
        val final = text.ifEmpty { word.toString() }
        val textBefore = before(word.length)
        e.commit(final)
        if (expected >= 0) expected += final.length - word.length
        if (learn && rules.learn) suggester.learn(textBefore, final, weight)
        clearWord()
    }

    private fun clearWord() {
        word.setLength(0)
        presses.clear()
        glided = false
        glideAlternatives = emptyList()
        latest = null
    }

    // ---- Suggestions ------------------------------------------------------------------------------

    /**
     * Uses [text] from the suggestion strip.
     * @param literal the user insists on what they typed
     */
    fun pick(text: String, literal: Boolean = false) {
        val e = editor ?: return
        e.beginBatch()
        correction = null
        if (word.isEmpty()) {
            val before = e.before(CONTEXT).toString()
            val at = wordAtCursor(before)
            if (at != null && expected >= at.beforeLength) {
                val textBefore = before.dropLast(at.beforeLength)
                e.composeRegion(expected - at.beforeLength, expected + at.afterLength)
                e.commit(text)
                expected += text.length - at.beforeLength
                if (rules.learn) suggester.learn(textBefore, text, if (literal) 2f else 1f)
                if (at.afterLength == 0 && rules.autoSpace && e.after(1).isEmpty()) {
                    insert(e, " ")
                    automaticSpace = true
                }
                e.endBatch()
                refresh()
                return
            }
            if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in OPENING) insert(e, " ")
            val textBefore = before()
            insert(e, text)
            if (rules.learn) suggester.learn(textBefore, text, 1f)
        } else {
            if (literal) respected.add(text)
            commitWord(e, text, learn = true, weight = if (literal) 2f else 1f)
        }
        if (rules.autoSpace) {
            if (e.after(1).firstOrNull() != ' ') insert(e, " ") else { e.select(expected + 1, expected + 1); expected++ }
            automaticSpace = true
        }
        e.endBatch()
        refresh()
    }

    /** Inserts text that is not a word: emoji, clipboard content, voice results. */
    fun insertText(text: String, endsWord: Boolean = true) {
        val e = editor ?: return
        e.beginBatch()
        correction = null
        if (word.isNotEmpty() && endsWord) commitWord(e, "", learn = true)
        insert(e, text)
        automaticSpace = false
        e.endBatch()
        refresh()
    }

    /** Picks an emoji suggestion: it follows the word instead of replacing it. */
    fun pickEmoji(emoji: String) {
        val e = editor ?: return
        e.beginBatch()
        correction = null
        if (word.isNotEmpty()) {
            commitWord(e, "", learn = true)
            insert(e, " ")
        }
        insert(e, emoji)
        if (rules.autoSpace) { insert(e, " "); automaticSpace = true }
        e.endBatch()
        refresh()
    }

    // ---- Gliding -----------------------------------------------------------------------------------

    /** Text the engine should use as context for a swipe that starts now. */
    fun glide(path: GlidePath) {
        val context = if (word.isEmpty()) before() else before() + " "
        suggester.requestGlide(context, path)
    }

    fun onGlideResult(words: List<String>, capitalise: Boolean, upper: Boolean) {
        val e = editor ?: return
        if (words.isEmpty()) return
        val shaped = words.map { w -> if (upper) w.uppercase() else if (capitalise) SuggestEngine.capitalise(w) else w }.distinct()
        e.beginBatch()
        correction = null
        if (word.isNotEmpty()) {
            finishWord(e, " ")
            insert(e, " ")
        } else {
            val previous = e.before(1).lastOrNull()
            if (previous != null && !previous.isWhitespace() && previous !in OPENING && rules.autoSpace) insert(e, " ")
        }
        word.append(shaped[0])
        shaped[0].mapTo(presses) { Press(it) }
        glided = true
        glideAlternatives = shaped
        compose(e, word.toString(), 0)
        automaticSpace = false
        correction = null
        e.endBatch()
    }

    val currentGlide: List<String> get() = if (glided) glideAlternatives else emptyList()

    // ---- Deleting ---------------------------------------------------------------------------------

    fun backspace() {
        val e = editor ?: return
        val undo = correction
        correction = null
        automaticSpace = false
        e.beginBatch()
        when {
            glided -> {
                compose(e, "", word.length)
                clearWord()
            }
            word.isNotEmpty() -> {
                val step = lastCharacterLength(word)
                val old = word.length
                word.setLength(old - step)
                repeat(step) { if (presses.isNotEmpty()) presses.removeAt(presses.size - 1) }
                compose(e, word.toString(), old)
                latest = null
            }
            undo != null && e.before(undo.replacement.length + undo.separator.length).toString() == undo.replacement + undo.separator -> restore(e, undo)
            else -> deleteBefore(e)
        }
        e.endBatch()
        refresh()
    }

    private fun restore(e: Editor, undo: Correction) {
        val length = undo.replacement.length + undo.separator.length
        e.delete(length, 0)
        if (expected >= 0) expected -= length
        if (rules.learn) suggester.unlearn(undo.textBefore, undo.replacement)
        respected.add(undo.typed)
        word.append(undo.typed)
        presses.addAll(undo.presses)
        compose(e, undo.typed, 0)
    }

    private fun deleteBefore(e: Editor) {
        val before = e.before(32)
        if (before.isEmpty() || expected < 0) {
            // Selections and editors that do not report their text handle the key themselves.
            e.sendKey(KeyEvent.KEYCODE_DEL)
            if (expected > 0 && before.isNotEmpty()) expected--
            return
        }
        val step = lastCharacterLength(before)
        e.delete(step, 0)
        expected -= step
    }

    /** Deletes back to the start of the previous word. */
    fun deleteWord() {
        val e = editor ?: return
        if (word.isNotEmpty()) {
            compose(e, "", word.length)
            clearWord()
            refresh()
            return
        }
        val n = wordLengthBefore(e.before(96))
        if (n == 0) { backspace(); return }
        e.delete(n, 0)
        if (expected >= 0) expected -= n
        correction = null
        refresh()
    }

    /** How many characters [words] words before the cursor span, for slide-to-delete. */
    fun lengthOfWords(words: Int): Int {
        val text = editor?.before(400) ?: return 0
        var end = text.length
        repeat(words) { end -= wordLengthBefore(text.subSequence(0, end)) }
        return text.length - end
    }

    private fun wordLengthBefore(text: CharSequence): Int {
        var i = text.length
        while (i > 0 && text[i - 1].isWhitespace()) i--
        val letters = i > 0 && isWordPart(text[i - 1])
        while (i > 0 && !text[i - 1].isWhitespace() && isWordPart(text[i - 1]) == letters) i--
        return text.length - i
    }

    /** Ends composing without correction, e.g. before the cursor is moved by us. */
    fun release() {
        val e = editor ?: return
        if (word.isNotEmpty()) {
            e.finishComposing()
            if (rules.learn && latest?.typedKnown == true) suggester.learn(before(word.length), word.toString(), 1f)
            clearWord()
        }
        correction = null
        automaticSpace = false
    }

    fun enter(action: Int?) {
        val e = editor ?: return
        if (action != null) {
            if (word.isNotEmpty()) { e.beginBatch(); finishWord(e, ""); e.endBatch() }
            correction = null
            e.performAction(action)
        } else {
            typeSeparator(e, "\n")
        }
    }

    /** Whether the next letter should be a capital. */
    fun wantsCapital(): Boolean = word.isEmpty() && editor?.capsMode() == true

    /** Changes the case of the current word, as the shift key does after a swipe. */
    fun recase(): Boolean {
        val e = editor ?: return false
        if (!glided || word.isEmpty()) return false
        val text = word.toString()
        val next = when {
            text == text.lowercase() -> text.replaceFirstChar { it.titlecase() }
            text != text.uppercase() -> text.uppercase()
            else -> text.lowercase()
        }
        val old = word.length
        word.setLength(0)
        word.append(next)
        compose(e, next, old)
        return true
    }

    companion object {
        private const val CONTEXT = 64
        private const val DOUBLE_SPACE_MS = 1100L
        private const val OPENING = "([{\"'“‘«¿¡@#/-_"

        private fun isWordChar(c: Char) = Tokenizer.isWordChar(c)
        private fun isWordPart(c: Char) = Tokenizer.isWordChar(c) || Tokenizer.isApostrophe(c)

        /** Length of the last user-perceived character, so that emoji are deleted as a whole. */
        fun lastCharacterLength(text: CharSequence): Int {
            if (text.isEmpty()) return 0
            val last = text[text.length - 1]
            if (last.code < 0x300) return 1
            // Vowel signs and other marks of Indic and Arabic scripts are deleted one at a time.
            if (Character.getType(last).toByte().let { it == Character.NON_SPACING_MARK || it == Character.COMBINING_SPACING_MARK } && last.code !in 0xFE00..0xFE0F && last.code != 0x20E3) return 1
            val it = java.text.BreakIterator.getCharacterInstance()
            it.setText(text.toString())
            val end = it.last()
            val start = it.previous()
            return if (start == java.text.BreakIterator.DONE) 1 else end - start
        }
    }
}

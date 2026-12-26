package io.github.csfasih.safeboard

import io.github.csfasih.safeboard.engine.GlidePath
import io.github.csfasih.safeboard.engine.KeyGeometry
import io.github.csfasih.safeboard.engine.LanguagePack
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.engine.SuggestEngine
import io.github.csfasih.safeboard.engine.Suggestions
import io.github.csfasih.safeboard.engine.UserHistory
import io.github.csfasih.safeboard.ime.Editor
import io.github.csfasih.safeboard.ime.InputLogic
import io.github.csfasih.safeboard.ime.InputRules
import io.github.csfasih.safeboard.ime.Suggester
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/** A text field that behaves like Android's EditText, including its composing region. */
class FakeEditor : Editor {
    val text = StringBuilder()
    var start = 0
    var end = 0
    var composeStart = -1
    var composeEnd = -1
    val actions = ArrayList<Int>()

    override fun before(count: Int) = text.substring(maxOf(0, start - count), start)
    override fun after(count: Int) = text.substring(end, minOf(text.length, end + count))

    private fun replace(with: CharSequence): Int {
        val from = if (composeStart >= 0) composeStart else start
        val to = if (composeStart >= 0) composeEnd else end
        text.replace(from, to, with.toString())
        start = from + with.length
        end = start
        return from
    }

    override fun setComposing(text: CharSequence) {
        val from = replace(text)
        if (text.isEmpty()) finishComposing() else { composeStart = from; composeEnd = from + text.length }
    }

    override fun finishComposing() { composeStart = -1; composeEnd = -1 }
    override fun composeRegion(start: Int, end: Int) { composeStart = start; composeEnd = end }
    override fun commit(text: CharSequence) { replace(text); finishComposing() }
    override fun delete(before: Int, after: Int) {
        text.delete(end, minOf(text.length, end + after))
        val from = maxOf(0, start - before)
        text.delete(from, start)
        start = from; end = from
    }

    override fun select(start: Int, end: Int) { this.start = start; this.end = end }
    override fun sendKey(code: Int, meta: Int) {
        if (code == 67) if (start != end) { text.delete(start, end); end = start } else if (start > 0) delete(1, 0)
    }

    override fun performAction(action: Int) { actions.add(action) }
    override fun capsMode() = before(200).let { b -> b.isBlank() || b.trimEnd(' ').lastOrNull() in listOf('.', '!', '?', '\n') && b.last().isWhitespace() }
    override fun beginBatch() = Unit
    override fun endBatch() = Unit
}

/** Runs [InputLogic] with the real engine and dictionaries, but synchronously. */
class TypingRig(vararg languages: String, rules: InputRules = InputRules()) {
    val editor = FakeEditor()
    val engine = SuggestEngine(UserHistory()).also { e -> e.setLanguages(languages.ifEmpty { arrayOf("en") }.map(::pack)); e.geometry = KeyGeometry.QWERTY }
    var now = 0L
    var strip: Suggestions = Suggestions.EMPTY
    var predictions: List<String> = emptyList()
    var options = io.github.csfasih.safeboard.engine.SuggestOptions()

    val logic: InputLogic = InputLogic(object : Suggester {
        override fun requestSuggestions(textBefore: String, presses: List<Press>, word: String) {
            strip = engine.suggest(engine.contextOf(textBefore), presses, word, options)
            logic.onSuggestions(strip)
        }

        override fun requestPredictions(textBefore: String) { predictions = engine.predict(engine.contextOf(textBefore)).map { it.text } }
        override fun requestGlide(textBefore: String, path: GlidePath) = logic.onGlideResult(engine.glide(engine.contextOf(textBefore), path).map { it.text }, false, false)
        override fun awaitSuggestions(textBefore: String, presses: List<Press>, word: String) = engine.suggest(engine.contextOf(textBefore), presses, word, options)
        override fun learn(textBefore: String, word: String, weight: Float) = engine.learn(engine.contextOf(textBefore), word, weight)
        override fun unlearn(textBefore: String, word: String) = engine.unlearn(engine.contextOf(textBefore), word)
    }) { now }

    init { logic.start(editor, rules, 0) }

    val text: String get() = editor.text.toString()

    /** Types [keys]; `<` is backspace. Every change is reported back like Android does. */
    fun type(keys: String, rushed: Boolean = false): TypingRig {
        for (c in keys) {
            now += if (rushed) 100 else 2000
            val old = editor.start
            if (c == '<') logic.backspace() else logic.type(c.toString(), Press(c))
            report(old)
        }
        return this
    }

    fun report(old: Int) = logic.onSelectionChanged(old, editor.start, editor.end, editor.composeStart, editor.composeEnd)

    fun tap(position: Int) {
        val old = editor.start
        editor.select(position, position)
        report(old)
    }

    fun glide(word: String) {
        val points = word.map { KeyGeometry.QWERTY.keyFor(it)!! }
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        for (i in 0 until points.size - 1) for (s in 0..9) {
            xs.add(points[i].x + (points[i + 1].x - points[i].x) * s / 10f)
            ys.add(points[i].y + (points[i + 1].y - points[i].y) * s / 10f)
        }
        xs.add(points.last().x); ys.add(points.last().y)
        val old = editor.start
        logic.glide(GlidePath(xs.toFloatArray(), ys.toFloatArray()))
        report(old)
    }

    fun pick(word: String, literal: Boolean = false) {
        val old = editor.start
        logic.pick(word, literal)
        report(old)
    }

    companion object {
        private val packs = HashMap<String, LanguagePack>()
        fun pack(tag: String): LanguagePack = packs.getOrPut(tag) {
            val file = File("src/main/assets/lang/$tag.sbd")
            RandomAccessFile(file, "r").use { LanguagePack.open(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())) }
        }
    }
}

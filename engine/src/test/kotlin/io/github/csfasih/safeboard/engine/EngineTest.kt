package io.github.csfasih.safeboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.ln

class EngineTest {
    private val words = listOf("the", "you", "are", "how", "London", "don't", "thank", "über", "helicopter", "badword")

    /** Ten words, a few bigrams and one trigram, written to bytes and read back. */
    private val pack: LanguagePack = run {
        fun next(vararg pairs: Pair<Int, Double>) = LanguagePack.Successors(
            pairs.map { it.first }.toIntArray(), pairs.map { ln(it.second).toFloat() }.toFloatArray(), ln(0.4).toFloat(),
        )
        val bigrams = arrayOfNulls<LanguagePack.Successors>(words.size + 1)
        bigrams[3] = next(0 to 0.2, 2 to 0.4)
        bigrams[2] = next(1 to 0.5)
        bigrams[words.size] = next(3 to 0.3)
        val source = LanguagePack.Source(
            "test", false, words, FloatArray(words.size) { ln(0.3 / (it + 1)).toFloat() }, BooleanArray(words.size) { words[it] == "badword" },
            bigrams, mapOf(LanguagePack.trigramKey(3, 2) to next(0 to 0.05, 1 to 0.9)), mapOf("teh" to "the"),
        )
        val out = ByteArrayOutputStream()
        LanguagePack.write(source, out)
        LanguagePack.open(ByteBuffer.wrap(out.toByteArray()))
    }

    private fun engine() = SuggestEngine(UserHistory()).also { it.setLanguages(listOf(pack)) }
    private fun SuggestEngine.type(text: String, before: String = "") = suggest(contextOf(before), text.map { Press(it) }, text)

    @Test fun packSurvivesRoundTrip() {
        assertEquals(words.size, pack.size)
        words.forEachIndexed { i, w -> assertEquals(w, pack.word(i)); assertEquals(i, pack.idOf(w)) }
        assertEquals(4, pack.idOf("london"))
        assertEquals(-1, pack.idOf("paris"))
        assertEquals(ln(0.3).toFloat(), pack.unigramLogProb(0), Quant.STEP)
        assertTrue(pack.isOffensive(9))
        assertEquals("the", pack.knownCorrection("Teh"))
    }

    @Test fun contextUsesTrigramsThenBigrams() {
        val lexicon = PackLexicon(pack, null)
        lexicon.setContext(Tokenizer.context("how are ", false))
        assertEquals(ln(0.9).toFloat(), lexicon.logProb(1), Quant.STEP)
        lexicon.setContext(Tokenizer.context("helicopter are ", false))
        assertEquals(ln(0.5).toFloat(), lexicon.logProb(1), Quant.STEP)
        assertTrue("backs off below the plain frequency", lexicon.logProb(0) < pack.unigramLogProb(0))
    }

    @Test fun lookaheadNeverUnderestimates() {
        val lexicon = PackLexicon(pack, null)
        lexicon.setContext(Tokenizer.context("how are ", false))
        for (id in 0 until pack.size) {
            var node = pack.nodeOfWord[id]
            while (node >= 0) {
                assertTrue(lexicon.lookahead(node) >= lexicon.logProb(id) - 1e-4)
                node = pack.trie.parent[node]
            }
        }
    }

    @Test fun predictsAndCorrects() {
        val e = engine()
        assertEquals("you", e.predict(e.contextOf("how are ")).first().text)
        assertEquals("the", e.type("teh").autocorrect?.text)
        assertEquals("London", e.type("lomdon").autocorrect?.text)
        assertEquals("don't", e.type("dont").autocorrect?.text)
        assertEquals("thank you", e.type("thankyou").autocorrect?.text)
        assertTrue(e.type("heli").items.any { it.text == "helicopter" })
        assertNull("a valid word stays", e.type("how").autocorrect)
    }

    @Test fun deliberateAccentsAreRespected() {
        assertNull(engine().type("thé").autocorrect)
        assertEquals("über", engine().type("ubet").autocorrect?.text)
        assertEquals("über", engine().type("übet").autocorrect?.text)
    }

    @Test fun capitalsCarryOver() {
        assertEquals("THE", SuggestEngine.matchCase("TEH", "the"))
        assertEquals("The", SuggestEngine.matchCase("Teh", "the"))
        assertEquals("iPhone", SuggestEngine.matchCase("Iphone", "iPhone"))
    }

    @Test fun offensiveWordsAreNotSuggested() {
        val e = engine()
        assertTrue(e.type("badwor").items.none { it.text == "badword" })
        assertTrue(e.isKnown("badword"))
    }

    @Test fun shortcutsExpand() {
        val e = engine()
        e.setPersonalDictionary(listOf("Zorb"), mapOf("omw" to "on my way"))
        assertEquals("on my way", e.type("omw").autocorrect?.text)
        assertTrue(e.isKnown("zorb"))
    }

    @Test fun blockedWordsDisappear() {
        val e = engine()
        e.history.block("you")
        assertTrue(e.predict(e.contextOf("how are ")).none { it.text == "you" })
    }

    @Test fun historySavesAndLoads() {
        val a = UserHistory()
        val ctx = Context(listOf("hello"), true)
        repeat(3) { a.record(ctx, "Zorb") }
        a.block("nope")
        val out = ByteArrayOutputStream().also(a::save)
        val b = UserHistory().also { it.load(ByteArrayInputStream(out.toByteArray())) }
        assertEquals(3f, b.count("Zorb"))
        assertTrue(b.isBlocked("NOPE"))
        var seen = Float.NaN
        b.blend(ctx) { w, lp -> if (w == "Zorb") seen = lp }
        assertFalse(seen.isNaN())
        b.forget("zorb")
        assertEquals(0f, b.count("Zorb"))
    }

    @Test fun oldHabitsFade() {
        val h = UserHistory()
        h.record(Context.START, "once")
        repeat(20_000) { h.record(Context(listOf("a"), false), "word${it % 50}") }
        assertEquals(0f, h.count("once"))
        assertTrue(h.count("word7") > 10f)
    }

    @Test fun glideFindsTheSwipedWord() {
        val keys = KeyGeometry.QWERTY
        fun path(word: String): GlidePath {
            val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
            for (i in 1 until word.length) for (s in 0..8) {
                val a = keys.keyFor(word[i - 1])!!; val b = keys.keyFor(word[i])!!
                xs.add(a.x + (b.x - a.x) * s / 8f); ys.add(a.y + (b.y - a.y) * s / 8f)
            }
            return GlidePath(xs.toFloatArray(), ys.toFloatArray())
        }
        val e = engine()
        for (w in listOf("the", "you", "are", "how", "thank", "helicopter")) assertEquals(w, e.glide(e.contextOf(""), path(w)).first().text)
        assertTrue(e.glide(e.contextOf(""), GlidePath(floatArrayOf(1f, 1f), floatArrayOf(1f, 1f))).isEmpty())
    }

    @Test fun foldingIgnoresAccentsAndMarks() {
        assertEquals("uber", Folding.fold("Über"))
        assertEquals("strasse", Folding.fold("Straße"))
        assertEquals("dont", Folding.fold("don’t"))
        assertEquals(Folding.fold("محمد"), Folding.fold("مُحَمَّد"))
        assertEquals(Folding.fold("علي"), Folding.fold("علی"))
        assertEquals("й", Folding.fold("Й"))
    }

    @Test fun tokenizerFindsSentences() {
        assertEquals(Context(listOf("how", "are"), true), Tokenizer.context("Fine. how are ", false))
        assertEquals(Context(emptyList(), true), Tokenizer.context("Done! ", false))
        assertEquals(Context(listOf("c'", "est", "l'"), true), Tokenizer.context("c'est l'", true))
        val out = ArrayList<String>()
        Tokenizer.tokenize("It's 5:30, ok?", false, out)
        assertEquals(listOf("It's", Tokenizer.UNKNOWN, "ok", Tokenizer.BOUNDARY), out)
    }

    @Test fun surfaceFormsAreUnderstood() = assertNotNull(engine().type("LONDON").items)
}

package io.github.csfasih.safeboard.tools

import io.github.csfasih.safeboard.engine.Context
import io.github.csfasih.safeboard.engine.Folding
import io.github.csfasih.safeboard.engine.GlidePath
import io.github.csfasih.safeboard.engine.KeyGeometry
import io.github.csfasih.safeboard.engine.LanguagePack
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.engine.SuggestEngine
import io.github.csfasih.safeboard.engine.Tokenizer
import io.github.csfasih.safeboard.engine.Tuning
import io.github.csfasih.safeboard.engine.UserHistory
import java.io.File
import java.util.Random
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.hypot

/**
 * Measures the engine on held-out data:
 *  - `predict`: next-word recall and saved keystrokes
 *  - `type`: simulated thumbs with aiming noise, slips and swapped letters
 *  - `spell`: pairs of misspelling and correction (`wrong->right`)
 *  - `glide`: recorded swipes from the FUTO swipe data set
 *
 * Any field of [Tuning] can be overridden with `--set name=value`.
 */
internal class Evaluation(args: List<String>) {
    private val o = Options(args)
    private val packs = o.all("pack").map { openPack(File(it)) }
    private val threads = o.int("threads", 3)
    private val limit = o.int("limit", 6000)

    private fun engine(): SuggestEngine {
        val t = Tuning()
        for (s in o.all("set") + listOfNotNull(varied)) {
            val (name, value) = s.split('=')
            val f = Tuning::class.java.getDeclaredField(name).also { it.isAccessible = true }
            if (f.type == Int::class.javaPrimitiveType) f.setInt(t, value.toFloat().toInt()) else f.setFloat(t, value.toFloat())
        }
        return SuggestEngine(UserHistory(), t).also { it.setLanguages(packs); it.geometry = geometry }
    }

    private val geometry: KeyGeometry = o.opt("rows")?.let { KeyGeometry.ofRows(*it.split('/').toTypedArray()) } ?: KeyGeometry.QWERTY

    private var varied: String? = null

    /** `--vary name=a,b,c` repeats the tasks once per value. */
    fun run() {
        val variants = o.all("vary").flatMap { v -> v.substringAfter('=').split(',').map { v.substringBefore('=') + "=" + it } }
        for (v in variants.ifEmpty { listOf(null) }) {
            varied = v
            if (v != null) print("%-28s".format(v))
            for (task in o.all("task")) when (task) {
                "predict" -> predict()
                "type" -> type()
                "spell" -> spell()
                "glide" -> glide()
            }
        }
    }

    private class Sample(val context: Context, val word: String)

    private fun samples(): List<Sample> = cachedSamples ?: loadSamples().also { cachedSamples = it }
    private var cachedSamples: List<Sample>? = null
    private var cachedSwipes: List<Swipe>? = null
    private var skipped = 0

    private fun loadSamples(): List<Sample> {
        val out = ArrayList<Sample>()
        val elision = packs[0].elision
        for (file in o.all("text")) {
            val lines = File(file).readLines().shuffled(Random(11))
            val from = out.size
            for (line in lines) {
                val tokens = ArrayList<String>()
                Tokenizer.tokenize(line, elision, tokens)
                var words = ArrayList<String>()
                var start = true
                for (t in tokens) {
                    if (t == Tokenizer.BOUNDARY || t == Tokenizer.UNKNOWN) { words = ArrayList(); start = t == Tokenizer.BOUNDARY; continue }
                    if (Folding.fold(t).isEmpty()) continue
                    out.add(Sample(Context(words.takeLast(3), start && words.size <= 3), t))
                    words = ArrayList(words).also { it.add(t) }
                }
                if (out.size - from > limit) break
            }
        }
        return out
    }

    private fun <S, R> parallel(items: List<S>, work: (SuggestEngine, List<S>) -> R): List<R> {
        val pool = Executors.newFixedThreadPool(threads)
        try {
            return items.chunked(items.size / threads + 1).map { part -> pool.submit(Callable { work(engine(), part) }) }.map { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    private fun percent(a: Number, b: Number) = "%.1f%%".format(100.0 * a.toDouble() / b.toDouble().coerceAtLeast(1.0))

    private fun predict() {
        val data = samples()
        val sums = parallel(data) { e, part ->
            val r = LongArray(6)
            for (s in part) {
                val p = e.predict(s.context)
                val rank = p.indexOfFirst { it.text.equals(s.word, ignoreCase = true) }
                r[0]++
                if (rank == 0) r[1]++
                if (rank in 0..2) r[2]++
                var keys = 0
                val text = s.word
                r[4] += (text.length + 1).toLong()
                if (rank !in 0..2) {
                    keys = text.length
                    for (k in 1..text.length) {
                        val typed = text.substring(0, k)
                        val g = e.suggest(s.context, typed.map { Press(it) }, typed)
                        if (g.items.take(3).any { it.text.equals(text, ignoreCase = true) }) { keys = k; break }
                    }
                }
                r[3] += (keys + 1).toLong()
            }
            r
        }
        val t = LongArray(6) { i -> sums.sumOf { it[i] } }
        println("predict: words=${t[0]} next-word top1=${percent(t[1], t[0])} top3=${percent(t[2], t[0])} keystrokes saved=${percent(t[4] - t[3], t[4])}")
    }

    /** Types [word] with noisy thumbs; returns the presses as registered by the keyboard. */
    private fun press(word: String, r: Random, sigma: Float, slip: Float): List<Press> {
        val out = ArrayList<Press>()
        val chars = StringBuilder()
        for (c in word) for (f in Folding.fold(c)) chars.append(f)
        var i = 0
        while (i < chars.length) {
            if (i + 1 < chars.length && r.nextFloat() < slip) {
                val t = chars[i]; chars[i] = chars[i + 1]; chars[i + 1] = t
            }
            if (chars.length > 3 && r.nextFloat() < slip) { i++; continue }
            val k = geometry.keyFor(chars[i]) ?: run { i++; null }
            if (k == null) continue
            val x = k.x + r.nextGaussian().toFloat() * sigma
            val y = k.y + r.nextGaussian().toFloat() * sigma * 0.8f
            val hit = geometry.keys.filter { it.layer == 0 }.minBy { hypot(it.x - x, (it.y - y) * 1.4f) }
            out.add(Press(hit.char, x, y))
            if (r.nextFloat() < slip * 0.7f) {
                val nx = x + r.nextGaussian().toFloat() * 0.8f
                val n = geometry.keys.filter { it.layer == 0 }.minBy { hypot(it.x - nx, (it.y - y) * 1.4f) }
                out.add(Press(n.char, nx, y))
            }
            i++
        }
        return out
    }

    private fun type() {
        val data = samples()
        val sigma = o.float("sigma", 0.27f)
        val slip = o.float("slip", 0.006f)
        val began = System.nanoTime()
        val examples = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val sums = parallel(data) { e, part ->
            val r = LongArray(8)
            val random = Random(part.size.toLong())
            for (s in part) {
                val p = press(s.word, random, sigma, slip)
                if (p.isEmpty()) continue
                val typed = p.map { it.char }.joinToString("")
                val target = Folding.fold(s.word)
                // Feed letter by letter like the keyboard does.
                for (k in 1 until p.size) e.suggest(s.context, p.subList(0, k), typed.substring(0, k))
                val g = e.suggest(s.context, p, typed)
                val result = g.autocorrect?.text ?: typed
                val right = Folding.fold(result) == target
                r[0]++
                if (typed == target) {
                    r[1]++
                    if (!right) { r[2]++; if (random.nextInt(20) == 0) examples.add("BROKE ${s.context.words.takeLast(2)} $typed→$result") }
                } else {
                    r[3]++
                    if (right) r[4]++ else if (random.nextInt(30) == 0) examples.add("missed ${s.context.words.takeLast(2)} ${s.word}: $typed→$result")
                    if (right || g.items.take(3).any { Folding.fold(it.text) == target }) r[5]++
                }
                if (right) r[6]++
                r[7] += p.size.toLong()
            }
            r
        }
        val t = LongArray(8) { i -> sums.sumOf { it[i] } }
        println("type: words=${t[0]} raw=${percent(t[1], t[0])} after autocorrect=${percent(t[6], t[0])} | typos fixed=${percent(t[4], t[3])} in strip=${percent(t[5], t[3])} | good words broken=${"%.2f%%".format(100.0 * t[2] / t[1])} | ${"%.2f".format((System.nanoTime() - began) / 1e6 * threads / t[7])} ms/key")
        if (o.opt("examples") != null) examples.take(o.int("examples", 20)).forEach { println("   $it") }
    }

    private fun spell() {
        val pairs = o.all("pairs").flatMap { File(it).readLines() }.map(String::trim).mapNotNull { l ->
            val cut = l.indexOf("->")
            if (cut < 0) null else l.substring(0, cut) to l.substring(cut + 2).split(", ")
        }.filter { (a, b) -> a.all { it.isLetter() } && b.all { it.all { c -> Tokenizer.isWordChar(c) || c == ' ' || c == '\'' } } }
        val missed = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val sums = parallel(pairs) { e, part ->
            val r = IntArray(3)
            for ((wrong, right) in part) {
                val g = e.suggest(Context(emptyList(), false), wrong.map { Press(it) }, wrong)
                r[0]++
                if (g.autocorrect != null && right.any { it.equals(g.autocorrect!!.text, ignoreCase = true) }) r[1]++
                else missed.add("$wrong→${g.autocorrect?.text} (${right[0]})")
                if (g.items.take(3).any { s -> right.any { it.equals(s.text, ignoreCase = true) } }) r[2]++
            }
            r
        }
        val t = IntArray(3) { i -> sums.sumOf { it[i] } }
        println("spell: pairs=${t[0]} autocorrected=${percent(t[1], t[0])} in strip=${percent(t[2], t[0])}")
        if (o.opt("examples") != null) println("   " + missed.shuffled(Random(3)).take(o.int("examples", 20)).joinToString("; "))
    }

    private class Swipe(val context: Context, val word: String, val path: GlidePath)

    private fun loadSwipes(): List<Swipe> {
        val number = Regex("\"(x|y)\":(-?[0-9.eE-]+)")
        fun field(line: String, name: String): String? {
            val at = line.indexOf("\"$name\":\"")
            if (at < 0) return null
            val from = at + name.length + 4
            return line.substring(from, line.indexOf('"', from))
        }
        val swipes = ArrayList<Swipe>()
        val step = o.int("every", 1)
        val offset = o.int("offset", 0)
        for (f in o.all("swipes")) {
            var i = 0
            File(f).bufferedReader().use { r ->
                while (swipes.size < limit) {
                    val raw = r.readLine() ?: break
                    if (i++ % step != offset) continue
                    val line = raw.replace("\": ", "\":")
                    val word = field(line, "word") ?: continue
                    val clean = word.trim { !it.isLetter() }
                    if (clean.isEmpty() || Folding.fold(clean).length < 2 || clean.any { !it.isLetter() && it != '\'' && it != '’' }) continue
                    val xs = ArrayList<Float>()
                    val ys = ArrayList<Float>()
                    for (m in number.findAll(line, line.indexOf("\"data\""))) (if (m.groupValues[1] == "x") xs else ys).add(m.groupValues[2].toFloat())
                    if (xs.size < 4 || xs.size != ys.size) { skipped++; continue }
                    // Canvas is the three letter rows: ten keys wide, three rows high.
                    val path = GlidePath(FloatArray(xs.size) { xs[it] * 10f }, FloatArray(ys.size) { ys[it] * 3f })
                    val first = geometry.keyFor(Folding.fold(clean)[0]) ?: continue
                    val last = geometry.keyFor(Folding.fold(clean).last()) ?: continue
                    if (hypot(path.x[0] - first.x, path.y[0] - first.y) > 2.2f || hypot(path.x[xs.size - 1] - last.x, path.y[xs.size - 1] - last.y) > 2.5f) { skipped++; continue }
                    val sentence = field(line, "sentence")?.split(' ')
                    val index = Regex("\"word_idx\":(\\d+)").find(line)?.groupValues?.get(1)?.toInt()
                    val context = if (sentence != null && index != null && o.opt("no-context") == null) {
                        Tokenizer.context(sentence.take(index).joinToString(" ") + " ", false)
                    } else Context(emptyList(), false)
                    swipes.add(Swipe(context, clean, path))
                }
            }
        }
        return swipes
    }

    private fun glide() {
        val swipes = cachedSwipes ?: loadSwipes().also { cachedSwipes = it }
        val began = System.nanoTime()
        val misses = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val sums = parallel(swipes) { e, part ->
            val r = IntArray(5)
            for (s in part) {
                val g = e.glide(s.context, s.path)
                val target = Folding.fold(s.word)
                val rank = g.indexOfFirst { Folding.fold(it.text) == target }
                r[0]++
                if (rank == 0) r[1]++
                if (rank in 0..3) r[2]++
                if (packs[0].idOf(s.word) < 0) r[3]++
                if (rank != 0) misses.add("${s.word}→${g.take(3).map { it.text }}")
            }
            r
        }
        val t = IntArray(5) { i -> sums.sumOf { it[i] } }
        println("glide: swipes=${t[0]} (skipped $skipped, not in dictionary ${percent(t[3], t[0])}) top1=${percent(t[1], t[0])} top4=${percent(t[2], t[0])} | ${"%.1f".format((System.nanoTime() - began) / 1e6 * threads / t[0])} ms/swipe")
        if (o.opt("examples") != null) println("   " + misses.shuffled(Random(3)).take(o.int("examples", 30)).joinToString("; "))
    }
}

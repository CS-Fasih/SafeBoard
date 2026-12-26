package io.github.csfasih.safeboard.tools

import io.github.csfasih.safeboard.engine.Folding
import io.github.csfasih.safeboard.engine.LanguagePack
import io.github.csfasih.safeboard.engine.Tokenizer
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ln

internal class BuildOptions(
    val tag: String,
    val corpora: List<File>,
    val aosp: List<File>,
    val frequencies: File?,
    val output: File,
    val maxWords: Int,
    val maxBigrams: Int,
    val maxTrigrams: Int,
    val minCount: Int,
    val alphabet: String?,
    val extraWords: File?,
    val threads: Int,
) {
    companion object {
        fun parse(args: List<String>): BuildOptions {
            val o = Options(args)
            return BuildOptions(
                tag = o.str("tag"),
                corpora = o.all("corpus").map(::File),
                aosp = o.all("aosp").map(::File),
                frequencies = o.opt("freq")?.let(::File),
                output = File(o.str("out")),
                maxWords = o.int("words", 60_000),
                maxBigrams = o.int("bigrams", 300_000),
                maxTrigrams = o.int("trigrams", 300_000),
                minCount = o.int("min-count", 5),
                alphabet = o.opt("alphabet"),
                extraWords = o.opt("extra")?.let(::File),
                threads = o.int("threads", 3),
            )
        }
    }
}

/**
 * Turns raw text into a [LanguagePack]: picks the vocabulary, restores the natural capitalisation of
 * each word, estimates a Kneser-Ney smoothed trigram model and prunes it to a size that fits a phone.
 */
internal class DictionaryBuilder(private val o: BuildOptions) {
    private val elision = o.tag in setOf("fr", "it", "ca")
    private val curated = o.aosp.map(::AospList)
    private val startTime = System.nanoTime()

    private fun log(message: String) = println("[%5.1fs] %s".format((System.nanoTime() - startTime) / 1e9, message))

    fun run() {
        val vocabulary = chooseVocabulary()
        val source = LanguageModelBuilder(vocabulary).build()
        o.output.parentFile?.mkdirs()
        o.output.outputStream().use { LanguagePack.write(source, it) }
        log("${o.tag}: ${source.words.size} words, ${source.bigrams.sumOf { it?.next?.size ?: 0 }} bigrams, " +
            "${source.trigrams.values.sumOf { it.next.size }} trigrams, ${o.output.length() / 1024} KiB")
    }

    // ---- Reading --------------------------------------------------------------------------------

    /** Feeds token lists of all corpus lines to [consume], in parallel, one consumer object per thread. */
    private fun <T> scan(newWorker: () -> T, consume: (T, List<String>, Boolean) -> Unit): List<T> {
        val pool = Executors.newFixedThreadPool(o.threads)
        val workers = ConcurrentLinkedQueue<T>()
        val local = ThreadLocal.withInitial { newWorker().also { workers.add(it) } }
        val pending = Semaphore(o.threads * 4)
        fun submit(chunk: List<String>) {
            pending.acquire()
            pool.execute {
                try {
                    val worker = local.get()
                    val tokens = ArrayList<String>()
                    for (line in chunk) {
                        val text = clean(line) ?: continue
                        tokens.clear()
                        Tokenizer.tokenize(text, elision, tokens)
                        if (tokens.isEmpty()) continue
                        val first = text.first { it.isLetterOrDigit() || it == '¿' || it == '¡' }
                        consume(worker, tokens, first.isUpperCase() || !first.isLowerCase())
                    }
                } catch (e: Throwable) {
                    e.printStackTrace()
                } finally {
                    pending.release()
                }
            }
        }
        for (f in o.corpora) {
            var chunk = ArrayList<String>(4096)
            f.bufferedReader(bufferSize = 1 shl 20).use { r ->
                while (true) {
                    chunk.add(r.readLine() ?: break)
                    if (chunk.size == 4096) { submit(chunk); chunk = ArrayList(4096) }
                }
            }
            submit(chunk)
        }
        pool.shutdown()
        check(pool.awaitTermination(2, TimeUnit.HOURS))
        return workers.toList()
    }

    private val englishOcr = Regex("\\bl('m|'ll|'ve|'d|t's|t'll|sn't|t|f|n|s)\\b")

    /** Drops lines that would teach bad habits: shouting, markup, song credits. */
    private fun clean(line: String): String? {
        if (line.length < 2 || line.indexOf('<') >= 0 || line.indexOf('{') >= 0 || line.indexOf('|') >= 0) return null
        var upper = 0
        var lower = 0
        for (c in line) if (c.isUpperCase()) upper++ else if (c.isLowerCase()) lower++
        if (upper > 3 && upper > lower) return null
        if (upper + lower == 0 && line.none { it.isLetter() }) return null
        // Scanned subtitles confuse a capital I with a small L.
        return if (o.tag.startsWith("en") && line.indexOf('l') >= 0) englishOcr.replace(line) { "I" + it.groupValues[1] } else line
    }

    // ---- Vocabulary -----------------------------------------------------------------------------

    class Vocabulary(val words: List<String>, val counts: LongArray, val total: Long, val offensive: BooleanArray, val corrections: Map<String, String>, val frequencies: Map<String, Float>?, val boosted: Set<String>) {
        /** Lower-cased form to candidate ids, most frequent first. */
        val byLower = HashMap<String, IntArray>()
        val exact = HashMap<String, Int>()

        init {
            words.forEachIndexed { i, w ->
                exact[w] = i
                byLower.merge(w.lowercase(), intArrayOf(i)) { a, b -> a + b }
            }
        }
    }

    private class CaseCounts {
        val inner = HashMap<String, Int>()
        val initial = HashMap<String, Int>()

        /** Contractions such as `c'est`, which the model stores as two words. */
        val contracted = HashMap<String, Int>()
    }

    private fun usable(word: String): Boolean {
        val key = Folding.fold(word)
        if (key.isEmpty() || key.length > 28) return false
        o.alphabet?.let { a -> if (key.any { it !in a }) return false }
        if (key.length == 1) return isSingleLetterWord(word)
        // Lengthened words such as "nooooo".
        for (i in 2 until key.length) if (key[i] == key[i - 1] && key[i] == key[i - 2]) return false
        return true
    }

    private fun isSingleLetterWord(word: String): Boolean {
        val lower = word.lowercase()
        return when (o.tag) {
            "en" -> word == "a" || word == "I"
            "es" -> lower in setOf("a", "y", "o", "e", "u")
            "fr" -> lower in setOf("a", "à", "y", "ô") || word.length == 2 && Tokenizer.isApostrophe(word[1])
            "it" -> lower in setOf("a", "e", "è", "i", "o") || word.length == 2 && Tokenizer.isApostrophe(word[1])
            "pt" -> lower in setOf("a", "e", "é", "o", "à", "ó")
            "de", "nl", "id", "ms", "tr", "fi", "ur_Latn", "tl", "hu" -> lower == "o" && o.tag != "de" || lower == "a" && o.tag == "hu" || lower == "u" && o.tag == "nl"
            "sv", "da", "nb" -> lower == "i" || lower == "å"
            "pl" -> lower in setOf("a", "i", "o", "u", "w", "z")
            "cs" -> lower in setOf("a", "i", "o", "u", "k", "s", "v", "z")
            "ro" -> lower in setOf("a", "o", "e")
            "ru" -> lower in setOf("а", "и", "в", "к", "о", "с", "у", "я")
            "uk" -> lower in setOf("а", "і", "в", "з", "о", "у", "я", "й", "є")
            "el" -> lower in setOf("η", "ο", "ή", "ω")
            else -> word[0].code > 0x590
        }
    }

    private fun chooseVocabulary(): Vocabulary {
        val parts = scan({ CaseCounts() }) { w, tokens, startsSentence ->
            var atStart = true
            for ((i, t) in tokens.withIndex()) {
                if (elision && i > 0 && tokens[i - 1].endsWith('\'')) w.contracted.merge((tokens[i - 1] + t).lowercase(), 1, Int::plus)
                if (t == Tokenizer.BOUNDARY || t == Tokenizer.UNKNOWN) { atStart = t == Tokenizer.BOUNDARY; continue }
                val initial = atStart && (i > 0 || startsSentence)
                (if (initial) w.initial else w.inner).merge(t, 1, Int::plus)
                atStart = false
            }
        }
        val inner = merge(parts.map { it.inner })
        val initial = merge(parts.map { it.initial })
        log("counted ${inner.size} inner and ${initial.size} initial forms")

        // Natural spelling per lower-cased word, judged away from the start of sentences.
        class Entry(var total: Long = 0, val forms: HashMap<String, Long> = HashMap())
        val entries = HashMap<String, Entry>(1 shl 20)
        for ((w, c) in inner) entries.getOrPut(w.lowercase()) { Entry() }.let { it.total += c; it.forms.merge(w, c.toLong(), Long::plus) }
        for ((w, c) in initial) entries.getOrPut(w.lowercase()) { Entry() }.let { it.total += c }
        val extra = o.extraWords?.readLines()?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val extraLower = extra.mapTo(HashSet()) { it.lowercase() }
        val curatedForms = HashMap<String, MutableSet<String>>()
        val curatedWeight = HashMap<String, Int>()
        for (w in extra) curatedForms.getOrPut(w.lowercase()) { HashSet() }.add(w)
        for (list in curated) for ((w, f) in list.frequency) {
            curatedForms.getOrPut(w.lowercase()) { HashSet() }.add(w)
            curatedWeight.merge(w.lowercase(), f, ::maxOf)
        }
        val notWords = HashSet<String>()
        val corrections = LinkedHashMap<String, String>()
        for (list in curated) for ((k, v) in list.corrections) {
            notWords.add(k.lowercase())
            corrections.putIfAbsent(k.lowercase(), v)
        }
        val offensive = HashSet<String>().also { s -> for (l in curated) l.offensive.mapTo(s) { it.lowercase() } }
        val frequencies = o.frequencies?.let(::readFrequencies)
        val total = entries.values.sumOf { it.total }

        class Candidate(val lower: String, val count: Long, val trusted: Boolean, val forms: List<Pair<String, Double>>)
        val candidates = ArrayList<Candidate>()
        val perMillion = total / 1e6
        for ((lower, e) in entries) {
            if (lower in notWords || !usable(lower) && !e.forms.keys.any(::usable)) continue
            val listed = curatedForms[lower]
            val trusted = listed != null
            val rarity = frequencies?.get(lower) ?: 0f
            val enough = when {
                trusted -> e.total >= 2 || (curatedWeight[lower] ?: 0) >= 40 || lower in extraLower
                curated.isEmpty() -> e.total >= o.minCount && (frequencies == null || rarity > 0f || e.total >= maxOf(o.minCount * 4L, (2 * perMillion).toLong()))
                // Not in the curated list: only if clearly in use.
                else -> e.total >= maxOf(20L, (0.6 * perMillion).toLong()) && rarity > 0f
            }
            if (!enough) continue
            val formTotal = e.forms.values.sum().toDouble()
            var forms = if (formTotal < 3 && listed != null) listed.map { it to 1.0 / listed.size }
            else e.forms.entries.filter { (w, c) ->
                val share = c / formTotal
                val capitals = w.count { it.isUpperCase() }
                when {
                    listed != null && w in listed -> share >= 0.04
                    listed != null && capitals > 0 -> share >= 0.5 && !(w.length > 1 && capitals == w.length && share < 0.8)
                    else -> share >= 0.25
                }
            }.map { it.key to it.value / formTotal }
            forms = forms.filter { usable(it.first) }
            if (forms.isEmpty()) forms = listOf((listed?.firstOrNull() ?: e.forms.maxByOrNull { it.value }?.key ?: lower) to 1.0).filter { usable(it.first) }
            if (forms.isEmpty()) continue
            val norm = forms.sumOf { it.second }
            candidates.add(Candidate(lower, e.total, trusted, forms.map { it.first to it.second / norm }))
        }
        // Curated words that never occur in the corpus still deserve to be spelled right.
        for ((lower, forms) in curatedForms) {
            if (lower !in entries && lower !in notWords && ((curatedWeight[lower] ?: 0) >= 40 || lower in extraLower)) {
                val ok = forms.filter(::usable)
                if (ok.isNotEmpty()) candidates.add(Candidate(lower, 1, true, ok.map { it to 1.0 / ok.size }))
            }
        }
        val counts = HashMap<String, Long>().also { m -> for (c in candidates) m[c.lower] = c.count }
        // "thats", "youre": the apostrophe was skipped. Real words such as "were" and "lets" stay.
        val informal = HashSet<String>().also { s -> for (l in curated) l.informal.mapTo(s) { it.lowercase() } }
        val withApostrophe = HashMap<String, Candidate>()
        for (c in candidates) if (c.trusted && c.lower.indexOf('\'') > 0) {
            withApostrophe.merge(c.lower.replace("'", ""), c) { a, b -> if (a.count >= b.count) a else b }
        }
        candidates.removeAll { c ->
            val full = withApostrophe[c.lower]
            val skipped = full != null && full !== c && full.count > c.count && (!c.trusted || c.lower in informal)
            if (skipped && !elision) corrections.putIfAbsent(c.lower, full!!.forms.maxBy { it.second }.first)
            skipped
        }
        val typos = AtomicInteger()
        val rejected = ConcurrentLinkedQueue<String>()
        // "thankyou", "infact", "aswell": two everyday words run together.
        val everyday = candidates.filter { it.trusted && it.lower.length > 1 || it.lower == "a" }.sortedByDescending { it.count }.take(700).mapTo(HashSet()) { it.lower }
        fun runTogether(w: String) = (1 until w.length).any { w.substring(0, it) in everyday && w.substring(it) in everyday }
        val clean = candidates.parallelStream().filter { c ->
            val isName = c.forms.none { it.first == c.lower && it.second > 0.2 }
            // Romanised Urdu has no fixed spelling, so near-duplicates are legitimate variants there.
            val typo = o.tag != "ur_Latn" && !c.trusted && c.lower.length >= 3 && (looksLikeTypo(c.lower, c.count, isName, counts) || curated.isNotEmpty() && !isName && runTogether(c.lower))
            if (typo) { typos.incrementAndGet(); if (c.count > 60 * perMillion / 20) rejected.add(c.lower) }
            !typo
        }.toList()
        log("${candidates.size} candidates, ${typos.get()} rejected as probable typos: ${rejected.take(60)}")

        fun weight(c: Candidate): Double {
            val own = c.count.toDouble() / total
            val other = (frequencies?.get(c.lower) ?: 0f).toDouble()
            // Hand-picked words always make the cut.
            return maxOf(0.6 * own + 0.4 * other, if (c.lower in extraLower) 2e-7 else 0.0)
        }
        val flat = clean.flatMap { c -> c.forms.map { (w, share) -> Triple(w, weight(c) * share, c.count * share) } }
            .sortedByDescending { it.second }.take(o.maxWords)
        log("vocabulary ${flat.size}: ${flat.take(12).joinToString(" ") { it.first }} … ${flat.takeLast(8).joinToString(" ") { it.first }}")
        val words = flat.map { it.first }
        if (elision) addContractions(merge(parts.map { it.contracted }), counts, corrections)
        return Vocabulary(
            words, LongArray(flat.size) { flat[it].third.toLong() }, total,
            BooleanArray(flat.size) { words[it].lowercase() in offensive },
            corrections.filterValues { v -> '\'' in v || v.split(' ').all { it.lowercase() in counts || it.length <= 2 } },
            frequencies, extraLower,
        )
    }

    /** Lets people type "cest" and "jai" for "c'est" and "j'ai", unless that spells another word. */
    private fun addContractions(contracted: Map<String, Int>, counts: Map<String, Long>, corrections: MutableMap<String, String>) {
        val byKey = HashMap<String, Long>()
        for ((w, c) in counts) byKey.merge(Folding.fold(w), c, Long::plus)
        for ((form, count) in contracted.entries.sortedByDescending { it.value }.take(3000)) {
            val key = Folding.fold(form)
            if (key.length < 3 || form.any { !it.isLetter() && it != '\'' } || (byKey[key] ?: 0L) * 3 > count) continue
            corrections.putIfAbsent(key, form)
            corrections.putIfAbsent(form.replace("'", ""), form)
        }
    }

    private fun merge(maps: List<HashMap<String, Int>>): Map<String, Int> {
        if (maps.isEmpty()) return emptyMap()
        val out = maps.maxBy { it.size }
        for (m in maps) if (m !== out) { for ((k, v) in m) out.merge(k, v, Int::plus); m.clear() }
        return out
    }

    /**
     * True when a much more common word is one edit away. How much more common depends on how natural the
     * slip is: swapped letters and doubled letters are almost always mistakes, other changes less so.
     */
    private fun looksLikeTypo(word: String, count: Long, isName: Boolean, counts: Map<String, Long>): Boolean {
        val strictness = if (isName) 12L else 1L
        // Short words have many neighbours by chance.
        val chance = if (word.length <= 4) 30 else 1
        val sb = StringBuilder(word)
        fun dominant(ratio: Long) = (counts[sb.toString()] ?: 0L) > count * ratio * strictness
        for (i in word.indices) {
            sb.deleteCharAt(i)
            val doubled = i > 0 && word[i] == word[i - 1]
            if (dominant(if (doubled) 6L else 60L * chance)) return true
            sb.insert(i, word[i])
            if (i + 1 < word.length && word[i] != word[i + 1]) {
                sb.setCharAt(i, word[i + 1]); sb.setCharAt(i + 1, word[i])
                if (dominant(4)) return true
                sb.setCharAt(i, word[i]); sb.setCharAt(i + 1, word[i + 1])
            }
        }
        for (i in 0..word.length) for (c in letterSet) {
            if (i < word.length && c != word[i]) {
                sb.setCharAt(i, c)
                if (dominant(if (c in VOWELS && word[i] in VOWELS && word.length > 5) 15L else 150L * chance)) return true
                sb.setCharAt(i, word[i])
            }
            sb.insert(i, c)
            val doubled = (i > 0 && word[i - 1] == c) || (i < word.length && word[i] == c)
            if (dominant(if (doubled) 6L else 25L * chance)) return true
            sb.deleteCharAt(i)
        }
        return false
    }

    private val letterSet: CharArray by lazy {
        o.alphabet?.toCharArray() ?: (('a'..'z').toList()).toCharArray()
    }

    // ---- Language model ---------------------------------------------------------------------------

    /** Trigram keys pack three 18-bit ids. Id `v` is the start of a sentence. */
    private inner class LanguageModelBuilder(private val vocab: Vocabulary) {
        private val v = vocab.words.size
        private val bos = v

        private inner class Worker {
            val tri = Counter()
            val bi = Counter()
            val uni = LongArray(v + 1)
        }

        private fun id(token: String, initial: Boolean): Int {
            val exact = vocab.exact[token]
            if (exact != null && !initial) return exact
            val options = vocab.byLower[token.lowercase()] ?: return -1
            if (initial) return options[0]
            // Unusual capitalisation: prefer the all-lower-case or the most common form.
            return options.firstOrNull { vocab.words[it] == token.lowercase() } ?: options[0]
        }

        fun build(): LanguagePack.Source {
            val workers = scan({ Worker() }) { w, tokens, startsSentence ->
                var a = -1
                var b = if (startsSentence) bos else -1
                for (t in tokens) {
                    if (t == Tokenizer.BOUNDARY) { a = -1; b = bos; continue }
                    val c = if (t == Tokenizer.UNKNOWN) -1 else id(t, b == bos)
                    if (c >= 0) {
                        w.uni[c]++
                        if (b >= 0) w.bi.add((b.toLong() shl 18) or c.toLong())
                        if (a >= 0 && b >= 0) w.tri.add((a.toLong() shl 36) or (b.toLong() shl 18) or c.toLong())
                    }
                    a = b
                    b = c
                }
            }
            val uni = LongArray(v + 1)
            for (w in workers) for (i in uni.indices) uni[i] += w.uni[i]
            val tri = workers.map { it.tri.finish() }.reduce(Grams::merge)
            val bi = workers.map { it.bi.finish() }.reduce(Grams::merge)
            log("${uni.sum()} tokens, ${bi.size} distinct bigrams, ${tri.size} distinct trigrams")

            // Unigrams: corpus mixed with a broad frequency list so everyday and written words balance.
            val totalUni = uni.sum().toDouble()
            val listTotal = vocab.words.sumOf { (vocab.frequencies?.get(it.lowercase()) ?: 0f).toDouble() }.coerceAtLeast(1e-9)
            val mix = if (vocab.frequencies == null) 0.0 else 0.35
            val lowerTotals = HashMap<String, Long>()
            for (i in 0 until v) lowerTotals.merge(vocab.words[i].lowercase(), uni[i] + 1, Long::plus)
            val p1 = DoubleArray(v) { i ->
                val lower = vocab.words[i].lowercase()
                val share = (uni[i] + 1.0) / lowerTotals.getValue(lower)
                val list = (vocab.frequencies?.get(lower) ?: 0f) / listTotal * share
                maxOf((1 - mix) * (uni[i] + 0.3) / (totalUni + 0.3 * v) + mix * list + 1e-9, if (lower in vocab.boosted) 6e-7 else 0.0)
            }
            val z = p1.sum()
            for (i in p1.indices) p1[i] /= z

            // Bigrams with interpolated absolute discounting on raw counts.
            val d2 = bi.discount()
            val biStart = bi.contextIndex(v + 1) { (it ushr 18).toInt() }
            val p2 = FloatArray(bi.size)
            for (c in 0..v) {
                val from = biStart[c]
                val to = biStart[c + 1]
                if (from == to) continue
                var sum = 0L
                for (k in from until to) sum += bi.counts[k]
                val back = d2 * (to - from) / sum
                for (k in from until to) {
                    val w = (bi.keys[k] and MASK).toInt()
                    p2[k] = ((bi.counts[k] - d2) / sum + back * p1[w]).toFloat()
                }
            }
            fun bigram(b: Int, w: Int): Double {
                val k = bi.find((b.toLong() shl 18) or w.toLong())
                if (k >= 0) return p2[k].toDouble()
                val from = biStart[b]
                val to = biStart[b + 1]
                if (from == to) return p1[w]
                return backoff2(bi, biStart, d2, b) * p1[w]
            }

            // Trigrams, scored by how much they improve on the bigram estimate.
            val d3 = tri.discount()
            log("discounts %.3f %.3f".format(d2, d3))
            class Tri(val key: Long, val p: Float, val gain: Float)
            val kept = ArrayList<Tri>()
            var from = 0
            while (from < tri.size) {
                val ctx = tri.keys[from] ushr 18
                var to = from
                var sum = 0L
                while (to < tri.size && tri.keys[to] ushr 18 == ctx) sum += tri.counts[to++]
                val b = (ctx and MASK).toInt()
                val back = d3 * (to - from) / sum
                if (sum >= 3) for (k in from until to) {
                    val c = tri.counts[k]
                    if (c < 2) continue
                    val lower = bigram(b, (tri.keys[k] and MASK).toInt())
                    val p = (c - d3) / sum + back * lower
                    val gain = c * ln(p / lower)
                    if (gain > 1.0) kept.add(Tri(tri.keys[k], p.toFloat(), gain.toFloat()))
                }
                from = to
            }
            log("${kept.size} useful trigrams")
            kept.sortByDescending { it.gain }
            val triKept = kept.take(o.maxTrigrams).sortedBy { it.key }
            val needed = HashSet<Long>()
            for (t in triKept) needed.add(t.key ushr 18)

            class Bi(val index: Int, val gain: Double)
            val biCandidates = ArrayList<Bi>()
            for (k in 0 until bi.size) {
                if (bi.keys[k] in needed) { biCandidates.add(Bi(k, Double.MAX_VALUE)); continue }
                if (bi.counts[k] < 2) continue
                val w = (bi.keys[k] and MASK).toInt()
                val gain = bi.counts[k] * ln(p2[k] / p1[w])
                if (gain > 1.0) biCandidates.add(Bi(k, gain))
            }
            biCandidates.sortByDescending { it.gain }
            val biKept = biCandidates.take(maxOf(o.maxBigrams, needed.size)).map { it.index }.sorted()

            val bigrams = arrayOfNulls<LanguagePack.Successors>(v + 1)
            run {
                var i = 0
                while (i < biKept.size) {
                    val c = (bi.keys[biKept[i]] ushr 18).toInt()
                    var j = i
                    while (j < biKept.size && (bi.keys[biKept[j]] ushr 18).toInt() == c) j++
                    var sum = 0.0
                    var lower = 0.0
                    val next = IntArray(j - i) { (bi.keys[biKept[i + it]] and MASK).toInt() }
                    val lp = FloatArray(j - i) {
                        val p = p2[biKept[i + it]].toDouble()
                        sum += p
                        lower += p1[next[it]]
                        ln(p).toFloat()
                    }
                    bigrams[c] = LanguagePack.Successors(next, lp, ln(((1 - sum) / (1 - lower)).coerceAtLeast(1e-4)).toFloat())
                    i = j
                }
            }
            // Backoff weights must normalise over the pruned model, so look bigrams up there.
            fun prunedBigram(b: Int, w: Int): Double {
                val s = bigrams[b] ?: return p1[w]
                val k = s.next.binarySearch(w)
                return if (k >= 0) Math.exp(s.logProb[k].toDouble()) else Math.exp(s.backoff.toDouble()) * p1[w]
            }
            val trigrams = HashMap<Long, LanguagePack.Successors>()
            run {
                var i = 0
                while (i < triKept.size) {
                    val ctx = triKept[i].key ushr 18
                    var j = i
                    while (j < triKept.size && triKept[j].key ushr 18 == ctx) j++
                    val a = (ctx ushr 18).toInt()
                    val b = (ctx and MASK).toInt()
                    var sum = 0.0
                    var lower = 0.0
                    val next = IntArray(j - i) { (triKept[i + it].key and MASK).toInt() }
                    val lp = FloatArray(j - i) {
                        val p = triKept[i + it].p.toDouble()
                        sum += p
                        lower += prunedBigram(b, next[it])
                        ln(p).toFloat()
                    }
                    trigrams[LanguagePack.trigramKey(a, b)] =
                        LanguagePack.Successors(next, lp, ln(((1 - sum) / (1 - lower)).coerceIn(1e-4, 3.0)).toFloat())
                    i = j
                }
            }

            // Ids must be sorted by the final unigram probability.
            val order = (0 until v).sortedByDescending { p1[it] }
            val rank = IntArray(v + 1).also { r -> order.forEachIndexed { i, old -> r[old] = i }; r[v] = v }
            fun remap(s: LanguagePack.Successors): LanguagePack.Successors {
                val idx = s.next.indices.sortedBy { rank[s.next[it]] }
                return LanguagePack.Successors(IntArray(idx.size) { rank[s.next[idx[it]]] }, FloatArray(idx.size) { s.logProb[idx[it]] }, s.backoff)
            }
            val sortedBigrams = arrayOfNulls<LanguagePack.Successors>(v + 1)
            for (c in 0..v) bigrams[c]?.let { sortedBigrams[rank[c]] = remap(it) }
            return LanguagePack.Source(
                tag = o.tag,
                elision = elision,
                words = order.map { vocab.words[it] },
                unigramLogProb = FloatArray(v) { ln(p1[order[it]]).toFloat() },
                offensive = BooleanArray(v) { vocab.offensive[order[it]] },
                bigrams = sortedBigrams,
                trigrams = trigrams.entries.associate { (k, s) ->
                    LanguagePack.trigramKey(rank[(k ushr 32).toInt()], rank[(k and 0xFFFFFFFFL).toInt()]) to remap(s)
                },
                corrections = vocab.corrections,
            )
        }

        private fun backoff2(bi: Grams, start: IntArray, d: Double, c: Int): Double {
            var cached = backoffCache[c]
            if (cached == 0.0) {
                var sum = 0L
                for (k in start[c] until start[c + 1]) sum += bi.counts[k]
                cached = d * (start[c + 1] - start[c]) / sum
                backoffCache[c] = cached
            }
            return cached
        }

        private val backoffCache = DoubleArray(v + 1)
    }

    /** Sorted distinct keys with their counts. */
    private class Grams(val keys: LongArray, val counts: IntArray, val size: Int) {
        fun find(key: Long): Int = java.util.Arrays.binarySearch(keys, 0, size, key)

        fun discount(): Double {
            var n1 = 0L
            var n2 = 0L
            for (i in 0 until size) if (counts[i] == 1) n1++ else if (counts[i] == 2) n2++
            return n1.toDouble() / (n1 + 2.0 * n2 + 1)
        }

        fun contextIndex(contexts: Int, contextOf: (Long) -> Int): IntArray {
            val start = IntArray(contexts + 1)
            for (i in 0 until size) start[contextOf(keys[i]) + 1]++
            for (c in 0 until contexts) start[c + 1] += start[c]
            return start
        }

        fun merge(o: Grams): Grams {
            val k = LongArray(size + o.size)
            val c = IntArray(size + o.size)
            var i = 0
            var j = 0
            var n = 0
            while (i < size || j < o.size) {
                val a = if (i < size) keys[i] else Long.MAX_VALUE
                val b = if (j < o.size) o.keys[j] else Long.MAX_VALUE
                k[n] = minOf(a, b)
                if (a <= b) c[n] += counts[i++]
                if (b <= a) c[n] += o.counts[j++]
                n++
            }
            return Grams(k.copyOf(n), c.copyOf(n), n)
        }

        companion object {
            /** Sorts [keys] in place and counts equal neighbours. */
            fun of(keys: LongArray, length: Int): Grams {
                java.util.Arrays.sort(keys, 0, length)
                var n = 0
                val counts = IntArray(length)
                var i = 0
                while (i < length) {
                    var j = i
                    while (j < length && keys[j] == keys[i]) j++
                    counts[n] = j - i
                    keys[n++] = keys[i]
                    i = j
                }
                return Grams(keys.copyOf(n), counts.copyOf(n), n)
            }
        }
    }

    /** Counts keys with bounded memory: full buffers are sorted, condensed and merged. */
    private class Counter {
        private val buffer = LongArray(1 shl 23)
        private var used = 0
        private var grams = Grams(LongArray(0), IntArray(0), 0)

        fun add(key: Long) {
            if (used == buffer.size) flush()
            buffer[used++] = key
        }

        private fun flush() {
            grams = grams.merge(Grams.of(buffer, used))
            used = 0
        }

        fun finish(): Grams {
            flush()
            return grams.also { grams = Grams(LongArray(0), IntArray(0), 0) }
        }
    }

    private companion object {
        const val MASK = (1L shl 18) - 1
        const val VOWELS = "aeiouyаеиоуыэюяё"
    }
}

package io.github.csfasih.safeboard.engine

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Everything SafeBoard has learned from the user: word, pair and triple counts.
 *
 * It lives in memory and in one private file on the device. Old habits fade: every [AGING_INTERVAL]
 * recorded words all counts shrink, and entries that drop below a threshold disappear.
 */
class UserHistory {
    private class Successors {
        var total = 0f
        val counts = HashMap<Int, Float>(4)
    }

    private val ids = HashMap<String, Int>()
    private val words = ArrayList<String>()
    private var unigrams = FloatArray(1024)
    private var unigramTotal = 0f
    private val contexts = HashMap<Long, Successors>()
    private var sinceAging = 0
    private val blocked = HashSet<String>()

    /** Changes whenever predictions could change. */
    var version = 1L
        private set

    /** Changes whenever a word becomes frequent enough to count as known, or stops being so. */
    var vocabularyVersion = 1L
        private set

    val isEmpty: Boolean get() = words.isEmpty()
    val wordCount: Int get() = words.indices.count { unigrams[it] > 0f }

    private fun intern(word: String): Int = ids.getOrPut(word) {
        words.add(word)
        if (words.size > unigrams.size) unigrams = unigrams.copyOf(unigrams.size * 2)
        words.size - 1
    }

    private fun contextKeys(ctx: Context): Pair<Long, Long> {
        val w = ctx.words
        val n = w.size
        val a = when {
            n >= 1 -> ids[w[n - 1].lowercase()] ?: -1
            ctx.reachesStart -> SENTENCE
            else -> -1
        }
        val b = when {
            n >= 2 -> ids[w[n - 2].lowercase()] ?: -1
            n == 1 && ctx.reachesStart -> SENTENCE
            else -> -1
        }
        val pair = if (a == -1) 0L else key(NONE, a)
        val triple = if (a == -1 || b == -1 || a == SENTENCE) 0L else key(b, a)
        return pair to triple
    }

    fun record(ctx: Context, word: String, weight: Float = 1f) {
        if (word.isEmpty() || word.length > 40) return
        for (w in ctx.words) intern(w.lowercase())
        val id = intern(word)
        if (unigrams[id] < SuggestEngine.LEARN_THRESHOLD && unigrams[id] + weight >= SuggestEngine.LEARN_THRESHOLD) vocabularyVersion++
        unigrams[id] += weight
        unigramTotal += weight
        val (pair, triple) = contextKeys(ctx)
        if (pair != 0L) bump(pair, id, weight)
        if (triple != 0L) bump(triple, id, weight)
        version++
        if (++sinceAging >= AGING_INTERVAL || contexts.size > MAX_CONTEXTS) age()
    }

    /** Takes back one [record], used when the user deletes or replaces the word right away. */
    fun unrecord(ctx: Context, word: String, weight: Float = 1f) {
        val id = ids[word] ?: return
        val removed = minOf(unigrams[id], weight)
        if (unigrams[id] >= SuggestEngine.LEARN_THRESHOLD) vocabularyVersion++
        unigrams[id] -= removed
        unigramTotal -= removed
        val (pair, triple) = contextKeys(ctx)
        for (k in longArrayOf(pair, triple)) {
            val s = contexts[k] ?: continue
            val c = s.counts[id] ?: continue
            val r = minOf(c, weight)
            s.total -= r
            if (c - r <= 0.01f) s.counts.remove(id) else s.counts[id] = c - r
            if (s.counts.isEmpty()) contexts.remove(k)
        }
        version++
    }

    private fun bump(key: Long, id: Int, weight: Float) {
        val s = contexts.getOrPut(key) { Successors() }
        s.total += weight
        s.counts[id] = (s.counts[id] ?: 0f) + weight
    }

    fun count(word: String): Float = ids[word]?.let { unigrams[it] } ?: 0f

    fun isBlocked(word: String) = blocked.isNotEmpty() && word.lowercase() in blocked
    val blockedWords: Set<String> get() = blocked

    /** Removes [word] from everything learned and never suggests it again until typed deliberately. */
    fun block(word: String) {
        forget(word)
        blocked.add(word.lowercase())
        version++
    }

    fun unblock(word: String) {
        if (blocked.remove(word.lowercase())) version++
    }

    fun forget(word: String) {
        val targets = ids.filterKeys { it.equals(word, ignoreCase = true) }.values.toSet()
        for (id in targets) {
            unigramTotal -= unigrams[id]
            unigrams[id] = 0f
        }
        val it = contexts.values.iterator()
        while (it.hasNext()) {
            val s = it.next()
            for (id in targets) s.counts.remove(id)?.let { c -> s.total -= c }
            if (s.counts.isEmpty()) it.remove()
        }
        version++
        vocabularyVersion++
    }

    fun clear() {
        ids.clear(); words.clear(); contexts.clear(); blocked.clear()
        unigrams.fill(0f)
        unigramTotal = 0f
        sinceAging = 0
        version++
        vocabularyVersion++
    }

    /** Words used at least [minCount] times, most used first. */
    fun frequentWords(minCount: Float, limit: Int = Int.MAX_VALUE): List<String> =
        words.indices.filter { unigrams[it] >= minCount }.sortedByDescending { unigrams[it] }.take(limit).map { words[it] }

    /**
     * Reports the probability mass personal history adds to each word in context [ctx]. The more often a
     * context has been seen, the more it counts against the general model.
     */
    fun blend(ctx: Context, emit: (word: String, logProb: Float) -> Unit) {
        if (isEmpty) return
        val (pair, triple) = contextKeys(ctx)
        val s3 = if (triple != 0L) contexts[triple] else null
        val s2 = if (pair != 0L) contexts[pair] else null
        val odds3 = if (s3 != null) 0.55f * s3.total / (s3.total + 1.2f) else 0f
        val odds2 = if (s2 != null) 0.30f * s2.total / (s2.total + 3f) else 0f
        val odds1 = 0.12f * unigramTotal / (unigramTotal + 300f)
        val merged = HashMap<Int, Float>()
        s3?.counts?.forEach { (id, c) -> merged[id] = odds3 * c / s3.total }
        s2?.counts?.forEach { (id, c) -> merged[id] = (merged[id] ?: 0f) + odds2 * c / s2.total }
        for (id in topWords()) if (id !in merged) merged[id] = 0f
        for ((id, p) in merged) {
            val total = p + if (unigramTotal > 0f) odds1 * unigrams[id] / unigramTotal else 0f
            if (total > 0f) emit(words[id], Math.log(total.toDouble()).toFloat())
        }
    }

    private var topCache = IntArray(0)
    private var topCacheAt = 0L

    private fun topWords(): IntArray {
        if (topCache.isEmpty() || version - topCacheAt > 40) {
            topCacheAt = version
            topCache = words.indices.filter { unigrams[it] >= 2f }.sortedByDescending { unigrams[it] }.take(600).toIntArray()
        }
        return topCache
    }

    private fun age() {
        sinceAging = 0
        val keep = HashSet<Int>()
        val it = contexts.entries.iterator()
        while (it.hasNext()) {
            val (key, s) = it.next()
            val inner = s.counts.entries.iterator()
            var total = 0f
            while (inner.hasNext()) {
                val e = inner.next()
                val c = e.value * AGING_FACTOR
                if (c < 0.35f) inner.remove() else { e.setValue(c); total += c; keep.add(e.key) }
            }
            s.total = total
            if (s.counts.isEmpty()) it.remove() else {
                val a = (key ushr 32).toInt() - 2
                val b = (key and 0xFFFFFFFFL).toInt() - 2
                if (a >= 0) keep.add(a)
                if (b >= 0) keep.add(b)
            }
        }
        unigramTotal = 0f
        for (id in words.indices) {
            unigrams[id] *= AGING_FACTOR
            if (unigrams[id] < 0.35f) unigrams[id] = 0f else keep.add(id)
            unigramTotal += unigrams[id]
        }
        compact(keep)
        version++
        vocabularyVersion++
    }

    /** Drops unused words and renumbers the rest. */
    private fun compact(keep: Set<Int>) {
        val renumber = IntArray(words.size) { -1 }
        val newWords = ArrayList<String>(keep.size)
        val newUni = FloatArray(maxOf(1024, keep.size * 2))
        for (id in words.indices) if (id in keep) {
            renumber[id] = newWords.size
            newUni[newWords.size] = unigrams[id]
            newWords.add(words[id])
        }
        fun part(p: Int) = if (p >= 2) renumber[p - 2] + 2 else p
        val newContexts = HashMap<Long, Successors>()
        for ((k, s) in contexts) {
            val t = Successors().also { it.total = s.total }
            for ((id, c) in s.counts) t.counts[renumber[id]] = c
            newContexts[(part((k ushr 32).toInt()).toLong() shl 32) or part((k and 0xFFFFFFFFL).toInt()).toLong()] = t
        }
        ids.clear(); words.clear(); words.addAll(newWords)
        words.forEachIndexed { i, w -> ids[w] = i }
        unigrams = newUni
        contexts.clear(); contexts.putAll(newContexts)
        topCache = IntArray(0)
    }

    fun save(out: OutputStream) {
        val d = DataOutputStream(out.buffered())
        d.writeInt(FORMAT)
        d.writeInt(sinceAging)
        d.writeInt(words.size)
        for (i in words.indices) { d.writeUTF(words[i]); d.writeFloat(unigrams[i]) }
        d.writeInt(contexts.size)
        for ((k, s) in contexts) {
            d.writeLong(k)
            d.writeInt(s.counts.size)
            for ((id, c) in s.counts) { d.writeInt(id); d.writeFloat(c) }
        }
        d.writeInt(blocked.size)
        for (b in blocked) d.writeUTF(b)
        d.flush()
    }

    fun load(input: InputStream) {
        clear()
        val d = DataInputStream(input.buffered())
        require(d.readInt() == FORMAT) { "unknown history format" }
        sinceAging = d.readInt()
        repeat(d.readInt()) {
            val id = intern(d.readUTF())
            unigrams[id] = d.readFloat()
            unigramTotal += unigrams[id]
        }
        repeat(d.readInt()) {
            val s = Successors()
            val key = d.readLong()
            repeat(d.readInt()) {
                val id = d.readInt()
                val c = d.readFloat()
                s.counts[id] = c
                s.total += c
            }
            contexts[key] = s
        }
        repeat(d.readInt()) { blocked.add(d.readUTF()) }
        version++
        vocabularyVersion++
    }

    private companion object {
        const val FORMAT = 0x53425531
        const val AGING_INTERVAL = 3000
        const val AGING_FACTOR = 0.75f
        const val MAX_CONTEXTS = 60_000

        // Context parts are stored shifted by two so that these markers fit.
        const val NONE = -2
        const val SENTENCE = -3

        fun key(a: Int, b: Int): Long {
            fun part(v: Int) = when (v) { NONE -> 0; SENTENCE -> 1; else -> v + 2 }
            return (part(a).toLong() shl 32) or part(b).toLong()
        }
    }
}

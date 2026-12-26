package io.github.csfasih.safeboard.engine

/** A searchable word list with context-dependent scores. Not thread safe. */
interface Lexicon {
    val trie: Trie
    fun word(id: Int): String

    /** Log probability of word [id] in the current context. */
    fun logProb(id: Int): Float

    /** Upper bound of [logProb] over all words at or below trie node [node]. */
    fun lookahead(node: Int): Float
    fun nodeOf(id: Int): Int
    fun isOffensive(id: Int): Boolean

    /** Visits words the current context makes more likely than usual. */
    fun forEachLikely(visit: (id: Int, logProb: Float) -> Unit)
}

/** Open addressing int to float map that can be cleared in O(entries). */
internal class IntFloatMap(capacityBits: Int = 10) {
    private var mask = (1 shl capacityBits) - 1
    private var keys = IntArray(mask + 1) { -1 }
    private var values = FloatArray(mask + 1)
    private var slots = IntArray(1 shl (capacityBits - 1))
    var size = 0
        private set

    private fun slot(key: Int): Int {
        var i = (key * -0x61c88647) ushr 7 and mask
        while (keys[i] != key && keys[i] != -1) i = (i + 1) and mask
        return i
    }

    fun get(key: Int): Float {
        val i = slot(key)
        return if (keys[i] == key) values[i] else Float.NaN
    }

    fun put(key: Int, value: Float) {
        val i = slot(key)
        if (keys[i] != key) {
            if (size == slots.size) {
                grow()
                put(key, value)
                return
            }
            keys[i] = key
            slots[size++] = i
        }
        values[i] = value
    }

    fun clear() {
        for (k in 0 until size) keys[slots[k]] = -1
        size = 0
    }

    fun keyAt(index: Int) = keys[slots[index]]
    fun valueAt(index: Int) = values[slots[index]]

    private fun grow() {
        val oldKeys = IntArray(size) { keyAt(it) }
        val oldValues = FloatArray(size) { valueAt(it) }
        mask = mask * 2 + 1
        keys = IntArray(mask + 1) { -1 }
        values = FloatArray(mask + 1)
        slots = IntArray((mask + 1) / 2)
        size = 0
        for (k in oldKeys.indices) put(oldKeys[k], oldValues[k])
    }
}

/**
 * [LanguagePack] seen from the current sentence context, blended with what the user has typed before.
 *
 * The n-gram successors of the context are decoded once per word into a hash map. The best score below
 * each trie node is tracked too, which lets the decoder prune with contextual knowledge after the first
 * few letters.
 */
class PackLexicon(val pack: LanguagePack, private val history: UserHistory?) : Lexicon {
    override val trie: Trie get() = pack.trie

    private val scores = IntFloatMap(12)
    private val nodeBest = FloatArray(trie.size) { Float.NEGATIVE_INFINITY }
    private var touched = IntArray(4096)
    private var touchedCount = 0
    private var base = 0f
    private var context: Context? = null
    private var historyVersion = -1L
    private val idCache = HashMap<String, Int>()

    fun setContext(ctx: Context) {
        val version = history?.version ?: 0L
        if (ctx == context && version == historyVersion) return
        context = ctx
        historyVersion = version
        for (k in 0 until touchedCount) nodeBest[touched[k]] = Float.NEGATIVE_INFINITY
        touchedCount = 0
        scores.clear()

        val words = ctx.words
        val n = words.size
        val w2 = if (n >= 1) contextId(words[n - 1], n == 1 && ctx.reachesStart) else if (ctx.reachesStart) pack.startOfSentence else -1
        val w1 = when {
            n >= 2 -> contextId(words[n - 2], n == 2 && ctx.reachesStart)
            n == 1 && ctx.reachesStart -> pack.startOfSentence
            else -> -1
        }
        val block = pack.trigramBlock(w1, w2)
        var triBackoff = 0f
        if (block >= 0) triBackoff = pack.forEachTrigram(block) { id, lp -> scores.put(id, lp) }
        val biBackoff = pack.forEachBigram(w2) { id, lp ->
            if (scores.get(id).isNaN()) scores.put(id, triBackoff + lp)
        }
        base = triBackoff + biBackoff

        history?.blend(ctx) { word, userLogProb ->
            val id = idCache.getOrPut(word) { pack.idOf(word) }
            if (id >= 0) scores.put(id, LogMath.add(logProb(id), userLogProb))
        }
        for (k in 0 until scores.size) {
            val lp = scores.valueAt(k)
            var node = pack.nodeOfWord[scores.keyAt(k)]
            while (node >= 0 && nodeBest[node] < lp) {
                if (nodeBest[node] == Float.NEGATIVE_INFINITY) {
                    if (touchedCount == touched.size) touched = touched.copyOf(touchedCount * 2)
                    touched[touchedCount++] = node
                }
                nodeBest[node] = lp
                node = trie.parent[node]
            }
        }
    }

    private fun contextId(word: String, sentenceInitial: Boolean): Int {
        val id = pack.idOf(word)
        if (id >= 0 && sentenceInitial && word[0].isUpperCase()) {
            // "The" at the start of a sentence is the word "the".
            val lower = pack.idOf(word.replaceFirstChar { it.lowercaseChar() })
            if (lower >= 0 && pack.unigramLogProb(lower) >= pack.unigramLogProb(id)) return lower
        }
        return id
    }

    override fun word(id: Int) = pack.word(id)
    override fun nodeOf(id: Int) = pack.nodeOfWord[id]
    override fun isOffensive(id: Int) = pack.isOffensive(id)

    override fun logProb(id: Int): Float {
        val s = scores.get(id)
        return if (s.isNaN()) base + pack.unigramLogProb(id) else s
    }

    override fun lookahead(node: Int): Float = maxOf(nodeBest[node], base + Quant.decode(trie.best[node]))

    override fun forEachLikely(visit: (id: Int, logProb: Float) -> Unit) {
        for (k in 0 until scores.size) visit(scores.keyAt(k), scores.valueAt(k))
        // Ids are sorted by frequency, so the first ones cover the backed-off tail.
        for (id in 0 until minOf(60, pack.size)) if (scores.get(id).isNaN()) visit(id, base + pack.unigramLogProb(id))
    }
}

internal object LogMath {
    /** log(e^a + e^b) */
    fun add(a: Float, b: Float): Float {
        val hi = maxOf(a, b)
        return hi + Math.log1p(Math.exp((minOf(a, b) - hi).toDouble())).toFloat()
    }
}

package io.github.csfasih.safeboard.engine

import java.util.PriorityQueue

/** A word (or two, when a space was missed) the decoder considers possible. */
internal class Hit(
    val lexicon: Lexicon,
    val id: Int,
    /** First of two words, or -1. */
    val firstId: Int,
    /** Cost of touches and edits. */
    val touch: Float,
    val logProb: Float,
    /** Letters the user has not typed yet. */
    val remaining: Int,
) {
    val text: String by lazy(LazyThreadSafetyMode.NONE) {
        if (firstId >= 0) lexicon.word(firstId) + " " + lexicon.word(id) else lexicon.word(id)
    }
}

/**
 * Finds the words that best explain a series of key presses.
 *
 * This is a beam search over the dictionary trie. For every press the search may accept the letter
 * (priced by how far the finger landed from it), skip an accidental press, assume a letter was left
 * out, undo a swap of two letters, or assume a missing space. Hypotheses are ranked by touch cost plus
 * the language model's best expectation for the words that can still follow.
 *
 * Beams are kept per position, so typing one more letter only costs one more step.
 */
internal class TypingDecoder(private val lexicon: Lexicon, private val tuning: Tuning) {
    private class Beam {
        var size = 0
        var node = IntArray(512)
        var first = IntArray(512)
        var cost = FloatArray(512)

        fun add(n: Int, f: Int, c: Float) {
            if (size == node.size) {
                node = node.copyOf(size * 2); first = first.copyOf(size * 2); cost = cost.copyOf(size * 2)
            }
            node[size] = n; first[size] = f; cost[size] = c
            size++
        }
    }

    private val trie get() = lexicon.trie
    private val letters = trie.alphabet.size
    private val beams = ArrayList<Beam>()
    private var typed: List<Press> = emptyList()
    private var geometry: KeyGeometry? = null
    private var letterCosts = ArrayList<FloatArray>()
    private val firstWordScore = HashMap<Int, Float>()
    private var stamp: Any? = null

    // Merges hypotheses that reach the same state while a new beam is filled.
    private var tableMask = 8191
    private var table = IntArray(tableMask + 1)
    private var tableStamp = IntArray(tableMask + 1)
    private var currentStamp = 0
    private val scratch = Beam()

    /**
     * @param contextStamp changes when the lexicon's context changed, which invalidates cached beams
     */
    fun decode(presses: List<Press>, geometry: KeyGeometry, contextStamp: Any): Unit {
        var valid = 0
        if (this.geometry === geometry && stamp == contextStamp) {
            while (valid < presses.size && valid < typed.size && presses[valid] == typed[valid]) valid++
        } else {
            firstWordScore.clear()
        }
        this.geometry = geometry
        stamp = contextStamp
        typed = presses.toList()
        while (letterCosts.size > valid) letterCosts.removeAt(letterCosts.size - 1)
        for (i in valid until presses.size) letterCosts.add(letterCost(presses[i], geometry))
        if (beams.isEmpty()) beams.add(Beam())
        beams[0].size = 0
        beams[0].add(0, -1, 0f)
        for (i in valid until presses.size) {
            if (beams.size <= i + 1) beams.add(Beam())
            step(i)
        }
    }

    private fun letterCost(p: Press, geometry: KeyGeometry): FloatArray {
        val t = tuning
        val own = geometry.keyFor(p.char)
        val x = if (p.x.isNaN()) own?.x ?: Float.NaN else p.x
        val y = if (p.y.isNaN()) own?.y ?: Float.NaN else p.y
        val folded = Folding.fold(p.char)
        val typedLetter = if (folded.length == 1) folded[0] else p.char
        val out = FloatArray(letters)
        for (l in 0 until letters) {
            val c = trie.alphabet[l]
            var cost = if (areSoundAlike(typedLetter, c)) t.soundAlike else t.anySubstitution
            if (!x.isNaN()) {
                geometry.byFolded[c]?.let { keys ->
                    for (k in keys) {
                        val dx = (x - k.x) / t.sigmaX
                        val dy = (y - k.y) / t.sigmaY
                        var g = 0.5f * (dx * dx + dy * dy)
                        if (k.layer != (own?.layer ?: 0) && c != typedLetter) g += t.layerMismatch
                        if (g < cost) cost = g
                    }
                }
            }
            if (c == typedLetter && (x.isNaN() || own == null)) cost = 0f
            out[l] = cost
        }
        return out
    }

    private fun relax(target: Beam, node: Int, first: Int, cost: Float) {
        var h = (node * -0x61c88647 xor first * 0x2545F491) ushr 8 and tableMask
        while (tableStamp[h] == currentStamp) {
            val k = table[h]
            if (target.node[k] == node && target.first[k] == first) {
                if (cost < target.cost[k]) target.cost[k] = cost
                return
            }
            h = (h + 1) and tableMask
        }
        tableStamp[h] = currentStamp
        table[h] = target.size
        target.add(node, first, cost)
        if (target.size * 2 > tableMask) rehash(target)
    }

    private fun rehash(target: Beam) {
        tableMask = tableMask * 2 + 1
        table = IntArray(tableMask + 1)
        tableStamp = IntArray(tableMask + 1)
        currentStamp = 1
        for (k in 0 until target.size) {
            var h = (target.node[k] * -0x61c88647 xor target.first[k] * 0x2545F491) ushr 8 and tableMask
            while (tableStamp[h] == currentStamp) h = (h + 1) and tableMask
            tableStamp[h] = currentStamp
            table[h] = k
        }
    }

    private fun step(i: Int) {
        val t = tuning
        val from = beams[i]
        val costs = letterCosts[i]
        val press = typed[i]
        val out = scratch
        out.size = 0
        currentStamp++
        val initial = if (i == 0) t.firstLetterEdit else 0f
        val repeated = i > 0 && typed[i - 1].char == press.char
        val skipCost = (if (repeated) t.extraRepeatedKey else t.extraKey) + initial
        for (s in 0 until from.size) {
            val node = from.node[s]
            val first = from.first[s]
            val cost = from.cost[s]
            if (i > 0) relax(out, node, first, cost + skipCost)
            for (c in trie.childStart[node] until trie.childStart[node + 1]) {
                val letter = trie.label[c].toInt() and 0xFF
                val sub = costs[letter]
                relax(out, c, first, cost + sub + if (sub > 4f) initial else 0f)
                // A letter was left out before this press.
                val gap = (if (node > 0 && trie.label[node] == trie.label[c]) t.missingDouble else t.missingKey) + initial
                for (g in trie.childStart[c] until trie.childStart[c + 1]) {
                    val next = costs[trie.label[g].toInt() and 0xFF]
                    if (next < 2.5f) relax(out, g, first, cost + gap + next)
                }
            }
            // The previous word ended here and the space was missed or hit the letter above it.
            if (first == -1 && i > 0 && trie.wordStart[node] != trie.wordStart[node + 1]) {
                val word = bestWordAt(node)
                if (word >= 0) {
                    for (c in trie.childStart[0] until trie.childStart[1]) {
                        val sub = costs[trie.label[c].toInt() and 0xFF]
                        if (sub < 2.5f) relax(out, c, word, cost + t.missingSpace + sub)
                    }
                    val space = spaceCost(press)
                    if (space < 6f && i + 1 < typed.size) relax(out, 0, word, cost + 2f + space)
                }
            }
        }
        if (i > 0) {
            val before = beams[i - 1]
            val previous = letterCosts[i - 1]
            for (s in 0 until before.size) {
                val node = before.node[s]
                for (a in trie.childStart[node] until trie.childStart[node + 1]) {
                    val ca = costs[trie.label[a].toInt() and 0xFF]
                    if (ca > 1.5f) continue
                    for (b in trie.childStart[a] until trie.childStart[a + 1]) {
                        if (trie.label[a] == trie.label[b]) continue
                        val cb = previous[trie.label[b].toInt() and 0xFF]
                        if (cb < 1.5f) relax(out, b, before.first[s], before.cost[s] + t.transposition + ca + cb)
                    }
                }
            }
        }
        prune(out, beams[i + 1])
    }

    private fun spaceCost(p: Press): Float {
        val g = geometry ?: return Float.MAX_VALUE
        if (p.y.isNaN()) return Float.MAX_VALUE
        val dy = (g.spaceRowY - 0.5f - p.y).coerceAtLeast(0f) / 0.35f
        return 0.5f * dy * dy
    }

    private fun bestWordAt(node: Int): Int {
        var best = -1
        var score = Float.NEGATIVE_INFINITY
        for (k in trie.wordStart[node] until trie.wordStart[node + 1]) {
            val id = trie.wordIds[k]
            if (lexicon.isOffensive(id)) continue
            val lp = lexicon.logProb(id)
            if (lp > score) { score = lp; best = id }
        }
        if (best >= 0) firstWordScore[best] = score
        return best
    }

    private var order = FloatArray(1024)

    private fun rank(b: Beam, k: Int): Float {
        val first = b.first[k]
        // For the second of two words the context is approximated by its unigram probability.
        val lm = if (first == -1) lexicon.lookahead(b.node[k])
        else firstWordScore.getValue(first) + Quant.decode(trie.best[b.node[k]])
        return b.cost[k] - tuning.languageWeight * lm
    }

    private fun prune(src: Beam, dst: Beam) {
        dst.size = 0
        val n = src.size
        if (n == 0) return
        if (order.size < 2 * n) order = FloatArray(2 * n)
        var best = Float.MAX_VALUE
        var cheapest = 0
        for (k in 0 until n) {
            val r = rank(src, k)
            order[k] = r
            order[n + k] = r
            if (r < best) best = r
            if (src.cost[k] < src.cost[cheapest]) cheapest = k
        }
        var limit = best + tuning.beamSlack
        if (n > tuning.beamWidth) {
            java.util.Arrays.sort(order, n, 2 * n)
            limit = minOf(limit, order[n + tuning.beamWidth])
        }
        for (k in 0 until n) {
            if (order[k] <= limit || k == cheapest) dst.add(src.node[k], src.first[k], src.cost[k])
        }
    }

    /** Words that use up all presses. */
    fun complete(): List<Hit> {
        val beam = beams[typed.size]
        val out = ArrayList<Hit>()
        for (k in 0 until beam.size) {
            val node = beam.node[k]
            for (w in trie.wordStart[node] until trie.wordStart[node + 1]) {
                val id = trie.wordIds[w]
                out.add(hit(id, beam.first[k], beam.cost[k], 0))
            }
        }
        return out
    }

    private fun hit(id: Int, first: Int, touch: Float, remaining: Int): Hit {
        val lp = if (first == -1) lexicon.logProb(id) else firstWordScore.getValue(first) + pairLogProb(first, id)
        return Hit(lexicon, id, first, touch, lp, remaining)
    }

    private fun pairLogProb(first: Int, second: Int): Float {
        val pack = (lexicon as? PackLexicon)?.pack ?: return -14f
        var found = Float.NaN
        val backoff = pack.forEachBigram(first) { id, lp -> if (id == second) found = lp }
        return if (found.isNaN()) backoff + pack.unigramLogProb(second) else found
    }

    private class Open(val node: Int, val touch: Float, val depth: Int, val bound: Float)

    /** The [count] most promising longer words that start with what was typed. */
    fun completions(count: Int): List<Hit> {
        val t = tuning
        val beam = beams[typed.size]
        val queue = PriorityQueue<Open>(256) { a, b -> a.bound.compareTo(b.bound) }
        for (k in 0 until beam.size) {
            if (beam.first[k] != -1) continue
            val node = beam.node[k]
            queue.add(Open(node, beam.cost[k], 0, beam.cost[k] - t.languageWeight * lexicon.lookahead(node)))
        }
        val out = ArrayList<Hit>()
        val seen = HashSet<Int>()
        val ready = PriorityQueue<Pair<Float, Hit>>(32) { a, b -> a.first.compareTo(b.first) }
        var pops = 0
        while (queue.isNotEmpty() && pops++ < 900 && out.size < count) {
            val o = queue.poll()!!
            while (ready.isNotEmpty() && ready.peek()!!.first <= o.bound && out.size < count) out.add(ready.poll()!!.second)
            for (c in trie.childStart[o.node] until trie.childStart[o.node + 1]) {
                val depth = o.depth + 1
                val penalty = t.completionBase + t.completionPerLetter * depth
                for (w in trie.wordStart[c] until trie.wordStart[c + 1]) {
                    val id = trie.wordIds[w]
                    if (seen.add(id)) {
                        val h = Hit(lexicon, id, -1, o.touch, lexicon.logProb(id), depth)
                        ready.add((o.touch + penalty - t.languageWeight * h.logProb) to h)
                    }
                }
                if (trie.childStart[c] != trie.childStart[c + 1]) {
                    queue.add(Open(c, o.touch, depth, o.touch + penalty - t.languageWeight * lexicon.lookahead(c)))
                }
            }
        }
        while (ready.isNotEmpty() && out.size < count) out.add(ready.poll()!!.second)
        return out
    }

    companion object {
        private val groups = listOf("aeiouyæ", "ckqsz", "gj", "fvpw", "dt", "mn", "bp", "iy", "sx", "аоеияыэ", "сзц", "اعہ", "سصث", "زذضظ", "تط", "حہھ", "کق")
        private val pairs = HashSet<Int>().also { set ->
            for (g in groups) for (a in g) for (b in g) if (a != b) set.add((a.code shl 16) or b.code)
        }

        fun areSoundAlike(a: Char, b: Char) = ((a.code shl 16) or b.code) in pairs
    }
}

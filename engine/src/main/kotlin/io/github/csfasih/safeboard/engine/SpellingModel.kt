package io.github.csfasih.safeboard.engine

/**
 * Letter trigram model derived from the vocabulary. It tells a plausible name the dictionary does not
 * know ("Fasih") from a slip of the finger ("fxsih"), which decides whether to leave a word alone.
 */
internal class SpellingModel(private val trie: Trie) {
    private val n = trie.alphabet.size + 1
    private val deep = n <= 64
    private val tri = FloatArray(if (deep) n * n * n else 1)
    private val triTotal = FloatArray(if (deep) n * n else 1)
    private val bi = FloatArray(n * n)
    private val biTotal = FloatArray(n)

    init {
        // Number of words at or below each node; children have larger indices than their parent.
        val below = IntArray(trie.size)
        for (node in trie.size - 1 downTo 0) {
            below[node] += trie.wordStart[node + 1] - trie.wordStart[node]
            if (node > 0) below[trie.parent[node]] += below[node]
        }
        for (node in 1 until trie.size) {
            val p = trie.parent[node]
            val c = letter(node)
            val b = letter(p)
            val a = if (p <= 0) 0 else letter(trie.parent[p])
            count(a, b, c, below[node].toFloat())
            val ends = trie.wordStart[node + 1] - trie.wordStart[node]
            if (ends > 0) count(b, c, 0, ends.toFloat())
        }
    }

    private fun letter(node: Int) = if (node <= 0) 0 else (trie.label[node].toInt() and 0xFF) + 1

    private fun count(a: Int, b: Int, c: Int, w: Float) {
        if (deep) {
            tri[(a * n + b) * n + c] += w
            triTotal[a * n + b] += w
        }
        bi[b * n + c] += w
        biTotal[b] += w
    }

    fun logProb(key: CharSequence): Float {
        var a = 0
        var b = 0
        var sum = 0f
        for (i in 0..key.length) {
            val c = if (i == key.length) 0 else trie.letterIndex(key[i]) + 1
            if (i < key.length && c == 0) {
                sum -= 7f
                a = b; b = 0
                continue
            }
            var p = 0.05f / n
            if (biTotal[b] > 0) p += 0.25f * bi[b * n + c] / biTotal[b]
            if (deep && triTotal[a * n + b] > 0) p += 0.70f * tri[(a * n + b) * n + c] / triTotal[a * n + b]
            sum += Math.log(p.toDouble()).toFloat()
            a = b
            b = c
        }
        return sum
    }
}

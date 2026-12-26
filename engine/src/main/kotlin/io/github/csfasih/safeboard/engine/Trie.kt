package io.github.csfasih.safeboard.engine

/**
 * Immutable trie laid out breadth first in flat arrays: the children of node `n` are the consecutive
 * nodes `childStart[n] until childStart[n + 1]`, and the words ending there are
 * `wordIds[wordStart[n] until wordStart[n + 1]]`.
 */
class Trie(
    val alphabet: CharArray,
    val label: ByteArray,
    val childStart: IntArray,
    val wordStart: IntArray,
    val wordIds: IntArray,
    /** Quantised log probability of the best word at or below each node, see [Quant]. */
    val best: ByteArray,
) {
    val size: Int get() = label.size
    val parent = IntArray(size).also { p ->
        p[0] = -1
        for (n in 0 until size) for (c in childStart[n] until childStart[n + 1]) p[c] = n
    }

    /** Index in [alphabet] per char, or -1. */
    private val indexOf: ShortArray = run {
        var max = 0
        for (c in alphabet) if (c.code > max) max = c.code
        ShortArray(max + 1) { -1 }.also { a -> alphabet.forEachIndexed { i, c -> a[c.code] = i.toShort() } }
    }

    fun letterIndex(c: Char): Int = if (c.code < indexOf.size) indexOf[c.code].toInt() else -1

    fun child(node: Int, c: Char): Int {
        val letter = letterIndex(c)
        if (letter < 0) return -1
        for (k in childStart[node] until childStart[node + 1]) {
            if ((label[k].toInt() and 0xFF) == letter) return k
        }
        return -1
    }

    /** Node reached by [key], or -1. */
    fun find(key: CharSequence): Int {
        var node = 0
        for (c in key) {
            node = child(node, c)
            if (node < 0) return -1
        }
        return node
    }

    companion object {
        /**
         * Builds a trie. [keys]`[id]` is the folded spelling of word `id`, [quantised]`[id]` its
         * quantised cost (smaller is more likely).
         */
        fun build(keys: List<String>, quantised: ByteArray): Trie {
            val letters = java.util.TreeSet<Char>()
            for (k in keys) for (c in k) letters.add(c)
            require(letters.size <= 255) { "alphabet too large: ${letters.size}" }
            val alphabet = letters.toCharArray()
            val index = HashMap<Char, Int>()
            alphabet.forEachIndexed { i, c -> index[c] = i }

            val order = keys.indices.filter { keys[it].isNotEmpty() }.sortedWith(
                compareBy<Int> { keys[it] }.thenBy { quantised[it].toInt() and 0xFF },
            )
            // Each queue entry is a run of `order` sharing the first `depth` characters.
            val label = ByteList()
            val best = ByteList()
            val childStart = IntList()
            val wordStart = IntList()
            val wordIds = IntList()
            val lo = IntList()
            val hi = IntList()
            val depth = IntList()
            label.add(0); best.add(-1); lo.add(0); hi.add(order.size); depth.add(0)
            var n = 0
            while (n < label.size) {
                childStart.add(label.size)
                wordStart.add(wordIds.size)
                var i = lo[n]
                val end = hi[n]
                val d = depth[n]
                var top = 255
                for (k in i until end) top = minOf(top, quantised[order[k]].toInt() and 0xFF)
                best[n] = top.toByte()
                while (i < end && keys[order[i]].length == d) wordIds.add(order[i++])
                while (i < end) {
                    val c = keys[order[i]][d]
                    var j = i + 1
                    while (j < end && keys[order[j]][d] == c) j++
                    label.add(index.getValue(c).toByte()); best.add(0); lo.add(i); hi.add(j); depth.add(d + 1)
                    i = j
                }
                n++
            }
            childStart.add(label.size)
            wordStart.add(wordIds.size)
            return Trie(alphabet, label.toArray(), childStart.toArray(), wordStart.toArray(), wordIds.toArray(), best.toArray())
        }
    }
}

/** Log probabilities are stored as one unsigned byte: cost in steps of [STEP] nats. */
object Quant {
    const val STEP = 0.08f
    fun encode(logProb: Float): Byte = Math.round(-logProb / STEP).coerceIn(0, 255).toByte()
    fun decode(b: Byte): Float = -(b.toInt() and 0xFF) * STEP
}

internal class IntList(capacity: Int = 16) {
    private var a = IntArray(capacity)
    var size = 0
        private set

    fun add(v: Int) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    operator fun get(i: Int) = a[i]
    operator fun set(i: Int, v: Int) { a[i] = v }
    fun toArray(): IntArray = a.copyOf(size)
}

internal class ByteList(capacity: Int = 16) {
    private var a = ByteArray(capacity)
    var size = 0
        private set

    fun add(v: Byte) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    operator fun get(i: Int) = a[i]
    operator fun set(i: Int, v: Byte) { a[i] = v }
    fun toArray(): ByteArray = a.copyOf(size)
}

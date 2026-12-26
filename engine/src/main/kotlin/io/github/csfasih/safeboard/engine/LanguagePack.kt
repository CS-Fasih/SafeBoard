package io.github.csfasih.safeboard.engine

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Read-only language data for one language: vocabulary, trie and a pruned trigram language model.
 *
 * The file is meant to be memory mapped. Only the trie and a few index arrays are copied to the heap;
 * word strings and n-grams stay in the mapping and are decoded on demand.
 *
 * Word ids are sorted by descending frequency. Id [size] stands for "start of sentence" as a context.
 */
class LanguagePack private constructor(
    val tag: String,
    val elision: Boolean,
    val trie: Trie,
    private val data: ByteBuffer,
    private val wordOffset: IntArray,
    private val wordBase: Int,
    private val unigram: ByteArray,
    private val flags: ByteArray,
    private val bigramOffset: IntArray,
    private val bigramBase: Int,
    private val trigramBase: Int,
    private val corrections: Map<String, String>,
) {
    val size: Int get() = unigram.size
    val startOfSentence: Int get() = size

    /** Trie node at which each word ends. */
    val nodeOfWord = IntArray(size).also { a ->
        for (n in 0 until trie.size) {
            for (k in trie.wordStart[n] until trie.wordStart[n + 1]) a[trie.wordIds[k]] = n
        }
    }

    fun word(id: Int): String {
        val from = wordOffset[id]
        val bytes = ByteArray(wordOffset[id + 1] - from)
        val view = data.duplicate()
        view.position(wordBase + from)
        view.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    fun unigramLogProb(id: Int): Float = Quant.decode(unigram[id])
    fun isOffensive(id: Int): Boolean = flags[id].toInt() and FLAG_OFFENSIVE != 0

    /** Well-known misspellings that are fixed regardless of touch position, e.g. `alot`. */
    fun knownCorrection(typed: String): String? = corrections[typed.lowercase()]

    /** Finds the id for a surface form, trying the exact spelling first and then other casings. */
    fun idOf(text: String): Int {
        val node = trie.find(Folding.fold(text))
        if (node < 0) return -1
        val from = trie.wordStart[node]
        val to = trie.wordStart[node + 1]
        if (from == to) return -1
        for (k in from until to) if (word(trie.wordIds[k]) == text) return trie.wordIds[k]
        for (k in from until to) if (word(trie.wordIds[k]).equals(text, ignoreCase = true)) return trie.wordIds[k]
        return -1
    }

    /**
     * Visits the successors of [w1] in ascending id order.
     * @return log backoff weight of the context, 0 if the context is unknown
     */
    internal inline fun forEachBigram(w1: Int, visit: (id: Int, logProb: Float) -> Unit): Float {
        if (w1 < 0) return 0f
        var p = bigramBase + bigramOffset[w1]
        val end = bigramBase + bigramOffset[w1 + 1]
        if (p == end) return 0f
        val backoff = decodeBackoff(data.get(p++))
        if (data.get(p++).toInt() != 0) p += 4
        var id = -1
        while (p < end) {
            var v = 0
            var shift = 0
            while (true) {
                val b = data.get(p++).toInt()
                v = v or ((b and 0x7F) shl shift)
                if (b >= 0) break
                shift += 7
            }
            id += (v ushr 1) + 1
            val q = data.get(p++)
            if (v and 1 != 0) while (data.get(p++) < 0) Unit
            visit(id, Quant.decode(q))
        }
        return backoff
    }

    /** Offset of the trigram block for context ([w1], [w2]), or -1. */
    internal fun trigramBlock(w1: Int, w2: Int): Int {
        if (w1 < 0 || w2 < 0) return -1
        var p = bigramBase + bigramOffset[w1]
        val end = bigramBase + bigramOffset[w1 + 1]
        if (p == end) return -1
        p++
        if (data.get(p++).toInt() == 0) return -1
        var block = trigramBase + data.getInt(p)
        p += 4
        var id = -1
        while (p < end) {
            var v = 0
            var shift = 0
            while (true) {
                val b = data.get(p++).toInt()
                v = v or ((b and 0x7F) shl shift)
                if (b >= 0) break
                shift += 7
            }
            id += (v ushr 1) + 1
            p++
            if (v and 1 != 0) {
                if (id == w2) return block
                var len = 0
                shift = 0
                while (true) {
                    val b = data.get(p++).toInt()
                    len = len or ((b and 0x7F) shl shift)
                    if (b >= 0) break
                    shift += 7
                }
                block += len
            }
            if (id >= w2) return -1
        }
        return -1
    }

    internal inline fun forEachTrigram(block: Int, visit: (id: Int, logProb: Float) -> Unit): Float {
        var p = block
        val backoff = decodeBackoff(data.get(p++))
        var count = 0
        var shift = 0
        while (true) {
            val b = data.get(p++).toInt()
            count = count or ((b and 0x7F) shl shift)
            if (b >= 0) break
            shift += 7
        }
        var id = -1
        repeat(count) {
            var v = 0
            shift = 0
            while (true) {
                val b = data.get(p++).toInt()
                v = v or ((b and 0x7F) shl shift)
                if (b >= 0) break
                shift += 7
            }
            id += v + 1
            visit(id, Quant.decode(data.get(p++)))
        }
        return backoff
    }

    /** One n-gram context as handed to [write]; `next` must be sorted by id. */
    class Successors(val next: IntArray, val logProb: FloatArray, val backoff: Float)

    class Source(
        val tag: String,
        val elision: Boolean,
        /** Sorted by descending frequency. */
        val words: List<String>,
        val unigramLogProb: FloatArray,
        val offensive: BooleanArray,
        /** Index `words.size` holds the start-of-sentence context. */
        val bigrams: Array<Successors?>,
        val trigrams: Map<Long, Successors>,
        val corrections: Map<String, String> = emptyMap(),
    )

    companion object {
        private const val MAGIC = 0x31444253 // "SBD1"
        private const val FLAG_OFFENSIVE = 1

        fun trigramKey(w1: Int, w2: Int): Long = (w1.toLong() shl 32) or w2.toLong()

        // Backoff weights are close to 1 and may exceed it slightly, so they get their own signed scale.
        private fun encodeBackoff(v: Float): Byte = Math.round(-v / 0.04f).coerceIn(-28, 227).plus(28).toByte()
        private fun decodeBackoff(b: Byte): Float = -((b.toInt() and 0xFF) - 28) * 0.04f

        fun open(buffer: ByteBuffer): LanguagePack {
            val d = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
            require(d.getInt() == MAGIC) { "not a SafeBoard language pack" }
            val headerSize = d.getInt()
            val vocab = d.getInt()
            val nodes = d.getInt()
            val sections = IntArray(10) { d.getInt() }
            val elision = d.get().toInt() != 0
            val tag = d.string()
            val alphabet = CharArray(d.getShort().toInt()) { d.getChar() }
            val corrections = HashMap<String, String>()
            repeat(d.getInt()) { val k = d.string(); corrections[k] = d.string() }
            require(d.position() <= headerSize)

            fun bytes(at: Int, count: Int) = ByteArray(count).also { d.position(at); d.get(it) }
            val label = bytes(sections[0], nodes)
            val best = bytes(sections[1], nodes)
            val childCount = bytes(sections[2], nodes)
            val wordCount = bytes(sections[3], nodes)
            val childStart = IntArray(nodes + 1)
            val wordStart = IntArray(nodes + 1)
            childStart[0] = 1
            for (n in 0 until nodes) {
                childStart[n + 1] = childStart[n] + (childCount[n].toInt() and 0xFF)
                wordStart[n + 1] = wordStart[n] + (wordCount[n].toInt() and 0xFF)
            }
            val raw = bytes(sections[4], vocab * 3)
            val wordIds = IntArray(vocab) { i ->
                (raw[3 * i].toInt() and 0xFF) or ((raw[3 * i + 1].toInt() and 0xFF) shl 8) or ((raw[3 * i + 2].toInt() and 0xFF) shl 16)
            }
            val trie = Trie(alphabet, label, childStart, wordStart, wordIds, best)
            val unigram = bytes(sections[5], vocab)
            val flags = bytes(sections[6], vocab)
            val wordLen = bytes(sections[7], vocab)
            val wordOffset = IntArray(vocab + 1)
            for (i in 0 until vocab) wordOffset[i + 1] = wordOffset[i] + (wordLen[i].toInt() and 0xFF)
            val wordBase = sections[7] + vocab
            // Bigram section: lengths as varints, then the blocks.
            val bigramOffset = IntArray(vocab + 2)
            d.position(sections[8])
            for (i in 0..vocab) {
                var len = 0
                var shift = 0
                while (true) {
                    val b = d.get().toInt()
                    len = len or ((b and 0x7F) shl shift)
                    if (b >= 0) break
                    shift += 7
                }
                bigramOffset[i + 1] = bigramOffset[i] + len
            }
            return LanguagePack(
                tag, elision, trie, d, wordOffset, wordBase, unigram, flags,
                bigramOffset, d.position(), sections[9], corrections,
            )
        }

        fun write(src: Source, out: OutputStream) {
            val vocab = src.words.size
            val uni = ByteArray(vocab) { Quant.encode(src.unigramLogProb[it]) }
            val trie = Trie.build(src.words.map { Folding.fold(it) }, uni)
            require(trie.wordIds.size == vocab) { "every word needs a non-empty key" }

            val bi = ByteArrayOutputStream()
            val biLen = ByteArrayOutputStream()
            val tri = ByteArrayOutputStream()
            for (w1 in 0..vocab) {
                val s = src.bigrams[w1]
                val block = ByteArrayOutputStream()
                if (s != null && s.next.isNotEmpty()) {
                    block.write(encodeBackoff(s.backoff).toInt())
                    val hasTri = s.next.any { src.trigrams.containsKey(trigramKey(w1, it)) }
                    block.write(if (hasTri) 1 else 0)
                    if (hasTri) block.int32(tri.size())
                    var last = -1
                    for (k in s.next.indices) {
                        val id = s.next[k]
                        require(id > last)
                        val t = src.trigrams[trigramKey(w1, id)]
                        block.varint(((id - last - 1) shl 1) or (if (t != null) 1 else 0))
                        block.write(Quant.encode(s.logProb[k]).toInt())
                        last = id
                        if (t != null) {
                            val before = tri.size()
                            tri.write(encodeBackoff(t.backoff).toInt())
                            tri.varint(t.next.size)
                            var l3 = -1
                            for (j in t.next.indices) {
                                require(t.next[j] > l3)
                                tri.varint(t.next[j] - l3 - 1)
                                tri.write(Quant.encode(t.logProb[j]).toInt())
                                l3 = t.next[j]
                            }
                            block.varint(tri.size() - before)
                        }
                    }
                }
                biLen.varint(block.size())
                block.writeTo(bi)
            }

            val strings = ByteArrayOutputStream()
            val lengths = ByteArray(vocab)
            for (i in 0 until vocab) {
                val b = src.words[i].toByteArray(Charsets.UTF_8)
                require(b.size < 256)
                lengths[i] = b.size.toByte()
                strings.write(b)
            }

            val meta = ByteArrayOutputStream()
            meta.write(if (src.elision) 1 else 0)
            meta.string(src.tag)
            meta.write(trie.alphabet.size and 0xFF); meta.write(trie.alphabet.size shr 8)
            for (c in trie.alphabet) { meta.write(c.code and 0xFF); meta.write(c.code shr 8) }
            meta.int32(src.corrections.size)
            for ((k, v) in src.corrections) { meta.string(k); meta.string(v) }

            val headerSize = 4 * (4 + 10) + meta.size()
            val nodes = trie.size
            val sections = IntArray(10)
            var at = headerSize
            fun reserve(i: Int, size: Int) { sections[i] = at; at += size }
            reserve(0, nodes); reserve(1, nodes); reserve(2, nodes); reserve(3, nodes)
            reserve(4, vocab * 3); reserve(5, vocab); reserve(6, vocab)
            reserve(7, vocab + strings.size())
            reserve(8, biLen.size() + bi.size()); reserve(9, tri.size())

            val o = DataOutputStream(out.buffered(1 shl 16))
            val head = ByteArrayOutputStream()
            head.int32(MAGIC); head.int32(headerSize); head.int32(vocab); head.int32(nodes)
            for (s in sections) head.int32(s)
            meta.writeTo(head)
            head.writeTo(o)
            o.write(trie.label); o.write(trie.best)
            for (n in 0 until nodes) o.write(trie.childStart[n + 1] - trie.childStart[n])
            for (n in 0 until nodes) o.write((trie.wordStart[n + 1] - trie.wordStart[n]).also { require(it < 256) })
            for (id in trie.wordIds) { o.write(id and 0xFF); o.write(id shr 8 and 0xFF); o.write(id shr 16 and 0xFF) }
            o.write(uni)
            for (i in 0 until vocab) o.write(if (src.offensive[i]) FLAG_OFFENSIVE else 0)
            o.write(lengths); strings.writeTo(o)
            biLen.writeTo(o); bi.writeTo(o)
            tri.writeTo(o)
            o.flush()
        }

        private fun ByteBuffer.string(): String {
            val b = ByteArray(getShort().toInt())
            get(b)
            return String(b, Charsets.UTF_8)
        }

        private fun ByteArrayOutputStream.string(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            write(b.size and 0xFF); write(b.size shr 8)
            write(b)
        }

        private fun ByteArrayOutputStream.int32(v: Int) {
            write(v); write(v shr 8); write(v shr 16); write(v shr 24)
        }

        private fun ByteArrayOutputStream.varint(value: Int) {
            var v = value
            while (v >= 0x80) { write((v and 0x7F) or 0x80); v = v ushr 7 }
            write(v)
        }
    }
}

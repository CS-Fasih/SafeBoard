package io.github.csfasih.safeboard.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** A swipe in [KeyGeometry] units. */
class GlidePath(val x: FloatArray, val y: FloatArray, val size: Int = x.size)

/**
 * Recognises words from a continuous swipe.
 *
 * The path is resampled at equal distances. The search then walks the trie and keeps, per node, the
 * cheapest way to have visited its letters at each sample of the path: letters should be passed closely,
 * and the finger should travel straight between them. Detours and bends that no letter explains cost
 * extra. The language model steers the beam just like in [TypingDecoder].
 */
internal class GlideDecoder(private val lexicon: Lexicon, private val tuning: Tuning) {
    private val trie get() = lexicon.trie
    private val letters = trie.alphabet.size

    private var n = 0
    private var px = FloatArray(MAX)
    private var py = FloatArray(MAX)
    private val segment = Array(MAX) { FloatArray(MAX) }
    private val near = Array(letters) { FloatArray(MAX) }
    private val nearFrom = IntArray(letters)
    private val nearTo = IntArray(letters)
    private var tailLimit = 0

    private class State(val node: Int, val cost: FloatArray, val from: Int, val best: Float)

    fun decode(path: GlidePath, geometry: KeyGeometry, count: Int): List<Hit> {
        if (!resample(path, geometry.aspect)) return emptyList()
        prepareSegments()
        prepareLetters(geometry)
        val t = tuning
        val last = n - 1

        val results = HashMap<Int, Hit>()
        fun score(h: Hit) = t.glideShapeWeight * h.touch - t.glideLanguageWeight * h.logProb
        var worstKept = Float.MAX_VALUE

        var states = ArrayList<State>()
        for (c in trie.childStart[0] until trie.childStart[1]) {
            val l = trie.label[c].toInt() and 0xFF
            if (nearFrom[l] > nearTo[l]) continue
            val cost = FloatArray(n) { Float.MAX_VALUE }
            var best = Float.MAX_VALUE
            for (k in nearFrom[l]..minOf(nearTo[l], headLimit())) {
                val v = near[l][k] + t.glideEnds * arc[k]
                cost[k] = v
                if (v < best) best = v
            }
            if (best < Float.MAX_VALUE) states.add(State(c, cost, nearFrom[l], best))
        }

        var depth = 1
        while (states.isNotEmpty() && depth < 30) {
            for (s in states) {
                if (trie.wordStart[s.node] == trie.wordStart[s.node + 1]) continue
                var end = Float.MAX_VALUE
                for (k in maxOf(tailLimit, s.from)..last) {
                    if (s.cost[k] == Float.MAX_VALUE) continue
                    val v = s.cost[k] + t.glideEnds * (arc[last] - arc[k])
                    if (v < end) end = v
                }
                if (end == Float.MAX_VALUE) continue
                for (w in trie.wordStart[s.node] until trie.wordStart[s.node + 1]) {
                    val id = trie.wordIds[w]
                    val h = Hit(lexicon, id, -1, end, lexicon.logProb(id), 0)
                    val old = results[id]
                    if (old == null || old.touch > end) results[id] = h
                    worstKept = minOf(worstKept, score(h) + 12f)
                }
            }
            val next = ArrayList<State>()
            for (s in states) {
                for (c in trie.childStart[s.node] until trie.childStart[s.node + 1]) {
                    val l = trie.label[c].toInt() and 0xFF
                    if (trie.label[c] == trie.label[s.node]) {
                        // Double letters leave no trace in the path.
                        val cost = FloatArray(n) { if (s.cost[it] == Float.MAX_VALUE) Float.MAX_VALUE else s.cost[it] + t.glideRepeat }
                        next.add(State(c, cost, s.from, s.best + t.glideRepeat))
                        continue
                    }
                    if (nearFrom[l] > nearTo[l] || nearTo[l] < s.from) continue
                    val bound = t.glideLanguageWeight * lexicon.lookahead(c)
                    if (t.glideShapeWeight * s.best - bound > worstKept) continue
                    val state = advance(s, c, l) ?: continue
                    if (t.glideShapeWeight * state.best - bound > worstKept) continue
                    next.add(state)
                }
            }
            if (next.size > t.glideBeamWidth) {
                next.sortBy { t.glideShapeWeight * remaining(it) - t.glideLanguageWeight * lexicon.lookahead(it.node) }
                states = ArrayList(next.subList(0, t.glideBeamWidth))
            } else {
                states = next
            }
            depth++
        }
        return results.values.sortedBy { score(it) }.take(count)
    }

    /** Cheapest cost of the state normalised by how much of the path it already explains. */
    private fun remaining(s: State): Float {
        var best = Float.MAX_VALUE
        for (k in s.from until n) if (s.cost[k] != Float.MAX_VALUE) {
            val v = s.cost[k] + AHEAD * (arc[n - 1] - arc[k])
            if (v < best) best = v
        }
        return best
    }

    private fun advance(s: State, node: Int, letter: Int): State? {
        val t = tuning
        val from = maxOf(nearFrom[letter], s.from)
        val to = nearTo[letter]
        val slack = s.best + 9f
        var cost: FloatArray? = null
        var first = 0
        var best = Float.MAX_VALUE
        val seg = segment
        for (k in from..to) {
            val here = near[letter][k]
            if (here > MAX_NEAR) continue
            var v = Float.MAX_VALUE
            for (j in s.from..k) {
                val c = s.cost[j]
                if (c > slack) continue
                val total = c + seg[j][k]
                if (total < v) v = total
            }
            if (v == Float.MAX_VALUE) continue
            v += here
            if (cost == null) {
                cost = FloatArray(n) { Float.MAX_VALUE }
                first = k
            }
            cost[k] = v
            if (v < best) best = v
        }
        return cost?.let { State(node, it, first, best) }
    }

    private val arc = FloatArray(MAX)

    private fun headLimit(): Int {
        var k = 0
        while (k + 1 < n && arc[k + 1] <= 0.9f) k++
        return k
    }

    private fun resample(path: GlidePath, aspect: Float): Boolean {
        var length = 0f
        for (i in 1 until path.size) length += hypot(path.x[i] - path.x[i - 1], (path.y[i] - path.y[i - 1]) * aspect)
        if (length < 0.3f || path.size < 2) return false
        n = (length / SPACING).toInt().coerceIn(6, MAX - 1) + 1
        val stepLength = length / (n - 1)
        px[0] = path.x[0]
        py[0] = path.y[0]
        var k = 1
        var walked = 0f
        for (i in 1 until path.size) {
            val dx = path.x[i] - path.x[i - 1]
            val dy = path.y[i] - path.y[i - 1]
            val d = hypot(dx, dy * aspect)
            while (k < n - 1 && walked + d >= k * stepLength) {
                val f = if (d > 0f) (k * stepLength - walked) / d else 0f
                px[k] = path.x[i - 1] + f * dx
                py[k] = path.y[i - 1] + f * dy
                k++
            }
            walked += d
        }
        while (k < n) {
            px[k] = path.x[path.size - 1]
            py[k] = path.y[path.size - 1]
            k++
        }
        for (i in 0 until n) arc[i] = i * stepLength
        tailLimit = n - 1
        while (tailLimit > 0 && arc[n - 1] - arc[tailLimit - 1] <= 0.9f) tailLimit--
        // Isotropic coordinates are needed for the segment costs.
        for (i in 0 until n) iy[i] = py[i] * aspect
        return true
    }

    private val iy = FloatArray(MAX)

    /** Price of travelling from sample j to k without intending a letter in between. */
    private fun prepareSegments() {
        val t = tuning
        val sx = DoubleArray(n + 1); val sy = DoubleArray(n + 1)
        val sxx = DoubleArray(n + 1); val syy = DoubleArray(n + 1); val sxy = DoubleArray(n + 1)
        for (i in 0 until n) {
            val x = px[i].toDouble(); val y = iy[i].toDouble()
            sx[i + 1] = sx[i] + x; sy[i + 1] = sy[i] + y
            sxx[i + 1] = sxx[i] + x * x; syy[i + 1] = syy[i] + y * y; sxy[i + 1] = sxy[i] + x * y
        }
        val spacing = arc[1] - arc[0]
        for (j in 0 until n) {
            segment[j][j] = 0.8f
            for (k in j + 1 until n) {
                val dx = (px[k] - px[j]).toDouble()
                val dy = (iy[k] - iy[j]).toDouble()
                val chord = sqrt(dx * dx + dy * dy)
                val excess = (arc[k] - arc[j] - chord).toFloat()
                var bend = 0f
                if (k - j > 1 && chord > 0.05) {
                    val m = (k - j - 1).toDouble()
                    // Normal form a*x + b*y = c of the line through both samples.
                    val a = -dy / chord
                    val b = dx / chord
                    val c = a * px[j] + b * iy[j]
                    val mx = sx[k] - sx[j + 1]; val my = sy[k] - sy[j + 1]
                    val sum = a * a * (sxx[k] - sxx[j + 1]) + b * b * (syy[k] - syy[j + 1]) +
                        2 * a * b * (sxy[k] - sxy[j + 1]) - 2 * c * (a * mx + b * my) + m * c * c
                    bend = (maxOf(0.0, sum) * spacing).toFloat()
                }
                segment[j][k] = t.glideDetour * excess + t.glideBend * bend
            }
        }
    }

    private fun prepareLetters(geometry: KeyGeometry) {
        val t = tuning
        for (l in 0 until letters) {
            nearFrom[l] = 0
            nearTo[l] = -1
            val keys = geometry.byFolded[trie.alphabet[l]] ?: continue
            var from = n
            var to = -1
            for (k in 0 until n) {
                var best = Float.MAX_VALUE
                for (key in keys) {
                    val dx = (px[k] - key.x) / t.glideSigmaX
                    val dy = (py[k] - key.y) / t.glideSigmaY
                    val g = 0.5f * (dx * dx + dy * dy) + if (key.layer > 0) 1.5f else 0f
                    if (g < best) best = g
                }
                near[l][k] = best
                if (best <= MAX_NEAR) {
                    if (k < from) from = k
                    to = k
                }
            }
            nearFrom[l] = from
            nearTo[l] = to
        }
    }

    companion object {
        private const val MAX = 96
        private const val SPACING = 0.25f
        private const val MAX_NEAR = 6.5f
        private const val AHEAD = 0.35f

        /** Whether a finished touch should be treated as a swipe rather than a tap. */
        fun isGlide(path: GlidePath): Boolean {
            var length = 0f
            for (i in 1 until path.size) length += hypot(path.x[i] - path.x[i - 1], path.y[i] - path.y[i - 1])
            return length > 0.9f && abs(length) < 200f
        }
    }
}

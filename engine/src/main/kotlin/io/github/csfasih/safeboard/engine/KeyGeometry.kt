package io.github.csfasih.safeboard.engine

/**
 * Where each letter sits on the keyboard, in units of letter keys: `x` counts key widths, `y` counts rows.
 *
 * @property aspect physical row height divided by physical key width
 */
class KeyGeometry(val keys: List<Key>, val aspect: Float, val spaceRowY: Float) {
    /** @property layer 0 for the base layer, 1 for characters that need shift or a long press */
    class Key(val char: Char, val x: Float, val y: Float, val layer: Int = 0)

    private val byChar = HashMap<Char, Key>().also { m ->
        for (k in keys) {
            val lower = Character.toLowerCase(k.char)
            val old = m[lower]
            if (old == null || old.layer > k.layer) m[lower] = k
        }
    }

    fun keyFor(c: Char): Key? = byChar[Character.toLowerCase(c)]

    /** Keys per folded letter; one letter can have several, such as `u` and `ü` in German. */
    internal val byFolded: Map<Char, List<Key>> = HashMap<Char, MutableList<Key>>().also { m ->
        for (k in keys) {
            val f = Folding.fold(k.char)
            if (f.length == 1) m.getOrPut(f[0]) { ArrayList(2) }.add(k)
        }
    }

    companion object {
        /** Staggered rows of single letters, handy for tests. */
        fun ofRows(vararg rows: String, aspect: Float = 1.45f): KeyGeometry {
            val width = rows.maxOf { it.length }
            val keys = ArrayList<Key>()
            rows.forEachIndexed { r, row ->
                val offset = (width - row.length) / 2f
                row.forEachIndexed { i, c -> keys.add(Key(c, offset + i + 0.5f, r + 0.5f)) }
            }
            return KeyGeometry(keys, aspect, rows.size + 0.5f)
        }

        val QWERTY = ofRows("qwertyuiop", "asdfghjkl", "zxcvbnm")
    }
}

/** One key press. [x] and [y] are in [KeyGeometry] units, or NaN when only the character is known. */
data class Press(val char: Char, val x: Float = Float.NaN, val y: Float = Float.NaN)

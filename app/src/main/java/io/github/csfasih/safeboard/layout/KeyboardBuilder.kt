package io.github.csfasih.safeboard.layout

import io.github.csfasih.safeboard.data.Language
import io.github.csfasih.safeboard.engine.KeyGeometry
import kotlin.math.abs

/** What the current text field asks for. */
enum class FieldKind { TEXT, EMAIL, URL, PASSWORD, NUMBER, PHONE }

/** Everything that determines which keys are shown. Two equal configs give the same keyboard. */
data class KeyboardConfig(
    val languageTag: String,
    val layoutId: String,
    val page: Page,
    val shifted: Boolean,
    val field: FieldKind,
    val numberRow: Boolean,
    val symbolHints: Boolean,
    val showLanguageKey: Boolean,
    val showEmojiKey: Boolean,
    val nativeDigits: Boolean,
)

/** Pixel metrics for laying out a [Keyboard]. */
data class KeyboardMetrics(
    val width: Float,
    val rowHeight: Float,
    val numberRowHeight: Float,
    val gapX: Float,
    val gapY: Float,
    val paddingX: Float,
    val paddingTop: Float,
    val paddingBottom: Float,
    /** Width of the empty middle in split mode, 0 when not split. */
    val split: Float,
)

/** A laid out keyboard page. */
class Keyboard(val config: KeyboardConfig, val keys: List<Key>, val height: Float, val unit: Float, val letterTop: Float, private val rowHeight: Float) {
    /** Letter positions for the engine, or null when this page has no letters. */
    val geometry: KeyGeometry? by lazy {
        val letters = keys.filter { it.letter }
        if (letters.isEmpty()) null else {
            val out = ArrayList<KeyGeometry.Key>()
            for (k in letters) {
                val x = k.bounds.centerX() / unit
                val y = (k.bounds.centerY() - letterTop) / rowHeight
                val main = k.text.lowercase()
                if (main.length == 1) out.add(KeyGeometry.Key(main[0], x, y))
                for (p in k.popups) {
                    val c = p.lowercase()
                    if (c.length == 1 && c[0].isLetter() && c != main) out.add(KeyGeometry.Key(c[0], x, y, layer = 1))
                }
            }
            KeyGeometry(out, rowHeight / unit, letters.maxOf { (it.bounds.centerY() - letterTop) / rowHeight } + 1f)
        }
    }

    fun unitX(px: Float) = px / unit
    fun unitY(py: Float) = (py - letterTop) / rowHeight

    fun keyAt(x: Float, y: Float): Key? {
        for (k in keys) if (k.touch.contains(x, y)) return k
        // Between keys or in the margins: take the closest one in reach.
        var best: Key? = null
        var distance = Float.MAX_VALUE
        for (k in keys) {
            val dx = maxOf(k.bounds.left - x, 0f, x - k.bounds.right)
            val dy = maxOf(k.bounds.top - y, 0f, y - k.bounds.bottom)
            val d = dx * dx + dy * dy
            if (d < distance) { distance = d; best = k }
        }
        return if (distance < unit * unit * 2.5f) best else null
    }
}

object KeyboardBuilder {
    private class Slot(val key: Key, val width: Float)
    private class Row(val slots: List<Slot>, val height: Float, val centre: Boolean = true)

    fun build(config: KeyboardConfig, language: Language, m: KeyboardMetrics): Keyboard {
        val rows = when (config.page) {
            Page.LETTERS -> letters(config, language, m)
            Page.SYMBOLS -> symbols(config, language, m, more = false)
            Page.MORE_SYMBOLS -> symbols(config, language, m, more = true)
            Page.NUMPAD -> numpad(m)
            Page.PHONE -> phone(m)
        }
        val columns = when (config.page) {
            Page.LETTERS -> Layouts[config.layoutId].rows.maxOf { countLetters(it) }.toFloat().coerceAtLeast(10f)
            Page.NUMPAD, Page.PHONE -> rows.maxOf { r -> r.slots.sumOf { it.width.toDouble() } }.toFloat()
            else -> 10f
        }
        return arrange(config, rows, columns, m)
    }

    private fun arrange(config: KeyboardConfig, rows: List<Row>, columns: Float, m: KeyboardMetrics): Keyboard {
        val usable = m.width - 2 * m.paddingX - m.split
        val unit = usable / columns
        val keys = ArrayList<Key>()
        var y = m.paddingTop
        var letterTop = -1f
        rows.forEachIndexed { index, row ->
            val total = row.slots.sumOf { it.width.toDouble() }.toFloat()
            var x = if (row.centre) (columns - total) / 2f else 0f
            val top = y
            val bottom = y + row.height
            row.slots.forEachIndexed { i, slot ->
                val k = slot.key
                val left = position(x, unit, columns, m)
                val right = position(x + slot.width, unit, columns, m, end = true)
                k.bounds.set(left + m.gapX / 2, top + m.gapY / 2, right - m.gapX / 2, bottom - m.gapY / 2)
                k.touch.set(
                    if (i == 0) 0f else left, if (index == 0) 0f else top,
                    if (i == row.slots.size - 1) m.width else right,
                    if (index == rows.size - 1) bottom + m.paddingBottom else bottom,
                )
                if (k.letter && letterTop < 0) letterTop = top
                keys.add(k)
                x += slot.width
            }
            y = bottom
        }
        return Keyboard(config, keys, y + m.paddingBottom, unit, maxOf(0f, letterTop), m.rowHeight)
    }

    /** Column position in pixels; columns right of the middle move aside when the keyboard is split. */
    private fun position(column: Float, unit: Float, columns: Float, m: KeyboardMetrics, end: Boolean = false): Float {
        val half = columns / 2
        val beyond = if (end) column > half + 0.01f else column > half - 0.01f
        return m.paddingX + column * unit + if (m.split > 0 && beyond) m.split else 0f
    }

    /** Splits a layout row into letters; a base letter with a nukta stays together. */
    private fun splitLetters(row: String): List<String> {
        val out = ArrayList<String>()
        for (c in row) {
            if ((c == '\u093C' || c == '\u09BC') && out.isNotEmpty()) out[out.size - 1] = out.last() + c else out.add(c.toString())
        }
        return out
    }

    private fun countLetters(row: String) = splitLetters(row).size

    private fun letters(c: KeyboardConfig, language: Language, m: KeyboardMetrics): List<Row> {
        val layout = Layouts[c.layoutId]
        val rows = ArrayList<Row>()
        if (c.numberRow) rows.add(digitRow(c, language, m))
        val columns = layout.rows.maxOf { countLetters(it) }.coerceAtLeast(10)
        layout.rows.forEachIndexed { r, text ->
            val plain = splitLetters(text)
            val shifted = layout.shifted?.getOrNull(r)?.let(::splitLetters)
            val slots = ArrayList<Slot>()
            plain.forEachIndexed { i, base ->
                val alternate = shifted?.getOrNull(i)
                val shown = when {
                    !c.shifted -> base
                    alternate != null -> alternate
                    language.hasCase -> upper(base, language)
                    else -> base
                }
                slots.add(Slot(letterKey(c, language, layout, r, i, base, shown, alternate, plain.size), 1f))
            }
            if (r == layout.rows.size - 1) {
                val room = columns - plain.size
                val side = if (layout.shiftKey && !layout.deleteOnTop) room / 2f else room.toFloat()
                if (layout.shiftKey) slots.add(0, Slot(Key(Code.SHIFT, "shift", "", KeyStyle.SPECIAL, row = r), maxOf(1f, if (layout.deleteOnTop) room.toFloat() else side)))
                if (!layout.deleteOnTop) slots.add(Slot(deleteKey(r), maxOf(1f, side)))
            } else if (r == 0 && layout.deleteOnTop) {
                slots.add(Slot(deleteKey(r), maxOf(1f, (columns - plain.size) / 2f)))
            }
            rows.add(Row(slots, m.rowHeight))
        }
        rows.add(bottomRow(c, language, m, columns.toFloat(), Code.SYMBOLS, "?123"))
        return rows
    }

    private fun upper(s: String, language: Language) = when {
        language.tag == "tr" && s == "i" -> "İ"
        s == "ß" -> "ẞ"
        s == "ς" -> "ς"
        else -> s.uppercase()
    }

    private fun letterKey(c: KeyboardConfig, language: Language, layout: LetterLayout, row: Int, index: Int, base: String, shown: String, alternate: String?, count: Int): Key {
        val first = base[0]
        val isLetter = first.isLetter() || Character.getType(first).toByte().let { it == Character.NON_SPACING_MARK || it == Character.COMBINING_SPACING_MARK }
        val popups = LinkedHashSet<String>()
        var hint: String? = null
        if (row == 0 && !c.numberRow && count >= index) {
            val digit = "1234567890".getOrNull(index)
            if (digit != null) {
                val native = if (c.nativeDigits) language.digits?.get(digit - '0') else null
                hint = (native ?: digit).toString()
                popups.add(hint)
                if (language.digits != null) popups.add((if (native == null) language.digits[digit - '0'] else digit).toString())
            }
        }
        // Symbols are always one long press away; they come first only when the key shows them.
        val symbol = if (row > 0) Layouts.symbolHints.getOrNull(row)?.getOrNull(index)?.let { localise(it, language).toString() } else null
        if (c.symbolHints && symbol != null) { hint = symbol; popups.add(symbol) }
        val variants = StringBuilder()
        val own = layout.popups[first]
        if (own != null) variants.append(own)
        language.accents[first]?.let { variants.append(it) }
        if (language.hasCase && first in 'a'..'z') Layouts.latinAccents[first]?.let { variants.append(it) }
        if (alternate != null) popups.add(if (c.shifted) base else alternate)
        for (v in splitLetters(variants.toString())) {
            val s = if (c.shifted && language.hasCase) upper(v, language) else v
            if (s != shown) popups.add(s)
        }
        if (symbol != null) popups.add(symbol)
        if (hint == null && alternate != null && !c.shifted) hint = alternate
        val code = if (shown.length == 1) shown[0].code else Code.TEXT
        return Key(code, shown, shown, KeyStyle.LETTER, hint, popups.toList(), row).also { it.letter = isLetter }
    }

    private fun localise(c: Char, language: Language) = when (c) {
        '$' -> language.currency.singleOrNull() ?: c
        '?' -> language.questionMark
        ';' -> language.semicolon
        else -> c
    }

    private fun deleteKey(row: Int) = Key(Code.DELETE, "delete", "", KeyStyle.SPECIAL, row = row)

    private fun digitRow(c: KeyboardConfig, language: Language, m: KeyboardMetrics): Row {
        val native = if (c.nativeDigits) language.digits else null
        val slots = "1234567890".map { d ->
            val shown = (native?.get(d - '0') ?: d).toString()
            val popups = ArrayList<String>()
            if (native != null) popups.add(d.toString()) else language.digits?.let { popups.add(it[d - '0'].toString()) }
            Layouts.symbolPopups[d]?.forEach { popups.add(it.toString()) }
            Slot(Key(shown[0].code, shown, shown, KeyStyle.LETTER, null, popups, -1), 1f)
        }
        val columns = Layouts[c.layoutId].rows.maxOf { countLetters(it) }.coerceAtLeast(10)
        return Row(if (columns == 10) slots else slots.map { Slot(it.key, columns / 10f) }, m.numberRowHeight)
    }

    private fun bottomRow(c: KeyboardConfig, language: Language, m: KeyboardMetrics, columns: Float, switchCode: Int, switchLabel: String): Row {
        val scale = columns / 10f
        val slots = ArrayList<Slot>()
        slots.add(Slot(Key(switchCode, switchLabel, "", KeyStyle.SPECIAL), 1.5f * scale))
        when (c.field) {
            FieldKind.EMAIL -> slots.add(Slot(symbolKey('@'), 1f * scale))
            FieldKind.URL -> slots.add(Slot(symbolKey('/'), 1f * scale))
            else -> slots.add(Slot(Key(language.comma.code, language.comma.toString(), hint = "menu", style = KeyStyle.SPECIAL), 1f * scale))
        }
        var used = 2.5f + 2.5f
        if (c.showLanguageKey) { slots.add(Slot(Key(Code.LANGUAGE, "language", "", KeyStyle.SPECIAL), 1f * scale)); used += 1f }
        if (c.showEmojiKey) { slots.add(Slot(Key(Code.EMOJI, "emoji", "", KeyStyle.SPECIAL), 1f * scale)); used += 1f }
        slots.add(Slot(Key(Code.SPACE, language.name, " ", KeyStyle.SPACE), (10f - used) * scale))
        val stop = if (c.field == FieldKind.EMAIL || c.field == FieldKind.URL) "." else language.fullStop
        val stops = ArrayList<String>()
        if (c.field == FieldKind.EMAIL || c.field == FieldKind.URL) stops.addAll(listOf(".com", ".org", ".net", ".edu", ".pk"))
        if (stop != ".") stops.add(".")
        for (s in Layouts.fullStopPopup) stops.add(if (s.length == 1) localise(s[0], language).toString() else s)
        slots.add(Slot(Key(stop[0].code, stop, stop, KeyStyle.SPECIAL, popups = stops.distinct()), 1f * scale))
        slots.add(Slot(Key(Code.ENTER, "enter", "\n", KeyStyle.ACTION), 1.5f * scale))
        return Row(slots, m.rowHeight)
    }

    private fun symbolKey(c: Char, style: KeyStyle = KeyStyle.SPECIAL): Key =
        Key(c.code, c.toString(), style = style, popups = Layouts.symbolPopups[c]?.map { it.toString() }.orEmpty())

    private fun symbols(c: KeyboardConfig, language: Language, m: KeyboardMetrics, more: Boolean): List<Row> {
        val source = if (more) Layouts.moreSymbolRows else Layouts.symbolRows
        val rows = ArrayList<Row>()
        source.forEachIndexed { r, text ->
            val slots = ArrayList<Slot>()
            for (ch in text) {
                val isDigit = ch in '0'..'9'
                val native = language.digits?.takeIf { isDigit && c.nativeDigits }?.get(ch - '0')
                val shown = (native ?: if (isDigit) ch else localise(ch, language)).toString()
                val popups = ArrayList<String>()
                if (shown != ch.toString()) popups.add(ch.toString()) else if (isDigit) language.digits?.let { popups.add(it[ch - '0'].toString()) }
                Layouts.symbolPopups[ch]?.forEach { if (it.toString() != shown) popups.add(it.toString()) }
                slots.add(Slot(Key(shown[0].code, shown, shown, KeyStyle.LETTER, popups = popups, row = r), 1f))
            }
            if (r == 2) {
                val label = if (more) "?123" else "=\\<"
                val side = (10f - text.length) / 2f
                slots.add(0, Slot(Key(if (more) Code.SYMBOLS else Code.MORE_SYMBOLS, label, "", KeyStyle.SPECIAL), side))
                slots.add(Slot(deleteKey(r), side))
            }
            rows.add(Row(slots, m.rowHeight + if (c.numberRow) m.numberRowHeight / 4 else 0f))
        }
        val bottomHeight = m.rowHeight + if (c.numberRow) m.numberRowHeight / 4 else 0f
        val bottom = ArrayList<Slot>()
        bottom.add(Slot(Key(Code.LETTERS, if (language.hasCase || language.tag == "ur_Latn") "ABC" else lettersLabel(language), "", KeyStyle.SPECIAL), 1.5f))
        bottom.add(Slot(if (more) symbolKey('<') else Key(language.comma.code, language.comma.toString(), style = KeyStyle.SPECIAL), 1f))
        bottom.add(Slot(Key(Code.NUMPAD, "12\n34", "", KeyStyle.SPECIAL), 1f))
        bottom.add(Slot(Key(Code.SPACE, language.name, " ", KeyStyle.SPACE), 4f))
        bottom.add(Slot(if (more) symbolKey('>') else Key(language.fullStop[0].code, language.fullStop, style = KeyStyle.SPECIAL, popups = listOf("…", ".").filter { it != language.fullStop }), 1f))
        bottom.add(Slot(Key(Code.ENTER, "enter", "\n", KeyStyle.ACTION), 1.5f))
        rows.add(Row(bottom, bottomHeight))
        return rows
    }

    private fun lettersLabel(language: Language) = when (language.tag) {
        "ur" -> "ا ب پ"
        "ar", "fa" -> "أ ب ج"
        "hi" -> "कखग"
        "bn" -> "কখগ"
        "he" -> "אבג"
        else -> "ABC"
    }

    private fun numpad(m: KeyboardMetrics): List<Row> {
        val side = 1f
        val main = 1.6f
        fun s(c: Char) = Slot(symbolKey(c), side)
        fun d(c: Char) = Slot(Key(c.code, c.toString(), popups = Layouts.symbolPopups[c]?.map { it.toString() }.orEmpty()), main)
        return listOf(
            Row(listOf(s('+'), d('1'), d('2'), d('3'), s('%')), m.rowHeight),
            Row(listOf(s('-'), d('4'), d('5'), d('6'), Slot(Key(Code.SPACE, "␣", " ", KeyStyle.SPECIAL), side)), m.rowHeight),
            Row(listOf(s('*'), d('7'), d('8'), d('9'), Slot(deleteKey(2), side)), m.rowHeight),
            Row(
                listOf(
                    Slot(Key(Code.LETTERS, "ABC", "", KeyStyle.SPECIAL), side), Slot(symbolKey(','), 0.8f), Slot(Key(Code.SYMBOLS, "!?#", "", KeyStyle.SPECIAL), 0.8f),
                    d('0'), Slot(symbolKey('/'), 0.8f), Slot(symbolKey('.'), 0.8f), Slot(Key(Code.ENTER, "enter", "\n", KeyStyle.ACTION), side),
                ),
                m.rowHeight,
            ),
        )
    }

    private fun phone(m: KeyboardMetrics): List<Row> {
        fun d(c: Char, hint: String? = null, popups: List<String> = emptyList()) = Slot(Key(c.code, c.toString(), hint = hint, popups = popups), 1.5f)
        fun s(c: Char, vararg popups: String) = Slot(Key(c.code, c.toString(), style = KeyStyle.SPECIAL, popups = popups.toList()), 1f)
        return listOf(
            Row(listOf(d('1'), d('2', "ABC"), d('3', "DEF"), s('-', "(", ")", "/")), m.rowHeight),
            Row(listOf(d('4', "GHI"), d('5', "JKL"), d('6', "MNO"), s('.', ",", ";", "N")), m.rowHeight),
            Row(listOf(d('7', "PQRS"), d('8', "TUV"), d('9', "WXYZ"), Slot(deleteKey(2), 1f)), m.rowHeight),
            Row(listOf(d('*'), d('0', "+", listOf("+")), d('#'), Slot(Key(Code.ENTER, "enter", "\n", KeyStyle.ACTION), 1f)), m.rowHeight),
        )
    }

    /** The key whose centre is horizontally closest, used when sliding along a row. */
    fun closest(keys: List<Key>, x: Float): Key? = keys.minByOrNull { abs(it.bounds.centerX() - x) }
}

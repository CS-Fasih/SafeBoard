package io.github.csfasih.safeboard.engine

/** Splits text into the word units the language model was trained on. */
object Tokenizer {
    /** Marks a sentence boundary in the output of [tokenize]. */
    const val BOUNDARY = "\u0000"

    /** Stands in for numbers, links and other things the model does not know. */
    const val UNKNOWN = "\u0001"

    fun isApostrophe(c: Char) = c == '\'' || c == '’' || c == 'ʼ' || c == '`'

    fun isWordChar(c: Char): Boolean {
        if (c in 'a'..'z' || c in 'A'..'Z') return true
        if (c.code < 0x80) return false
        if (c == '\u200C' || c == '\u200D') return true
        return when (Character.getType(c).toByte()) {
            Character.LOWERCASE_LETTER, Character.UPPERCASE_LETTER, Character.TITLECASE_LETTER,
            Character.OTHER_LETTER, Character.MODIFIER_LETTER,
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK -> true
            else -> false
        }
    }

    fun isSentenceEnd(c: Char) = c == '.' || c == '?' || c == '!' || c == '\n' || c == '…' ||
        c == '؟' || c == '۔' || c == '।' || c == '॥'

    /**
     * @param elision when true (French, Italian, Catalan) `l'amour` becomes `l'` + `amour`.
     */
    fun tokenize(text: CharSequence, elision: Boolean, out: MutableList<String>) {
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            if (isWordChar(c)) {
                val start = i
                var end = i + 1
                var cut = -1
                while (end < n) {
                    val d = text[end]
                    if (isWordChar(d)) {
                        end++
                    } else if (isApostrophe(d) && if (end + 1 < n) isWordChar(text[end + 1]) else elision) {
                        end++
                        if (elision) {
                            cut = end
                            break
                        }
                    } else {
                        break
                    }
                }
                val hasDigitNeighbour = (start > 0 && text[start - 1].isDigit()) || (end < n && text[end].isDigit())
                if (hasDigitNeighbour) out.add(UNKNOWN) else out.add(normalise(text, start, end))
                i = if (cut >= 0) cut else end
            } else if (c.isDigit()) {
                while (i < n && (text[i].isDigit() || (text[i] in ".,:/" && i + 1 < n && text[i + 1].isDigit()))) i++
                if (out.isEmpty() || out.last() != UNKNOWN) out.add(UNKNOWN)
            } else {
                if (isSentenceEnd(c)) {
                    val inner = c == '.' && i + 1 < n && !text[i + 1].isWhitespace() && text[i + 1] != '.' && text[i + 1] != '"'
                    if (!inner && (out.isEmpty() || out.last() != BOUNDARY)) out.add(BOUNDARY)
                }
                i++
            }
        }
    }

    private fun normalise(text: CharSequence, start: Int, end: Int): String {
        for (k in start until end) {
            if (text[k] == '’' || text[k] == 'ʼ' || text[k] == '`') {
                val sb = StringBuilder(end - start)
                for (j in start until end) sb.append(if (isApostrophe(text[j])) '\'' else text[j])
                return sb.toString()
            }
        }
        return text.subSequence(start, end).toString()
    }

    /** Words directly before the cursor, most recent last. Empty means "start of sentence". */
    fun context(textBefore: CharSequence, elision: Boolean, limit: Int = 3): Context {
        val tokens = ArrayList<String>(16)
        val from = maxOf(0, textBefore.length - 96)
        var start = from
        if (from > 0) {
            while (start < textBefore.length && !textBefore[start].isWhitespace()) start++
        }
        tokenize(textBefore.subSequence(start, textBefore.length), elision, tokens)
        val cut = tokens.lastIndexOf(BOUNDARY)
        val words = tokens.subList(cut + 1, tokens.size)
        val atStart = cut >= 0 || from == 0
        return Context(words.takeLast(limit), atStart && words.size <= limit)
    }
}

/**
 * @property words preceding words in the same sentence, oldest first
 * @property reachesStart whether the first of [words] is the first word of the sentence
 */
data class Context(val words: List<String>, val reachesStart: Boolean) {
    companion object {
        val START = Context(emptyList(), true)
    }
}

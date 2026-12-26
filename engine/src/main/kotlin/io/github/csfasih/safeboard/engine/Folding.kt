package io.github.csfasih.safeboard.engine

import java.text.Normalizer

/**
 * Maps text onto the "skeleton" used as dictionary key.
 *
 * Case, accents, apostrophes and orthographic variants that people routinely skip while typing are
 * removed, so `dont`, `Don't` and `DON'T` share one key. The exact spelling is stored next to the key
 * and compared again when candidates are ranked.
 */
object Folding {
    private const val DROP = ""
    private val cache = arrayOfNulls<String>(0x10000)

    fun fold(c: Char): String = cache[c.code] ?: compute(c).also { cache[c.code] = it }

    fun fold(text: CharSequence): String {
        val out = StringBuilder(text.length + 2)
        for (c in text) out.append(fold(c))
        return out.toString()
    }

    private fun compute(c: Char): String {
        val code = c.code
        if (code < 0x80) {
            return when {
                c in 'a'..'z' || c in '0'..'9' -> c.toString()
                c in 'A'..'Z' -> (c + 32).toString()
                else -> DROP
            }
        }
        special(c)?.let { return it }
        // Combining marks that are optional in everyday writing.
        if (code in 0x0300..0x036F || code in 0x0591..0x05C7 || code in 0x064B..0x065F ||
            code == 0x0670 || code == 0x0640 || code == 0x093C || code == 0x09BC ||
            code in 0x06D6..0x06ED || code in 0x0610..0x061A || code in 0x200B..0x200F
        ) return DROP

        val lower = Character.toLowerCase(c)
        special(lower)?.let { return it }
        val decomposed = Normalizer.normalize(lower.toString(), Normalizer.Form.NFD)
        val out = StringBuilder(2)
        for (d in decomposed) {
            val dc = d.code
            if (dc in 0x0300..0x036F || dc == 0x093C || dc == 0x09BC || dc == 0x0A3C) continue
            when (Character.getType(d).toByte()) {
                Character.LOWERCASE_LETTER, Character.UPPERCASE_LETTER, Character.OTHER_LETTER,
                Character.TITLECASE_LETTER, Character.MODIFIER_LETTER,
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK,
                Character.DECIMAL_DIGIT_NUMBER -> out.append(d)
                else -> Unit
            }
        }
        return out.toString()
    }

    private fun special(c: Char): String? = when (c) {
        'ß', 'ẞ' -> "ss"
        'œ', 'Œ' -> "oe"
        'æ', 'Æ' -> "æ"
        'ø', 'Ø' -> "o"
        'đ', 'Đ', 'ð', 'Ð' -> "d"
        'þ', 'Þ' -> "th"
        'ł', 'Ł' -> "l"
        'ı', 'İ' -> "i"
        'ħ', 'Ħ' -> "h"
        'ς' -> "σ"
        // Letters with their own key that NFD would otherwise split.
        'й', 'Й' -> "й"
        'ї', 'Ї' -> "ї"
        'ў', 'Ў' -> "ў"
        'ё', 'Ё' -> "е"
        // Arabic script: hamza carriers, yeh and kaf variants.
        'أ', 'إ', 'آ', 'ٱ', 'ا' -> "ا"
        'ى', 'ي', 'ی', 'ئ', 'ې' -> "ی"
        'ك', 'ک' -> "ک"
        'ؤ', 'و' -> "و"
        'ة', 'ه', 'ہ', 'ۂ', 'ۀ', 'ۃ', 'ە' -> "ہ"
        'ء' -> DROP
        // Devanagari / Bengali nasalisation variants.
        'ँ', 'ं' -> "ं"
        '’', '‘', 'ʼ', 'ʻ', '´', '`' -> DROP
        else -> null
    }
}

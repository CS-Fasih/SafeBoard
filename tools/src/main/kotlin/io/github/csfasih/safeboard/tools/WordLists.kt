package io.github.csfasih.safeboard.tools

import java.io.File
import java.util.zip.GZIPInputStream

/** AOSP `*.combined.gz` word list: curated spellings, offensive flags and misspelling fixes. */
internal class AospList(file: File) {
    val frequency = HashMap<String, Int>()
    val offensive = HashSet<String>()

    /** Informal spellings such as `whats`, `thats` or `gonna`. */
    val informal = HashSet<String>()
    val corrections = LinkedHashMap<String, String>()

    init {
        var misspelled: String? = null
        GZIPInputStream(file.inputStream()).bufferedReader().forEachLine { line ->
            if (line.startsWith(" word=")) {
                val parts = line.trim().split(',')
                val word = parts[0].removePrefix("word=")
                val f = parts.firstOrNull { it.startsWith("f=") }?.drop(2)?.toIntOrNull() ?: 0
                val fake = "not_a_word=true" in parts
                misspelled = if (fake) word else null
                if (!fake) frequency[word] = f
                if ("flags=nonword" in parts) informal.add(word)
                if (parts.any { it == "flags=offensive" || it == "possibly_offensive=true" }) offensive.add(word)
            } else if (line.startsWith("  shortcut=") && misspelled != null) {
                val target = line.trim().split(',')[0].removePrefix("shortcut=")
                corrections.putIfAbsent(misspelled!!, target)
            }
        }
    }
}

/** wordfreq table: word, then rarity in centibels. */
internal fun readFrequencies(file: File): Map<String, Float> {
    val out = HashMap<String, Float>(1 shl 19)
    file.forEachLine { line ->
        val tab = line.indexOf('\t')
        if (tab > 0) out[line.substring(0, tab)] = Math.pow(10.0, -line.substring(tab + 1).toInt() / 100.0).toFloat()
    }
    return out
}

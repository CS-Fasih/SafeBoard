package io.github.csfasih.safeboard.data

import android.content.Context
import java.io.File

/** Words and shortcuts the user has added by hand, kept in a plain text file: `word<TAB>shortcut`. */
class PersonalDictionary(context: Context) {
    data class Entry(val word: String, val shortcut: String)

    private val file = File(context.filesDir, "personal_dictionary.tsv")

    fun entries(): List<Entry> = try {
        if (file.exists()) parse(file.readText()) else emptyList()
    } catch (e: java.io.IOException) {
        emptyList()
    }

    fun words(): List<String> = entries().map { it.word }.filter { ' ' !in it }
    fun shortcuts(): Map<String, String> = entries().filter { it.shortcut.isNotEmpty() }.associate { it.shortcut to it.word }

    fun save(entries: List<Entry>) = file.writeText(format(entries))

    fun add(entry: Entry) = save((entries().filter { it != entry } + entry).sortedBy { it.word.lowercase() })
    fun remove(entry: Entry) = save(entries() - entry)

    /** Adds everything found in [text]; returns how many entries were new. */
    fun import(text: String): Int {
        val old = entries()
        val merged = (old + parse(text)).distinct()
        save(merged.sortedBy { it.word.lowercase() })
        return merged.size - old.size
    }

    companion object {
        fun parse(text: String): List<Entry> = text.lineSequence().mapNotNull { line ->
            val parts = line.trimEnd('\r').split('\t')
            val word = parts[0].trim()
            if (word.isEmpty() || word.startsWith("#") || word.length > 200) null else Entry(word, parts.getOrElse(1) { "" }.trim())
        }.toList()

        fun format(entries: List<Entry>) = entries.joinToString("") { "${it.word}\t${it.shortcut}\n" }
    }
}

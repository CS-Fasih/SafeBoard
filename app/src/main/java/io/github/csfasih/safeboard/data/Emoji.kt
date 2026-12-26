package io.github.csfasih.safeboard.data

import android.content.Context
import android.graphics.Paint

/** One emoji with its skin tone variants and English search words. */
class EmojiEntry(val text: String, val variants: List<String>, val keywords: String)

/** Emoji of the current Unicode version, limited to those this phone can draw. */
object EmojiData {
    val categories = listOf("smileys", "people", "animals", "food", "travel", "activities", "objects", "symbols", "flags")

    @Volatile private var cached: Map<String, List<EmojiEntry>>? = null

    fun load(context: Context): Map<String, List<EmojiEntry>> = cached ?: synchronized(this) {
        cached ?: read(context).also { cached = it }
    }

    private fun read(context: Context): Map<String, List<EmojiEntry>> {
        val paint = Paint()
        val out = LinkedHashMap<String, MutableList<EmojiEntry>>()
        var current: MutableList<EmojiEntry>? = null
        context.assets.open("emoji/list.txt").bufferedReader().forEachLine { line ->
            if (line.startsWith("@")) {
                current = out.getOrPut(line.drop(1)) { ArrayList() }
            } else {
                val parts = line.split('\t')
                if (parts.size == 3 && paint.hasGlyph(parts[0])) {
                    val variants = if (parts[1].isEmpty()) emptyList() else parts[1].split(' ').filter { paint.hasGlyph(it) }
                    current?.add(EmojiEntry(parts[0], variants, parts[2]))
                }
            }
        }
        return out
    }

    /** Emoji whose keywords contain every word of [query], best matches first. */
    fun search(context: Context, query: String, suggestions: Map<String, List<String>>): List<String> {
        val words = query.lowercase().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        suggestions[query.trim().lowercase()]?.let(out::addAll)
        val exact = ArrayList<String>()
        val partial = ArrayList<String>()
        for (list in load(context).values) for (e in list) {
            val keys = e.keywords.split(' ')
            when {
                words.all { it in keys } -> exact.add(e.text)
                words.all { w -> keys.any { it.startsWith(w) } } -> partial.add(e.text)
            }
        }
        // Words of the current language that begin with the query.
        if (words.size == 1) for ((w, list) in suggestions) if (w.startsWith(words[0])) partial.addAll(list)
        out.addAll(exact)
        out.addAll(partial)
        return out.take(120)
    }

    /** Word to emoji table for the suggestion strip. */
    fun suggestions(context: Context, languages: List<Language>): Map<String, List<String>> {
        val paint = Paint()
        val out = HashMap<String, List<String>>()
        for (l in languages) {
            val file = try { context.assets.open("emoji/words_${l.tag}.txt") } catch (e: java.io.FileNotFoundException) { continue }
            file.bufferedReader().forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) out.getOrPut(line.substring(0, tab)) { line.substring(tab + 1).split(' ').filter { paint.hasGlyph(it) } }
            }
        }
        return out
    }

    val emoticons = listOf(
        ":-)", ":-(", ";-)", ":-D", ":-P", ":-O", ":-*", ":'(", "<3", "</3", "B-)", ":-/", ":-|", ">:(", "O:)", "^_^", "-_-", "T_T", "o_O", "xD",
        "¯\\_(ツ)_/¯", "( ͡° ͜ʖ ͡°)", "ಠ_ಠ", "(╯°□°)╯︵ ┻━┻", "┬─┬ノ( º _ ºノ)", "ʕ•ᴥ•ʔ", "(•‿•)", "(｡◕‿◕｡)", "(◕‿◕)", "(¬‿¬)", "(^_−)☆", "(*^▽^*)",
        "(づ｡◕‿‿◕｡)づ", "(っ˘̩╭╮˘̩)っ", "(ಥ﹏ಥ)", "(T⌓T)", "(ʘ‿ʘ)", "(─‿‿─)", "ヽ(•‿•)ノ", "ᕙ(⇀‸↼‶)ᕗ", "(ง'̀-'́)ง", "(•_•)", "( •_•)>⌐■-■", "(⌐■_■)",
        "\\(^o^)/", "(>_<)", "(・・;)", "(＠_＠;)", "(´･ω･`)", "(=^･ω･^=)", "ฅ^•ﻌ•^ฅ", "♥‿♥", "(♡˙︶˙♡)", "ლ(ಠ益ಠლ)", "٩(◕‿◕｡)۶", "(￣▽￣)ノ",
    )
}

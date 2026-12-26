package io.github.csfasih.safeboard.engine

enum class SuggestionKind { CORRECTION, COMPLETION, PREDICTION, GLIDE, SHORTCUT }

data class Suggestion(val text: String, val kind: SuggestionKind, val score: Float)

/**
 * @property typed what the user literally entered
 * @property typedKnown whether [typed] is a word SafeBoard knows
 * @property items alternatives, best first, never containing [typed]
 * @property autocorrect the item that should replace [typed] when the word is finished, if any
 * @property typedRank how many [items] are better than [typed] itself
 * @property doubtful whether [typed] looks like a mistake, even if autocorrection is switched off
 */
class Suggestions(
    val typed: String,
    val typedKnown: Boolean,
    val items: List<Suggestion>,
    val autocorrect: Suggestion?,
    val typedRank: Int,
    val doubtful: Boolean = false,
) {
    companion object {
        val EMPTY = Suggestions("", false, emptyList(), null, 0)
    }
}

/** User-facing switches that change what the engine returns. */
data class SuggestOptions(
    val autocorrect: Boolean = true,
    /** Shifts the correction threshold: negative corrects more, positive less. */
    val caution: Float = 0f,
    val blockOffensive: Boolean = true,
    val count: Int = 8,
)

/**
 * Entry point of the engine. Combines one or more languages with the user's own words.
 *
 * Not thread safe: create and use it on a single thread.
 */
class SuggestEngine(val history: UserHistory, val tuning: Tuning = Tuning()) {
    private inner class Active(val lexicon: Lexicon, val pack: LanguagePack?, var weight: Float) {
        val typing = TypingDecoder(lexicon, tuning)
        val gliding = GlideDecoder(lexicon, tuning)
        val spelling: SpellingModel? by lazy(LazyThreadSafetyMode.NONE) { pack?.let { SpellingModel(it.trie) } }
        fun setContext(ctx: Context) = when (lexicon) {
            is PackLexicon -> lexicon.setContext(ctx)
            is UserLexicon -> lexicon.setContext(ctx)
            else -> Unit
        }
    }

    private var languages: List<Active> = emptyList()
    private var user: Active? = null
    private var userWordsKey: Any? = null
    private var personal: Set<String> = emptySet()
    private var shortcuts: Map<String, String> = emptyMap()

    var geometry: KeyGeometry = KeyGeometry.QWERTY

    val elision: Boolean get() = languages.firstOrNull()?.pack?.elision ?: false

    /** The first pack is the language of the current layout; others are considered at a small discount. */
    fun setLanguages(packs: List<LanguagePack>) {
        languages = packs.mapIndexed { i, p ->
            languages.firstOrNull { it.pack === p }?.also { it.weight = initialWeight(i) }
                ?: Active(PackLexicon(p, history), p, initialWeight(i))
        }
        userWordsKey = null
    }

    private fun initialWeight(index: Int) = if (index == 0) 0f else SECONDARY_WEIGHT

    /** Words and shortcuts from the personal dictionary. */
    fun setPersonalDictionary(words: Collection<String>, shortcuts: Map<String, String>) {
        personal = words.toSet()
        this.shortcuts = shortcuts.mapKeys { it.key.lowercase() }
        userWordsKey = null
    }

    fun contextOf(textBefore: CharSequence): Context = Tokenizer.context(textBefore, elision)

    // ---- Learning -------------------------------------------------------------------------------

    fun learn(ctx: Context, word: String, weight: Float = 1f) {
        if (word.any { it.isDigit() } || word.none { Tokenizer.isWordChar(it) }) return
        for (part in word.split(' ')) if (part.isNotEmpty()) {
            history.record(ctx, displayForm(part, ctx), weight)
            updateLanguageWeights(part)
        }
    }

    fun unlearn(ctx: Context, word: String) {
        for (part in word.split(' ')) if (part.isNotEmpty()) history.unrecord(ctx, displayForm(part, ctx))
    }

    /** Strips capitals that only come from the position in the sentence or from caps lock. */
    private fun displayForm(word: String, ctx: Context): String {
        if (word.none { it.isUpperCase() }) return word
        for (l in languages) {
            val pack = l.pack ?: continue
            val exact = pack.idOf(word)
            if (exact >= 0) {
                val known = pack.word(exact)
                if (known == word && !(ctx.words.isEmpty() && ctx.reachesStart)) return word
                val lower = pack.idOf(word.lowercase())
                return if (lower >= 0 && pack.unigramLogProb(lower) >= pack.unigramLogProb(exact)) pack.word(lower) else known
            }
        }
        if (ctx.words.isEmpty() && ctx.reachesStart && history.count(word.lowercase()) >= 1f) return word.lowercase()
        return word
    }

    /** Follows the user when they switch between languages mid-conversation. */
    private fun updateLanguageWeights(word: String) {
        if (languages.size < 2) return
        val scores = languages.map { l ->
            val id = l.pack!!.idOf(word)
            l.weight * 0.85f + 0.35f * (if (id >= 0) l.pack.unigramLogProb(id) else -15f)
        }
        val top = scores.max()
        languages.forEachIndexed { i, l -> l.weight = (scores[i] - top).coerceAtLeast(-5f) }
    }

    fun isKnown(word: String): Boolean {
        if (word.isEmpty()) return false
        if (word in personal || personal.any { it.equals(word, ignoreCase = true) }) return true
        if (history.count(word) >= LEARN_THRESHOLD || history.count(word.lowercase()) >= LEARN_THRESHOLD) return true
        for (l in languages) {
            val pack = l.pack!!
            val id = pack.idOf(word)
            if (id >= 0 && sameSpelling(pack.word(id), word)) return true
        }
        val s = word.length - 2
        if (s > 1 && Tokenizer.isApostrophe(word[s]) && word[s + 1].lowercaseChar() == 's') return isKnown(word.substring(0, s))
        if (elision) {
            val cut = word.indexOfFirst { Tokenizer.isApostrophe(it) }
            if (cut in 1 until word.length - 1) return isKnown(word.substring(cut + 1))
        }
        return false
    }

    private fun sameSpelling(known: String, typed: String): Boolean {
        val b = if (typed.any { it == '’' }) typed.replace('’', '\'') else typed
        // Names count as known in lower case too; they are offered capitalised instead.
        return known.equals(b, ignoreCase = true)
    }

    private fun refreshUserLexicon() {
        val key = history.vocabularyVersion to personal.hashCode()
        if (key == userWordsKey) return
        userWordsKey = key
        val words = LinkedHashSet<String>()
        for (w in personal) if (isUnknownToPacks(w)) words.add(w)
        for (w in history.frequentWords(LEARN_THRESHOLD, 4000)) if (isUnknownToPacks(w)) words.add(w)
        val list = words.filter { w -> Folding.fold(w).let { it.isNotEmpty() && it.length <= 40 } }
        val current = user?.lexicon as? UserLexicon
        if (current != null && current.words == list) return
        user = if (list.isEmpty()) null else Active(UserLexicon(list, personal, history), null, 0f)
    }

    fun isKnownToDictionaries(word: String): Boolean = !isUnknownToPacks(word)

    private fun isUnknownToPacks(w: String) = languages.none { l ->
        val id = l.pack!!.idOf(w)
        id >= 0 && l.pack.word(id).equals(w, ignoreCase = true)
    }

    // ---- Suggesting -----------------------------------------------------------------------------

    private fun prepare(ctx: Context): List<Active> {
        refreshUserLexicon()
        val all = languages + listOfNotNull(user)
        for (l in all) l.setContext(ctx)
        return all
    }

    /** Suggestions while the word [text] is being typed after [context]. */
    fun suggest(context: Context, presses: List<Press>, text: String, options: SuggestOptions = SuggestOptions()): Suggestions {
        if (text.isEmpty()) return Suggestions.EMPTY
        val cut = if (elision) text.indexOfLast { Tokenizer.isApostrophe(it) } else -1
        if (cut >= 0 && cut < text.length - 1 && presses.size == text.length) {
            val prefix = text.substring(0, cut + 1)
            val ctx = Context((context.words + prefix.replace('’', '\'')).takeLast(3), context.reachesStart && context.words.size < 3)
            val whole = suggestWord(context, presses, text, options)
            val tail = suggestWord(ctx, presses.subList(cut + 1, presses.size), text.substring(cut + 1), options)
            if (whole.typedKnown && !tail.typedKnown) return whole
            fun join(s: Suggestion) = Suggestion(prefix + s.text, s.kind, s.score)
            return Suggestions(text, whole.typedKnown || tail.typedKnown, tail.items.map(::join), tail.autocorrect?.let(::join), tail.typedRank, tail.doubtful)
        }
        return suggestWord(context, presses, text, options)
    }

    private class Scored(val text: String, val score: Float, val finishScore: Float, val kind: SuggestionKind, val sameLetters: Boolean)

    private fun suggestWord(context: Context, presses: List<Press>, text: String, options: SuggestOptions): Suggestions {
        val active = prepare(context)
        val inputs = expand(presses)
        val key = Folding.fold(text)
        val t = tuning
        val pool = HashMap<String, Scored>()
        val stamp = context to history.version
        val touch = literalTouch(inputs)

        fun offer(h: Hit, weight: Float) {
            if (options.blockOffensive && h.lexicon.isOffensive(h.id)) return
            val raw = h.text
            if (history.isBlocked(raw)) return
            val spelling = spellingPenalty(text, raw, h.remaining)
            val core = -h.touch + t.languageWeight * h.logProb + weight - spelling
            val display = matchCase(text, raw)
            val score = core - if (h.remaining > 0) t.completionBase + t.completionPerLetter * h.remaining else 0f
            // Several changes at once are rarely what happened: "biryani" is not "Britain".
            val stretch = t.manyEdits * maxOf(0f, h.touch - touch - t.manyEditsFrom)
            val finish = core - stretch - when {
                h.remaining == 0 -> 0f
                // "whatsap": the second of a double letter was left out at the end.
                h.remaining == 1 && raw.length > 1 && raw[raw.length - 1] == raw[raw.length - 2] -> t.missingDouble
                h.remaining <= 2 -> t.endingBase + t.endingPerLetter * (h.remaining - 1)
                else -> Float.POSITIVE_INFINITY
            }
            val old = pool[display]
            if (old != null && old.score >= score) return
            val sameLetters = h.remaining == 0 && h.firstId < 0 && Folding.fold(raw) == key
            pool[display] = Scored(display, score, finish, if (h.remaining > 0) SuggestionKind.COMPLETION else SuggestionKind.CORRECTION, sameLetters)
        }

        if (inputs.isNotEmpty()) {
            for (l in active) {
                l.typing.decode(inputs, geometry, stamp)
                for (h in l.typing.complete()) offer(h, l.weight)
                for (h in l.typing.completions(options.count + 4)) offer(h, l.weight)
            }
        }

        val known = isKnown(text)
        val literal = pool.remove(text)
        // "london" is known, but only as "London".
        val recased = if (literal != null || !known || text in personal || history.count(text) >= LEARN_THRESHOLD) null
        else pool.values.filter { it.sameLetters && it.text.equals(text, ignoreCase = true) }.maxByOrNull { it.score }
        val typedScore = when {
            literal != null -> literal.score
            recased != null -> recased.score
            known -> -touch - t.languageWeight * KNOWN_BUT_UNSCORED
            else -> -touch - t.languageWeight * (t.unknownBase - t.unknownPerLetterWeight * (languages.firstOrNull()?.spelling?.logProb(key) ?: 0f))
        }

        val seen = HashSet<String>()
        val ranked = pool.values.sortedByDescending { it.score }.filter { seen.add(it.text.lowercase()) }.toMutableList()
        var correction: Scored? = null
        val fixed = knownCorrection(text)
        val shortcut = shortcuts[text.lowercase()]
        if (shortcut != null) {
            correction = Scored(shortcut, Float.MAX_VALUE, Float.MAX_VALUE, SuggestionKind.SHORTCUT, false)
        } else if (fixed != null && !known) {
            correction = Scored(matchCase(text, fixed), Float.MAX_VALUE, Float.MAX_VALUE, SuggestionKind.CORRECTION, false)
        } else if (isCorrectable(text)) {
            // Letters picked from a long-press menu are there on purpose.
            val chosen = text.lowercase().filter { c -> c.code >= 0x80 && !Tokenizer.isApostrophe(c) && (geometry.keyFor(c)?.layer ?: 1) != 0 }
            val best = pool.values.filter { c -> chosen.all { it in c.text.lowercase() } }.maxByOrNull { it.finishScore }
            if (best != null) {
                val onlyDetails = best.sameLetters
                // A capital in the middle of a sentence marks a name.
                val name = text[0].isUpperCase() && text.any { it.isLowerCase() } && !known
                val trust = if (!name) 0f else if (context.words.isNotEmpty()) t.nameTrust else t.nameTrust / 3
                val margin = when {
                    known && !onlyDetails -> t.marginKnown + options.caution
                    known -> KNOWN_DETAIL_MARGIN
                    onlyDetails -> 0f
                    // Long words nobody has heard of are usually misspelled.
                    else -> t.marginUnknown + options.caution + trust - t.longWordDoubt * maxOf(0, key.length - 7)
                }
                val lengthOk = key.length > 1 || onlyDetails
                // "birt" is more likely an unfinished "birthday" than a mistyped "but".
                val unfinished = (ranked.firstOrNull()?.score ?: 0f) - best.score > t.unfinishedMargin
                if (lengthOk && !unfinished && best.finishScore - typedScore > margin) correction = best
            }
        }
        if (correction == null && recased != null && isCorrectable(text)) correction = recased
        if (correction != null) {
            ranked.removeAll { it.text.equals(correction.text, ignoreCase = true) }
            ranked.add(0, correction)
        }
        val items = ranked.take(options.count).map { Suggestion(it.text, it.kind, it.score) }
        val auto = if (options.autocorrect || correction?.kind == SuggestionKind.SHORTCUT) items.firstOrNull().takeIf { correction != null } else null
        return Suggestions(text, known, items, auto, ranked.count { it.score > typedScore }, correction != null)
    }

    private fun knownCorrection(text: String): String? {
        for (l in languages) l.pack?.knownCorrection(text.replace('’', '\''))?.let { return it }
        return null
    }

    private fun isCorrectable(text: String): Boolean {
        if (text.any { !Tokenizer.isWordChar(it) && !Tokenizer.isApostrophe(it) }) return false
        val upper = text.count { it.isUpperCase() }
        return upper == 0 || upper == text.length && text.length > 3 || (upper == 1 && text[0].isUpperCase())
    }

    private fun literalTouch(inputs: List<Press>): Float {
        var sum = 0f
        for (p in inputs) {
            if (p.x.isNaN()) continue
            val k = geometry.keyFor(p.char) ?: continue
            val dx = (p.x - k.x) / tuning.sigmaX
            val dy = (p.y - k.y) / tuning.sigmaY
            sum += 0.5f * (dx * dx + dy * dy)
        }
        return sum
    }

    /** One entry per letter of the folded spelling, so `ß` counts as two presses and `'` as none. */
    private fun expand(presses: List<Press>): List<Press> {
        if (presses.all { Folding.fold(it.char).length == 1 }) return presses
        val out = ArrayList<Press>(presses.size + 1)
        for (p in presses) {
            val f = Folding.fold(p.char)
            if (f.length == 1) out.add(p) else for (c in f) out.add(Press(c))
        }
        return out
    }

    private fun spellingPenalty(typed: String, word: String, remaining: Int): Float {
        val t = tuning
        var penalty = 0f
        for (c in typed) {
            if (c.code < 0x80) continue
            val lower = c.lowercaseChar()
            if (Folding.fold(lower).let { it.length != 1 || it[0] != lower } && !Tokenizer.isApostrophe(c) &&
                word.none { it.lowercaseChar() == lower }
            ) penalty += t.accentWrong
        }
        val visible = if (remaining > 0) maxOf(0, word.length - remaining) else word.length
        for (i in 0 until visible) {
            val c = word[i]
            if (c.code < 0x80) continue
            val lower = c.lowercaseChar()
            if (Folding.fold(lower).let { it.length != 1 || it[0] != lower } && typed.none { it.lowercaseChar() == lower }) {
                penalty += if ((geometry.keyFor(lower)?.layer ?: 1) == 0) t.accentMissingOwnKey else t.accentMissing
            }
        }
        if (typed.any { Tokenizer.isApostrophe(it) } && word.none { Tokenizer.isApostrophe(it) }) penalty += 2.5f
        if (remaining == 0 && word[0].isUpperCase() && !typed[0].isUpperCase()) penalty += t.caseAdded
        return penalty
    }

    /** Next-word predictions for an empty input. */
    fun predict(context: Context, options: SuggestOptions = SuggestOptions()): List<Suggestion> {
        val best = HashMap<String, Float>()
        for (l in prepare(context)) {
            l.lexicon.forEachLikely { id, lp ->
                val s = lp + l.weight
                if (s > MIN_PREDICTION) best.merge(IdKey.of(l, id), s) { a, b -> maxOf(a, b) }
            }
        }
        // Words are decoded only for the best few candidates.
        val out = ArrayList<Suggestion>()
        val seen = HashSet<String>()
        for ((k, s) in best.entries.sortedByDescending { it.value }) {
            val (l, id) = IdKey.resolve(k, languages, user)
            if (options.blockOffensive && l.lexicon.isOffensive(id)) continue
            val word = l.lexicon.word(id)
            if (history.isBlocked(word) || !seen.add(word.lowercase())) continue
            out.add(Suggestion(word, SuggestionKind.PREDICTION, s))
            if (out.size >= options.count) break
        }
        return out
    }

    private object IdKey {
        fun of(l: Any, id: Int) = "${System.identityHashCode(l)}:$id"
        fun <T> resolve(k: String, languages: List<T>, user: T?): Pair<T, Int> {
            val cut = k.indexOf(':')
            val h = k.substring(0, cut).toInt()
            val owner = languages.firstOrNull { System.identityHashCode(it) == h } ?: user!!
            return owner to k.substring(cut + 1).toInt()
        }
    }

    /** Words matching a swipe, best first. */
    fun glide(context: Context, path: GlidePath, options: SuggestOptions = SuggestOptions()): List<Suggestion> {
        val pool = HashMap<String, Float>()
        for (l in prepare(context)) {
            for (h in l.gliding.decode(path, geometry, options.count + 4)) {
                if (options.blockOffensive && h.lexicon.isOffensive(h.id)) continue
                val word = h.text
                if (history.isBlocked(word)) continue
                val s = -tuning.glideShapeWeight * h.touch + tuning.glideLanguageWeight * h.logProb + l.weight
                pool.merge(word, s) { a, b -> maxOf(a, b) }
            }
        }
        val seen = HashSet<String>()
        return pool.entries.sortedByDescending { it.value }.filter { seen.add(it.key.lowercase()) }
            .take(options.count).map { Suggestion(it.key, SuggestionKind.GLIDE, it.value) }
    }

    companion object {
        const val LEARN_THRESHOLD = 2f
        private const val SECONDARY_WEIGHT = -1.6f
        private const val KNOWN_BUT_UNSCORED = 13f
        private const val KNOWN_DETAIL_MARGIN = 0.7f
        private const val MIN_PREDICTION = -11f

        /** Applies the capitalisation of [typed] to [word]. */
        fun matchCase(typed: String, word: String): String {
            val letters = typed.count { it.isLetter() }
            val upper = typed.count { it.isUpperCase() }
            return when {
                upper == 0 -> word
                letters > 1 && upper == letters -> word.uppercase()
                typed.first { it.isLetter() }.isUpperCase() -> capitalise(word)
                else -> word
            }
        }

        fun capitalise(word: String): String =
            if (word.isEmpty() || word.any { it.isUpperCase() }) word else word.replaceFirstChar { it.titlecase() }
    }
}

/** Words that no language pack contains: names, slang, whatever the user keeps typing. */
internal class UserLexicon(val words: List<String>, private val personal: Set<String>, private val history: UserHistory) : Lexicon {
    private val base = FloatArray(words.size) { i ->
        if (words[i] in personal) -10f else (-11.5f + 0.5f * Math.log(1.0 + history.count(words[i])).toFloat()).coerceAtMost(-9f)
    }
    override val trie = Trie.build(words.map { Folding.fold(it) }, ByteArray(words.size) { Quant.encode(base[it]) })
    private val nodes = IntArray(words.size).also { a ->
        for (n in 0 until trie.size) for (k in trie.wordStart[n] until trie.wordStart[n + 1]) a[trie.wordIds[k]] = n
    }
    private val index = HashMap<String, Int>().also { m -> words.forEachIndexed { i, w -> m[w] = i } }
    private val scores = HashMap<Int, Float>()
    private val nodeBest = HashMap<Int, Float>()

    fun setContext(ctx: Context) {
        scores.clear()
        nodeBest.clear()
        history.blend(ctx) { word, lp ->
            val id = index[word] ?: return@blend
            val s = LogMath.add(base[id], lp)
            scores[id] = s
            var n = nodes[id]
            while (n >= 0 && (nodeBest[n] ?: Float.NEGATIVE_INFINITY) < s) {
                nodeBest[n] = s
                n = trie.parent[n]
            }
        }
    }

    override fun word(id: Int) = words[id]
    override fun logProb(id: Int) = scores[id] ?: base[id]
    override fun lookahead(node: Int) = maxOf(nodeBest[node] ?: Float.NEGATIVE_INFINITY, Quant.decode(trie.best[node]) + Quant.STEP)
    override fun nodeOf(id: Int) = nodes[id]
    override fun isOffensive(id: Int) = false
    override fun forEachLikely(visit: (id: Int, logProb: Float) -> Unit) {
        for ((id, lp) in scores) visit(id, lp)
    }
}

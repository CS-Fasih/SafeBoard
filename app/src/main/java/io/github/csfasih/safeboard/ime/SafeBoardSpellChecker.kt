package io.github.csfasih.safeboard.ime

import android.service.textservice.SpellCheckerService
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import io.github.csfasih.safeboard.SafeBoardApp
import io.github.csfasih.safeboard.data.Languages
import io.github.csfasih.safeboard.engine.Tokenizer

/** Underlines unknown words in text fields of any app, using the same offline dictionaries. */
class SafeBoardSpellChecker : SpellCheckerService() {
    override fun createSession(): Session = object : Session() {
        private val app get() = SafeBoardApp.of(this@SafeBoardSpellChecker)

        override fun onCreate() {
            app.engine.setCheckerLanguages(app.prefs.let { p -> (listOf(p.currentLanguage) + p.languages).distinct().map { Languages[it] } })
        }

        override fun onGetSuggestions(info: TextInfo, limit: Int): SuggestionsInfo {
            val none = SuggestionsInfo(0, emptyArray())
            val word = info.text.orEmpty().trim { !Tokenizer.isWordChar(it) }
            if (!app.prefs.spellCheck || word.length < 2 || word.any { it.isDigit() || !Tokenizer.isWordChar(it) && !Tokenizer.isApostrophe(it) }) return none
            // Abbreviations and names in capitals are left alone.
            if (word.length <= 5 && word.all { it.isUpperCase() }) return none
            val found = app.engine.check(word) ?: return SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, emptyArray())
            var flags = SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO
            if (found.isNotEmpty()) flags = flags or SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS
            return SuggestionsInfo(flags, found.take(limit).toTypedArray())
        }
    }
}

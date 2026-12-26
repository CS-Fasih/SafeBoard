package io.github.csfasih.safeboard.data

/**
 * A language SafeBoard can type.
 *
 * @property layouts layout ids the user can choose from, the first is the default
 * @property accents long-press variants per letter, most useful first
 * @property punctuation characters replacing `,` `.` `?` and `;` where the script has its own
 */
class Language(
    val tag: String,
    val name: String,
    val englishName: String,
    val layouts: List<String>,
    val accents: Map<Char, String> = emptyMap(),
    val digits: String? = null,
    val currency: String = "$",
    val comma: Char = ',',
    val fullStop: String = ".",
    val questionMark: Char = '?',
    val semicolon: Char = ';',
    val rtl: Boolean = false,
    val hasCase: Boolean = true,
    val spaces: Boolean = true,
) {
    val packAsset: String get() = "lang/$tag.sbd"
}

object Languages {
    private val LATIN = listOf("qwerty", "qwertz", "azerty", "dvorak", "colemak")

    private fun latin(first: String) = listOf(first) + LATIN.filter { it != first }

    private fun accents(vararg pairs: String): Map<Char, String> = pairs.associate { it[0] to it.substring(1) }

    private const val ARABIC_DIGITS = "٠١٢٣٤٥٦٧٨٩"
    private const val PERSIAN_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
    private const val HINDI_DIGITS = "०१२३४५६७८९"
    private const val BENGALI_DIGITS = "০১২৩৪৫৬৭৮৯"

    val all: List<Language> = listOf(
        Language("en", "English", "English", latin("qwerty")),
        Language(
            "ur", "اردو", "Urdu", listOf("urdu_phonetic", "urdu_standard"), digits = PERSIAN_DIGITS, currency = "₨",
            comma = '،', fullStop = "۔", questionMark = '؟', semicolon = '؛', rtl = true, hasCase = false,
        ),
        Language("ur_Latn", "Roman Urdu", "Urdu (Roman)", latin("qwerty"), currency = "₨"),
        Language(
            "hi", "हिन्दी", "Hindi", listOf("hindi"), digits = HINDI_DIGITS, currency = "₹", fullStop = "।", hasCase = false,
        ),
        Language(
            "bn", "বাংলা", "Bengali", listOf("bengali"), digits = BENGALI_DIGITS, currency = "৳", fullStop = "।", hasCase = false,
        ),
        Language(
            "ar", "العربية", "Arabic", listOf("arabic"), digits = ARABIC_DIGITS, currency = "﷼",
            comma = '،', questionMark = '؟', semicolon = '؛', rtl = true, hasCase = false,
        ),
        Language(
            "fa", "فارسی", "Persian", listOf("persian"), digits = PERSIAN_DIGITS, currency = "﷼",
            comma = '،', questionMark = '؟', semicolon = '؛', rtl = true, hasCase = false,
        ),
        Language("es", "Español", "Spanish", listOf("spanish") + LATIN, accents("aá", "eé", "ií", "oó", "uúü", "nñ"), currency = "€"),
        Language("fr", "Français", "French", latin("azerty"), accents("eéèêë", "aàâæ", "cç", "iîï", "oôœ", "uùûü"), currency = "€"),
        Language("de", "Deutsch", "German", listOf("german") + latin("qwertz"), accents("aä", "oö", "uü", "sß"), currency = "€"),
        Language("it", "Italiano", "Italian", latin("qwerty"), accents("aà", "eèé", "iì", "oò", "uù"), currency = "€"),
        Language("pt", "Português", "Portuguese (Brazil)", latin("qwerty"), accents("aãáàâ", "eéê", "ií", "oõóô", "uúü", "cç"), currency = "R$"),
        Language("nl", "Nederlands", "Dutch", latin("qwerty"), accents("eéëè", "iï", "oóö", "uü"), currency = "€"),
        Language("ru", "Русский", "Russian", listOf("russian"), accents("её", "ьъ"), currency = "₽"),
        Language("uk", "Українська", "Ukrainian", listOf("ukrainian"), accents("гґ", "ьъ", "еёэ", "иы"), currency = "₴"),
        Language("tr", "Türkçe", "Turkish", listOf("turkish") + LATIN, accents("gğ", "ıi", "iı", "oö", "sş", "uü", "cç", "aâ"), currency = "₺"),
        Language("pl", "Polski", "Polish", latin("qwerty"), accents("aą", "cć", "eę", "lł", "nń", "oó", "sś", "zżź"), currency = "zł"),
        Language("id", "Bahasa Indonesia", "Indonesian", latin("qwerty"), currency = "Rp"),
        Language("ms", "Bahasa Melayu", "Malay", latin("qwerty"), currency = "RM"),
        Language("tl", "Filipino", "Filipino", latin("qwerty"), accents("nñ"), currency = "₱"),
        Language("sv", "Svenska", "Swedish", listOf("swedish") + LATIN, accents("aäå", "oö", "eé"), currency = "kr"),
        Language("da", "Dansk", "Danish", listOf("danish") + LATIN, accents("aåæ", "oø", "eé"), currency = "kr"),
        Language("nb", "Norsk bokmål", "Norwegian", listOf("norwegian") + LATIN, accents("aåæ", "oøóò", "eéè"), currency = "kr"),
        Language("fi", "Suomi", "Finnish", listOf("swedish") + LATIN, accents("aäå", "oö", "sš", "zž"), currency = "€"),
        Language("cs", "Čeština", "Czech", latin("qwertz"), accents("aá", "cč", "dď", "eěé", "ií", "nň", "oó", "rř", "sš", "tť", "uůú", "yý", "zž"), currency = "Kč"),
        Language("ro", "Română", "Romanian", latin("qwerty"), accents("aăâ", "iî", "sș", "tț"), currency = "lei"),
        Language("hu", "Magyar", "Hungarian", latin("qwertz"), accents("aá", "eé", "ií", "oóöő", "uúüű"), currency = "Ft"),
        Language("el", "Ελληνικά", "Greek", listOf("greek"), accents("αά", "εέ", "ηή", "ιίϊΐ", "οό", "υύϋΰ", "ωώ", "σς"), currency = "€", questionMark = ';', semicolon = '·'),
        Language("he", "עברית", "Hebrew", listOf("hebrew"), currency = "₪", rtl = true, hasCase = false),
    )

    private val byTag = all.associateBy { it.tag }

    operator fun get(tag: String): Language = byTag[tag] ?: all.first()
    fun find(tag: String): Language? = byTag[tag]

    /** Languages to enable on first start, guessed from the phone's language settings. */
    fun defaultsFor(locales: List<java.util.Locale>): List<String> {
        val out = LinkedHashSet<String>()
        for (l in locales) {
            val code = when (l.language) { "no", "nn" -> "nb"; "in" -> "id"; "iw" -> "he"; "fil" -> "tl"; else -> l.language }
            byTag[code]?.let { out.add(it.tag) }
            if (code == "ur" || l.country == "PK") out.add("ur_Latn")
        }
        if (out.none { Languages[it].hasCase && it != "ru" && it != "uk" && it != "el" }) out.add("en")
        if ("ur_Latn" in out) out.add("en")
        return out.toList()
    }
}

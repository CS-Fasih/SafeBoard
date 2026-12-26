package io.github.csfasih.safeboard.layout

/**
 * Letter rows of a layout.
 *
 * @property shifted characters shown while shift is active, for scripts without upper and lower case
 * @property shiftKey whether the last row starts with a shift key
 * @property deleteOnTop puts delete at the end of the first row, as Hebrew keyboards do
 */
class LetterLayout(
    val id: String,
    val name: String,
    val rows: List<String>,
    val shifted: List<String>? = null,
    val shiftKey: Boolean = true,
    val deleteOnTop: Boolean = false,
    val popups: Map<Char, String> = emptyMap(),
)

object Layouts {
    private fun popups(vararg pairs: String): Map<Char, String> = pairs.associate { it[0] to it.substring(1) }

    private val all = listOf(
        LetterLayout("qwerty", "QWERTY", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")),
        LetterLayout("qwertz", "QWERTZ", listOf("qwertzuiop", "asdfghjkl", "yxcvbnm")),
        LetterLayout("azerty", "AZERTY", listOf("azertyuiop", "qsdfghjklm", "wxcvbn'")),
        LetterLayout("dvorak", "Dvorak", listOf("',.pyfgcrl", "aoeuidhtns", "jkxbmwvz"), popups = popups("sz", "lq", "/;", ";q")),
        LetterLayout("colemak", "Colemak", listOf("qwfpgjluy'", "arstdhneio", "zxcvbkm")),
        LetterLayout("spanish", "QWERTY (Ñ)", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")),
        LetterLayout("german", "QWERTZ (Ü Ö Ä)", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm")),
        LetterLayout("swedish", "QWERTY (Å Ö Ä)", listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm")),
        LetterLayout("danish", "QWERTY (Å Æ Ø)", listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm")),
        LetterLayout("norwegian", "QWERTY (Å Ø Æ)", listOf("qwertyuiopå", "asdfghjkløæ", "zxcvbnm")),
        LetterLayout("turkish", "Türkçe Q", listOf("qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç")),
        LetterLayout("russian", "ЙЦУКЕН", listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")),
        LetterLayout("ukrainian", "ЙЦУКЕН", listOf("йцукенгшщзхї", "фівапролджє", "ячсмитьбю")),
        LetterLayout("greek", "Ελληνικά", listOf("ςερτυθιοπ", "ασδφγηξκλ", "ζχψωβνμ")),
        LetterLayout("hebrew", "עברית", listOf("קראטוןםפ", "שדגכעיחלךף", "זסבהנמצתץ"), shiftKey = false, deleteOnTop = true),
        LetterLayout(
            "arabic", "العربية", listOf("ضصثقفغعهخحج", "شسيبلاتنمكط", "ذءؤرىةوزظد"), shiftKey = false,
            popups = popups("اأإآٱ", "يئى", "ىئي", "وؤ", "هة", "تة", "كگ", "بپ", "جچ", "فڤ", "زژ", "ءئ", "لﻻ"),
        ),
        LetterLayout(
            "persian", "فارسی", listOf("ضصثقفغعهخحج", "شسیبلاتنمکگ", "ظطژزرذدپوچ"), shiftKey = false,
            popups = popups("اآأإء", "یئي", "هةۀ", "وؤ", "کك", "گـ", "تة", "پ\u200C"),
        ),
        LetterLayout(
            "urdu_phonetic", "صوتی (Phonetic)", listOf("قوعرتےءیہپ", "اسدفگحجکل", "زشچطبنم"),
            shifted = listOf("ْؤٰڑٹۓئِۃُ", "آصڈؑغھضخؒ", "ذژثظؓں٘"),
            popups = popups(
                "قْ", "وؤّ", "عٰ", "رڑ", "تٹ", "ےۓَ", "ءئأ", "یِى", "ہھۃۂ", "پُ", "اآأإٱ", "سص", "دڈ", "فّ", "گغ", "حھ", "جض", "کخك", "لؒ",
                "زذض", "شژ", "چث", "طظ", "بّ", "نں", "مّ",
            ),
        ),
        LetterLayout(
            "urdu_standard", "معیاری (Standard)", listOf("طصھدٹپتبجح", "مورنلہاکی", "قفےسشغع"),
            shifted = listOf("ظضذڈثّۃـچخ", "ژزڑںۂءآگي", "ۓؤئؔؒؑؓ"),
            popups = popups("طظ", "صض", "ھذ", "دڈ", "ٹث", "تۃ", "جچ", "حخ", "مژ", "وزؤ", "رڑ", "نں", "ہۂء", "اآأ", "کگ", "یيئ", "ےۓئ"),
        ),
        LetterLayout(
            "hindi", "हिन्दी (InScript)", listOf("ौैाीूबहगदजड", "ोे्िुपरकतचट", "ंमनवलसय़"),
            shifted = listOf("औऐआईऊभङघधझढ", "ओएअइउफऱखथछठ", "ँणञऴळशषऋ"),
            popups = popups("ौऔॉ", "ैऐॅ", "ाआऑ", "ीई", "ूऊ", "बभ", "हङ", "गघ", "दध", "जझ", "डढड़", "ोओॊ", "ेएॆ", "्अ", "िइ", "ुउ", "पफ", "रऱृ", "कखक्ष", "तथत्र", "चछश्र", "टठ", "ंँः", "मण", "नञ", "वऴ", "लळ", "सशष", "य़ऋज्ञ"),
        ),
        LetterLayout(
            "bengali", "বাংলা", listOf("ৌৈাীূবহগদজড", "োে্িুপরকতচট", "ংমনলসযয়"),
            shifted = listOf("ঔঐআঈঊভঙঘধঝঢ", "ওএঅইউফড়খথছঠ", "ঁণঞৎশষৃ"),
            popups = popups("ৌঔ", "ৈঐ", "াআ", "ীঈ", "ূঊ", "বভ", "হঙঃ", "গঘ", "দধ", "জঝ", "ডঢড়", "োও", "েএ", "্অ", "িই", "ুউ", "পফ", "রড়ঢ়", "কখ", "তথৎ", "চছ", "টঠ", "ংঁঃ", "মণ", "নণঞ", "সশষ", "যৃঋ"),
        ),
    )

    private val byId = all.associateBy { it.id }

    operator fun get(id: String): LetterLayout = byId[id] ?: all.first()

    /** Accented variants offered on every Latin layout, after those of the active language. */
    val latinAccents: Map<Char, String> = popups(
        "aàáâäæãåāăą", "cçćč", "dďđð", "eèéêëēėęě", "gğģ", "hħ", "iìíîïīįı", "kķ", "lłľļĺ", "nñńňņ", "oòóôöøœōõő",
        "rřŕ", "sßśšşș", "tťțţþ", "uùúûüūůűų", "wŵ", "yýÿŷ", "zžźż",
    )

    /** Symbols reachable by holding a letter key, by position. */
    val symbolHints: List<String> = listOf("1234567890", "@#$%&-+()", "*\"':;!?")

    val symbolRows = listOf("1234567890", "@#$%&-+()/", "*\"':;!?_")
    val moreSymbolRows = listOf("~`|•√π÷×§∆", "£¢€¥^°={}\\", "%©®™✓[]¶")

    /** Variants when holding a symbol. */
    val symbolPopups: Map<Char, String> = popups(
        "1¹½⅓¼⅛", "2²⅔", "3³¾⅜", "4⁴", "5⁵⅝", "6⁶", "7⁷⅞", "8⁸", "9⁹", "0⁰∅ⁿ",
        "$€£¥₨₹₱¢₺₽", "&§", "-–—·_", "+±", "(<[{", ")>]}", "*★†‡", "\"“”„«»", "'‘’‚‹›", ":：", "!¡", "?¿‽", "/\\÷", "%‰℅", "#№",
        "•♪♥♠♦♣", "√∛", "πΠ", "§¶", "^↑↓←→", "°′″", "=≠≈≤≥∞", "{(", "})", "[(", "])", "✓✗✔✘", "_‗",
    )

    val fullStopPopup: List<String> = listOf(",", "?", "!", "#", "@", "/", "&", "%", "'", "\"", ":", ";", "(", ")", "-", "+")
}

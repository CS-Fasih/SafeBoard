package io.github.csfasih.safeboard.layout

import android.graphics.RectF

/** Key codes that are not characters. */
object Code {
    const val SHIFT = -1
    const val DELETE = -2
    const val ENTER = -3
    const val SYMBOLS = -4
    const val MORE_SYMBOLS = -5
    const val LETTERS = -6
    const val LANGUAGE = -7
    const val EMOJI = -8
    const val NUMPAD = -9
    const val TEXT = -10
    const val COMMA_MENU = -11
    const val SPACE = 32
}

enum class KeyStyle { LETTER, SPECIAL, ACTION, SPACE }

/**
 * One key.
 *
 * @property bounds visible area
 * @property touch area that reacts to touches; neighbouring keys share no gaps
 * @property popups variants when held, the first is preselected
 */
class Key(
    val code: Int,
    val label: String,
    val text: String = label,
    val style: KeyStyle = KeyStyle.LETTER,
    val hint: String? = null,
    val popups: List<String> = emptyList(),
    val row: Int = 0,
) {
    val bounds = RectF()
    val touch = RectF()
    var pressed = false

    /** True for keys that take part in glide typing and touch correction. */
    var letter = false

    val isCharacter: Boolean get() = code > 32 || code == Code.TEXT
}

enum class Page { LETTERS, SYMBOLS, MORE_SYMBOLS, NUMPAD, PHONE }

enum class ShiftState { OFF, ON, AUTO, LOCKED;
    val active: Boolean get() = this != OFF
}

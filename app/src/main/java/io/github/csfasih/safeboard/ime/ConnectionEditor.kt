package io.github.csfasih.safeboard.ime

import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/** [Editor] on top of the connection to the current text field. */
class ConnectionEditor(private val connection: () -> InputConnection?, private val info: EditorInfo) : Editor {
    override fun before(count: Int): CharSequence = connection()?.getTextBeforeCursor(count, 0) ?: ""
    override fun after(count: Int): CharSequence = connection()?.getTextAfterCursor(count, 0) ?: ""
    override fun setComposing(text: CharSequence) { connection()?.setComposingText(text, 1) }
    override fun finishComposing() { connection()?.finishComposingText() }
    override fun composeRegion(start: Int, end: Int) { connection()?.setComposingRegion(start, end) }
    override fun commit(text: CharSequence) { connection()?.commitText(text, 1) }
    override fun delete(before: Int, after: Int) { connection()?.deleteSurroundingText(before, after) }
    override fun select(start: Int, end: Int) { connection()?.setSelection(start, end) }
    override fun performAction(action: Int) { connection()?.performEditorAction(action) }
    override fun capsMode(): Boolean = info.inputType != 0 && (connection()?.getCursorCapsMode(info.inputType) ?: 0) != 0
    override fun beginBatch() { connection()?.beginBatchEdit() }
    override fun endBatch() { connection()?.endBatchEdit() }

    override fun sendKey(code: Int, meta: Int) {
        val c = connection() ?: return
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        c.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        c.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
    }
}

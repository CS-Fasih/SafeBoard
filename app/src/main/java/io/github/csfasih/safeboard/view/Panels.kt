package io.github.csfasih.safeboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.data.ClipboardStore
import io.github.csfasih.safeboard.data.Language
import io.github.csfasih.safeboard.data.Prefs
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes

/** Grid with every tool; opened from the button at the left of the strip. */
@SuppressLint("ViewConstructor")
class ToolGrid(context: Context, theme: KeyboardTheme, active: Set<String>, onTool: (String) -> Unit) : ScrollView(context) {
    init {
        isVerticalScrollBarEnabled = false
        val columns = 4
        addView(context.column {
            setPadding(dp(6f), dp(4f), dp(6f), dp(6f))
            for (line in Tools.all.chunked(columns)) addView(context.row {
                for (tool in line) {
                    val on = tool.id in active
                    addView(context.column {
                        gravity = Gravity.CENTER
                        background = ripple(theme, null, dp(12f).toFloat())
                        addView(ImageView(context).apply {
                            setImageResource(tool.icon)
                            imageTintList = ColorStateList.valueOf(if (on) theme.onAccent else theme.stripIcon)
                            scaleType = ImageView.ScaleType.CENTER_INSIDE
                            val p = dp(9f)
                            setPadding(p, p, p, p)
                            background = if (on) rounded(theme.accent, dp(20f).toFloat()) else null
                        }, linear(dp(40f), dp(40f)))
                        addView(context.text(context.getString(tool.title), 12f, theme.keyText).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, linear(WRAP, WRAP).apply { topMargin = dp(2f) })
                        contentDescription = context.getString(tool.title)
                        isSelected = on
                        yieldsToTouch()
                        setOnClickListener { onTool(tool.id) }
                    }, linear(0, dp(62f), 1f, dp(1.5f)))
                }
                repeat(columns - line.size) { addView(View(context), linear(0, 1, 1f, dp(4f))) }
            }, linear(MATCH, WRAP))
        }, ViewGroup.LayoutParams(MATCH, WRAP))
    }
}

/** Clipboard history with pinned and recent clips. */
@SuppressLint("ViewConstructor")
class ClipboardPanel(
    context: Context, private val theme: KeyboardTheme, private val prefs: Prefs, private val store: ClipboardStore,
    private val onPaste: (String) -> Unit, private val onClose: () -> Unit,
) : FrameLayout(context) {
    init { refresh() }

    fun refresh() {
        removeAllViews()
        val root = context.column()
        addView(root, frame(MATCH, MATCH))
        val on = prefs.clipboardHistory
        root.addView(context.row {
            setPadding(dp(4f), 0, dp(4f), 0)
            addView(context.iconButton(R.drawable.ic_arrow_back, context.getString(R.string.tools_close), theme, theme.keyText) { onClose() }, linear(dp(42f), dp(42f)))
            addView(context.text(context.getString(R.string.tool_clipboard), 16f, theme.keyText, Gravity.START), linear(0, WRAP, 1f).apply { marginStart = dp(6f) })
            if (on) {
                if (store.all().isNotEmpty()) addView(link(R.string.clipboard_clear) { store.clear(); refresh() }, linear(WRAP, dp(38f)))
                addView(link(R.string.clipboard_turn_off) { prefs.clipboardHistory = false; store.clear(); refresh() }, linear(WRAP, dp(38f)))
            }
        }, linear(MATCH, dp(42f)))
        if (!on) {
            root.addView(message(R.string.clipboard_off_title, R.string.clipboard_off_text, R.string.clipboard_turn_on) { prefs.clipboardHistory = true; refresh() }, linear(MATCH, 0, 1f))
            return
        }
        val clips = store.all()
        if (clips.isEmpty()) {
            root.addView(message(null, R.string.clipboard_empty, null) {}, linear(MATCH, 0, 1f))
            return
        }
        val content = context.column { setPadding(dp(6f), 0, dp(6f), dp(6f)) }
        section(content, R.string.clipboard_pinned, clips.filter { it.pinned })
        section(content, R.string.clipboard_recent, clips.filter { !it.pinned })
        root.addView(ScrollView(context).apply { addView(content) }, linear(MATCH, 0, 1f))
    }

    private fun link(label: Int, onClick: () -> Unit) = context.text(context.getString(label), 13f, theme.keyText).apply {
        setPadding(dp(12f), 0, dp(12f), 0)
        background = ripple(theme, null, dp(19f).toFloat())
        setOnClickListener { onClick() }
    }

    private fun message(title: Int?, text: Int, action: Int?, onClick: () -> Unit) = context.column {
        gravity = Gravity.CENTER
        setPadding(dp(28f), dp(8f), dp(28f), dp(12f))
        if (title != null) addView(context.text(context.getString(title), 16f, theme.keyText), linear(MATCH, WRAP))
        addView(context.text(context.getString(text), 13.5f, theme.hint).apply { setLineSpacing(0f, 1.15f) }, linear(MATCH, WRAP).apply { topMargin = dp(6f) })
        if (action != null) addView(context.text(context.getString(action), 14f, theme.onAccent).apply {
            background = ripple(theme, rounded(theme.accent, dp(19f).toFloat()), dp(19f).toFloat())
            setPadding(dp(22f), 0, dp(22f), 0)
            setOnClickListener { onClick() }
        }, linear(WRAP, dp(38f)).apply { topMargin = dp(12f); gravity = Gravity.CENTER_HORIZONTAL })
    }

    private fun section(parent: LinearLayout, title: Int, clips: List<ClipboardStore.Clip>) {
        if (clips.isEmpty()) return
        parent.addView(context.text(context.getString(title), 12.5f, theme.hint, Gravity.START), linear(MATCH, WRAP).apply { setMargins(dp(6f), dp(6f), dp(6f), dp(2f)) })
        for (pair in clips.chunked(2)) parent.addView(context.row {
            gravity = Gravity.TOP
            for (c in pair) addView(card(c), linear(0, WRAP, 1f, dp(3f)))
            if (pair.size == 1) addView(View(context), linear(0, 1, 1f, dp(3f)))
        }, linear(MATCH, WRAP))
    }

    private fun card(clip: ClipboardStore.Clip): View = FrameLayout(context).apply {
        background = ripple(theme, rounded(if (theme.borders) theme.key else Themes.withAlpha(theme.keyText, 0.07f), dp(12f).toFloat()), dp(12f).toFloat())
        addView(context.text(clip.text.trim(), 14f, theme.keyText, Gravity.START).apply {
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
        }, frame(MATCH, WRAP))
        minimumHeight = dp(48f)
        setOnClickListener { onPaste(clip.text) }
        setOnLongClickListener { actions(clip); true }
    }

    private fun actions(clip: ClipboardStore.Clip) {
        val sheet = FrameLayout(context).apply { setBackgroundColor(Themes.withAlpha(0, 0.4f)); setOnClickListener { refresh() } }
        fun entry(icon: Int, label: Int, act: () -> Unit) = context.row {
            setPadding(dp(16f), 0, dp(20f), 0)
            background = ripple(theme, null, 0f)
            addView(ImageView(context).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(theme.popupText) }, linear(dp(20f), dp(20f)))
            addView(context.text(context.getString(label), 15f, theme.popupText), linear(WRAP, WRAP).apply { marginStart = dp(14f) })
            setOnClickListener { act() }
        }
        val menu = context.column {
            background = rounded(theme.popup, dp(16f).toFloat())
            clipToOutline = true
            addView(entry(R.drawable.ic_content_paste, R.string.clipboard_paste) { onPaste(clip.text) }, linear(MATCH, dp(46f)))
            addView(entry(R.drawable.ic_push_pin, if (clip.pinned) R.string.clipboard_unpin else R.string.clipboard_pin) { store.pin(clip, !clip.pinned); refresh() }, linear(MATCH, dp(46f)))
            addView(entry(R.drawable.ic_delete, R.string.clipboard_delete) { store.remove(clip); refresh() }, linear(MATCH, dp(46f)))
        }
        sheet.addView(menu, frame(dp(200f), WRAP, Gravity.CENTER))
        addView(sheet, frame(MATCH, MATCH))
        sheet.enter(duration = Motion.QUICK)
        menu.enter(y = 16f)
    }
}

/** Arrow keys, selection and clipboard buttons. */
@SuppressLint("ViewConstructor")
class EditPanel(context: Context, private val theme: KeyboardTheme, private val listener: Listener) : LinearLayout(context) {
    enum class Action { LEFT, RIGHT, UP, DOWN, HOME, END, SELECT_ALL, COPY, CUT, PASTE, DELETE }

    interface Listener {
        fun onEdit(action: Action, selecting: Boolean)
        fun onEditClose()
    }

    private var selecting = false
    private lateinit var select: TextView

    init {
        orientation = HORIZONTAL
        setPadding(dp(6f), dp(4f), dp(6f), dp(6f))
        val pad = context.column {
            addView(context.row { spacer(); key(R.drawable.ic_keyboard_arrow_up, "Up", Action.UP); spacer() }, linear(MATCH, 0, 1f))
            addView(context.row {
                key(R.drawable.ic_keyboard_arrow_left, "Left", Action.LEFT)
                select = context.text(context.getString(R.string.edit_select), 14f, theme.keyText)
                addView(select, linear(0, MATCH, 1f, dp(3f)))
                key(R.drawable.ic_keyboard_arrow_right, "Right", Action.RIGHT)
            }, linear(MATCH, 0, 1f))
            addView(context.row { key(R.drawable.ic_first_page, "Start of line", Action.HOME); key(R.drawable.ic_keyboard_arrow_down, "Down", Action.DOWN); key(R.drawable.ic_last_page, "End of line", Action.END) }, linear(MATCH, 0, 1f))
        }
        addView(pad, linear(0, MATCH, 3f))
        addView(context.column {
            label(R.string.edit_select_all, Action.SELECT_ALL)
            label(R.string.edit_cut, Action.CUT)
            label(R.string.edit_copy, Action.COPY)
            label(R.string.edit_paste, Action.PASTE)
            addView(context.row {
                addView(tile(context.iconButton(R.drawable.ic_keyboard, context.getString(R.string.key_letters), theme, theme.keyText, 10f) { listener.onEditClose() }), linear(0, MATCH, 1f, dp(3f)))
                addView(repeating(tile(context.iconButton(R.drawable.ic_backspace, context.getString(R.string.key_delete), theme, theme.keyText, 10f) {}), Action.DELETE), linear(0, MATCH, 1f, dp(3f)))
            }, linear(MATCH, 0, 1f))
        }, linear(0, MATCH, 1.5f))
        select.setOnClickListener { selecting = !selecting; paintSelect() }
        paintSelect()
    }

    private fun paintSelect() {
        select.background = ripple(theme, rounded(if (selecting) theme.accent else face(), dp(12f).toFloat()), dp(12f).toFloat())
        select.setTextColor(if (selecting) theme.onAccent else theme.keyText)
    }

    private fun face() = if (theme.borders) theme.key else Themes.withAlpha(theme.keyText, 0.07f)
    private fun <T : View> tile(v: T): T = v.yieldsToTouch().apply { background = ripple(theme, rounded(face(), dp(12f).toFloat()), dp(12f).toFloat()) }

    private fun LinearLayout.spacer() = addView(View(context), linear(0, 1, 1f, dp(3f)))
    private fun LinearLayout.key(icon: Int, name: String, action: Action) =
        addView(repeating(tile(context.iconButton(icon, name, theme, theme.keyText, 8f) {}), action), linear(0, MATCH, 1f, dp(3f)))

    private fun LinearLayout.label(text: Int, action: Action) = addView(tile(context.text(context.getString(text), 14f, theme.keyText)).apply {
        setOnClickListener {
            listener.onEdit(action, selecting)
            if (action != Action.SELECT_ALL) { selecting = false; paintSelect() }
        }
    }, linear(MATCH, 0, 1f, dp(3f)))

    @SuppressLint("ClickableViewAccessibility")
    private fun repeating(view: View, action: Action): View {
        val handler = Handler(Looper.getMainLooper())
        val again = object : Runnable {
            override fun run() { listener.onEdit(action, selecting); handler.postDelayed(this, 55) }
        }
        view.setOnClickListener { listener.onEdit(action, selecting) }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; listener.onEdit(action, selecting); handler.postDelayed(again, 400) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; handler.removeCallbacks(again) }
            }
            true
        }
        return view
    }
}

/** Shown in place of the keys while listening. */
@SuppressLint("ViewConstructor")
class VoicePanel(context: Context, theme: KeyboardTheme, private val onTap: () -> Unit, onClose: () -> Unit) : FrameLayout(context) {
    private val status = context.text("", 16f, theme.keyText).apply { setLineSpacing(0f, 1.1f) }
    private val note = context.text(context.getString(R.string.voice_tap_to_stop), 12.5f, theme.hint)
    private val button = ImageView(context).apply {
        setImageResource(R.drawable.ic_mic)
        imageTintList = ColorStateList.valueOf(theme.onAccent)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = dp(20f)
        setPadding(p, p, p, p)
        background = rounded(theme.accent, dp(36f).toFloat())
        contentDescription = context.getString(R.string.voice_typing)
        setOnClickListener { onTap() }
    }

    init {
        addView(context.iconButton(R.drawable.ic_keyboard, context.getString(R.string.key_letters), theme, theme.keyText) { onClose() }, frame(dp(44f), dp(44f), Gravity.START or Gravity.BOTTOM).apply { marginStart = dp(6f); bottomMargin = dp(4f) })
        addView(context.column {
            gravity = Gravity.CENTER
            setPadding(dp(24f), 0, dp(24f), 0)
            addView(button, linear(dp(72f), dp(72f)))
            addView(status, linear(MATCH, WRAP).apply { topMargin = dp(14f) })
            addView(note, linear(MATCH, WRAP).apply { topMargin = dp(6f) })
        }, frame(MATCH, MATCH))
    }

    fun show(text: String, listening: Boolean) {
        status.text = text
        note.visibility = if (listening) VISIBLE else INVISIBLE
        button.alpha = if (listening) 1f else 0.6f
        if (!listening) level(0f)
    }

    fun level(value: Float) {
        val s = 1f + value.coerceIn(0f, 1f) * 0.18f
        button.scaleX = s
        button.scaleY = s
    }
}

/** List of enabled languages, shown when holding the space bar or the globe key. */
@SuppressLint("ViewConstructor")
class LanguagePicker(context: Context, theme: KeyboardTheme, languages: List<Language>, current: String, onPick: (String) -> Unit, onSettings: () -> Unit, onOthers: () -> Unit) : ScrollView(context) {
    init {
        addView(context.column {
            setPadding(dp(8f), dp(4f), dp(8f), dp(8f))
            fun entry(title: String, subtitle: String?, icon: Int?, act: () -> Unit) = addView(context.row {
                setPadding(dp(14f), 0, dp(14f), 0)
                background = ripple(theme, null, dp(12f).toFloat())
                addView(ImageView(context).apply { if (icon != null) setImageResource(icon); imageTintList = ColorStateList.valueOf(theme.accent) }, linear(dp(22f), dp(22f)))
                addView(context.text(title, 16f, theme.keyText, Gravity.START), linear(WRAP, WRAP).apply { marginStart = dp(14f) })
                if (subtitle != null && subtitle != title) addView(context.text(subtitle, 13f, theme.hint, Gravity.START), linear(WRAP, WRAP).apply { marginStart = dp(8f) })
                setOnClickListener { act() }
            }, linear(MATCH, dp(46f)))
            for (l in languages) entry(l.name, l.englishName, if (l.tag == current) R.drawable.ic_check else null) { onPick(l.tag) }
            entry(context.getString(R.string.language_settings), null, R.drawable.ic_settings) { onSettings() }
            entry(context.getString(R.string.other_keyboards), null, R.drawable.ic_keyboard) { onOthers() }
        }, ViewGroup.LayoutParams(MATCH, WRAP))
    }
}

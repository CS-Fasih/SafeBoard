package io.github.csfasih.safeboard.view

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes

/** One entry of the strip. */
class StripItem(val text: String, val label: String = text, val kind: Kind, val bold: Boolean = false) {
    enum class Kind { WORD, LITERAL, EMOJI, CLIP }
}

/** The bar above the keys: suggestions while typing, tools otherwise. */
class SuggestionStrip(context: Context) : LinearLayout(context) {
    interface Listener {
        fun onPick(item: StripItem)
        fun onHold(item: StripItem)
        fun onToolsToggle()
        fun onTool(id: String)
        fun onVoice()
    }

    var listener: Listener? = null
    private lateinit var theme: KeyboardTheme

    private val toggle = FrameLayout(context)
    private val centre = FrameLayout(context)
    private val end = FrameLayout(context)
    private val words = LinearLayout(context)
    private val cells = List(3) { cell() }
    private val dividers = List(2) { View(context) }
    private val tools = LinearLayout(context)
    private val chip = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val inline = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true }
    private var items: List<StripItem> = emptyList()

    /** Set while a private field or incognito mode is active. */
    var incognito = false
    var toolIds: List<String> = emptyList()
    var showVoice = true
    var toolsOpen = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(toggle, linear(dp(44f), MATCH))
        addView(centre, linear(0, MATCH, 1f))
        addView(end, linear(dp(44f), MATCH))
        words.gravity = Gravity.CENTER_VERTICAL
        for (i in 0..2) {
            if (i > 0) words.addView(dividers[i - 1], linear(dp(1f), dp(20f)))
            words.addView(cells[i], linear(0, MATCH, 1f))
        }
        centre.addView(words, frame(MATCH, MATCH))
        centre.addView(tools, frame(MATCH, MATCH))
        centre.addView(chip, frame(MATCH, MATCH))
        centre.addView(inline, frame(MATCH, MATCH))
        only(words)
    }

    private fun cell() = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
        setPadding(dp(4f), 0, dp(4f), 0)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
    }

    private fun only(view: View) {
        for (i in 0 until centre.childCount) centre.getChildAt(i).let { it.visibility = if (it === view) VISIBLE else GONE }
    }

    fun apply(theme: KeyboardTheme) {
        this.theme = theme
        for (c in cells) { c.setTextColor(theme.stripText); c.background = ripple(theme, null, dp(8f).toFloat()) }
        for (d in dividers) d.setBackgroundColor(theme.divider)
        refreshButtons()
    }

    fun refreshButtons() {
        toggle.removeAllViews()
        val icon = if (toolsOpen) R.drawable.ic_arrow_back else if (incognito) R.drawable.ic_visibility_off else R.drawable.ic_grid_view
        toggle.addView(
            context.iconButton(icon, context.getString(if (toolsOpen) R.string.tools_close else R.string.tools_open), theme) { listener?.onToolsToggle() }.apply {
                background = ripple(theme, rounded(Themes.withAlpha(theme.stripText, 0.08f), dp(17f).toFloat()), dp(17f).toFloat())
                val p = dp(7f); setPadding(p, p, p, p)
            },
            frame(dp(34f), dp(34f), Gravity.CENTER),
        )
        end.removeAllViews()
        if (showVoice) end.addView(context.iconButton(R.drawable.ic_mic, context.getString(R.string.voice_typing), theme) { listener?.onVoice() }, frame(dp(44f), dp(44f), Gravity.CENTER))
    }

    fun showTools() {
        tools.removeAllViews()
        for (id in toolIds) {
            val tool = Tools[id] ?: continue
            tools.addView(context.iconButton(tool.icon, context.getString(tool.title), theme) { listener?.onTool(id) }, linear(0, dp(44f), 1f))
        }
        tools.gravity = Gravity.CENTER_VERTICAL
        only(tools)
    }

    /** Up to three words. The middle one is the best and is shown first in [list]. */
    fun showWords(list: List<StripItem>) {
        items = list
        val order = when (list.size) { 0 -> emptyList(); 1 -> listOf(null, list[0], null); 2 -> listOf(list[1], list[0], null); else -> listOf(list[1], list[0], list[2]) }
        for (i in 0..2) {
            val item = order.getOrNull(i)
            val cell = cells[i]
            cell.text = item?.label ?: ""
            cell.isClickable = item != null
            cell.contentDescription = item?.text
            if (item == null) { cell.setOnClickListener(null); cell.setOnLongClickListener(null); cell.isClickable = false; cell.isLongClickable = false; continue }
            cell.typeface = if (item.bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.DEFAULT
            val size = if (item.kind == StripItem.Kind.EMOJI) 22f else 17f
            cell.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            fit(cell, item.label, size)
            cell.setOnClickListener { listener?.onPick(item) }
            cell.setOnLongClickListener { listener?.onHold(item); true }
        }
        dividers[0].visibility = if (order.getOrNull(0) != null) VISIBLE else INVISIBLE
        dividers[1].visibility = if (order.getOrNull(2) != null) VISIBLE else INVISIBLE
        only(words)
    }

    /** Shrinks long words a little before they get cut off. */
    private fun fit(cell: TextView, label: String, size: Float) {
        val room = (cell.width.takeIf { it > 0 } ?: (width / 3)) - dp(8f)
        val needed = cell.paint.measureText(label)
        if (room > 0 && needed > room) cell.setTextSize(TypedValue.COMPLEX_UNIT_DIP, maxOf(12f, size * room / needed))
    }

    fun showClip(text: String, onClick: () -> Unit) {
        chip.removeAllViews()
        val label = context.text(text.trim().replace('\n', ' '), 15f, theme.stripText).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(220f)
        }
        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_content_paste)
            setColorFilter(theme.stripText)
        }
        val pill = context.row {
            setPadding(dp(12f), 0, dp(14f), 0)
            background = ripple(theme, rounded(Themes.withAlpha(theme.stripText, 0.10f), dp(17f).toFloat()), dp(17f).toFloat())
            addView(icon, linear(dp(18f), dp(18f)))
            addView(label, linear(WRAP, WRAP).apply { marginStart = dp(8f) })
            contentDescription = context.getString(R.string.clipboard_paste)
            setOnClickListener { onClick() }
        }
        chip.addView(pill, linear(WRAP, dp(34f)))
        only(chip)
    }

    /** Asks a yes/no question in place of the suggestions. */
    fun confirm(question: String, action: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
        chip.removeAllViews()
        fun button(label: String, fill: Int, ink: Int, act: () -> Unit) = context.text(label, 13.5f, ink).apply {
            background = ripple(theme, rounded(fill, dp(16f).toFloat()), dp(16f).toFloat())
            setPadding(dp(14f), 0, dp(14f), 0)
            setOnClickListener { act() }
        }
        chip.addView(context.text(question, 13.5f, theme.stripText, Gravity.START).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, linear(0, WRAP, 1f))
        chip.addView(button(context.getString(R.string.cancel), Themes.withAlpha(theme.stripText, 0.08f), theme.stripText, onCancel), linear(WRAP, dp(32f)).apply { marginStart = dp(6f) })
        chip.addView(button(action, theme.accent, theme.onAccent, onConfirm), linear(WRAP, dp(32f)).apply { marginStart = dp(6f) })
        only(chip)
    }

    /** Shows autofill suggestions handed over by the system, for example from a password manager. */
    fun showInline(views: List<View>) {
        inline.removeAllViews()
        inline.addView(context.row { gravity = Gravity.CENTER; views.forEach { addView(it, linear(WRAP, WRAP, 0f, dp(2f))) } })
        only(inline)
    }

    val showsInline: Boolean get() = inline.visibility == VISIBLE
}

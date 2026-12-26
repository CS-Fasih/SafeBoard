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
        addView(toggle, linear(dp(END), MATCH))
        addView(centre, linear(0, MATCH, 1f))
        addView(end, linear(dp(END), MATCH))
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

    private var shown: View? = null

    private fun only(view: View) {
        if (view.visibility == VISIBLE && shown === view) return
        val first = shown == null || !isLaidOut
        shown = view
        for (i in 0 until centre.childCount) centre.getChildAt(i).let {
            it.animate().cancel()
            it.visibility = if (it === view) VISIBLE else GONE
        }
        if (first) { view.alpha = 1f; view.translationY = 0f } else view.enter(y = if (view === words) 0f else 6f, duration = if (view === words) Motion.QUICK else Motion.ENTER)
    }

    fun apply(theme: KeyboardTheme) {
        this.theme = theme
        for (c in cells) { c.setTextColor(theme.stripText); c.background = ripple(theme, null, dp(8f).toFloat()) }
        for (d in dividers) d.setBackgroundColor(theme.divider)
        refreshButtons()
    }

    private var toggleIcon = 0

    fun refreshButtons() {
        val icon = if (toolsOpen) R.drawable.ic_arrow_back else if (incognito) R.drawable.ic_visibility_off else R.drawable.ic_grid_view
        val changed = toggleIcon != 0 && toggleIcon != icon
        toggleIcon = icon
        toggle.removeAllViews()
        val button = context.iconButton(icon, context.getString(if (toolsOpen) R.string.tools_close else R.string.tools_open), theme, theme.stripIcon, padding = 10f) { listener?.onToolsToggle() }
        toggle.addView(button, frame(dp(44f), dp(44f), Gravity.CENTER))
        if (changed) {
            button.rotation = if (toolsOpen) 90f else -90f
            button.alpha = 0f
            button.animate().rotation(0f).alpha(1f).setDuration(Motion.ENTER).setInterpolator(Motion.decelerate).start()
        }
        end.removeAllViews()
        if (showVoice) {
            end.addView(context.iconButton(R.drawable.ic_mic, context.getString(R.string.voice_typing), theme, theme.stripIcon, padding = 6f) { listener?.onVoice() }.apply {
                background = ripple(theme, rounded(theme.key, dp(17f).toFloat()), dp(17f).toFloat())
            }, frame(dp(34f), dp(34f), Gravity.CENTER))
        } else {
            end.addView(ImageView(context).apply { setImageResource(R.drawable.ic_mic_off); setColorFilter(Themes.withAlpha(theme.stripIcon, 0.5f)) }, frame(dp(21f), dp(21f), Gravity.CENTER))
        }
    }

    /** A few quiet icons, evenly spaced between the two buttons at the ends. */
    fun showTools() {
        tools.removeAllViews()
        val list = toolIds.mapNotNull { Tools[it] }
        for (tool in list) tools.addView(
            context.iconButton(tool.icon, context.getString(tool.title), theme, Themes.withAlpha(theme.stripIcon, 0.72f), padding = 13f) { listener?.onTool(tool.id) }, linear(0, dp(47f), 1f),
        )
        spaceTools()
        tools.gravity = Gravity.CENTER_VERTICAL
        only(tools)
    }

    private fun spaceTools() {
        val room = width - 2 * dp(END)
        val count = tools.childCount
        if (room <= 0 || count == 0) return
        val cell = (room + dp(END)) / (count + 1)
        val side = maxOf(0, (room - count * cell) / 2)
        if (tools.paddingLeft != side) tools.setPadding(side, 0, side, 0)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) post(::spaceTools)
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

    /** Something fresh to paste: copied text, or a picture with its [thumbnail]. */
    fun showClip(text: String, thumbnail: android.graphics.Bitmap? = null, onClick: () -> Unit) {
        chip.removeAllViews()
        val label = context.text(text.trim().replace('\n', ' '), 15f, theme.stripText).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(200f)
        }
        val icon = ImageView(context)
        if (thumbnail != null) {
            icon.setImageBitmap(thumbnail)
            icon.scaleType = ImageView.ScaleType.CENTER_CROP
            icon.background = rounded(theme.key, dp(13f).toFloat())
            icon.clipToOutline = true
        } else {
            icon.setImageResource(R.drawable.ic_content_paste)
            icon.setColorFilter(theme.stripIcon)
        }
        val pill = context.row {
            setPadding(dp(if (thumbnail != null) 4f else 12f), 0, dp(12f), 0)
            background = ripple(theme, rounded(Themes.withAlpha(theme.stripText, 0.10f), dp(17f).toFloat()), dp(17f).toFloat())
            val size = dp(if (thumbnail != null) 26f else 18f)
            addView(icon, linear(size, size))
            addView(label, linear(WRAP, WRAP).apply { marginStart = dp(8f) })
            contentDescription = context.getString(R.string.clipboard_paste) + ": " + text.take(60)
            yieldsToTouch()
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

    private companion object {
        /** Width of the areas at both ends. */
        const val END = 46f
    }
}

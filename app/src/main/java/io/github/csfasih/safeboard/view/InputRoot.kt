package io.github.csfasih.safeboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes
import kotlin.math.roundToInt

/**
 * Root of the input window. It is taller than the visible keyboard: the transparent part above gives
 * long-press menus room, and in floating mode it spans the screen so the keyboard can move freely.
 * Touches outside the keyboard go to the app below, see [touchableArea].
 */
@SuppressLint("ViewConstructor")
class InputRoot(context: Context) : FrameLayout(context) {
    interface Listener {
        fun onModeSide(left: Boolean)
        fun onModeNormal()
        fun onFloatMoved(x: Int, y: Int)
        fun onFloatDocked()
        fun onHeight(percent: Int, bottom: Int)
        fun onHeightReset()
        fun onResizeDone()
    }

    enum class Mode { NORMAL, LEFT, RIGHT, FLOATING }

    var listener: Listener? = null
    val popups = PopupLayer(context)
    val strip = SuggestionStrip(context)
    val keyboard = KeyboardView(context, popups)

    /** Extra row between strip and keys, used by emoji search. */
    val header = FrameLayout(context)
    private val panel = FrameLayout(context)
    private val content = FrameLayout(context)
    private val column = context.column()
    private val line = context.row { gravity = Gravity.BOTTOM }
    private val side = context.column { gravity = Gravity.CENTER }
    private val handle = FrameLayout(context)
    private val card = FrameLayout(context)
    private var resizer: View? = null

    var mode = Mode.NORMAL
        private set
    private var theme: KeyboardTheme? = null
    private var bottomInset = 0

    init {
        clipChildren = false
        // Keys and offsets are positioned by hand, so right-to-left system languages must not mirror them.
        layoutDirection = LAYOUT_DIRECTION_LTR
        content.addView(keyboard, frame(MATCH, WRAP, Gravity.BOTTOM))
        content.addView(panel, frame(MATCH, MATCH))
        panel.visibility = GONE
        header.visibility = GONE
        column.addView(strip, linear(MATCH, stripHeight))
        column.addView(header, linear(MATCH, WRAP))
        column.addView(content, linear(MATCH, WRAP))
        column.addView(handle, linear(MATCH, dp(26f)))
        line.addView(column, linear(0, WRAP, 1f))
        card.addView(line, frame(MATCH, WRAP))
        addView(card, frame(MATCH, WRAP, Gravity.BOTTOM))
        addView(popups, frame(MATCH, MATCH))
        handle.visibility = GONE
        setUpHandle()
    }

    val stripHeight: Int get() = dp(47f)

    fun apply(theme: KeyboardTheme, mode: Mode, floatX: Int, floatY: Int) {
        val moved = this.theme != null && this.mode != mode && isLaidOut
        this.theme = theme
        this.mode = mode
        popups.theme = theme
        strip.apply(theme)
        card.background = Backdrop(theme.background, theme.image, theme.imageDim, if (mode == Mode.FLOATING) 0 else Themes.blend(theme.background, theme.keyText, if (theme.dark) 0.05f else 0.08f), dp(1f))
        val floating = mode == Mode.FLOATING
        card.layoutParams = frame(if (floating) floatingWidth() else MATCH, WRAP, if (floating) Gravity.TOP or Gravity.START else Gravity.BOTTOM).also {
            if (floating) { it.leftMargin = floatX; it.topMargin = floatY }
        }
        card.elevation = if (floating) dp(8f).toFloat() else 0f
        card.clipToOutline = floating
        card.outlineProvider = if (floating) object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(18f).toFloat())
        } else ViewOutlineProvider.BACKGROUND
        handle.visibility = if (floating) VISIBLE else GONE
        (handle.getChildAt(0) as View).background = rounded(Themes.withAlpha(theme.keyText, 0.35f), dp(3f).toFloat())
        line.removeAllViews()
        side.removeAllViews()
        if (mode == Mode.LEFT || mode == Mode.RIGHT) {
            val expand = context.iconButton(R.drawable.ic_open_in_full, "Full width", theme, theme.keyText) { listener?.onModeNormal() }
            val swap = context.iconButton(if (mode == Mode.LEFT) R.drawable.ic_chevron_right else R.drawable.ic_chevron_left, "Other side", theme, theme.keyText, 8f) { listener?.onModeSide(mode != Mode.LEFT) }
            side.addView(expand, linear(dp(48f), dp(48f)))
            side.addView(swap, linear(dp(48f), dp(48f)).apply { topMargin = dp(20f) })
        }
        if (mode == Mode.RIGHT) line.addView(side, linear(0, MATCH, SIDE))
        line.addView(column, linear(0, WRAP, if (mode == Mode.LEFT || mode == Mode.RIGHT) 1 - SIDE else 1f))
        if (mode == Mode.LEFT) line.addView(side, linear(0, MATCH, SIDE))
        applyBottom()
        requestLayout()
        if (moved) when (mode) {
            Mode.LEFT -> card.enter(x = 28f)
            Mode.RIGHT -> card.enter(x = -28f)
            else -> card.enter(y = 24f)
        }
    }

    fun floatingWidth(): Int {
        val w = resources.displayMetrics.widthPixels
        return minOf((w * 0.8f).roundToInt(), dp(380f))
    }

    /** Width available to the keys. */
    fun keyboardWidth(): Float = when (mode) {
        Mode.NORMAL -> screenWidth()
        Mode.FLOATING -> floatingWidth().toFloat()
        else -> screenWidth() * (1 - SIDE)
    }

    private fun screenWidth() = (if (width > 0) width else resources.displayMetrics.widthPixels).toFloat()

    fun setBottomInset(px: Int) {
        if (px == bottomInset) return
        bottomInset = px
        applyBottom()
    }

    private fun applyBottom() = line.setPadding(0, 0, 0, if (mode == Mode.FLOATING) 0 else bottomInset)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = MeasureSpec.getSize(heightMeasureSpec).takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        card.measure(
            if (mode == Mode.FLOATING) MeasureSpec.makeMeasureSpec(floatingWidth(), MeasureSpec.EXACTLY) else widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST),
        )
        val wanted = if (mode == Mode.FLOATING) limit else minOf(limit, card.measuredHeight + dp(HEADROOM))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(wanted, MeasureSpec.EXACTLY))
    }

    /** Top of the visible keyboard in window coordinates of this view. */
    val visibleTop: Int get() = if (mode == Mode.FLOATING) height else card.top

    fun touchableArea(out: Rect) {
        if (resizer != null) out.set(0, 0, width, height) else out.set(card.left, card.top, card.right, card.bottom)
    }

    // ---- Panels ---------------------------------------------------------------------------------------

    val panelOpen: Boolean get() = panel.visibility == VISIBLE

    /** Shows [view] instead of the keys. With [coverStrip] it takes the place of the strip as well. */
    fun openPanel(view: View, coverStrip: Boolean = false) {
        popups.hide()
        panel.removeAllViews()
        val height = keyboard.keyboard?.height?.roundToInt() ?: dp(220f)
        panel.addView(view, frame(MATCH, MATCH))
        panel.layoutParams = frame(MATCH, height + if (coverStrip) stripHeight else 0)
        strip.visibility = if (coverStrip) GONE else VISIBLE
        keyboard.leave()
        panel.isClickable = true
        panel.visibility = VISIBLE
        view.enter(y = 24f)
    }

    fun closePanel() {
        val wasOpen = panelOpen
        panel.removeAllViews()
        panel.visibility = GONE
        if (wasOpen) {
            keyboard.enter()
            if (strip.visibility != VISIBLE) strip.enter(duration = Motion.QUICK)
        }
        strip.visibility = VISIBLE
        keyboard.visibility = VISIBLE
    }

    fun showHeader(view: View?) {
        header.removeAllViews()
        if (view != null) { header.addView(view, frame(MATCH, WRAP)); view.enter(y = 12f) }
        header.visibility = if (view != null) VISIBLE else GONE
        strip.visibility = if (view != null) GONE else VISIBLE
    }

    // ---- Floating ---------------------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    private fun setUpHandle() {
        handle.addView(View(context), frame(dp(64f), dp(5f), Gravity.CENTER))
        handle.contentDescription = "Move keyboard"
        var startX = 0f
        var startY = 0f
        var left = 0
        var top = 0
        handle.setOnTouchListener { _, e ->
            val p = card.layoutParams as LayoutParams
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = e.rawX; startY = e.rawY; left = p.leftMargin; top = p.topMargin }
                MotionEvent.ACTION_MOVE -> {
                    p.leftMargin = (left + e.rawX - startX).roundToInt().coerceIn(0, maxOf(0, width - card.width))
                    p.topMargin = (top + e.rawY - startY).roundToInt().coerceIn(0, maxOf(0, height - card.height))
                    card.layoutParams = p
                }
                MotionEvent.ACTION_UP -> {
                    // Dropping it at the bottom edge docks the keyboard again.
                    if (top + e.rawY - startY > height - card.height + dp(24f)) listener?.onFloatDocked() else listener?.onFloatMoved(p.leftMargin, p.topMargin)
                }
            }
            true
        }
    }

    // ---- Resizing ---------------------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    fun startResize(percent: Int, bottom: Int) {
        stopResize()
        val t = theme ?: return
        val sheet = FrameLayout(context).apply {
            setBackgroundColor(Themes.withAlpha(t.background, 0.75f))
            isClickable = true
        }
        fun grip(description: String) = FrameLayout(context).apply {
            addView(View(context).apply { background = rounded(t.accent, dp(4f).toFloat()) }, frame(dp(72f), dp(8f), Gravity.CENTER))
            contentDescription = description
        }
        val top = grip("Height")
        val base = grip("Distance from the bottom")
        sheet.addView(top, frame(MATCH, dp(40f), Gravity.TOP))
        sheet.addView(base, frame(MATCH, dp(40f), Gravity.BOTTOM))
        sheet.addView(context.column {
            gravity = Gravity.CENTER
            addView(context.text(context.getString(R.string.resize_hint), 14f, t.keyText), linear(WRAP, WRAP))
            addView(context.row {
                fun button(label: Int, fill: Int, ink: Int, act: () -> Unit) = addView(context.text(context.getString(label), 15f, ink).apply {
                    background = ripple(t, rounded(fill, dp(22f).toFloat()), dp(22f).toFloat())
                    setPadding(dp(26f), 0, dp(26f), 0)
                    setOnClickListener { act() }
                }, linear(WRAP, dp(44f), 0f, dp(6f)))
                button(R.string.resize_reset, t.special, t.specialText) { listener?.onHeightReset() }
                button(R.string.resize_done, t.accent, t.onAccent) { listener?.onResizeDone() }
            }, linear(WRAP, WRAP).apply { topMargin = dp(10f) })
        }, frame(WRAP, WRAP, Gravity.CENTER))

        var height = percent
        var gap = bottom
        fun drag(view: View, change: (Float) -> Unit) {
            var last = 0f
            view.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> last = e.rawY
                    MotionEvent.ACTION_MOVE -> { change(last - e.rawY); last = e.rawY; listener?.onHeight(height, gap) }
                }
                true
            }
        }
        val base100 = (keyboard.keyboard?.height ?: 600f) / percent
        var exact = percent.toFloat()
        var exactGap = bottom.toFloat()
        drag(top) { dy -> exact = (exact + dy / base100).coerceIn(70f, 140f); height = exact.roundToInt() }
        drag(base) { dy -> exactGap = (exactGap + dy / resources.displayMetrics.density).coerceIn(0f, 80f); gap = exactGap.roundToInt() }
        card.addView(sheet, frame(MATCH, MATCH))
        resizer = sheet
        sheet.enter()
    }

    fun stopResize() {
        resizer?.let(card::removeView)
        resizer = null
    }

    /** Background colour or picture, cropped to fill. */
    private class Backdrop(private val colour: Int, private val image: Bitmap?, private val dim: Int, private val line: Int, private val lineHeight: Int) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val source = Rect()

        override fun draw(canvas: Canvas) {
            if (image == null) {
                canvas.save()
                canvas.clipRect(bounds)
                canvas.drawColor(colour)
                if (line != 0) {
                    paint.color = line
                    canvas.drawRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), (bounds.top + lineHeight).toFloat(), paint)
                }
                canvas.restore()
                return
            }
            val scale = maxOf(bounds.width().toFloat() / image.width, bounds.height().toFloat() / image.height)
            val w = (bounds.width() / scale).roundToInt()
            val h = (bounds.height() / scale).roundToInt()
            val x = (image.width - w) / 2
            val y = (image.height - h) / 2
            source.set(x, y, x + w, y + h)
            paint.alpha = 255
            canvas.drawBitmap(image, source, bounds, paint)
            paint.color = (dim * 255 / 100) shl 24
            canvas.drawRect(bounds, paint)
            paint.color = -0x1000000
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    private companion object {
        const val HEADROOM = 64f
        const val SIDE = 0.16f
    }
}

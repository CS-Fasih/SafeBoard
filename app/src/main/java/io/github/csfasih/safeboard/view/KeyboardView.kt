package io.github.csfasih.safeboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.engine.GlidePath
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.layout.Code
import io.github.csfasih.safeboard.layout.Key
import io.github.csfasih.safeboard.layout.KeyStyle
import io.github.csfasih.safeboard.layout.Keyboard
import io.github.csfasih.safeboard.layout.ShiftState
import io.github.csfasih.safeboard.theme.KeyboardTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Draws a [Keyboard] and turns touches into key presses, long presses, swipes and slides.
 *
 * Everything is drawn directly on the canvas; previews and long-press menus appear in [PopupLayer].
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val popups: PopupLayer) : View(context) {
    interface Listener {
        fun onPress(key: Key)
        fun onKey(key: Key, press: Press?)
        fun onText(text: String)
        fun onRepeat(key: Key)
        fun onLongPress(key: Key): Boolean
        fun onGlide(path: GlidePath, finished: Boolean)
        fun onGlideStart()
        fun onCursorSlide(steps: Int)
        fun onCursorSlideEnd()
        fun onDeleteSlide(words: Int)
        fun onDeleteSlideEnd(words: Int)
        fun onMenuItem(id: String)

        /** The finger moved from "?123" onto the keys: show symbols until it lifts. */
        fun onModifierSlide()
    }

    /** Behaviour switches, refreshed whenever settings change. */
    class Behaviour(
        val glide: Boolean, val trail: Boolean, val slideDelete: Boolean, val slideCursor: Boolean,
        val preview: Boolean, val longPressMs: Int,
    )

    var listener: Listener? = null
    var behaviour = Behaviour(glide = true, trail = true, slideDelete = true, slideCursor = true, preview = true, longPressMs = 300)

    /** Items of the menu shown when holding the comma key: id to icon. */
    var commaMenu: List<Pair<String, Int>> = emptyList()

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    var keyboard: Keyboard? = null
        private set
    private lateinit var theme: KeyboardTheme
    private var shift = ShiftState.OFF
    private var enterIcon = R.drawable.ic_keyboard_return
    private var enterLabel: String? = null
    private var spaceLabel = ""

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val icons = HashMap<Int, Drawable>()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    fun show(keyboard: Keyboard, theme: KeyboardTheme, shift: ShiftState, enterIcon: Int, enterLabel: String?, spaceLabel: String) {
        val resized = this.keyboard?.height != keyboard.height
        // Fingers that are down keep working on the new page.
        for (i in 0 until pointers.size()) pointers.valueAt(i).let { p -> p.key = p.key?.let { old -> keyboard.keys.firstOrNull { it.code == old.code && it.bounds == old.bounds }?.also { it.pressed = old.pressed } ?: old } }
        this.keyboard = keyboard
        this.theme = theme
        this.shift = shift
        this.enterIcon = enterIcon
        this.enterLabel = enterLabel
        this.spaceLabel = spaceLabel
        if (resized) requestLayout()
        invalidate()
        accessibility.invalidateRoot()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (keyboard?.height ?: 0f).roundToInt())
    }

    // ---- Drawing ------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val kb = keyboard ?: return
        for (k in kb.keys) drawKey(canvas, k)
        if (behaviour.trail) drawTrail(canvas)
    }

    private fun radius(k: Key): Float {
        val h = k.bounds.height()
        return when (k.style) {
            KeyStyle.LETTER, KeyStyle.SPACE -> minOf(dp(6f), h / 3)
            // Only keys that change the page are pills.
            KeyStyle.SPECIAL -> if (k.code == Code.SYMBOLS && k.label == "?123" && k.bounds.width() > h * 0.95f || k.code == Code.LETTERS) minOf(h, k.bounds.width()) / 2 else minOf(dp(6f), h / 3)
            KeyStyle.ACTION -> minOf(h, k.bounds.width()) / 2
        }
    }

    private fun drawKey(canvas: Canvas, k: Key) {
        val b = k.bounds
        val flat = !theme.borders
        val colour = when (k.style) {
            KeyStyle.ACTION -> theme.accent
            KeyStyle.SPECIAL -> if (flat && k.code > 0) 0 else if (k.code == Code.EMOJI || k.code == Code.LANGUAGE) { if (flat) 0 else theme.key } else if (flat && k.code != Code.SYMBOLS && k.code != Code.LETTERS) 0 else theme.special
            KeyStyle.SPACE -> if (flat) theme.divider else theme.key
            KeyStyle.LETTER -> if (flat) 0 else theme.key
        }
        val r = radius(k)
        if (k.pressed && k.style != KeyStyle.ACTION) {
            fill.color = theme.keyPressed
            canvas.drawRoundRect(b, r, r, fill)
        } else if (colour != 0) {
            if (theme.borders && theme.image == null) {
                shadow.color = if (theme.dark) 0x38000000 else 0x33000000
                canvas.drawRoundRect(b.left, b.top + dp(1f), b.right, b.bottom + dp(1f), r, r, shadow)
            }
            fill.color = colour
            if (flat && k.style == KeyStyle.SPACE) {
                val inset = b.height() * 0.22f
                canvas.drawRoundRect(b.left, b.top + inset, b.right, b.bottom - inset, r, r, fill)
            } else {
                canvas.drawRoundRect(b, r, r, fill)
            }
            if (k.pressed) {
                fill.color = 0x33000000
                canvas.drawRoundRect(b, r, r, fill)
            }
        }
        val icon = iconOf(k)
        val textColour = when (k.style) {
            KeyStyle.ACTION -> theme.onAccent
            KeyStyle.SPECIAL -> if (k.code == Code.EMOJI || k.code == Code.LANGUAGE) theme.keyText else theme.specialText
            KeyStyle.SPACE -> theme.hint
            KeyStyle.LETTER -> theme.keyText
        }
        when {
            k.style == KeyStyle.ACTION && enterLabel != null -> drawText(canvas, enterLabel!!, b, textColour, minOf(dp(14f), b.height() * 0.3f), true)
            icon != 0 -> {
                val size = minOf(dp(when (k.code) { Code.DELETE -> 27f; Code.ENTER -> 26f; else -> 24f }), b.height() * 0.62f)
                drawIcon(canvas, icon, b.centerX(), b.centerY(), size, textColour)
                if (k.code == Code.SHIFT && shift == ShiftState.LOCKED) {
                    fill.color = textColour
                    canvas.drawRoundRect(b.centerX() - size * 0.3f, b.centerY() + size * 0.48f, b.centerX() + size * 0.3f, b.centerY() + size * 0.58f, 4f, 4f, fill)
                }
            }
            k.style == KeyStyle.SPACE -> drawText(canvas, spaceLabel, b, textColour, minOf(dp(13f), b.height() * 0.28f), false)
            k.code == Code.NUMPAD -> drawStacked(canvas, k.label, b, textColour)
            k.code < 0 && k.code != Code.TEXT -> drawText(canvas, k.label, b, textColour, minOf(dp(15f), b.height() * 0.37f), true)
            else -> {
                val big = 0.61f
                drawText(canvas, k.label, b, textColour, minOf(dp(if (k.label.length > 1) 20f else 23f), b.height() * big), false)
            }
        }
        val hint = k.hint ?: return
        if (hint != "menu") {
            label.color = theme.hint
            label.textSize = minOf(dp(10.3f), b.height() * 0.26f)
            label.typeface = BOLD
            val long = hint.length > 1
            label.textAlign = if (long) Paint.Align.CENTER else Paint.Align.RIGHT
            canvas.drawText(display(hint), if (long) b.centerX() else b.right - dp(2.5f), if (long) b.bottom - dp(6f) else b.top + label.textSize * 0.72f + dp(4f), label)
            label.textAlign = Paint.Align.CENTER
        }
    }

    /** Combining marks need something to sit on. */
    private fun display(s: String): String {
        val type = Character.getType(s[0]).toByte()
        return if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) "\u25CC$s" else s
    }

    private fun drawText(canvas: Canvas, text: String, b: RectF, colour: Int, size: Float, medium: Boolean) {
        if (text.isEmpty()) return
        label.color = colour
        label.textSize = size
        label.typeface = if (medium) MEDIUM else REGULAR
        val shown = display(text)
        val width = label.measureText(shown)
        val room = b.width() - dp(4f)
        if (width > room && room > 0) label.textSize = size * room / width
        canvas.drawText(shown, b.centerX(), b.centerY() - (label.descent() + label.ascent()) / 2, label)
    }

    private fun drawStacked(canvas: Canvas, text: String, b: RectF, colour: Int) {
        label.color = colour
        label.typeface = MEDIUM
        label.textSize = minOf(dp(11f), b.height() * 0.24f)
        val lines = text.split('\n')
        val line = label.textSize * 1.1f
        lines.forEachIndexed { i, s -> canvas.drawText(s, b.centerX(), b.centerY() + (i - (lines.size - 1) / 2f) * line - (label.descent() + label.ascent()) / 2, label) }
    }

    private fun iconOf(k: Key): Int = when (k.code) {
        Code.SHIFT -> R.drawable.ic_shift.takeIf { !shift.active } ?: R.drawable.ic_shift_filled
        Code.DELETE -> R.drawable.ic_backspace
        Code.ENTER -> enterIcon
        Code.LANGUAGE -> R.drawable.ic_language
        Code.EMOJI -> R.drawable.ic_sentiment_satisfied_alt
        Code.SPACE -> if (k.style == KeyStyle.SPECIAL) R.drawable.ic_space_bar else 0
        else -> 0
    }

    private fun drawIcon(canvas: Canvas, id: Int, cx: Float, cy: Float, size: Float, colour: Int) {
        val d = icons.getOrPut(id) { context.getDrawable(id)!!.mutate() }
        d.setTint(colour)
        d.setBounds((cx - size / 2).toInt(), (cy - size / 2).toInt(), (cx + size / 2).toInt(), (cy + size / 2).toInt())
        d.draw(canvas)
    }

    private val trail = Path()

    private fun drawTrail(canvas: Canvas) {
        val g = pointers.let { p -> (0 until p.size()).map { p.valueAt(it) }.firstOrNull { it.gliding } } ?: return
        val now = SystemClock.uptimeMillis()
        val n = g.count
        var from = n - 1
        while (from > 0 && now - g.t[from - 1] < TRAIL_MS) from--
        trailPaint.color = theme.trail
        if (n - from > 1) {
            // A few connected pieces, each thinner and fainter towards the tail. Single segments would
            // overlap at their ends and look dashed.
            var i = from
            while (i < n - 1) {
                val piece = pieceOf(now - g.t[i + 1])
                var end = i + 1
                while (end < n - 1 && pieceOf(now - g.t[end + 1]) == piece) end++
                val strength = 1 - (piece + 0.5f) / TRAIL_PIECES
                trail.rewind()
                trail.moveTo(if (i == from) g.x[i] else (g.x[i - 1] + g.x[i]) / 2, if (i == from) g.y[i] else (g.y[i - 1] + g.y[i]) / 2)
                for (k in i until end) trail.quadTo(g.x[k], g.y[k], (g.x[k] + g.x[k + 1]) / 2, (g.y[k] + g.y[k + 1]) / 2)
                if (end == n - 1) trail.lineTo(g.x[end], g.y[end])
                trailPaint.alpha = (215 * strength).toInt()
                trailPaint.strokeWidth = dp(7.5f) * (0.35f + 0.65f * strength)
                trailPaint.strokeCap = if (end == n - 1) Paint.Cap.ROUND else Paint.Cap.BUTT
                canvas.drawPath(trail, trailPaint)
                i = end
            }
        }
        postInvalidateOnAnimation()
    }

    private fun pieceOf(age: Long) = (age * TRAIL_PIECES / TRAIL_MS).toInt().coerceIn(0, TRAIL_PIECES - 1)

    // ---- Touch --------------------------------------------------------------------------------------

    private inner class Pointer(val id: Int) {
        var key: Key? = null
        var startKey: Key? = null
        var downX = 0f
        var downY = 0f
        var gliding = false
        var sliding = false
        var consumed = false
        var menu = false
        var steps = 0
        var x = FloatArray(128)
        var y = FloatArray(128)
        var t = LongArray(128)
        var count = 0

        fun add(px: Float, py: Float, time: Long) {
            if (count > 0 && abs(px - x[count - 1]) < 0.5f && abs(py - y[count - 1]) < 0.5f) return
            if (count == x.size) { x = x.copyOf(count * 2); y = y.copyOf(count * 2); t = t.copyOf(count * 2) }
            x[count] = px; y[count] = py; t[count] = time
            count++
        }
    }

    private val pointers = SparseArray<Pointer>()
    private val timer = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var lastGlideRequest = 0L
    private var lastTapAt = 0L

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (keyboard == null) return false
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
            MotionEvent.ACTION_MOVE -> for (p in 0 until event.pointerCount) {
                val pointer = pointers[event.getPointerId(p)] ?: continue
                for (h in 0 until event.historySize) move(pointer, event.getHistoricalX(p, h), event.getHistoricalY(p, h), event.getHistoricalEventTime(h), false)
                move(pointer, event.getX(p), event.getY(p), event.eventTime, true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> pointers[event.getPointerId(i)]?.let { up(it, event.getX(i), event.getY(i), event.eventTime) }
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    private fun down(id: Int, x: Float, y: Float, time: Long) {
        // Fast typists press the next key before letting go of the last one.
        for (i in pointers.size() - 1 downTo 0) {
            val other = pointers.valueAt(i)
            if (!other.consumed && !other.gliding && !other.sliding && !other.menu && other.key?.isCharacter == true) release(other, time)
        }
        val key = keyboard!!.keyAt(x, y) ?: return
        val p = Pointer(id)
        p.key = key
        p.startKey = key
        p.downX = x
        p.downY = y
        p.add(x, y, time)
        pointers.put(id, p)
        press(p, key)
    }

    private fun press(p: Pointer, key: Key) {
        key.pressed = true
        invalidate()
        listener?.onPress(key)
        if (behaviour.preview && key.isCharacter && key.style != KeyStyle.SPECIAL) popups.showPreview(this, key, display(key.label))
        startTimer(p, key)
    }

    private fun startTimer(p: Pointer, key: Key) {
        timer.removeCallbacksAndMessages(null)
        if (key.code == Code.DELETE) {
            var delay = 400L
            timer.postDelayed(object : Runnable {
                override fun run() {
                    if (p.key !== key || !key.pressed || p.sliding) return
                    p.consumed = true
                    listener?.onRepeat(key)
                    delay = maxOf(45L, (if (delay == 400L) 90L else delay) - 3L)
                    timer.postDelayed(this, delay)
                }
            }, delay)
        } else {
            timer.postDelayed({ if (p.key === key && key.pressed && !p.gliding && !p.sliding) longPress(p, key) }, behaviour.longPressMs.toLong())
        }
    }

    private fun longPress(p: Pointer, key: Key) {
        if (key.hint == "menu" && commaMenu.isNotEmpty()) {
            popups.showMenu(this, key, commaMenu)
            p.menu = true
        } else if (key.popups.isNotEmpty()) {
            popups.showVariants(this, key, key.popups.map(::display), key.popups)
            p.menu = true
        } else if (listener?.onLongPress(key) == true) {
            p.consumed = true
        }
        if (p.menu || p.consumed) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun move(p: Pointer, x: Float, y: Float, time: Long, last: Boolean) {
        if (p.menu) {
            popups.moveTo(this, x, y)
            return
        }
        if (p.consumed && !p.sliding) return
        val start = p.startKey ?: return
        p.add(x, y, time)
        val dx = x - p.downX
        val dy = y - p.downY
        if (p.gliding) {
            if (last) {
                invalidate()
                if (time - lastGlideRequest > 110) {
                    lastGlideRequest = time
                    listener?.onGlide(pathOf(p), false)
                }
            }
            return
        }
        val unit = keyboard!!.unit
        if (start.code == Code.SPACE && start.style == KeyStyle.SPACE && behaviour.slideCursor) {
            if (!p.sliding && abs(dx) > unit * 0.6f) startSlide(p)
            if (p.sliding) {
                val steps = (dx / (unit * 0.32f)).toInt()
                if (steps != p.steps) { listener?.onCursorSlide(steps - p.steps); p.steps = steps }
            }
            return
        }
        if (start.code == Code.DELETE && behaviour.slideDelete) {
            if (!p.sliding && dx < -unit * 0.8f && abs(dx) > abs(dy)) startSlide(p)
            if (p.sliding) {
                val words = maxOf(0, ((-dx - unit * 0.5f) / (unit * 0.7f)).toInt() + 1)
                if (words != p.steps) { p.steps = words; listener?.onDeleteSlide(words) }
            }
            return
        }
        if (start.letter && behaviour.glide && pointers.size() == 1 && accessibilityOff()) {
            val moved = hypot(dx, dy)
            // Shortly after a tap a longer movement is needed, so fast typing is not mistaken for a swipe.
            val needed = if (p.t[0] - lastTapAt < 180) unit * 1.3f else unit * 0.75f
            if (moved > needed && keyboard!!.keyAt(x, y) !== start) {
                p.gliding = true
                p.key?.pressed = false
                timer.removeCallbacksAndMessages(null)
                popups.hide()
                listener?.onGlideStart()
                invalidate()
            }
            return
        }
        val key = keyboard!!.keyAt(x, y)
        if (key != null && key !== p.key && hypot(dx, dy) > slop) {
            // Sliding from "?123" or shift onto a key types that key.
            if (start.code == Code.SYMBOLS && p.key === start) {
                listener?.onModifierSlide()
                p.key = null
                return
            }
            p.key?.pressed = false
            popups.hide()
            p.key = key
            key.pressed = true
            invalidate()
            if (behaviour.preview && key.isCharacter && key.style != KeyStyle.SPECIAL) popups.showPreview(this, key, display(key.label))
            startTimer(p, key)
        }
    }

    private fun startSlide(p: Pointer) {
        p.sliding = true
        p.consumed = true
        p.key?.pressed = false
        timer.removeCallbacksAndMessages(null)
        popups.hide()
        invalidate()
    }

    private fun up(p: Pointer, x: Float, y: Float, time: Long) {
        if (!p.gliding && !p.menu) move(p, x, y, time, false) else if (p.gliding) p.add(x, y, time)
        release(p, time)
    }

    private fun release(p: Pointer, time: Long) {
        pointers.remove(p.id)
        timer.removeCallbacksAndMessages(null)
        val key = p.key
        key?.pressed = false
        invalidate()
        when {
            p.menu -> popups.selected()?.let { s -> if (popups.isMenu) listener?.onMenuItem(s) else listener?.onText(s) }
            p.gliding -> listener?.onGlide(pathOf(p), true)
            p.sliding && p.startKey?.code == Code.DELETE -> listener?.onDeleteSlideEnd(p.steps)
            p.sliding -> listener?.onCursorSlideEnd()
            !p.consumed && key != null -> {
                lastTapAt = time
                val kb = keyboard!!
                val press = if (key.letter && key.text.length == 1) Press(key.text[0], kb.unitX(p.x[p.count - 1]), kb.unitY(p.y[p.count - 1])) else null
                listener?.onKey(key, press)
            }
        }
        popups.hideAfterRelease()
    }

    private fun pathOf(p: Pointer): GlidePath {
        val kb = keyboard!!
        return GlidePath(FloatArray(p.count) { kb.unitX(p.x[it]) }, FloatArray(p.count) { kb.unitY(p.y[it]) })
    }

    private fun cancelAll() {
        timer.removeCallbacksAndMessages(null)
        for (i in 0 until pointers.size()) pointers.valueAt(i).key?.pressed = false
        pointers.clear()
        popups.hide()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelAll()
        super.onDetachedFromWindow()
    }

    // ---- Accessibility --------------------------------------------------------------------------------

    private val accessibilityManager = context.getSystemService(AccessibilityManager::class.java)
    private fun accessibilityOff() = !accessibilityManager.isTouchExplorationEnabled

    private val accessibility = object : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int = keyboard?.let { kb -> kb.keys.indexOf(kb.keyAt(x, y)) } ?: HOST_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            keyboard?.keys?.indices?.let(ids::addAll)
        }

        @Suppress("DEPRECATION")
        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val k = keyboard?.keys?.getOrNull(id)
            node.contentDescription = k?.let(::describe) ?: ""
            node.className = "android.inputmethodservice.Keyboard\$Key"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            if (k != null && (k.popups.isNotEmpty() || k.hint == "menu")) node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            node.setBoundsInParent(android.graphics.Rect().also { r -> k?.bounds?.roundOut(r) ?: r.set(0, 0, 1, 1) })
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: android.os.Bundle?): Boolean {
            val k = keyboard?.keys?.getOrNull(id) ?: return false
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            listener?.onPress(k)
            listener?.onKey(k, null)
            sendEventForVirtualView(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
            return true
        }
    }

    private fun describe(k: Key): String = when (k.code) {
        Code.SHIFT -> context.getString(if (shift == ShiftState.LOCKED) R.string.key_caps_lock else if (shift.active) R.string.key_shift_on else R.string.key_shift)
        Code.DELETE -> context.getString(R.string.key_delete)
        Code.ENTER -> enterLabel ?: context.getString(R.string.key_enter)
        Code.SYMBOLS -> context.getString(R.string.key_symbols)
        Code.MORE_SYMBOLS -> context.getString(R.string.key_more_symbols)
        Code.LETTERS -> context.getString(R.string.key_letters)
        Code.LANGUAGE -> context.getString(R.string.key_language)
        Code.EMOJI -> context.getString(R.string.key_emoji)
        Code.NUMPAD -> context.getString(R.string.key_numpad)
        Code.SPACE -> context.getString(R.string.key_space)
        else -> k.label
    }

    init {
        ViewCompat.setAccessibilityDelegate(this, accessibility)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean = accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    private companion object {
        const val TRAIL_MS = 320L
        const val TRAIL_PIECES = 6
        val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}

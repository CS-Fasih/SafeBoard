package io.github.csfasih.safeboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import io.github.csfasih.safeboard.layout.Key
import io.github.csfasih.safeboard.theme.KeyboardTheme

/** Transparent layer above the whole keyboard that draws key previews and long-press menus. */
class PopupLayer(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    var theme: KeyboardTheme? = null

    private class Item(val value: String, val label: String, val icon: Int, val rect: RectF)

    private var preview: String? = null
    private val previewRect = RectF()
    private var items: List<Item> = emptyList()
    private val panel = RectF()
    private var current = -1
    var isMenu = false
        private set

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val here = IntArray(2)
    private val there = IntArray(2)

    /** Bounds of [key] in the coordinates of this layer. */
    private fun locate(source: View, key: Key): RectF {
        getLocationInWindow(here)
        source.getLocationInWindow(there)
        val sx = source.width.toFloat()
        return RectF(key.bounds).apply {
            offset((there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
            if (sx <= 0) setEmpty()
        }
    }

    fun showPreview(source: View, key: Key, label: String) {
        removeCallbacks(hider)
        items = emptyList()
        val k = locate(source, key)
        val w = maxOf(k.width() * 1.15f, dp(40f))
        val h = maxOf(k.height() * 1.05f, dp(48f))
        val cx = k.centerX().coerceIn(w / 2 + dp(2f), width - w / 2 - dp(2f))
        val top = maxOf(dp(1f), k.top - h - dp(4f))
        previewRect.set(cx - w / 2, top, cx + w / 2, top + h)
        preview = label
        invalidate()
    }

    fun showVariants(source: View, key: Key, labels: List<String>, values: List<String>) =
        open(source, key, labels.mapIndexed { i, l -> Triple(values[i], l, 0) }, menu = false)

    fun showMenu(source: View, key: Key, entries: List<Pair<String, Int>>) = open(source, key, entries.map { Triple(it.first, "", it.second) }, menu = true)

    private fun open(source: View, key: Key, entries: List<Triple<String, String, Int>>, menu: Boolean) {
        removeCallbacks(hider)
        preview = null
        isMenu = menu
        val k = locate(source, key)
        val cellW = maxOf(k.width().coerceAtMost(dp(46f)), dp(36f))
        val cellH = maxOf(k.height() * 0.95f, dp(44f)).coerceAtMost(dp(54f))
        val columns = when {
            entries.size <= 5 -> entries.size
            entries.size <= 10 -> (entries.size + 1) / 2
            else -> minOf(8, (entries.size + 1) / 2, ((width - dp(12f)) / cellW).toInt())
        }
        val rows = (entries.size + columns - 1) / columns
        val pad = dp(4f)
        val w = columns * cellW + 2 * pad
        val h = rows * cellH + 2 * pad
        // The first entry sits right above the finger, the others grow towards the free side.
        val growLeft = k.centerX() > width / 2f
        var left = if (growLeft) k.centerX() + cellW / 2 + pad - w else k.centerX() - cellW / 2 - pad
        left = left.coerceIn(dp(2f), maxOf(dp(2f), width - w - dp(2f)))
        val top = maxOf(dp(1f), k.top - h - dp(6f))
        panel.set(left, top, left + w, top + h)
        items = entries.mapIndexed { i, e ->
            val row = rows - 1 - i / columns
            val c = i % columns
            val col = if (growLeft) columns - 1 - c else c
            val x = left + pad + col * cellW
            val y = top + pad + row * cellH
            Item(e.first, e.second, e.third, RectF(x, y, x + cellW, y + cellH))
        }
        val startX = k.centerX()
        current = items.indices.minByOrNull { i -> items[i].rect.let { r -> Math.abs(r.centerX() - startX) + (panel.bottom - r.bottom) } } ?: 0
        if (!menu) current = 0
        opening.start()
        invalidate()
    }

    fun moveTo(source: View, x: Float, y: Float) {
        if (items.isEmpty()) return
        getLocationInWindow(here)
        source.getLocationInWindow(there)
        val px = x + there[0] - here[0]
        // The finger hides what is below it, so the selection is taken from slightly higher up.
        val py = (y + there[1] - here[1] - dp(36f)).coerceIn(panel.top + 1, panel.bottom - 1)
        var best = -1
        var distance = Float.MAX_VALUE
        items.forEachIndexed { i, item ->
            val dx = maxOf(item.rect.left - px, 0f, px - item.rect.right)
            val dy = maxOf(item.rect.top - py, 0f, py - item.rect.bottom)
            val d = dx * dx + dy * dy
            if (d < distance) { distance = d; best = i }
        }
        val out = px < panel.left - dp(60f) || px > panel.right + dp(60f)
        val next = if (out) -1 else best
        if (next != current) {
            current = next
            invalidate()
        }
    }

    fun selected(): String? = items.getOrNull(current)?.value

    private var openness = 1f
    private val opening = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 130
        interpolator = Motion.decelerate
        addUpdateListener { openness = it.animatedValue as Float; invalidate() }
    }

    private val hider = Runnable { hide() }

    fun hide() {
        removeCallbacks(hider)
        preview = null
        items = emptyList()
        invalidate()
    }

    /** Keeps the preview for a moment so that quick taps can be seen. */
    fun hideAfterRelease() {
        items = emptyList()
        invalidate()
        postDelayed(hider, 60)
    }

    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        val label = preview
        if (label != null && items.isEmpty()) {
            box(canvas, previewRect, t, dp(12f))
            text.color = t.popupText
            text.typeface = Typeface.DEFAULT
            text.textSize = minOf(dp(30f), previewRect.height() * 0.55f)
            val w = text.measureText(label)
            if (w > previewRect.width() - dp(6f)) text.textSize *= (previewRect.width() - dp(6f)) / w
            canvas.drawText(label, previewRect.centerX(), previewRect.centerY() - (text.descent() + text.ascent()) / 2, text)
        }
        if (items.isEmpty()) return
        val layer = canvas.saveLayerAlpha(null, (255 * openness).toInt())
        val size = 0.88f + 0.12f * openness
        canvas.scale(size, size, items[0].rect.centerX(), panel.bottom)
        box(canvas, panel, t, dp(14f))
        items.forEachIndexed { i, item ->
            val chosen = i == current
            if (chosen) {
                fill.color = t.popupSelected
                canvas.drawRoundRect(item.rect, dp(11f), dp(11f), fill)
            }
            val colour = if (chosen) t.popupSelectedText else t.popupText
            if (item.icon != 0) {
                val d = context.getDrawable(item.icon)!!.mutate()
                val s = dp(12f)
                d.setTint(colour)
                d.setBounds((item.rect.centerX() - s).toInt(), (item.rect.centerY() - s).toInt(), (item.rect.centerX() + s).toInt(), (item.rect.centerY() + s).toInt())
                d.draw(canvas)
            } else {
                text.color = colour
                text.textSize = dp(22f)
                val w = text.measureText(item.label)
                if (w > item.rect.width() - dp(4f)) text.textSize *= (item.rect.width() - dp(4f)) / w
                canvas.drawText(item.label, item.rect.centerX(), item.rect.centerY() - (text.descent() + text.ascent()) / 2, text)
            }
        }
        canvas.restoreToCount(layer)
    }

    private fun box(canvas: Canvas, r: RectF, t: KeyboardTheme, radius: Float) {
        fill.color = 0x30000000
        canvas.drawRoundRect(r.left - dp(0.5f), r.top + dp(1f), r.right + dp(0.5f), r.bottom + dp(2f), radius, radius, fill)
        fill.color = t.popup
        canvas.drawRoundRect(r, radius, radius, fill)
    }
}

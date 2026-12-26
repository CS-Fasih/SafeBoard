package io.github.csfasih.safeboard.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes
import kotlin.math.roundToInt

/** Small helpers for building the keyboard's panels in code. */
internal fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()
internal fun View.dp(v: Float): Int = context.dp(v)

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

internal fun rounded(colour: Int, radius: Float): GradientDrawable = GradientDrawable().apply { setColor(colour); cornerRadius = radius }

internal fun ripple(theme: KeyboardTheme, content: Drawable?, radius: Float): Drawable =
    RippleDrawable(ColorStateList.valueOf(Themes.withAlpha(theme.keyText, 0.2f)), content, rounded(-1, radius))

internal fun Context.iconButton(icon: Int, description: String, theme: KeyboardTheme, tint: Int = theme.stripText, padding: Float = 11f, onClick: () -> Unit): ImageView =
    ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = dp(padding)
        setPadding(p, p, p, p)
        contentDescription = description
        background = ripple(theme, null, dp(22f).toFloat())
        yieldsToTouch()
        setOnClickListener { onClick() }
    }

internal fun Context.text(value: String, size: Float, colour: Int, gravity: Int = Gravity.CENTER): TextView = TextView(this).apply {
    text = value
    setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
    setTextColor(colour)
    this.gravity = gravity
    includeFontPadding = false
}

internal fun Context.row(vararg children: View, build: LinearLayout.() -> Unit = {}): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    children.forEach(::addView)
    build()
}

internal fun Context.column(build: LinearLayout.() -> Unit = {}): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    build()
}

internal fun linear(width: Int, height: Int, weight: Float = 0f, margin: Int = 0) =
    LinearLayout.LayoutParams(width, height, weight).apply { setMargins(margin, margin, margin, margin) }

internal fun frame(width: Int, height: Int, gravity: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(width, height, gravity)

/** Movement of panels and buttons. Letter keys never animate, they have to feel immediate. */
internal object Motion {
    const val QUICK = 160L
    const val ENTER = 280L
    const val LEAVE = 110L

    /** Starts softly and settles slowly, so the eye can follow it. */
    val decelerate = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
}

/** Fades in while sliding from the given offset. */
internal fun View.enter(x: Float = 0f, y: Float = 0f, duration: Long = Motion.ENTER) {
    animate().cancel()
    if (!isAttachedToWindow) { alpha = 1f; translationX = 0f; translationY = 0f; return }
    alpha = 0f
    translationX = dp(x).toFloat()
    translationY = dp(y).toFloat()
    animate().alpha(1f).translationX(0f).translationY(0f).setDuration(duration).setInterpolator(Motion.decelerate).withEndAction(null).start()
}

/** Fades out, then makes room. */
internal fun View.leave() {
    animate().cancel()
    if (!isAttachedToWindow || visibility != View.VISIBLE) { visibility = View.GONE; alpha = 1f; return }
    animate().alpha(0f).setDuration(Motion.LEAVE).setInterpolator(Motion.decelerate).withEndAction { visibility = View.GONE; alpha = 1f }.start()
}

/** Shrinks slightly while pressed. */
internal fun <T : View> T.yieldsToTouch(): T = apply {
    fun scale(to: Float, time: Long) = android.animation.ObjectAnimator.ofPropertyValuesHolder(
        this, android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, to), android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, to),
    ).setDuration(time).apply { interpolator = Motion.decelerate }
    stateListAnimator = android.animation.StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), scale(0.92f, 90))
        addState(intArrayOf(), scale(1f, 220))
    }
}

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

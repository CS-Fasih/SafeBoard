package io.github.csfasih.safeboard

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.csfasih.safeboard.data.Languages
import io.github.csfasih.safeboard.data.Prefs
import io.github.csfasih.safeboard.layout.FieldKind
import io.github.csfasih.safeboard.layout.KeyboardBuilder
import io.github.csfasih.safeboard.layout.KeyboardConfig
import io.github.csfasih.safeboard.layout.KeyboardMetrics
import io.github.csfasih.safeboard.layout.Page
import io.github.csfasih.safeboard.layout.ShiftState
import io.github.csfasih.safeboard.theme.Themes
import io.github.csfasih.safeboard.view.EditPanel
import io.github.csfasih.safeboard.view.EmojiPanel
import io.github.csfasih.safeboard.view.InputRoot
import io.github.csfasih.safeboard.view.StripItem
import io.github.csfasih.safeboard.view.ToolGrid
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the keyboard in many configurations. Pictures end up in `app/build/screenshots`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ScreenshotTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = Prefs(context)
    private val density = context.resources.displayMetrics.density
    private val folder = File("build/screenshots").apply { mkdirs() }

    private fun root(theme: String, mode: InputRoot.Mode = InputRoot.Mode.NORMAL, borders: Boolean = true): Pair<InputRoot, io.github.csfasih.safeboard.theme.KeyboardTheme> {
        val t = Themes.of(context, Themes.presets.first { it.id == theme }, borders)
        val root = InputRoot(context)
        root.apply(t, mode, 60, 40)
        return root to t
    }

    private fun InputRoot.keys(
        t: io.github.csfasih.safeboard.theme.KeyboardTheme, tag: String, page: Page = Page.LETTERS, shift: ShiftState = ShiftState.OFF,
        field: FieldKind = FieldKind.TEXT, numberRow: Boolean = false, native: Boolean = false, layout: String = Languages[tag].layouts.first(), single: Boolean = false,
    ) {
        val config = KeyboardConfig(tag, layout, page, shift.active, field, numberRow, symbolHints = false, showLanguageKey = !single, showEmojiKey = single, nativeDigits = native)
        val row = (if (numberRow) 46f else 50.5f) * density
        val m = KeyboardMetrics(keyboardWidth(), row, row * 0.93f, 5 * density, (if (numberRow) 8f else 9.5f) * density, 2 * density, 0f, 6 * density, 0f)
        keyboard.show(KeyboardBuilder.build(config, Languages[tag], m), t, shift, R.drawable.ic_keyboard_return, null, if (single) "" else Languages[tag].name)
    }

    private fun shoot(view: View, name: String, height: Int = View.MeasureSpec.makeMeasureSpec(3000, View.MeasureSpec.AT_MOST)) {
        view.measure(View.MeasureSpec.makeMeasureSpec(context.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY), height)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFFC8D3DC.toInt())
        view.draw(Canvas(bitmap))
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(bitmap.height > 100)
    }

    private fun words(vararg w: String) = w.mapIndexed { i, s -> StripItem(s, kind = if (s.any { it.isSurrogate() }) StripItem.Kind.EMOJI else StripItem.Kind.WORD, bold = i == 0) }

    @Test fun english() {
        for (theme in listOf("light", "dark", "teal_light", "purple_dark", "black")) {
            val (r, t) = root(theme)
            r.keys(t, "en")
            r.strip.showWords(words("tomorrow", "“tomor”", "🌅"))
            shoot(r, "en_$theme")
        }
        val (r, t) = root("light", borders = false)
        r.keys(t, "en", shift = ShiftState.LOCKED, numberRow = true)
        r.strip.toolIds = Prefs.DEFAULT_TOOLBAR
        r.strip.showTools()
        shoot(r, "en_flat_numbers_caps")
    }

    /** The idle keyboard at the size of a common 720 px phone. */
    @Config(qualifiers = "w360dp-h820dp-xhdpi")
    @Test fun phone() {
        for (theme in listOf("dark", "light")) {
            val (r, t) = root(theme)
            r.keys(t, "en", shift = ShiftState.AUTO, single = true)
            val shot = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7A8CA5.toInt()) }
            r.strip.showClip("Screenshot", shot) {}
            shoot(r, "phone_${theme}_screenshot")
            r.strip.toolIds = Prefs.DEFAULT_TOOLBAR
            r.strip.showTools()
            r.keys(t, "en", numberRow = true, single = true)
            shoot(r, "phone_${theme}_idle")
            r.keys(t, "en", single = true)
            r.openPanel(ToolGrid(context, t, setOf("incognito")) {})
            shoot(r, "phone_${theme}_tools")
        }
    }

    /** Keyboard states used in the store pictures, see `play-store/build_graphics.py`. */
    @Test fun store() {
        val (a, light) = root("light")
        a.keys(light, "en")
        a.strip.showWords(words("morning", "at", "🌅"))
        shoot(a, "store_typing")

        val (b, teal) = root("light")
        b.keys(teal, "en")
        b.strip.showWords(words("weekend", "weekends", "week"))
        shoot(b, "store_glide_base")
        swipe(b, "wekend")
        shoot(b, "store_glide")

        val (c, purple) = root("dark")
        c.keys(purple, "ur", layout = "urdu_phonetic")
        c.strip.showWords(words("ہیں", "ہو", "کریں"))
        shoot(c, "store_urdu")

        val (d, dark) = root("dark")
        d.keys(dark, "en")
        d.strip.showWords(words("hai", "hain", "😊"))
        shoot(d, "store_roman")

        val (e, pink) = root("light")
        e.keys(pink, "en")
        e.openPanel(EmojiPanel(context, prefs, pink, object : EmojiPanel.Listener {
            override fun onEmoji(text: String) = Unit
            override fun onEmojiSearch() = Unit
            override fun onEmojiClose() = Unit
            override fun onEmojiDelete() = Unit
        }), coverStrip = true)
        shoot(e, "store_emoji")
    }

    /** Draws a finger's path through the letters of [word] without lifting it. */
    private fun swipe(root: InputRoot, word: String) {
        val view = root.keyboard
        val points = word.map { c -> view.keyboard!!.keys.first { it.label == c.toString() }.bounds.let { it.centerX() to it.centerY() } }
        // A finger cuts corners, so follow a smooth curve through the letters.
        val path = ArrayList<Pair<Float, Float>>()
        for (i in 0 until points.size - 1) for (k in 0 until 24) {
            val f = k / 24f
            fun spline(at: (Pair<Float, Float>) -> Float): Float {
                val (a, b, c, d) = listOf(points[maxOf(0, i - 1)], points[i], points[i + 1], points[minOf(points.size - 1, i + 2)]).map(at)
                return b + 0.5f * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a)))
            }
            path.add(spline { it.first } to spline { it.second })
        }
        path.add(points.last())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1000))
        val now = android.os.SystemClock.uptimeMillis()
        val start = now - 300
        path.forEachIndexed { i, (x, y) ->
            val action = if (i == 0) android.view.MotionEvent.ACTION_DOWN else android.view.MotionEvent.ACTION_MOVE
            view.onTouchEvent(android.view.MotionEvent.obtain(start, start + 300L * i / path.size, action, x, y, 0))
        }
    }

    @Test fun languages() {
        for (l in Languages.all) for (layout in l.layouts.take(if (l.hasCase) 1 else 3)) {
            val (r, t) = root("light")
            r.keys(t, l.tag, layout = layout, native = true)
            shoot(r, "lang_${l.tag}_$layout")
            if (io.github.csfasih.safeboard.layout.Layouts[layout].shifted != null) {
                r.keys(t, l.tag, layout = layout, shift = ShiftState.ON)
                shoot(r, "lang_${l.tag}_${layout}_shift")
            }
        }
    }

    @Test fun pages() {
        for (page in listOf(Page.SYMBOLS, Page.MORE_SYMBOLS, Page.NUMPAD, Page.PHONE)) {
            val (r, t) = root("light")
            r.keys(t, "en", page)
            shoot(r, "page_${page.name.lowercase()}")
        }
        for (field in listOf(FieldKind.EMAIL, FieldKind.URL)) {
            val (r, t) = root("light")
            r.keys(t, "en", field = field)
            shoot(r, "field_${field.name.lowercase()}")
        }
    }

    @Test fun modes() {
        for (mode in listOf(InputRoot.Mode.LEFT, InputRoot.Mode.RIGHT, InputRoot.Mode.FLOATING)) {
            val (r, t) = root("light", mode)
            r.keys(t, "en")
            shoot(r, "mode_${mode.name.lowercase()}")
        }
    }

    @Test fun panels() {
        val (r, t) = root("light")
        r.keys(t, "en")
        r.openPanel(EmojiPanel(context, prefs, t, object : EmojiPanel.Listener {
            override fun onEmoji(text: String) = Unit
            override fun onEmojiSearch() = Unit
            override fun onEmojiClose() = Unit
            override fun onEmojiDelete() = Unit
        }), coverStrip = true)
        shoot(r, "panel_emoji")
        r.openPanel(ToolGrid(context, t, setOf("incognito")) {})
        shoot(r, "panel_tools")
        r.openPanel(EditPanel(context, t, object : EditPanel.Listener {
            override fun onEdit(action: EditPanel.Action, selecting: Boolean) = Unit
            override fun onEditClose() = Unit
        }), coverStrip = true)
        shoot(r, "panel_edit")
        r.closePanel()
        shoot(r, "popup_base")
        val key = r.keyboard.keyboard!!.keys.first { it.label == "e" }
        r.popups.showVariants(r.keyboard, key, key.popups, key.popups)
        shoot(r, "popup_e")
        val a = r.keyboard.keyboard!!.keys.first { it.label == "o" }
        r.popups.showVariants(r.keyboard, a, a.popups, a.popups)
        shoot(r, "popup_o")
        r.popups.showPreview(r.keyboard, key, "e")
        shoot(r, "popup_preview")
    }
}

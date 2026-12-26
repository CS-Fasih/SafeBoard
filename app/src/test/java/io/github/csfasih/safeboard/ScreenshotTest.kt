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
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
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
        field: FieldKind = FieldKind.TEXT, numberRow: Boolean = false, native: Boolean = false, layout: String = Languages[tag].layouts.first(),
    ) {
        val config = KeyboardConfig(tag, layout, page, shift.active, field, numberRow, symbolHints = true, showLanguageKey = true, showEmojiKey = false, nativeDigits = native)
        val row = 54 * density
        val m = KeyboardMetrics(keyboardWidth(), row, row * 0.8f, 5 * density, 8 * density, 2.5f * density, density, 3 * density, 0f)
        keyboard.show(KeyboardBuilder.build(config, Languages[tag], m), t, shift, R.drawable.ic_keyboard_return, null, Languages[tag].name)
    }

    private fun shoot(view: View, name: String, height: Int = View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST)) {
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

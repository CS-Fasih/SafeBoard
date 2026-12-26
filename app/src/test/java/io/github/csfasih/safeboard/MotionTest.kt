package io.github.csfasih.safeboard

import android.app.Activity
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import io.github.csfasih.safeboard.theme.Themes
import io.github.csfasih.safeboard.view.InputRoot
import io.github.csfasih.safeboard.view.enter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class MotionTest {
    /** Otherwise the test clock jumps to the end of every animation. */
    @Before fun realFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    private fun frames(ms: Long) = repeat((ms / 16).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    @Test fun entersGraduallyAndSettles() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = View(activity)
        val parent = FrameLayout(activity).apply { addView(view) }
        activity.setContentView(parent)
        frames(200)
        view.enter(y = 24f)
        assertEquals(0f, view.alpha)
        val seen = ArrayList<Float>()
        repeat(30) {
            frames(16)
            seen.add(view.alpha)
        }
        assertTrue("Too abrupt to see: $seen", seen.count { it > 0.02f && it < 0.98f } >= 6)
        assertEquals(1f, view.alpha)
        assertEquals(0f, view.translationY)
    }

    /** Opening and closing quickly must never leave the keys hidden or faded. */
    @Test fun keysAlwaysComeBack() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = InputRoot(activity).apply { apply(Themes.current(activity, SafeBoardApp.of(activity).prefs), InputRoot.Mode.NORMAL, 0, 0) }
        activity.setContentView(root)
        frames(200)
        for (pause in listOf(0L, 48L, 96L, 112L, 608L)) {
            root.openPanel(View(activity), coverStrip = pause != 48L)
            frames(pause)
            if (pause == 48L) assertTrue("still fading", root.keyboard.alpha in 0.01f..0.99f)
            root.closePanel()
            frames(700)
            assertEquals("after $pause ms", View.VISIBLE, root.keyboard.visibility)
            assertEquals("after $pause ms", 1f, root.keyboard.alpha)
            assertEquals("after $pause ms", View.VISIBLE, root.strip.visibility)
            assertEquals("after $pause ms", 1f, root.strip.alpha)
        }
        root.openPanel(View(activity))
        frames(700)
        assertEquals(View.GONE, root.keyboard.visibility)
    }
}

package ru.omgtka.keyboard

import android.animation.ValueAnimator
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h720dp-mdpi")
class CompactKeyboardAccessTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val panel get() = ime.panel
    private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()

    @Before fun init() = typing.setup()
    @After fun close() = typing.teardown()

    @Test fun restoringTheFullLayoutHasASpokenActionAndKeepsCurrentSuggestions() {
        val main = shadowOf(Looper.getMainLooper())
        ime.prefs.edit().putBoolean("autocorrect", true).putBoolean("suggestions", true)
            .putBoolean("spellcheck", false).commit()
        typing.set("you and i")
        for (hand in listOf("right", "left")) {
            ime.prefs.edit().putString("hand", hand).commit()
            panel.showKeys()
            main.idleFor(Duration.ofMillis(70))
            fun offered() = tree(panel).any { it.contentDescription == "I" }
            assertTrue(offered())
            val arrow = tree(panel).filterIsInstance<TextView>().single { it.text == "‹" || it.text == "›" }
            assertTrue(arrow.contentDescription.toString().any { it.isLetter() })
            arrow.performClick()
            main.idleFor(Duration.ofMillis(70))
            assertEquals("center", ime.prefs.getString("hand", null))
            assertTrue(offered())
            assertEquals("you and i", typing.text.toString())
        }
    }

    @Test fun disabledMotionRestoresCancelledDismissInTheSameFrame() {
        val old = ValueAnimator.getDurationScale()
        fun scale(value: Float) = ReflectionHelpers.callStaticMethod<Unit>(
            ValueAnimator::class.java, "setDurationScale",
            ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType!!, value))
        try {
            scale(0f)
            assertFalse(ValueAnimator.areAnimatorsEnabled())
            panel.layout(0, 0, 320, 302)
            val down = typing.single(MotionEvent.ACTION_DOWN, 100f, 4f)
            val move = typing.single(MotionEvent.ACTION_MOVE, 100f, 53f)
            val cancel = typing.single(MotionEvent.ACTION_CANCEL, 100f, 53f)
            try {
                panel.onInterceptTouchEvent(down)
                assertTrue(panel.onInterceptTouchEvent(move))
                panel.onTouchEvent(move)
                assertTrue(panel.translationY > 0f)
                panel.onTouchEvent(cancel)
                assertEquals(0f, panel.translationY, 0f)
                assertEquals(0, ime.hideRequests)
            } finally { down.recycle(); move.recycle(); cancel.recycle() }
        } finally { scale(old) }
    }
}

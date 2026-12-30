package ru.omgtka.keyboard

import android.os.Looper
import android.text.Selection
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
import java.time.Duration

/** Standalone reproductions using the project's existing in-memory editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class ChoiceRollbackMemoryTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val text get() = typing.text
    private val loop get() = shadowOf(Looper.getMainLooper())

    @Before fun init() {
        typing.setup()
        ime.prefs.edit().putString("language", "ru").putBoolean("caps", false)
            .putBoolean("spellcheck", false).putBoolean("autocorrect", true).commit()
        ime.onStartInput(ime.editor, false)
    }

    @After fun close() = typing.teardown()

    private fun buttons(): List<TextView> {
        val strip = ime.panel.getChildAt(0) as ViewGroup
        return (0 until strip.childCount).map { strip.getChildAt(it) }
            .filterIsInstance<TextView>().filter { it.isClickable }
    }

    private fun row(source: String, minimum: Int): List<TextView> {
        ime.panel.forgetCandidates()
        typing.set(source)
        ime.refreshCandidates()
        repeat(250) {
            loop.idleFor(Duration.ofMillis(35))
            val current = buttons()
            if (current.size >= minimum) return current
            Thread.sleep(6)
        }
        error("Missing completion in in-memory field")
    }

    @Test fun undoingAManualChoiceMustRestoreEarlierConfirmedRejections() {
        repeat(2) {
            typing.set("моя ашибка")
            ime.key("space")
            assertEquals("моя ошибка ", text.toString())
            ime.key("delete")
            assertEquals("моя ашибка", text.toString())
            ime.key("space")
            assertEquals("моя ашибка ", text.toString())
        }
        val choice = row("эта ашибка", 2).single { it.contentDescription == "ошибка" }
        assertNull(choice.stateDescription)
        choice.performClick()
        assertEquals("эта ошибка ", text.toString())
        ime.key("delete")
        assertEquals("эта ашибка", text.toString())
        typing.set("другая ашибка")
        ime.key("space")
        assertEquals("другая ашибка ", text.toString())
    }

    @Test fun undoingARepeatedCompletionMustNotEraseAnEarlierPreference() {
        val initial = row("при", 3)
        val chosen = initial[2].contentDescription.toString()
        initial[2].performClick()
        assertEquals("$chosen ", text.toString())
        val promoted = row("при", 3)
        assertEquals(chosen, promoted[1].contentDescription.toString())
        promoted[1].performClick()
        ime.key("delete")
        assertEquals("при", text.toString())
        assertEquals(chosen, row("при", 3)[1].contentDescription.toString())
    }

    @Test fun deletingAnEntireCorrectionThenTypingTheCorrectSpellingDoesNotReviveAnOldUndo() {
        typing.set("моя ашибка")
        ime.key("space")
        assertEquals("моя ошибка ", text.toString())
        val length = text.length
        Selection.setSelection(text, 0, length)
        ime.onUpdateSelection(length, length, 0, length, -1, -1)
        ime.key("delete")
        assertTrue(text.isEmpty())
        ime.onUpdateSelection(0, length, 0, 0, -1, -1)
        for (c in "моя ошибка ") ime.key(c.toString())
        assertEquals("моя ошибка ", text.toString())
        Selection.setSelection(text, 6)
        ime.onUpdateSelection(text.length, text.length, 6, 6, -1, -1)
        ime.refreshCandidates()
        loop.idleFor(Duration.ofMillis(35))
        assertFalse(buttons().any { it.contentDescription == "Вернуть «ашибка»" })
    }
}

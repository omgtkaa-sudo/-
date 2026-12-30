package ru.omgtka.keyboard

import android.os.Looper
import android.text.InputFilter
import android.text.Selection
import android.view.ViewGroup
import android.view.inputmethod.InputMethodSubtype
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
class ChoiceRollbackReviewTest {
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

    private fun rejectExactly(blocked: String) {
        // Android InputFilter silently rejects the proposed replacement.
        // Deletions and restoring the previous text are still supported.
        text.filters = arrayOf(InputFilter { source, start, end, _, _, _ ->
            if (source.subSequence(start, end).toString() == blocked) "" else null
        })
    }

    private fun corrected() {
        val source = "моя ашибка"
        typing.set("$source! рядом", source.length)
        ime.key("space")
        assertEquals("моя ошибка ! рядом", text.toString())
    }

    @Test fun silentlyRejectedDeleteUndoKeepsTheCorrectedWordAndDoesNotLearnARejection() {
        repeat(2) {
            corrected()
            rejectExactly("ашибка")
            ime.key("delete")
            assertEquals("моя ошибка ! рядом", text.toString())
            text.filters = emptyArray()
        }
        corrected()
    }

    @Test fun silentlyRejectedVisibleUndoDoesNotEraseAWordOrCountAsFeedback() {
        repeat(2) {
            corrected()
            rejectExactly("ашибка ")
            ime.restoreOriginal()
            assertEquals("моя ошибка ! рядом", text.toString())
            text.filters = emptyArray()
        }
        corrected()
    }

    @Test fun rejectedShorterAutocorrectionDoesNotLoseTheOriginalWord() {
        val source = "вот приветт"
        typing.set("$source! рядом", source.length)
        rejectExactly("привет ")
        ime.key("space")
        assertEquals("$source ! рядом", text.toString())
    }

    @Test fun systemLanguageSwitchMustClearTheSameUndoAsTheGlobeKey() {
        corrected()
        ime.simulateSubtype(InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeLocale("en_US").build())
        assertEquals("en", ime.lang)
        ime.key("delete")
        assertEquals("моя ошибка! рядом", text.toString())
    }

    @Test fun rejectingTheUndoUnderTheCursorMustLeaveTheRestOfTheDraftAlone() {
        corrected()
        val cursor = "моя ош".length
        val old = Selection.getSelectionEnd(text)
        Selection.setSelection(text, cursor)
        ime.onUpdateSelection(old, old, cursor, cursor, -1, -1)
        ime.refreshCandidates()
        loop.idleFor(Duration.ofMillis(35))
        val strip = ime.panel.getChildAt(0) as ViewGroup
        val undo = (0 until strip.childCount).map { strip.getChildAt(it) }
            .filterIsInstance<TextView>().single { it.contentDescription == "Вернуть «ашибка»" }
        rejectExactly("ашибка")
        undo.performClick()
        assertEquals("моя ошибка ! рядом", text.toString())
        assertTrue(Selection.getSelectionEnd(text) in 4..10)
    }
}

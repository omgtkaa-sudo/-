package ru.omgtka.keyboard

import android.os.Looper
import android.text.Selection
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.SurroundingText
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class TypingPipelineRegressionTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime

    @Before fun init() {
        typing.setup()
        ime.prefs.edit().putString("language", "en").putBoolean("autocorrect", false).commit()
    }

    @After fun close() = typing.teardown()

    private fun use(ic: BaseInputConnection, initial: String) {
        ime.input = ic
        typing.text = ic.editable!!
        typing.set(initial)
        ime.editor.initialSelStart = initial.length
        ime.editor.initialSelEnd = initial.length
        ime.onStartInput(ime.editor, false)
    }

    private fun lateEditor(raw: String, lang: String = "ru") {
        ime.prefs.edit().putString("language", lang).putBoolean("autocorrect", true)
            .putBoolean("caps", false).putBoolean("spellcheck", true).commit()
        use(object : BaseInputConnection(View(ime), true) {
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? = null
        }, raw)
    }

    private fun undoAheadOfCallback(raw: String, corrected: String, lang: String = "ru") {
        lateEditor(raw, lang)
        ime.key("space")
        assertEquals("$corrected ", typing.text.toString())
        val at = typing.text.length
        ime.onUpdateSelection(raw.length, raw.length, at, at, -1, -1)
        ime.key("delete")
        assertEquals(raw, typing.text.toString())
        assertEquals(raw.length, Selection.getSelectionEnd(typing.text))
        assertEquals(at, ime.selectedEnd)
    }

    @Test fun rapidSpaceAfterUndoKeepsTheOriginalNameInAnOffsetlessEditor() {
        undoAheadOfCallback("привет иван", "привет Иван")
        ime.key("space")
        assertEquals("привет иван ", typing.text.toString())
        for (c in "из москвы ") ime.key(if (c == ' ') "space" else c.toString())
        assertEquals("привет иван из Москвы ", typing.text.toString())
    }

    @Test fun punctuationAfterUndoKeepsTheOriginalWordWithoutWaitingForSelection() {
        undoAheadOfCallback("вот пожалуста", "вот пожалуйста")
        ime.key("!")
        assertEquals("вот пожалуста!", typing.text.toString())
    }

    @Test fun delayedSelectionForTheRemovedSpaceCannotReinstateTheCorrection() {
        for ((raw, corrected) in listOf("вот ашибка" to "вот ошибка", "пишу както" to "пишу как-то")) {
            lateEditor(raw)
            ime.key("space")
            val priorEnd = typing.text.length
            assertEquals("$corrected ", typing.text.toString())
            ime.key("delete")
            assertEquals(raw, typing.text.toString())
            ime.onUpdateSelection(raw.length, raw.length, priorEnd, priorEnd, -1, -1)
            ime.key("space")
            assertEquals("$raw ", typing.text.toString())
        }
    }

    @Test fun rejectedSpellingDoesNotFollowTheSameWordIntoAChangedDraft() {
        undoAheadOfCallback("вот ашибка", "вот ошибка")
        typing.set("тут ашибка")
        ime.key("space")
        assertEquals("тут ошибка ", typing.text.toString())
    }

    @Test fun aChangedSuffixInvalidatesThePreviousRejection() {
        undoAheadOfCallback("вот ашибка", "вот ошибка")
        typing.set("вот ашибка дальше", "вот ашибка".length)
        ime.key("!")
        assertEquals("вот ошибка! дальше", typing.text.toString())
    }

    @Test fun restartingTheFieldReleasesTheRejectionOfTheSameName() {
        undoAheadOfCallback("вот ашибка", "вот ошибка")
        ime.onStartInput(ime.editor, true)
        ime.key("space")
        assertEquals("вот ошибка ", typing.text.toString())
    }

    @Test fun nameAndCityKeepTheExistingGreetingAcrossLanguageChanges() {
        lateEditor("я в санкт-петербурге")
        ime.key("space")
        assertEquals("я в Санкт-Петербурге ", typing.text.toString())
        for (stale in listOf(false, true)) {
            lateEditor("hi ", "en")
            for ((i, c) in "john in new york ".withIndex()) {
                ime.key(if (c == ' ') "space" else c.toString())
                val pos = Selection.getSelectionEnd(typing.text)
                ime.onUpdateSelection(ime.selectedEnd, ime.selectedEnd, pos, pos, -1, -1)
                if (stale && i == 2) ime.onUpdateSelection(4, 4, 3, 3, -1, -1)
                assertTrue(typing.text.startsWith("hi "))
                assertEquals(typing.text.length, pos)
            }
            assertEquals("hi John in New York ", typing.text.toString())
        }
    }

    @Test fun undoUnderTheCursorKeepsTheRestOfTheDraftAndTheSpellingOnPunctuation() {
        lateEditor("привет иван")
        ime.key("space")
        assertEquals("привет Иван ", typing.text.toString())
        for (c in "дальше") ime.key(c.toString())
        val at = "привет Ив".length
        val old = Selection.getSelectionEnd(typing.text)
        Selection.setSelection(typing.text, at)
        ime.onUpdateSelection(old, old, at, at, -1, -1)
        ime.refreshCandidates()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(70))
        ime.restoreOriginal()
        assertEquals("привет иван дальше", typing.text.toString())
        val end = "привет иван".length
        assertEquals(end, Selection.getSelectionEnd(typing.text))
        ime.onUpdateSelection(at, at, end, end, -1, -1)
        ime.key("!")
        assertEquals("привет иван! дальше", typing.text.toString())
    }

    @Test fun unsupportedDeleteMustNotSwallowPunctuation() {
        use(object : BaseInputConnection(View(ime), true) {
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = false
        }, "hello")
        ime.key("space")
        ime.key("layer")
        ime.key("?")
        assertEquals("hello ?", typing.text.toString())
    }

    @Test fun unavailableContextInANonemptyEditorIsNotASentenceStart() {
        use(object : BaseInputConnection(View(ime), true) {
            override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence? = null
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? = null
        }, "hello")
        ime.key("a")
        ime.onUpdateSelection(5, 5, 6, 6, -1, -1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(35))
        ime.key("b")
        assertEquals("helloab", typing.text.toString())
    }

    @Test fun queuedLetterBetweenTwoShiftsPreventsCapsLock() {
        ime.swipe("helo".toList())
        assertTrue(ime.isDecodingGesture)
        ime.keyAt("shift", 1_000L)
        ime.keyAt("a", 1_060L)
        ime.keyAt("shift", 1_140L)
        assertEquals(1, ime.shift)
        ime.keyAt("b", 1_200L)
        ime.keyAt("c", 1_260L)
        typing.pump { typing.text.length >= 9 }
        assertEquals("hello ABc", typing.text.toString())
    }

    @Test fun hidingTheKeyboardRetiresAnUnresolvedSwipeAndQueuedSend() {
        var sends = 0
        ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
        use(object : BaseInputConnection(View(ime), true) {
            override fun performEditorAction(actionCode: Int): Boolean {
                if (actionCode == EditorInfo.IME_ACTION_SEND) sends++
                return true
            }
        }, "hello")
        ime.swipe("world".toList())
        ime.key("enter")
        assertTrue(ime.isDecodingGesture)
        ime.onFinishInputView(false)
        typing.pump { !ime.isDecodingGesture }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, sends)
        assertEquals("hello", typing.text.toString())
    }

    @Test fun deleteAfterReplacingASelectionDoesNotDependOnEditorCallbackLatency() {
        typing.set("abc")
        Selection.setSelection(typing.text, 1, 3)
        ime.onUpdateSelection(3, 3, 1, 3, -1, -1)
        ime.key("x")
        assertEquals("ax", typing.text.toString())
        // The editor has accepted x but the IME is still waiting for its callback.
        ime.key("delete")
        assertEquals("a", typing.text.toString())
    }

    @Test fun punctuationAtTheEndOfAnExpandedShortcutActivatesShiftImmediately() {
        typing.set("brb")
        ime.prefs.edit().putString("replacements", """{"brb":"Be right back!"}""").commit()
        ime.key("space")
        assertEquals("Be right back! ", typing.text.toString())
        ime.key("s")
        assertEquals("Be right back! S", typing.text.toString())
    }

    @Test fun switchingLanguageDoesNotChangeTheLanguageOfAnEarlierQueuedBoundary() {
        ime.prefs.edit().putBoolean("autocorrect", true).commit()
        ime.swipe("helo".toList())
        ime.key("i")
        ime.key("space")
        ime.key("language")
        assertEquals("ru", ime.lang)
        typing.pump { typing.text.toString().endsWith(" ") }
        assertEquals("hello I ", typing.text.toString())
        assertEquals("ru", ime.lang)
    }

    @Test fun disabledTypingAidsDoNotQueryAnEditorOnEveryLetter() {
        var reads = 0
        ime.prefs.edit().putBoolean("caps", false).putBoolean("spellcheck", false)
            .putBoolean("suggestions", false).putBoolean("autocorrect", false).commit()
        use(object : BaseInputConnection(View(ime), true) {
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
                reads++
                return super.getSurroundingText(beforeLength, afterLength, flags)
            }
        }, "hello")
        val main = shadowOf(Looper.getMainLooper())
        main.idleFor(Duration.ofMillis(100))
        reads = 0
        for (c in "world") {
            ime.key(c.toString())
            main.idleFor(Duration.ofMillis(60))
        }
        assertEquals("helloworld", typing.text.toString())
        assertEquals(0, reads)
    }

    @Test fun deletingTheOnlyLetterRestoresShiftBeforeTheEditorReportsItsCursor() {
        typing.set("a")
        ime.key("delete")
        assertEquals("", typing.text.toString())
        ime.key("b")
        assertEquals("B", typing.text.toString())
    }

    @Test fun rejectedSwipeCannotSendThePreviousDraftOrUndoItsLastLetter() {
        for (command in listOf("enter", "delete")) {
            var sends = 0
            ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
            use(object : BaseInputConnection(View(ime), true) {
                override fun performEditorAction(actionCode: Int): Boolean {
                    if (actionCode == EditorInfo.IME_ACTION_SEND) sends++
                    return true
                }
            }, "hello")
            typing.text.filters = arrayOf(android.text.InputFilter.LengthFilter(5))
            ime.swipe("world".toList())
            ime.key(command)
            typing.pump { !ime.isDecodingGesture }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, sends)
            assertEquals("hello", typing.text.toString())
            ime.key("delete")
            assertEquals("hell", typing.text.toString())
        }
    }
}

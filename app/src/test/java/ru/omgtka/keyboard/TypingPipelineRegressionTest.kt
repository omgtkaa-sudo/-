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

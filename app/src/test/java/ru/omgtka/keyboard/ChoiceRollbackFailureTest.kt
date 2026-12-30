package ru.omgtka.keyboard

import android.view.View
import android.view.inputmethod.BaseInputConnection
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class ChoiceRollbackFailureTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime

    @Before fun init() {
        typing.setup()
        ime.prefs.edit().putString("language", "ru").putBoolean("caps", false)
            .putBoolean("spellcheck", false).putBoolean("autocorrect", true).commit()
    }

    @After fun close() = typing.teardown()

    @Test fun failedRestoreMustNotSendASecondDeleteToThePrecedingText() {
        var rejectCommits = false
        var deleteCalls = 0
        val editor = object : BaseInputConnection(View(ime), true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (rejectCommits) return false
                return super.commitText(text, newCursorPosition)
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (rejectCommits) deleteCalls++
                return super.deleteSurroundingText(beforeLength, afterLength)
            }
        }
        ime.input = editor
        typing.text = editor.editable!!
        ime.onStartInput(ime.editor, false)
        val prefix = "до слова "
        typing.set(prefix + "ашибка")
        ime.key("space")
        assertEquals(prefix + "ошибка ", typing.text.toString())
        // The editor continues to accept deletion, but refuses *all* commits,
        // including the recovery write. Never delete the preceding space too.
        rejectCommits = true
        ime.key("delete")
        assertTrue("A single Backspace cannot delete twice", deleteCalls <= 1)
        assertTrue("Unrelated text must be preserved", typing.text.toString().startsWith(prefix))
    }
}

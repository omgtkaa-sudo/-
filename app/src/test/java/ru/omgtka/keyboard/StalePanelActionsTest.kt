package ru.omgtka.keyboard

import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class StalePanelActionsTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val panel get() = ime.panel
    private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()

    @Before fun init() = typing.setup()
    @After fun close() = typing.teardown()

    private fun suggest(prefix: String, word: String): TextView {
        typing.set(prefix)
        panel.setCandidates(listOf(prefix, word), snapshot = ime.candidateContext(), canSave = true)
        return tree(panel).filterIsInstance<TextView>().single { it.contentDescription == word }
    }

    @Test fun delayedClickOnAnOldButtonDoesNotChooseAWordInAnotherField() {
        val old = suggest("hel", "hello")
        ime.onStartInput(ime.editor, false)
        ime.lang = "en"
        val current = suggest("wor", "world")
        assertNotSame(old, current)
        old.performClick()
        assertEquals("wor", typing.text.toString())
        current.performClick()
        assertEquals("world ", typing.text.toString())
    }

    @Test fun delayedLongClickCannotAddTheNextFieldsWordToThePersonalDictionary() {
        suggest("hel", "hello")
        val old = tree(panel).filterIsInstance<TextView>().single { it.contentDescription == "hel" }
        ime.onStartInput(ime.editor, false)
        ime.lang = "en"
        suggest("hhello", "hello")
        old.performLongClick()
        assertTrue(ime.prefs.getStringSet("personalWords", emptySet()).orEmpty().isEmpty())
    }

    private fun itemClick(): () -> Unit {
        panel.showEmoji()
        val grid = tree(panel).filterIsInstance<GridView>().single()
        val cell = grid.adapter.getView(0, null, grid) as EmojiCell
        return { grid.performItemClick(cell, 0, grid.adapter.getItemId(0)) }
    }

    @Test fun emojiItemCallbackCannotWriteIntoANewEditor() {
        val old = itemClick()
        ime.onStartInput(ime.editor, false)
        panel.showKeys()
        typing.set("keep")
        old()
        assertEquals("keep", typing.text.toString())
        assertTrue(ime.prefs.getString("recent", "").isNullOrEmpty())
        itemClick().invoke()
        assertTrue(typing.text.length > 4)
    }

    @Test fun hiddenEmojiPanelCannotModifyTheCurrentEditor() {
        val old = itemClick()
        ime.onFinishInputView(false)
        old()
        assertEquals("", typing.text.toString())
        assertTrue(ime.prefs.getString("recent", "").isNullOrEmpty())
    }
}

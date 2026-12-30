package ru.omgtka.keyboard

import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class VirtualLayerSafetyTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val keys get() = ime.panel.keys
    private var sent = 0

    @Before fun init() {
        typing.setup()
        ime.input = object : BaseInputConnection(View(ime), true) {
            override fun performEditorAction(actionCode: Int): Boolean {
                if (actionCode == EditorInfo.IME_ACTION_SEND) sent++
                return true
            }
        }
        typing.text = ime.input.editable!!
        ime.lang = "ru"
        ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        typing.set("keep")
    }

    @After fun close() = typing.teardown()

    private fun staleLetter(letter: String, command: String) {
        val provider = checkNotNull(keys.accessibilityNodeProvider)
        val old = keys.virtualIdFor(keys.hits.indexOfFirst { it.key.value == letter })
        assertTrue(old >= 0)
        assertEquals(letter, provider.createAccessibilityNodeInfo(old)?.text?.toString())
        assertTrue(provider.performAction(old, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        ime.key("layer")
        val current = keys.virtualIdFor(keys.hits.indexOfFirst { it.key.value == command })
        assertTrue(current >= 0)
        assertNotEquals(old, current)
        // A delayed double tap from the preceding alphabet grid cannot
        // activate a command just because Android reused a child index.
        assertFalse(provider.performAction(old, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(0, sent)
        assertEquals("keep", typing.text.toString())
        assertNotNull(provider.createAccessibilityNodeInfo(current))
        assertTrue(provider.performAction(current, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertTrue(provider.performAction(current, AccessibilityNodeInfo.ACTION_CLICK, null))
    }

    @Test fun delayedBDoesNotSend() {
        staleLetter("б", KeyboardModel.ENTER)
        assertEquals(1, sent)
    }

    @Test fun delayedMDoesNotErase() {
        staleLetter("м", KeyboardModel.DELETE)
        assertEquals("kee", typing.text.toString())
    }
}

package ru.omgtka.keyboard

import android.text.InputType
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
class VirtualKeyboardSafetyTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val panel get() = ime.panel
    private val keys get() = panel.keys
    private val provider get() = checkNotNull(keys.accessibilityNodeProvider)
    private fun id(value: String) = keys.virtualIdFor(keys.hits.indexOfFirst { it.key.value == value }
        .also { assertTrue("Missing key $value", it >= 0) })
    private fun info(value: String) = checkNotNull(provider.createAccessibilityNodeInfo(id(value)))

    @Before fun init() = typing.setup()
    @After fun close() = typing.teardown()

    @Test fun oldAccessibilityActionsCannotEraseOrSendAfterRebuild() {
        var sends = 0
        ime.input = object : BaseInputConnection(View(ime), true) {
            override fun performEditorAction(actionCode: Int): Boolean {
                if (actionCode == EditorInfo.IME_ACTION_SEND) sends++
                return true
            }
        }
        typing.text = ime.input.editable!!
        ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        typing.set("keep")
        val old = provider
        val enter = id(KeyboardModel.ENTER)
        val delete = id(KeyboardModel.DELETE)
        assertTrue(old.performAction(delete, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        panel.showKeys()
        assertNull(old.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY))
        assertFalse(old.performAction(delete, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertFalse(old.performAction(enter, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertFalse(old.performAction(enter, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertEquals(0, sends)
        assertEquals("keep", typing.text.toString())
        keys.layout(0, 0, 390, 216)
        assertTrue(provider.performAction(id("a"), AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals("keepa", typing.text.toString())
    }

    @Test fun onlyCharactersAndSpaceAreTextEntryKeys() {
        for(value in listOf("a", "m", "space")) assertTrue(info(value).isTextEntryKey)
        for(value in listOf("delete","enter","shift"))assertFalse(info(value).isTextEntryKey)
    }


    @Test fun invisibleGridCannotAcceptAStandardClickOrKeepFocus() {
        typing.set("keep")
        val delete = id(KeyboardModel.DELETE)
        assertTrue(provider.performAction(delete, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        keys.visibility = View.GONE
        assertNull(provider.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY))
        assertFalse(provider.performAction(delete, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals("keep", typing.text.toString())
        keys.visibility = View.VISIBLE
        assertTrue(provider.performAction(delete, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals("kee", typing.text.toString())
    }

    @Test fun plainNumberPadDoesNotAdvertiseAnEmptyButton() {
        ime.inputLayout = InputLayout.from(InputType.TYPE_CLASS_NUMBER)
        keys.invalidateKeys()
        val blank = id("")
        val host = checkNotNull(provider.createAccessibilityNodeInfo(View.NO_ID))
        assertEquals(keys.hits.count { it.key.value.isNotEmpty() }, host.childCount)
        assertNull(provider.createAccessibilityNodeInfo(blank))
        assertFalse(provider.performAction(blank, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertFalse(provider.performAction(blank, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(provider.performAction(id("0"), AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals("0", typing.text.toString())
    }

    @Test fun shiftStatesAndEditorActionsHaveDistinctSpokenNames() {
        val shiftNames = (0..2).map {
            ime.shift = it
            keys.invalidateKeys()
            val n = info(KeyboardModel.SHIFT)
            n.contentDescription.toString() + " " + n.stateDescription?.toString().orEmpty()
        }
        assertEquals(3, shiftNames.distinct().size)
        ime.editor.imeOptions = EditorInfo.IME_ACTION_NONE
        keys.invalidateKeys()
        val newline = info(KeyboardModel.ENTER).contentDescription.toString()
        assertTrue(newline.any { it.isLetter() })
        ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        assertEquals("Отправить", info(KeyboardModel.ENTER).contentDescription.toString())
    }
}

package ru.omgtka.keyboard

import android.app.Activity
import android.os.Looper
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class KeyReleaseSafetyTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val panel get() = ime.panel
    private val keys get() = panel.keys
    private val text get() = typing.text.toString()

    @Before fun init() = typing.setup()
    @After fun close() = typing.teardown()

    private fun dispatch(view: View, event: MotionEvent): Boolean =
        try { view.dispatchTouchEvent(event) } finally { event.recycle() }

    private fun touch(action: Int, point: Pair<Float, Float>) {
        dispatch(keys, typing.single(action, point.first, point.second))
    }

    private fun header(action: Int, x: Float, y: Float) = dispatch(panel, typing.single(action, x, y))

    private fun layoutHeader(candidates: List<String> = emptyList()) {
        panel.setCandidates(candidates)
        panel.measure(View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.AT_MOST))
        panel.layout(0, 0, 390, panel.measuredHeight)
    }

    @Test fun emptyHeaderStillOwnsADownwardSwipe() {
        layoutHeader()
        assertTrue(header(MotionEvent.ACTION_DOWN, 225f, 19f))
        assertTrue(header(MotionEvent.ACTION_MOVE, 224f, 88f))
        assertTrue(panel.translationY > 0f)
        header(MotionEvent.ACTION_UP, 222f, 100f)
        assertEquals(1, ime.hideRequests)
        assertEquals(0f, panel.translationY, 0f)
        assertEquals("", text)
    }

    @Test fun shortCancelledHorizontalAndTwoFingerGesturesNeverDismissAnEmptyHeader() {
        layoutHeader()
        header(MotionEvent.ACTION_DOWN, 75f, 20f)
        header(MotionEvent.ACTION_MOVE, 76f, 65f)
        header(MotionEvent.ACTION_UP, 76f, 72f)
        header(MotionEvent.ACTION_DOWN, 75f, 20f)
        header(MotionEvent.ACTION_MOVE, 76f, 89f)
        header(MotionEvent.ACTION_CANCEL, 76f, 100f)
        header(MotionEvent.ACTION_DOWN, 75f, 20f)
        header(MotionEvent.ACTION_MOVE, 157f, 23f)
        header(MotionEvent.ACTION_MOVE, 80f, 110f)
        header(MotionEvent.ACTION_UP, 80f, 110f)
        val pair = listOf(75f to 20f, 145f to 19f)
        header(MotionEvent.ACTION_DOWN, 75f, 20f)
        dispatch(panel, typing.multi(MotionEvent.ACTION_POINTER_DOWN, 1, pair))
        dispatch(panel, typing.multi(MotionEvent.ACTION_POINTER_UP, 1, pair))
        header(MotionEvent.ACTION_MOVE, 76f, 109f)
        header(MotionEvent.ACTION_UP, 76f, 110f)
        assertEquals(0, ime.hideRequests)
        assertEquals("", text)
    }

    @Test fun aCandidateCanStillBeTappedOrSwipedAway() {
        // Android posts the button click to its attached window on ACTION_UP.
        val host = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            host.get().setContentView(panel)
            // Synchronize the window before dispatching real click callbacks.
            if (panel.windowVisibility != View.VISIBLE) windowVisibility(View.VISIBLE)
            typing.set("thsi")
            layoutHeader(listOf("thsi", "this", "thus"))
            header(MotionEvent.ACTION_DOWN, 195f, 16f)
            header(MotionEvent.ACTION_MOVE, 196f, 89f)
            header(MotionEvent.ACTION_UP, 196f, 100f)
            assertEquals(1, ime.hideRequests)
            assertEquals("thsi", text)
            header(MotionEvent.ACTION_DOWN, 195f, 16f)
            header(MotionEvent.ACTION_UP, 196f, 17f)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("this ", text)
            assertEquals(1, ime.hideRequests)
        } finally { host.pause().stop().destroy() }
    }

    private fun hold(key: String): Pair<Float, Float> {
        val point = typing.point(key)
        touch(MotionEvent.ACTION_DOWN, point)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 40L))
        assertTrue(keys.alternatives.size > 1)
        return point
    }

    @Test fun finalLiftSelectsAVariantEvenWhenAndroidSkipsTheLastMove() {
        ime.lang = "ru"
        keys.invalidateKeys()
        typing.set("вс")
        val e = hold("е")
        touch(MotionEvent.ACTION_UP, e.first + 34f to e.second)
        assertEquals("всё", text)
        hold("е")
        touch(MotionEvent.ACTION_MOVE, e.first + 34f to e.second)
        assertEquals("ё", keys.alternatives[keys.altIndex])
        touch(MotionEvent.ACTION_UP, e)
        assertEquals("всёе", text)
        val soft = hold("ь")
        touch(MotionEvent.ACTION_CANCEL, soft.first + 34f to soft.second)
        assertEquals("всёе", text)
        assertTrue(keys.alternatives.isEmpty())
    }

    @Test fun aMenuClampedAtTheRightEdgeUsesItsDisplayedOrder() {
        val o = hold("o")
        val firstSlot = keys.alternatives[1]
        touch(MotionEvent.ACTION_UP, 390f - 8 * 34f + 17f to o.second)
        assertEquals(firstSlot, text)
        hold("o")
        touch(MotionEvent.ACTION_UP, o)
        assertEquals(firstSlot + "o", text)
    }

    @Test fun theSecondThumbFinishesTheVisibleVariantAtTheLatestPosition() {
        ime.lang = "ru"
        keys.invalidateKeys()
        typing.set("вс")
        val e = hold("е")
        val pair = listOf(e.first + 34f to e.second, typing.point("space"))
        dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_DOWN, 1, pair))
        assertEquals("всё", text)
        dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_UP, 0, pair))
        dispatch(keys, typing.multi(MotionEvent.ACTION_UP, 0, listOf(pair[1]), listOf(1)))
        assertEquals("всё ", text)
    }

    @Test fun theOlderThumbCanLeaveTheGridWithoutDeletingOrSending() {
        var sends = 0
        ime.input = object : BaseInputConnection(View(ime), true) {
            override fun performEditorAction(actionCode: Int): Boolean {
                sends++
                return true
            }
        }
        typing.text = ime.input.editable!!
        ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        for (command in listOf("enter", "delete")) for (firstUp in 0..1) for (early in listOf(false, true)) {
            typing.set("keep")
            val down = typing.point(command)
            val outside = down.first to keys.height + 8f
            val b = typing.point("b")
            val ids = listOf(0, 3)
            touch(MotionEvent.ACTION_DOWN, down)
            val pair = listOf(if (early) outside else down, b)
            dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_DOWN, 1, pair, ids))
            val release = listOf(outside, b)
            dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_UP, firstUp, release, ids))
            val last = 1 - firstUp
            dispatch(keys, typing.multi(MotionEvent.ACTION_UP, 0, listOf(release[last]), listOf(ids[last])))
            assertEquals(0, sends)
            assertEquals("keepb", text)
        }
    }

    @Test fun returningFromTheEdgeBeforeReleaseKeepsContactOrder() {
        for (firstUp in 0..1) {
            typing.set("ab")
            val del = typing.point("delete")
            val c = typing.point("c")
            val pair = listOf(del, c)
            touch(MotionEvent.ACTION_DOWN, del)
            dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_DOWN, 1, pair))
            dispatch(keys, typing.multi(MotionEvent.ACTION_MOVE, 0, listOf(keys.width + 2f to del.second, c)))
            val release = listOf(keys.width - 1f to del.second, c)
            dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_UP, firstUp, release))
            val last = 1 - firstUp
            dispatch(keys, typing.multi(MotionEvent.ACTION_UP, 0, listOf(release[last]), listOf(last)))
            assertEquals("ac", text)
        }
    }

    private fun beginLayerOverlap(command: String, layer: Int): List<Pair<Float, Float>> {
        typing.set("keep")
        ime.layer = layer
        ime.shift = 0
        keys.invalidateKeys()
        val pair = listOf(typing.point(command), typing.point("layer"))
        touch(MotionEvent.ACTION_DOWN, pair[0])
        dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_DOWN, 1, pair))
        assertEquals("keep", text)
        assertEquals(if (layer == 0) 1 else layer, ime.layer)
        return pair
    }

    private fun cancelOlderThumb(pair: List<Pair<Float, Float>>) {
        val event = typing.multi(MotionEvent.ACTION_POINTER_UP, 0, pair)
        try {
            val props = Array(2) { i -> MotionEvent.PointerProperties().also { event.getPointerProperties(i, it) } }
            val coords = Array(2) { i -> MotionEvent.PointerCoords().also { event.getPointerCoords(i, it) } }
            dispatch(keys, MotionEvent.obtain(event.downTime, event.eventTime, event.action, 2, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.FLAG_CANCELED))
        } finally { event.recycle() }
        dispatch(keys, typing.multi(MotionEvent.ACTION_UP, 0, listOf(pair[1]), listOf(1)))
    }

    @Test fun changingLayersCannotConfirmACancelledSendOrDelete() {
        val sent = mutableListOf<String>()
        ime.input = object : BaseInputConnection(View(ime), true) {
            override fun performEditorAction(actionCode: Int): Boolean {
                assertEquals(EditorInfo.IME_ACTION_SEND, actionCode)
                sent.add(editable.toString())
                return true
            }
        }
        typing.text = ime.input.editable!!
        ime.editor.imeOptions = EditorInfo.IME_ACTION_SEND
        for (command in listOf("enter", "delete")) for (layer in 0..2) {
            val pair = beginLayerOverlap(command, layer)
            assertTrue(sent.isEmpty())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 40L))
            dispatch(keys, typing.multi(MotionEvent.ACTION_CANCEL, 0, pair))
            assertTrue(sent.isEmpty())
            assertEquals("keep", text)
            assertEquals(layer, ime.layer)
            cancelOlderThumb(beginLayerOverlap(command, layer))
            assertTrue(sent.isEmpty())
            assertEquals("keep", text)
            assertEquals(if (layer == 0) 1 else 0, ime.layer)
        }
        val pair = beginLayerOverlap("enter", 0)
        assertTrue(sent.isEmpty())
        dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_UP, 0, pair))
        dispatch(keys, typing.multi(MotionEvent.ACTION_UP, 0, listOf(pair[1]), listOf(1)))
        assertEquals(listOf("keep"), sent)
        assertEquals(1, ime.layer)
    }

    @Test fun realReturnOrDeleteKeepsTheNextLayerAndContactOrder() {
        for (command in listOf("enter", "delete")) for (layer in 0..2) for (firstUp in 0..1) {
            val pair = beginLayerOverlap(command, layer)
            dispatch(keys, typing.multi(MotionEvent.ACTION_POINTER_UP, firstUp, pair))
            val last = 1 - firstUp
            dispatch(keys, typing.multi(MotionEvent.ACTION_UP, 0, listOf(pair[last]), listOf(last)))
            assertEquals(if (command == "enter") "keep\n" else "kee", text)
            assertEquals(if (layer == 0) 1 else 0, ime.layer)
        }
    }

    // Robolectric can attach a visible decor without the window manager's
    // visibility update. Deliver both the shared window state and its callback
    // to the real attached tree. Views keep their own visibility and enabled flags.
    private fun windowVisibility(value: Int) {
        val decor = keys.rootView
        assertTrue(decor.isAttachedToWindow)
        val attachInfo = ReflectionHelpers.getField<Any>(decor, "mAttachInfo")
        ReflectionHelpers.setField(attachInfo, "mWindowVisibility", value)
        ReflectionHelpers.callInstanceMethod<Unit>(decor, "dispatchWindowVisibilityChanged",
            ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType!!, value))
        assertEquals(value, keys.windowVisibility)
    }

    private fun withVisibleKeys(block: () -> Unit) {
        val host = Robolectric.buildActivity(Activity::class.java).create()
        try {
            host.get().setContentView(panel)
            host.start().resume().visible().windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(34))
            layoutHeader()
            ime.lang = "ru"
            ime.shift = 0
            keys.invalidateKeys()
            assertTrue(keys.isAttachedToWindow)
            assertTrue(keys.isShown)
            assertSame(host.get().window.decorView, keys.rootView)
            if (keys.windowVisibility != View.VISIBLE) windowVisibility(View.VISIBLE)
            assertTrue(keys.isEnabled)
            block()
        } finally { host.pause().stop().destroy() }
    }

    private fun keyId(value: String) = keys.virtualIdFor(keys.hits.indexOfFirst { it.key.value == value }.also {
        assertTrue("No virtual key for $value", it >= 0)
    })
    private val provider get() = checkNotNull(keys.accessibilityNodeProvider)
    private fun actions(id: Int) = checkNotNull(provider.createAccessibilityNodeInfo(id))
        .actionList.filter { it.label != null }

    @Test fun virtualVariantsSupportBothCasesAndKeepOrdinaryFocusAndClick() = withVisibleKeys {
        val e = keyId("е")
        val soft = keyId("ь")
        assertTrue(actions(keyId("м")).isEmpty())
        assertTrue(actions(keyId("delete")).isEmpty())
        assertTrue(provider.performAction(e, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        for ((key, variant) in listOf("е" to "ё", "ь" to "ъ", "Е" to "Ё", "Ь" to "Ъ")) {
            ime.shift = if (key.first().isUpperCase()) 1 else 0
            keys.invalidateKeys()
            val id = keyId(key)
            assertEquals(if (key.lowercase() == "е") e else soft, id)
            val action = actions(id).single()
            assertTrue(action.label.toString().contains(variant))
            assertEquals(action.id, actions(id).single().id)
            assertTrue(provider.performAction(id, action.id, null))
            assertEquals(0, ime.shift)
            assertTrue(checkNotNull(provider.createAccessibilityNodeInfo(e)).isAccessibilityFocused)
        }
        assertEquals("ёъЁЪ", text)
        assertTrue(provider.performAction(e, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals("ёъЁЪе", text)
        assertTrue(provider.performAction(e, AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null))
    }

    @Test fun virtualActionsCannotBeReplayedOnOtherKeysLayoutsOrEditors() = withVisibleKeys {
        val e = keyId("е")
        val action = actions(e).single().id
        assertFalse(provider.performAction(keyId("ь"), action, null))
        assertFalse(provider.performAction(keyId("м"), action, null))
        ime.shift = 1
        keys.invalidateKeys()
        assertFalse(provider.performAction(e, action, null))
        val capital = actions(e).single().id
        ime.lang = "en"
        keys.invalidateKeys()
        assertFalse(provider.performAction(e, capital, null))
        ime.lang = "ru"
        ime.shift = 0
        keys.invalidateKeys()
        val currentE=keyId("е")
        assertNotEquals(e,currentE)
        assertNull(provider.createAccessibilityNodeInfo(e))
        assertNotEquals(action, actions(currentE).single().id)
        assertFalse(provider.performAction(e, action, null))
        assertFalse(provider.performAction(currentE, action, null))
        val current = actions(currentE).single().id
        ime.onStartInput(ime.editor, false)
        assertFalse(provider.performAction(currentE, current, null))
        assertEquals("", text)
    }

    @Test fun virtualActionsRespectVisibilityAndRetiredGrids() = withVisibleKeys {
        val e = keyId("е")
        val old = provider
        val action = actions(e).single().id
        keys.visibility = View.GONE
        assertTrue(actions(e).isEmpty())
        assertFalse(old.performAction(e, action, null))
        keys.visibility = View.VISIBLE
        assertFalse(old.performAction(e, action, null))
        val afterShowing = actions(e).single().id
        windowVisibility(View.GONE)
        assertTrue(actions(e).isEmpty())
        assertFalse(old.performAction(e, afterShowing, null))
        windowVisibility(View.VISIBLE)
        assertFalse(old.performAction(e, afterShowing, null))
        val newer = actions(e).single().id
        keys.isEnabled = false
        assertFalse(old.performAction(e, newer, null))
        keys.isEnabled = true
        panel.showKeys()
        assertFalse(old.performAction(e, newer, null))
        assertEquals("", text)
    }

    @Test fun virtualActionsMatchLongPressForAccentsAndPhoneDigits() = withVisibleKeys {
        ime.lang = "en"
        keys.invalidateKeys()
        val a = keyId("a")
        val choices = actions(a)
        assertEquals(KeyboardModel.alternatives("a").size - 1, choices.size)
        val umlaut = choices.single { it.label.toString().contains("ä") }
        assertTrue(provider.performAction(a, umlaut.id, null))
        assertEquals("ä", text)
        ime.inputLayout = InputLayout.from(InputType.TYPE_CLASS_PHONE)
        keys.invalidateKeys()
        assertTrue(actions(keyId("1")).isEmpty())
        val zero = keyId("0")
        val plus = actions(zero).single()
        assertTrue(plus.label.toString().contains("+"))
        assertTrue(provider.performAction(zero, plus.id, null))
        assertEquals("ä+", text)
        ime.inputLayout = InputLayout.from(InputType.TYPE_CLASS_NUMBER)
        keys.invalidateKeys()
        assertTrue(actions(keyId("0")).isEmpty())
        assertFalse(provider.performAction(keyId("0"), plus.id, null))
        assertEquals("ä+", text)
    }
}

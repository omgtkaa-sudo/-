package ru.omgtka.keyboard

import android.text.InputType
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class PrecisionTouchPanelTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime
    private val keys get() = ime.panel.keys
    private val text get() = typing.text.toString()
    // Fixed Galaxy geometry. The painted edges are 9 px from each split.
    private val pitch = 1080f / 11f
    private val leftSplit = 3 * pitch
    private val rightSplit = 8 * pitch
    private val ch = 2.5f * pitch
    private val be = 8.5f * pitch

    @Before fun init() {
        typing.setup()
        ime.prefs.edit().putBoolean("caps", false).putBoolean("autocorrect", false).commit()
        ime.lang = "ru"
        keys.layout(0, 0, 1080, 648)
        assertEquals(3f, keys.d, .001f)
    }

    @After fun close() = typing.teardown()

    private fun dispatch(event: MotionEvent) {
        try { keys.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private fun tap(x: Float, y: Float = 405f) {
        dispatch(typing.single(MotionEvent.ACTION_DOWN, x, y))
        dispatch(typing.single(MotionEvent.ACTION_UP, x, y))
    }

    private fun thumbs(x1: Float, x2: Float, firstUp: Int, y: Float = 405f) {
        val pair = listOf(x1 to y, x2 to y)
        val ids = listOf(1, 4)
        dispatch(typing.multi(MotionEvent.ACTION_DOWN, 0, listOf(pair[0]), listOf(ids[0])))
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_DOWN, 1, pair, ids))
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_UP, firstUp, pair, ids))
        val last = 1 - firstUp
        dispatch(typing.multi(MotionEvent.ACTION_UP, 0, listOf(pair[last]), listOf(ids[last])))
    }

    @Test fun alternatingOnTheTwoHalvesOfIIsNotEvidenceAboutEitherThumb() {
        // И spans x=499.9..580.1. Its two sides would otherwise create opposite
        // estimates and incorrectly swap both Ч/С and Ь/Б near their splits.
        repeat(8) { tap(525f); tap(555f) }
        assertEquals("и".repeat(16), text)
        typing.set("")
        thumbs(leftSplit - 2f, rightSplit + 2f, 0)
        thumbs(leftSplit - 2f, rightSplit + 2f, 1)
        assertEquals("чбчб", text)
    }

    @Test fun theSharedGapBetweenTAndYHasOneLeftToRightTransition() {
        ime.lang = "en"
        keys.invalidateKeys()
        // Outside offsets on W and O must not transpose T and Y.
        repeat(8) { thumbs(147f, 933f, it % 2, 81f) }
        typing.set("")
        for (x in listOf(532f, 538f, 539f, 541f, 542f, 548f)) tap(x, 81f)
        assertEquals("tttyyy", text)
    }

    @Test fun eachThumbCanAdaptWithoutMovingPaintedKeysOrExposingCommands() {
        repeat(8) { thumbs(ch + 15f, be - 15f, it % 2) }
        typing.set("")
        // Both touches are 2 px past the default split towards the other letter.
        thumbs(leftSplit + 2f, rightSplit - 2f, 0)
        thumbs(leftSplit + 2f, rightSplit - 2f, 1)
        assertEquals("чбчб", text)
        typing.set("")
        // Just inside the painted surfaces, including Я and Ю beside Shift/Delete.
        thumbs(pitch + 10f, 10 * pitch - 10f, 1)
        thumbs(leftSplit + 10f, rightSplit - 10f, 0)
        tap(540f, 504f)
        assertEquals("яюсь ", text)
        assertEquals(0, ime.shift)
        typing.set("")
        tap(pitch - 2f)
        tap(10 * pitch + 2f)
        tap(180f, 488f)
        tap(900f, 488f)
        assertEquals("яюяю", text)
    }

    @Test fun aMixtureOfLeftAndRightEdgeLandingsCannotMoveTheSplit() {
        repeat(8) { tap(if (it % 4 == 0) ch - 18f else ch + 18f) }
        typing.set("")
        tap(leftSplit + 2f)
        assertEquals("с", text)
    }

    @Test fun passwordsAndEditorsForbiddingLearningKeepTheDefaultGeometry() {
        val prose = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        for ((type, flags) in listOf(
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) to 0,
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) to 0,
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) to 0,
            prose to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        )) {
            ime.editor.inputType = type
            ime.editor.imeOptions = flags
            ime.onStartInput(ime.editor, false)
            ime.lang = "ru"
            keys.invalidateKeys()
            typing.set("")
            repeat(8) { tap(ch + 15f) }
            typing.set("")
            tap(leftSplit + 2f)
            assertEquals("protected type=$type flags=$flags", "с", text)
            ime.editor.inputType = prose
            ime.editor.imeOptions = 0
            ime.onStartInput(ime.editor, false)
            ime.lang = "ru"
            keys.invalidateKeys()
            typing.set("")
            tap(leftSplit + 2f)
            assertEquals("first tap after protected field", "с", text)
        }
    }
}

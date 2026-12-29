package ru.omgtka.keyboard

import android.os.SystemClock
import android.view.MotionEvent
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w360dp-h800dp-xxhdpi")
class LowerRowTouchTest {
    private val typing=KeyboardV02Test()
    private val keys get()=typing.ime.panel.keys
    private val text get()=typing.text.toString()

    // Galaxy portrait, in pixels relative to the key surface. The third row is
    // painted at y=339..471, between the second row ending at 309 and Space at 501.
    // Use fixed touch paths, independent of the hit detector and generated rects.
    private val ru="ячсмитьбю"
    private val xs=listOf(180f,290f,360f,450f,540f,630f,720f,810f,900f)

    @Before fun init() {
        typing.setup()
        typing.ime.prefs.edit().putBoolean("autocorrect",false).putBoolean("caps",false).commit()
        typing.ime.lang="ru"
        keys.layout(0,0,1080,648)
        assertEquals(3f,keys.resources.displayMetrics.density,0.01f)
    }

    @After fun close() { typing.teardown() }

    private fun send(e:MotionEvent) {
        try { keys.onTouchEvent(e) } finally { e.recycle() }
    }

    private fun touch(x:Float,y:Float,toX:Float,toY:Float,move:Boolean=true) {
        val t=SystemClock.uptimeMillis()
        send(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0))
        if(move)send(MotionEvent.obtain(t,t+24,MotionEvent.ACTION_MOVE,toX,toY,0))
        send(MotionEvent.obtain(t,t+42,MotionEvent.ACTION_UP,toX,toY,0))
    }

    @Test fun gapAboveEmojiResolvesToYa() {
        touch(180f,489f,180f,463f)
        assertEquals("я",text)
    }

    @Test fun gapAboveSpaceResolvesToEveryLetterOverIt() {
        for(i in 1..7) {
            typing.set("")
            touch(xs[i],489f,xs[i],463f)
            assertEquals("x=${xs[i]}",ru[i].toString(),text)
        }
    }

    @Test fun gapAboveReturnResolvesToYuEvenWithoutAMoveEvent() {
        touch(900f,489f,900f,463f,move=false)
        assertEquals("ю",text)
    }

    @Test fun gapUnderHomeRowResolvesToEveryLowerLetter() {
        for(i in ru.indices) {
            typing.set("")
            touch(xs[i],321f,xs[i],347f)
            assertEquals("x=${xs[i]}",ru[i].toString(),text)
        }
    }

    @Test fun gapUnderLettersCanSettleOnSpace() {
        for(i in 1..7) {
            typing.set("а")
            touch(xs[i],483f,xs[i],509f)
            assertEquals("x=${xs[i]}","а ",text)
        }
    }

    @Test fun rollingFromLetterSideOfGapCannotInvokeEmojiOrReturn() {
        touch(180f,483f,180f,509f)
        assertEquals("я",text)
        touch(900f,483f,900f,509f)
        assertEquals("яю",text)
    }

    @Test fun horizontalGapCanResolveEitherWayBetweenEveryPair() {
        for(i in 0 until ru.lastIndex) for(direction in listOf(-1,1)) {
            val split=225f+i*90f
            typing.set("")
            touch(split-direction*3f,405f,split+direction*24f,405f)
            val expected=if(direction>0)ru[i+1] else ru[i]
            assertEquals("split=$split direction=$direction",expected.toString(),text)
        }
    }

    @Test fun gapsBesideShiftAndDeleteCanSettleOnLetters() {
        typing.set("а")
        touch(132f,405f,159f,405f)
        assertEquals("ая",text)
        assertEquals(0,typing.ime.shift)
        touch(948f,405f,921f,405f)
        assertEquals("аяю",text)
    }

    @Test fun rollingTowardShiftOrDeleteCannotTurnALetterIntoACommand() {
        typing.set("а")
        touch(138f,405f,111f,405f)
        assertEquals("ая",text)
        assertEquals(0,typing.ime.shift)
        touch(942f,405f,969f,405f)
        assertEquals("аяю",text)
    }

    @Test fun paintedLettersAndSpaceKeepTheirOriginalKey() {
        for(i in ru.indices) {
            typing.set("")
            touch(xs[i],468f,xs[i],510f)
            assertEquals("letter at x=${xs[i]}",ru[i].toString(),text)
        }
        for(i in 1..7) {
            typing.set("")
            touch(xs[i],504f,xs[i],462f)
            assertEquals("space at x=${xs[i]}"," ",text)
        }
        typing.set("")
        touch(573f,405f,609f,405f)
        assertEquals("и",text)
    }

    @Test fun paintedShiftDeleteAndReturnRemainUsable() {
        typing.set("а")
        touch(123f,405f,159f,405f)
        assertEquals(1,typing.ime.shift)
        touch(540f,405f,540f,405f)
        assertEquals("аИ",text)
        touch(957f,405f,921f,405f)
        assertEquals("а",text)
        touch(900f,504f,900f,468f)
        assertEquals("а\n",text)
    }

    @Test fun repeatedLettersInTheSameGapAreNotSuppressed() {
        repeat(3) { touch(360f,489f,360f,463f) }
        assertEquals("ссс",text)
    }

    @Test fun eitherThumbCanSettleInTheGapInBothReleaseOrders() {
        for(gapFinger in 0..1) for(firstUp in 0..1) {
            typing.set("")
            val initial=listOf(360f to 405f,720f to 405f).toMutableList()
            val x=initial[gapFinger].first
            initial[gapFinger]=x to 489f
            val settled=initial.toMutableList().apply { this[gapFinger]=x to 463f }
            send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(initial[0])))
            send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,initial))
            send(typing.multi(MotionEvent.ACTION_MOVE,0,settled))
            send(typing.multi(MotionEvent.ACTION_POINTER_UP,firstUp,settled))
            val remaining=1-firstUp
            send(typing.multi(MotionEvent.ACTION_UP,0,listOf(settled[remaining]),listOf(remaining)))
            assertEquals("gapFinger=$gapFinger firstUp=$firstUp","сь",text)
        }
    }

    @Test fun englishLowerRowKeepsItsOwnSpacing() {
        typing.ime.lang="en"
        typing.ime.panel.updateKeys()
        for((i,letter) in "zxcvbnm".withIndex()) {
            val x=216f+108f*i
            typing.set("")
            touch(x,489f,x,463f)
            assertEquals("x=$x",letter.toString(),text)
        }
    }

    @Test fun shortItRollOntoSpaceCannotStartWordRecognition() {
        val t=SystemClock.uptimeMillis()
        send(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,540f,405f,0))
        send(MotionEvent.obtain(t,t+30,MotionEvent.ACTION_MOVE,601f,445f,0))
        assertFalse(keys.swiping)
        send(MotionEvent.obtain(t,t+60,MotionEvent.ACTION_MOVE,604f,505f,0))
        assertFalse(keys.swiping)
        send(MotionEvent.obtain(t,t+72,MotionEvent.ACTION_UP,604f,505f,0))
        assertEquals("и",text)
    }

    @Test fun aDeliberateGlideAcrossLettersStillStartsAndCanBeCancelled() {
        val t=SystemClock.uptimeMillis()
        send(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,540f,405f,0))
        send(MotionEvent.obtain(t,t+35,MotionEvent.ACTION_MOVE,630f,405f,0))
        send(MotionEvent.obtain(t,t+70,MotionEvent.ACTION_MOVE,720f,405f,0))
        assertTrue(keys.swiping)
        send(MotionEvent.obtain(t,t+90,MotionEvent.ACTION_CANCEL,720f,405f,0))
        assertEquals("",text)
    }
    private fun overlap(down:Pair<Float,Float>,settled:Pair<Float,Float>,
                        second:Pair<Float,Float>,end:Pair<Float,Float>,firstUp:Int) {
        val final=listOf(settled,end)
        send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(down)))
        send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(down,second)))
        send(typing.multi(MotionEvent.ACTION_MOVE,0,final))
        send(typing.multi(MotionEvent.ACTION_POINTER_UP,firstUp,final))
        send(typing.multi(MotionEvent.ACTION_UP,0,listOf(final[1-firstUp]),listOf(1-firstUp)))
    }

    @Test fun smallCommandSideSliverBelongsToTheLetterButRestOfGapIsUnchanged() {
        for((x,y,letter) in listOf(Triple(133f,405f,"я"),Triple(947f,405f,"ю"),
            Triple(180f,488f,"я"),Triple(900f,488f,"ю"))) {
            typing.set("а")
            touch(x,y,x,y)
            assertEquals("at $x / $y","а"+letter,text)
        }
        typing.set("а")
        touch(130f,405f,130f,405f)
        assertEquals(1,typing.ime.shift)
        touch(540f,405f,540f,405f)
        assertEquals("аИ",text)
        touch(950f,405f,950f,405f)
        assertEquals("а",text)
        touch(900f,491f,900f,491f)
        assertEquals("а\n",text)
        touch(540f,488f,540f,488f)
        assertEquals("а\n ",text)
    }

    @Test fun eitherEdgeCanSettleWhileAnotherThumbIsDown() {
        for(firstUp in 0..1) {
            for((x,settled,letter) in listOf(Triple(130f,159f,"я"),Triple(950f,921f,"ю"))) {
                typing.set("а")
                overlap(x to 405f,settled to 405f,540f to 405f,540f to 405f,firstUp)
                assertEquals("first up $firstUp, x=$x","а"+letter+"и",text)
            }
            typing.set("а")
            overlap(123f to 405f,159f to 405f,900f to 491f,900f to 463f,firstUp)
            assertEquals("аЮ",text)
            assertEquals(0,typing.ime.shift)
        }
    }

    @Test fun aOneShotCapitalDoesNotResetTheSecondThumbToTheCommand() {
        for(firstUp in 0..1) {
            typing.set("")
            typing.ime.key("shift")
            overlap(540f to 405f,540f to 405f,947f to 405f,947f to 405f,firstUp)
            assertEquals("Ию",text)
            assertEquals(0,typing.ime.shift)
        }
    }

    @Test fun movingFarAwayClosesTheShortAdjustmentWindow() {
        typing.set("аб")
        val t=SystemClock.uptimeMillis()
        send(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,950f,405f,0))
        send(MotionEvent.obtain(t,t+30,MotionEvent.ACTION_MOVE,750f,405f,0))
        send(MotionEvent.obtain(t,t+60,MotionEvent.ACTION_UP,921f,405f,0))
        assertEquals("а",text)
    }

    private fun holdFromGap(x:Float,y:Float,toX:Float,toY:Float) {
        val t=SystemClock.uptimeMillis()
        send(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0))
        send(MotionEvent.obtain(t,t+30,MotionEvent.ACTION_MOVE,toX,toY,0))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(
            java.time.Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout()+80L))
    }

    @Test fun holdingAfterASmallAdjustmentUsesTheFinalKey() {
        typing.set("а")
        holdFromGap(720f,489f,720f,463f)
        assertFalse(keys.track)
        assertEquals(listOf("ь","ъ"),keys.alternatives)
        send(typing.single(MotionEvent.ACTION_CANCEL,720f,463f))
        holdFromGap(540f,483f,540f,509f)
        assertTrue(keys.track)
        send(typing.single(MotionEvent.ACTION_UP,540f,509f))
        assertEquals("а",text)
        holdFromGap(950f,405f,921f,405f)
        assertFalse(keys.repeated)
        send(typing.single(MotionEvent.ACTION_UP,921f,405f))
        assertEquals("аю",text)
    }

    @Test fun stationaryLetterBoundariesStaySymmetricAndDoNotCrossDiagonally() {
        for(i in 0 until ru.lastIndex) {
            val x=225f+i*90f
            typing.set("")
            touch(x-1f,405f,x-1f,405f)
            touch(x+1f,405f,x+1f,405f)
            assertEquals(ru.substring(i,i+2),text)
        }
        typing.set("а")
        touch(947f,488f,947f,488f)
        assertEquals("а\n",text)
    }

    private fun tap(x:Float,y:Float=405f) = touch(x,y,x,y,move=false)

    private fun trainLeft() {
        repeat(8) { tap(if(it%2==0)285f else 375f,420f) }
        typing.set("")
    }

    @Test fun consistentOffsetChangesOnlyNearHalfOfLetterGapOnThatSide() {
        trainLeft()
        tap(317f) // 2 px past the default split towards С
        tap(322f) // still in the gap but beyond the 1.5 dp limit
        tap(325f) // painted С
        tap(677f) // the other thumb is unbiased
        assertEquals("чссь",text)
    }

    @Test fun verticalOffsetPreservesPaintedKeysAndSpace() {
        trainLeft()
        tap(450f,327f) // 3 px below the split between П and М
        tap(450f,340f)
        tap(450f,488f)
        assertEquals("пм ",text)
    }

    @Test fun settlingAfterAnAdaptedLandingStillWins() {
        trainLeft()
        touch(317f,405f,335f,405f)
        assertEquals("с",text)
    }

    @Test fun gapsCannotTeachTheModelAndCancelledTapsDoNotCount() {
        repeat(10) {
            touch(317f,405f,345f,405f)
            send(typing.single(MotionEvent.ACTION_DOWN,345f,405f))
            send(typing.single(MotionEvent.ACTION_CANCEL,345f,405f))
        }
        typing.set("")
        tap(313f)
        assertEquals("ч",text)
    }

    @Test fun noAdaptationInPrivateFieldsOrAcrossInputSessions() {
        trainLeft()
        typing.ime.session++
        tap(317f)
        assertEquals("с",text)
        trainLeft()
        typing.ime.privateField=true
        trainLeft()
        tap(317f)
        assertEquals("с",text)
        typing.ime.privateField=false
        tap(317f)
        assertEquals("сс",text)
    }

    @Test fun batchedMoveHonoursFirstDecisiveLanding() {
        val t=SystemClock.uptimeMillis()
        send(MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,317f,405f,0))
        val move=MotionEvent.obtain(t,t+15,MotionEvent.ACTION_MOVE,298f,405f,0)
        move.addBatch(t+28,334f,405f,1f,1f,0)
        assertEquals(1,move.historySize)
        send(move)
        send(MotionEvent.obtain(t,t+40,MotionEvent.ACTION_UP,334f,405f,0))
        assertEquals("ч",text)
    }
}

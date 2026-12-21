package ru.omgtka.keyboard

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], qualifiers="w390dp-h844dp-mdpi")
class TouchBoundaryTest {
    private val typing = KeyboardV02Test()
    private val keys get() = typing.ime.panel.keys
    @Before fun setup() = typing.setup()
    @After fun close() { typing.teardown() }

    private fun send(event:MotionEvent) {
        try { keys.onTouchEvent(event) } finally { event.recycle() }
    }

    private fun advance(ms:Long) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    private fun russian(value:String) {
        typing.set(value)
        typing.ime.lang="ru"
        typing.ime.shift=0
        typing.ime.panel.updateKeys()
    }

    private fun liftPair(points:List<Pair<Float,Float>>,firstUp:Int) {
        send(typing.multi(MotionEvent.ACTION_POINTER_UP,firstUp,points))
        val remaining=1-firstUp
        send(typing.multi(MotionEvent.ACTION_UP,0,listOf(points[remaining]),listOf(remaining)))
    }

    @Test fun chosenYoPrecedesOverlappingSpaceInBothLiftOrders() {
        for (firstUp in 0..1) {
            russian("вс")
            val e=typing.point("е")
            val yo=e.first+34f to e.second
            send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(e)))
            advance(ViewConfiguration.getLongPressTimeout()+10L)
            send(typing.multi(MotionEvent.ACTION_MOVE,0,listOf(yo)))
            assertEquals("ё",keys.alternatives[keys.altIndex])
            val pair=listOf(yo,typing.point("space"))
            send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,pair))
            assertEquals("всё",typing.text.toString())
            liftPair(pair,firstUp)
            assertEquals("всё ",typing.text.toString())
        }
    }

    @Test fun secondThumbStopsRepeatingDeleteImmediatelyInBothLiftOrders() {
        for (firstUp in 0..1) {
            russian("привет")
            val del=typing.point("delete")
            send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(del)))
            advance(450)
            assertEquals("прив",typing.text.toString())
            val pair=listOf(del,typing.point("а"))
            send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,pair))
            advance(80)
            assertEquals("прив",typing.text.toString())
            send(typing.multi(MotionEvent.ACTION_POINTER_UP,firstUp,pair))
            advance(120)
            val remaining=1-firstUp
            send(typing.multi(MotionEvent.ACTION_UP,0,listOf(pair[remaining]),listOf(remaining)))
            advance(100)
            assertEquals("прива",typing.text.toString())
        }
    }

    @Test fun overlappingSecondLetterCanBeHeldAndCancelled() {
        for (cancel in listOf(false,true)) {
            russian("в")
            val s=typing.point("с")
            val e=typing.point("е")
            val yo=e.first+34f to e.second
            send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(s)))
            send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(s,e)))
            advance(100)
            send(typing.multi(MotionEvent.ACTION_POINTER_UP,0,listOf(s,e)))
            advance(ViewConfiguration.getLongPressTimeout()-80L)
            send(typing.multi(MotionEvent.ACTION_MOVE,0,listOf(yo),listOf(1)))
            assertEquals("ё",keys.alternatives[keys.altIndex])
            val action=if(cancel)MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
            send(typing.multi(action,0,listOf(yo),listOf(1)))
            assertEquals(if(cancel)"вс" else "всё",typing.text.toString())
            assertTrue(keys.alternatives.isEmpty())
        }
    }

    @Test fun backspaceBetweenAlternatingLettersKeepsItsPlace() {
        russian("а")
        val k=typing.point("к")
        val del=typing.point("delete")
        val t=typing.point("т")
        send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(k)))
        send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(k,del)))
        send(typing.multi(MotionEvent.ACTION_POINTER_UP,0,listOf(k,del)))
        send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(del,t),listOf(1,0)))
        send(typing.multi(MotionEvent.ACTION_POINTER_UP,1,listOf(del,t),listOf(1,0)))
        send(typing.multi(MotionEvent.ACTION_UP,0,listOf(del),listOf(1)))
        assertEquals("ат",typing.text.toString())
    }

    @Test fun overlappingSpaceStaysSpaceWhenThumbLiftsOverEnter() {
        for (firstUp in 0..1) {
            typing.set("")
            val q=typing.point("q")
            val space=typing.hit("space").rect
            val down=space.right-2f to space.centerY()
            val drift=space.right+15f to space.centerY()
            send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(q)))
            send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(q,down)))
            send(typing.multi(MotionEvent.ACTION_MOVE,0,listOf(q,drift)))
            send(typing.multi(MotionEvent.ACTION_POINTER_UP,firstUp,listOf(q,drift)))
            val remaining=if(firstUp==0)drift else q
            send(typing.multi(MotionEvent.ACTION_UP,0,listOf(remaining),listOf(1-firstUp)))
            assertEquals("q ",typing.text.toString())
        }
    }

    @Test fun quickAlternationRespectsTouchOrderAndConsumesShiftOnlyOnce() {
        typing.ime.key("shift")
        val q=typing.point("Q")
        val w=typing.point("W")
        val e=typing.point("E")
        send(typing.multi(MotionEvent.ACTION_DOWN,0,listOf(q)))
        send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(q,w)))
        send(typing.multi(MotionEvent.ACTION_POINTER_UP,0,listOf(q,w)))
        send(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,listOf(w,e),listOf(1,0)))
        send(typing.multi(MotionEvent.ACTION_POINTER_UP,1,listOf(w,e),listOf(1,0)))
        send(typing.multi(MotionEvent.ACTION_UP,0,listOf(w),listOf(1)))
        assertEquals("Qwe",typing.text.toString())
    }

    @Test fun deliberateShortGlideStillActivatesSwipe() {
        val start=SystemClock.uptimeMillis()
        val from=typing.point("i")
        val to=typing.point("o")
        send(MotionEvent.obtain(start,start,MotionEvent.ACTION_DOWN,from.first,from.second,0))
        send(MotionEvent.obtain(start,start+150,MotionEvent.ACTION_MOVE,to.first,to.second,0))
        assertTrue(keys.swiping)
        send(MotionEvent.obtain(start,start+160,MotionEvent.ACTION_CANCEL,to.first,to.second,0))
        assertEquals("",typing.text.toString())
    }
}

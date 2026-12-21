package ru.omgtka.keyboard

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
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
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class RapidContactTest {
    private val typing=KeyboardV02Test()
    private val keys get()=typing.ime.panel.keys
    private val text get()=typing.text.toString()
    private var start=0L

    @Before fun init() {
        typing.setup()
        typing.ime.lang="ru"
        typing.ime.panel.updateKeys()
    }

    @After fun close() { typing.teardown() }

    private fun send(action:Int,slots:List<String>,index:Int=0,
                     ids:List<Int> = slots.indices.toList(),canceled:Boolean=false) {
        val now=SystemClock.uptimeMillis()
        if(action==MotionEvent.ACTION_DOWN)start=now
        val props=Array(slots.size){i->MotionEvent.PointerProperties().apply {
            id=ids[i];toolType=MotionEvent.TOOL_TYPE_FINGER
        }}
        val coords=Array(slots.size){i->
            val point=typing.point(slots[i])
            MotionEvent.PointerCoords().apply {
                x=point.first;y=point.second;pressure=1f;size=1f
            }
        }
        val flags=if(canceled)MotionEvent.FLAG_CANCELED else 0
        val event=MotionEvent.obtain(start,now,action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            slots.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,flags)
        try {
            assertEquals(flags,event.flags and MotionEvent.FLAG_CANCELED)
            keys.onTouchEvent(event)
        } finally { event.recycle() }
    }

    private fun rejectSecond(first:String,second:String) {
        val pair=listOf(first,second)
        send(MotionEvent.ACTION_DOWN,listOf(first))
        send(MotionEvent.ACTION_POINTER_DOWN,pair,1)
        send(MotionEvent.ACTION_POINTER_UP,pair,1,canceled=true)
        send(MotionEvent.ACTION_UP,listOf(first))
    }

    @Test fun rejectedSecondContactCannotInsertSpace() {
        rejectSecond("к","space")
        assertEquals("к",text)
    }

    @Test fun rejectedFirstContactDoesNotConsumeShiftOrCommitSpace() {
        typing.ime.key("shift")
        val pair=listOf("А","Б")
        send(MotionEvent.ACTION_DOWN,listOf("А"))
        send(MotionEvent.ACTION_POINTER_DOWN,pair,1)
        send(MotionEvent.ACTION_POINTER_UP,listOf("space","space"),canceled=true)
        send(MotionEvent.ACTION_UP,listOf("space"),ids=listOf(1))
        assertEquals("Б",text)
        assertEquals(0,typing.ime.shift)
        send(MotionEvent.ACTION_DOWN,listOf("space"))
        send(MotionEvent.ACTION_POINTER_DOWN,listOf("space","в"),1)
        send(MotionEvent.ACTION_POINTER_UP,listOf("space","в"),canceled=true)
        send(MotionEvent.ACTION_UP,listOf("в"),ids=listOf(1))
        assertEquals("Бв",text)
    }

    @Test fun intentionalOneShotShiftIsConsumedByOnlyTheFirstContact() {
        for (firstUp in 0..1) {
            typing.set("")
            typing.ime.key("shift")
            send(MotionEvent.ACTION_DOWN,listOf("А"))
            send(MotionEvent.ACTION_POINTER_DOWN,listOf("А","Б"),1)
            send(MotionEvent.ACTION_POINTER_UP,listOf("space","space"),firstUp)
            send(MotionEvent.ACTION_UP,listOf("space"),ids=listOf(1-firstUp))
            assertEquals("Аб",text)
            assertEquals(0,typing.ime.shift)
        }
    }

    @Test fun rejectedSecondContactCannotInsertOrEraseALetter() {
        rejectSecond("к","а")
        assertEquals("к",text)
        rejectSecond("о","delete")
        assertEquals("ко",text)
    }

    @Test fun rejectedShiftPartnerDoesNotTypeAnUppercaseCharacter() {
        rejectSecond("shift","д")
        assertEquals("",text)
        assertEquals(0,typing.ime.shift)
    }

    @Test fun rejectedLongPressCannotCommitItsVariantOrLeaveThePopupOpen() {
        val pair=listOf("в","е")
        send(MotionEvent.ACTION_DOWN,listOf("в"))
        send(MotionEvent.ACTION_POINTER_DOWN,pair,1)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout()+10L))
        val moved=listOf("в","н")
        send(MotionEvent.ACTION_MOVE,moved)
        assertEquals("ё",keys.alternatives[keys.altIndex])
        send(MotionEvent.ACTION_POINTER_UP,moved,1,canceled=true)
        assertTrue(keys.alternatives.isEmpty())
        send(MotionEvent.ACTION_UP,listOf("в"))
        assertEquals("в",text)
    }

    @Test fun heldNumberModifierDoesNotInsertAnotherSymbolOnDrift() {
        for (firstUp in 0..1) {
            typing.set("")
            send(MotionEvent.ACTION_DOWN,listOf("layer"))
            send(MotionEvent.ACTION_POINTER_DOWN,listOf("layer","?"),1)
            val moved=listOf(".","?")
            send(MotionEvent.ACTION_MOVE,moved)
            send(MotionEvent.ACTION_POINTER_UP,moved,firstUp)
            val remaining=1-firstUp
            // The first finger's release can restore the letter layout.
            val last=if(firstUp==0)"space" else "."
            send(MotionEvent.ACTION_UP,listOf(last),ids=listOf(remaining))
            assertEquals("?",text)
            assertEquals(0,typing.ime.layer)
        }
    }

    @Test fun realRepeatStillWorksWithEitherFingerLiftingFirst() {
        for (firstUp in 0..1) {
            typing.set("")
            val pair=listOf("с","с")
            send(MotionEvent.ACTION_DOWN,listOf("с"))
            send(MotionEvent.ACTION_POINTER_DOWN,pair,1)
            send(MotionEvent.ACTION_POINTER_UP,pair,firstUp)
            send(MotionEvent.ACTION_UP,listOf("с"),ids=listOf(1-firstUp))
            assertEquals("сс",text)
        }
    }

    @Test fun wholeGestureCancellationLeavesNoQueuedLetterOrTimer() {
        send(MotionEvent.ACTION_DOWN,listOf("м"))
        send(MotionEvent.ACTION_POINTER_DOWN,listOf("м","delete"),1)
        send(MotionEvent.ACTION_CANCEL,listOf("м","delete"))
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals("",text)
        assertFalse(keys.repeated)
        send(MotionEvent.ACTION_DOWN,listOf("ю"))
        send(MotionEvent.ACTION_UP,listOf("ю"))
        assertEquals("ю",text)
    }

    @Test fun thirdContactResolvesTapsInTheirOriginalOrder() {
        send(MotionEvent.ACTION_DOWN,listOf("м"))
        send(MotionEvent.ACTION_POINTER_DOWN,listOf("м","и"),1)
        send(MotionEvent.ACTION_POINTER_DOWN,listOf("м","и","р"),2)
        send(MotionEvent.ACTION_POINTER_UP,listOf("м","и","р"),1)
        send(MotionEvent.ACTION_POINTER_UP,listOf("м","р"),1,ids=listOf(0,2))
        send(MotionEvent.ACTION_UP,listOf("м"))
        assertEquals("мир",text)
    }

    @Test fun letterBeforeDeleteOrEnterIsAppliedFirst() {
        for (command in listOf("delete","enter")) for (firstUp in 0..1) {
            typing.set("м")
            typing.ime.shift=0
            typing.ime.panel.updateKeys()
            val pair=listOf("и",command)
            send(MotionEvent.ACTION_DOWN,listOf("и"))
            send(MotionEvent.ACTION_POINTER_DOWN,pair,1)
            send(MotionEvent.ACTION_POINTER_UP,pair,firstUp)
            send(MotionEvent.ACTION_UP,listOf("space"),ids=listOf(1-firstUp))
            assertEquals(if(command=="delete")"м" else "ми\n",text)
        }
    }

    @Test fun secondHeldLetterOpensLowercaseVariantsAfterInitialCapital() {
        typing.ime.key("shift")
        send(MotionEvent.ACTION_DOWN,listOf("В"))
        send(MotionEvent.ACTION_POINTER_DOWN,listOf("В","Е"),1)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout()+10L))
        val moved=listOf("в","н")
        send(MotionEvent.ACTION_MOVE,moved)
        assertEquals("ё",keys.alternatives[keys.altIndex])
        send(MotionEvent.ACTION_POINTER_UP,moved,1)
        send(MotionEvent.ACTION_UP,listOf("в"))
        assertEquals("Вё",text)
    }
}

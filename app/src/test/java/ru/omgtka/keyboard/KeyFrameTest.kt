package ru.omgtka.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class KeyFrameTest {
    private val typing=KeyboardV02Test()
    private val keys get()=typing.ime.panel.keys
    @Before fun init()=typing.setup()
    @After fun close(){typing.teardown()}

    private fun send(action:Int,point:Pair<Float,Float>){
        dispatch(typing.single(action,point.first,point.second))
    }

    private fun dispatch(event:MotionEvent){
        try{keys.onTouchEvent(event)}finally{event.recycle()}
    }

    private fun overlap(command:String,second:String):List<Pair<Float,Float>>{
        val pair=listOf(typing.point(command),typing.point(second))
        send(MotionEvent.ACTION_DOWN,pair.first())
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,pair))
        return pair
    }

    private fun rejectFirst(pair:List<Pair<Float,Float>>){
        val original=typing.multi(MotionEvent.ACTION_POINTER_UP,0,pair)
        try{
            val props=Array(2){i->MotionEvent.PointerProperties().also{original.getPointerProperties(i,it)}}
            val coords=Array(2){i->MotionEvent.PointerCoords().also{original.getPointerCoords(i,it)}}
            dispatch(MotionEvent.obtain(original.downTime,original.eventTime,original.action,2,props,coords,
                0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,MotionEvent.FLAG_CANCELED))
        }finally{original.recycle()}
        dispatch(typing.multi(MotionEvent.ACTION_UP,0,listOf(pair[1]),listOf(1)))
    }

    private class CountingPaint(original:Paint):Paint(original) {
        var measures=0
        var ascents=0
        var descents=0
        override fun measureText(text:String):Float { measures++;return super.measureText(text) }
        override fun ascent():Float { ascents++;return super.ascent() }
        override fun descent():Float { descents++;return super.descent() }
    }

    @Test fun labelMetricsAreReusedAcrossFramesAndRefreshedWithTheLayout(){
        val paint=CountingPaint(keys.paint)
        ReflectionHelpers.setField(keys,"paint",paint)
        val bitmap=Bitmap.createBitmap(390,216,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        fun frame(newLabels:Int){
            val before=paint.measures
            keys.draw(canvas)
            assertEquals(newLabels,paint.measures-before)
            assertEquals(paint.measures,paint.ascents)
            assertEquals(paint.measures,paint.descents)
        }
        try{
            frame(28) // QWERTY, 123, Space. Arrows are paths, not text.
            repeat(12){frame(0)}
            typing.ime.lang="ru";keys.invalidateKeys()
            frame(33)
            send(MotionEvent.ACTION_DOWN,typing.point("ж"))
            repeat(12){frame(0)}
            send(MotionEvent.ACTION_UP,typing.point("ж"))
            frame(0)
            typing.ime.prefs.edit().putString("theme","dark").commit()
            frame(0)
            keys.layout(0,0,320,180)
            frame(33)
            typing.ime.editor.imeOptions=EditorInfo.IME_ACTION_SEARCH
            keys.invalidateKeys()
            assertEquals("Поиск",typing.hit("enter").key.label)
            frame(34)
            typing.ime.editor.imeOptions=EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION
            keys.invalidateKeys()
            frame(33)
            frame(0)
            typing.ime.editor.imeOptions=EditorInfo.IME_ACTION_SEARCH
            keys.invalidateKeys()
            frame(34)
            typing.ime.key("shift")
            frame(34)
            assertEquals("Й",keys.hits.first().key.label)
            typing.ime.key("layer")
            frame(29) // 25 symbols, #+=, АБВ, Пробел, Поиск
            repeat(12){frame(0)}
        }finally{bitmap.recycle()}
    }

    @Test fun noEnterActionShowsReturnAndInsertsANewlineInsteadOfSending(){
        val editor=typing.ime.editor
        editor.imeOptions=EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        assertEquals("Отпр.",typing.hit("enter").key.label)
        editor.imeOptions=EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        keys.invalidateKeys()
        assertEquals("↵",typing.hit("enter").key.label)
        typing.set("hello")
        val enter=typing.point("enter")
        send(MotionEvent.ACTION_DOWN,enter)
        send(MotionEvent.ACTION_UP,enter)
        assertEquals("hello\n",typing.text.toString())
        editor.imeOptions=EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        assertEquals("Отпр.",typing.hit("enter").key.label)
    }

    @Test fun smallMovementsDoNotRedrawOrCancelTheLongPress(){
        val e=typing.point("e")
        val shadow=shadowOf(keys)
        send(MotionEvent.ACTION_DOWN,e)
        shadow.clearWasInvalidated()
        repeat(32){send(MotionEvent.ACTION_MOVE,e.first+it%4 to e.second-it%3)}
        assertFalse(shadow.wasInvalidated())
        assertEquals("e",keys.pressed?.key?.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout()+1L))
        assertTrue(keys.alternatives.size>1)
        send(MotionEvent.ACTION_CANCEL,e)
        assertNull(keys.pressed)
        assertTrue(keys.alternatives.isEmpty())
        assertEquals("",typing.text.toString())
    }

    @Test fun shiftSlideCanReturnToShiftWithoutTypingTheLastPreview(){
        for(withMove in listOf(false,true)){
            val shift=typing.point("shift")
            send(MotionEvent.ACTION_DOWN,shift)
            val shadow=shadowOf(keys)
            shadow.clearWasInvalidated()
            send(MotionEvent.ACTION_MOVE,typing.point("v"))
            assertTrue(shadow.wasInvalidated())
            assertEquals("v",keys.pressed?.key?.value)
            if(withMove){
                send(MotionEvent.ACTION_MOVE,shift)
                assertNull(keys.pressed)
            }
            send(MotionEvent.ACTION_UP,shift)
            assertEquals("",typing.text.toString())
            assertEquals(0,typing.ime.shift)
        }
        send(MotionEvent.ACTION_DOWN,typing.point("shift"))
        send(MotionEvent.ACTION_MOVE,typing.point("v"))
        send(MotionEvent.ACTION_UP,typing.point("b"))
        assertEquals("B",typing.text.toString())
    }

    @Test fun symbolSlideTracksTheReturnAndCancellationResetsIt(){
        typing.ime.key("layer")
        for(withMove in listOf(false,true)){
            val original=typing.point("1")
            send(MotionEvent.ACTION_DOWN,original)
            send(MotionEvent.ACTION_MOVE,typing.point("2"))
            assertEquals("2",keys.pressed?.key?.value)
            if(withMove){
                send(MotionEvent.ACTION_MOVE,original)
                assertEquals("1",keys.pressed?.key?.value)
            }
            send(MotionEvent.ACTION_UP,original)
        }
        assertEquals("11",typing.text.toString())
        send(MotionEvent.ACTION_DOWN,typing.point("1"))
        send(MotionEvent.ACTION_MOVE,typing.point("3"))
        send(MotionEvent.ACTION_CANCEL,typing.point("3"))
        typing.ime.key("layer")
        send(MotionEvent.ACTION_DOWN,typing.point("a"))
        send(MotionEvent.ACTION_UP,typing.point("s"))
        assertEquals("11a",typing.text.toString())
    }

    @Test fun switchingLanguageInTheSameEditorDropsOldContactAndDeleteTimer(){
        val old=typing.point("q")
        send(MotionEvent.ACTION_DOWN,old)
        typing.ime.key("language")
        assertNull(keys.pressed)
        send(MotionEvent.ACTION_UP,old)
        assertEquals("",typing.text.toString())
        typing.set("12345")
        val del=typing.point("delete")
        send(MotionEvent.ACTION_DOWN,del)
        typing.ime.key("language")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(750))
        send(MotionEvent.ACTION_UP,del)
        assertEquals("12345",typing.text.toString())
        assertFalse(keys.repeated)
    }

    @Test fun geometryChangeStopsPendingTouchesAndRestoresMomentaryNumbers(){
        val layer=typing.point("layer")
        send(MotionEvent.ACTION_DOWN,layer)
        assertEquals(1,typing.ime.layer)
        send(MotionEvent.ACTION_MOVE,typing.point("2"))
        keys.layout(0,0,320,180)
        assertNull(keys.pressed)
        assertEquals(0,typing.ime.layer)
        send(MotionEvent.ACTION_UP,layer)
        assertEquals("",typing.text.toString())
        val q=typing.point("q")
        send(MotionEvent.ACTION_DOWN,q)
        send(MotionEvent.ACTION_UP,q)
        assertEquals("q",typing.text.toString())
    }

    @Test fun rebuildStopsAlreadyRepeatingDeleteOnTheRetiredGrid(){
        typing.set("abcdef")
        val original=keys
        send(MotionEvent.ACTION_DOWN,typing.point("delete"))
        val loop=shadowOf(Looper.getMainLooper())
        loop.idleFor(Duration.ofMillis(400))
        assertEquals("abcde",typing.text.toString())
        typing.ime.panel.showKeys()
        assertNotSame(original,keys)
        assertNull(original.pressed)
        loop.idleFor(Duration.ofMillis(800))
        assertEquals("abcde",typing.text.toString())
        assertFalse(original.repeated)
    }

    @Test fun hidingEmojiSearchStopsItsLongPressAndPopup(){
        val panel=typing.ime.panel
        panel.showEmoji()
        val content=panel.getChildAt(0) as ViewGroup
        val header=content.getChildAt(0) as ViewGroup
        val toggle=header.getChildAt(1)
        toggle.performClick()
        val search=content.getChildAt(content.childCount-1) as KeysView
        search.layout(0,0,390,196)
        val key=search.hits.first{it.key.value=="e"}.rect
        val event=typing.single(MotionEvent.ACTION_DOWN,key.centerX(),key.centerY())
        try{search.onTouchEvent(event)}finally{event.recycle()}
        assertNotNull(search.pressed)
        toggle.performClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout()+1L))
        assertNull(search.pressed)
        assertTrue(search.alternatives.isEmpty())
        assertEquals("",typing.text.toString())
    }

    @Test fun rejectedFirstContactCannotSendOrDeleteBeforeTheSecondLetter(){
        val ime=typing.ime
        val sent=mutableListOf<String>()
        ime.input=object:BaseInputConnection(View(ime),true){
            override fun performEditorAction(actionCode:Int):Boolean{
                assertEquals(EditorInfo.IME_ACTION_SEND,actionCode)
                sent.add(editable.toString())
                return true
            }
        }
        typing.text=ime.input.editable!!
        ime.editor.imeOptions=EditorInfo.IME_ACTION_SEND
        keys.invalidateKeys()
        for(command in listOf("enter","delete")){
            typing.set("keep")
            val pair=overlap(command,"x")
            assertTrue(sent.isEmpty())
            assertEquals("keep",typing.text.toString())
            rejectFirst(pair)
            assertTrue(sent.isEmpty())
            assertEquals("keepx",typing.text.toString())
        }
        val pair=overlap("enter","b")
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_UP,1,pair))
        send(MotionEvent.ACTION_UP,pair[0])
        assertEquals(listOf("keepx"),sent)
        assertEquals("keepxb",typing.text.toString())
    }

    @Test fun confirmedOrCancelledCommandsRespectContactOrder(){
        typing.ime.prefs.edit().putBoolean("caps",true).commit()
        for(command in listOf("enter","delete"))for(firstUp in 0..1){
            typing.ime.shift=0
            keys.invalidateKeys()
            typing.set("az")
            val cancelled=overlap(command,"b")
            dispatch(typing.multi(MotionEvent.ACTION_CANCEL,0,cancelled))
            assertEquals("az",typing.text.toString())
            val pair=overlap(command,"b")
            dispatch(typing.multi(MotionEvent.ACTION_POINTER_UP,firstUp,pair))
            val last=1-firstUp
            dispatch(typing.multi(MotionEvent.ACTION_UP,0,listOf(pair[last]),listOf(last)))
            assertEquals(if(command=="delete")"ab" else "az\nB",typing.text.toString())
        }
    }

    @Test fun openingEmojiDuringOverlapCannotArmAnInvisibleDelete(){
        typing.set("keep")
        val original=keys
        val pair=overlap("emoji","delete")
        assertEquals(1,typing.ime.panel.childCount)
        assertNull(original.pressed)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        assertFalse(original.repeated)
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_UP,0,pair))
        dispatch(typing.multi(MotionEvent.ACTION_UP,0,listOf(pair[1]),listOf(1)))
        assertEquals("keep",typing.text.toString())
    }

    @Test fun rejectedDeleteOnTheNumbersLayerLeavesTheDigitsIntact(){
        typing.ime.key("layer")
        typing.set("123")
        rejectFirst(overlap("delete","4"))
        assertEquals("1234",typing.text.toString())
        val pair=overlap("delete","5")
        dispatch(typing.multi(MotionEvent.ACTION_CANCEL,0,pair))
        assertEquals("1234",typing.text.toString())
        assertEquals(1,typing.ime.layer)
    }

    @Test fun secondFingerAfterFieldChangeNeedsAFreshDown(){
        val pair=listOf(typing.point("q"),typing.point("delete"))
        send(MotionEvent.ACTION_DOWN,pair[0])
        typing.ime.onStartInput(typing.ime.editor,false)
        typing.set("keep")
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_DOWN,1,pair))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        dispatch(typing.multi(MotionEvent.ACTION_POINTER_UP,1,pair))
        send(MotionEvent.ACTION_UP,pair[0])
        assertEquals("keep",typing.text.toString())
        send(MotionEvent.ACTION_DOWN,pair[1])
        send(MotionEvent.ACTION_UP,pair[1])
        assertEquals("kee",typing.text.toString())
    }
}

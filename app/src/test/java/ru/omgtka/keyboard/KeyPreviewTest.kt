package ru.omgtka.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyPreviewTest {
    private lateinit var ime:KeyboardUnitTest.FakeIme
    private lateinit var ctl:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
    private val panel get()=ime.panel
    private val keys get()=panel.keys
    private val output get()=File(System.getProperty("keyboard.previewDir")!!).apply{mkdirs()}
    @Before fun init(){
        ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create()
        ime=ctl.get()
        ime.prefs.edit().clear().putBoolean("haptic",false).commit()
        ime.input=BaseInputConnection(View(ime),true)
        ime.onCreateInputView()
    }
    @After fun close(){ctl.destroy()}
    private fun setup(theme:String,lang:String,hand:String,w:Int){
        ime.prefs.edit().putString("theme",theme).putString("hand",hand).commit()
        ime.lang=lang;ime.shift=1
        panel.showKeys()
        panel.setCandidates(listOf("Да","Хорошо","Спасибо"),original=false)
        panel.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.AT_MOST))
        panel.layout(0,0,w,panel.measuredHeight)
        keys.build()
    }
    private fun shot(name:String?=null):Bitmap {
        val b=Bitmap.createBitmap(panel.width,panel.height,Bitmap.Config.ARGB_8888)
        panel.draw(Canvas(b))
        if(name!=null)File(output,"$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}
        return b
    }
    private fun event(action:Int,h:KeysView.Hit){
        val now=SystemClock.uptimeMillis()
        val e=MotionEvent.obtain(now,now,action,h.rect.centerX(),h.rect.centerY(),0)
        try{keys.onTouchEvent(e)}finally{e.recycle()}
    }
    private fun headerDelta(a:Bitmap,b:Bitmap):Int{
        val r=Rect(0,0,keys.width,keys.height)
        panel.offsetDescendantRectToMyCoords(keys,r)
        return (0 until r.top).sumOf{y->(r.left until r.right).count{x->a.getPixel(x,y)!=b.getPixel(x,y)}}
    }
    @Test fun firstRowLiftsAboveTheKeyAndClearsOnCancel(){
        for(theme in listOf("dark","light"))for(lang in listOf("ru","en"))for(hand in listOf("center","left","right")){
            setup(theme,lang,hand,if(hand=="center")390 else 320)
            val base=shot()
            val row=keys.hits.filter{it.rect.top==keys.hits.first().rect.top}
            for(i in listOf(0,row.size/2,row.lastIndex)){
                val h=row[i]
                event(MotionEvent.ACTION_DOWN,h)
                val name="lift-$theme-$lang-$hand-$i"
                val down=shot(name)
                assertTrue(name,headerDelta(base,down)>1450)
                event(MotionEvent.ACTION_CANCEL,h)
                assertEquals(name,0,headerDelta(base,shot()))
            }
        }
    }
    @Test fun disabledAndPrivateHaveNoBubble(){
        setup("dark","ru","center",390)
        val h=keys.hits.first()
        for(privateMode in listOf(true,false)){
            ime.privateField=privateMode
            ime.prefs.edit().putBoolean("popup",privateMode).commit()
            val base=shot()
            event(MotionEvent.ACTION_DOWN,h)
            assertEquals(0,headerDelta(base,shot()))
            event(MotionEvent.ACTION_CANCEL,h)
        }
    }
    @Test fun alternativesLiftButLowerRowLeavesHeaderAlone(){
        setup("dark","ru","right",320)
        val base=shot()
        keys.pressed=keys.hits.first{it.key.value=="Е"}
        keys.alternatives=listOf("Ё","Е")
        assertTrue(headerDelta(base,shot("lift-hold"))>1750)
        keys.cancel()
        keys.pressed=keys.hits.first{it.key.value=="Т"}
        assertEquals(0,headerDelta(base,shot("lift-third")))
    }
}

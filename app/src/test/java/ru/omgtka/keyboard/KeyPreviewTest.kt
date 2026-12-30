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
            View.MeasureSpec.makeMeasureSpec((800*panel.density).toInt(),View.MeasureSpec.AT_MOST))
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
                assertTrue(name,headerDelta(base,down)>850)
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
        keys.alternatives=KeyboardModel.alternatives("Е")
        assertTrue(headerDelta(base,shot("lift-hold"))>1750)
        keys.cancel()
        keys.pressed=keys.hits.first{it.key.value=="Т"}
        assertEquals(0,headerDelta(base,shot("lift-third")))
    }

    @Test @Config(qualifiers="w360dp-h780dp-xxhdpi")
    fun suggestedWordsAndLanguageMarkAtPhoneDensity(){
        for(theme in listOf("light","dark"))for(language in listOf("ru","en")){
            setup(theme,language,"center",1080)
            ime.shift=0
            keys.build()
            val russian=language=="ru"
            val parts=if(russian)listOf("Как","у","тебя")else listOf("How","are","you")
            val picks=LexiconCache.get(ime).nextWords(parts.joinToString(" ",postfix=" "),language)
            assertEquals(3,picks.size)
            panel.setCandidates(picks,original=false)
            fun render(name:String){
                panel.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST))
                panel.layout(0,0,1080,panel.measuredHeight)
                val image=shot("$name-$language-$theme")
                val r=keys.hits.single{it.key.value==KeyboardModel.SPACE}.rect
                val b=Rect()
                keys.getDrawingRect(b)
                panel.offsetDescendantRectToMyCoords(keys,b)
                val middle=image.getPixel(b.left+r.centerX().toInt(),b.top+r.centerY().toInt())
                var ink=0
                for(y in 1..50)for(x in 8..95){
                    val p=image.getPixel(b.left+r.right.toInt()-x,b.top+r.bottom.toInt()-y)
                    if(kotlin.math.abs(android.graphics.Color.red(p)-android.graphics.Color.red(middle))>80)ink++
                }
                assertTrue("Missing language label",ink>60)
                assertEquals(1080,image.width)
                assertEquals(906,image.height)
                image.recycle()
            }
            render("conversation")
            val typo=if(russian)"Пожалуста"else "keyblsrd"
            val dictionary=LexiconCache.get(ime)
            val correct=checkNotNull(dictionary.correction(typo,language))
            assertEquals(if(russian)"Пожалуйста" else "keyboard",correct)
            // Capitalized two-error tokens can be names. Never advertise
            // an automatic correction for them in balanced mode.
            if(!russian)assertNull(dictionary.correction("Keyblsrd",language))
            panel.setCandidates(listOf(typo,correct),misspelled=true,automatic=correct,canSave=true)
            render("correction")
        }
    }

    @Test @Config(qualifiers="w360dp-h780dp-xxhdpi")
    fun inkIsCenteredOnEveryKeyAtPhoneDensity(){
        for(lang in listOf("ru","en"))for(shift in 0..1){
            setup("dark",lang,"center",1080)
            assertEquals(3f,panel.density,.01f)
            panel.forgetCandidates()
            ime.shift=shift;keys.build()
            val top=keys.hits.first().rect.top
            for(h in keys.hits.filter{it.rect.top==top}){
                event(MotionEvent.ACTION_DOWN,h)
                val label=h.key.label
                val name=if(label in listOf("й","н","х","Щ","W"))"phone-$lang-${keys.hits.indexOf(h)}-$shift" else null
                val down=shot(name)
                val ink=Rect()
                for(y in 0 until 126)for(x in 0 until down.width){
                    val pixel=down.getPixel(x,y)
                    // The outlined edge crosses the transparent rounded panel corners.
                    if(android.graphics.Color.alpha(pixel)>245 &&
                        android.graphics.Color.red(pixel)>218 && android.graphics.Color.green(pixel)>218)
                        ink.union(x,y,x+1,y+1)
                }
                assertTrue("$label $ink",ink.height()>26 && ink.top>0 && ink.bottom<126)
                assertEquals("$label $ink",h.rect.centerX(),ink.exactCenterX(),4f)
                assertEquals("$label $ink",69f,ink.exactCenterY(),4f)
                val rect=Rect(0,0,keys.width,keys.height)
                panel.offsetDescendantRectToMyCoords(keys,rect)
                val box=keys.previewBox(rect)!!
                assertTrue(box.bottom<=top-6f && box.left>0 && box.right<keys.width)
                event(MotionEvent.ACTION_CANCEL,h)
                down.recycle()
            }
        }
    }

    @Test fun previewLeavesNoFragmentsOfTheCoveredSuggestion(){
        setup("dark","ru","center",390)
        val h=keys.hits.first{it.key.value=="Н"}
        val base=shot()
        event(MotionEvent.ACTION_DOWN,h)
        val shown=shot("centered")
        event(MotionEvent.ACTION_CANCEL,h)
        assertEquals(0,headerDelta(base,shot()))
        panel.forgetCandidates()
        event(MotionEvent.ACTION_DOWN,h)
        val plain=shot()
        for(y in 0 until 42)for(x in 132..257)assertEquals(plain.getPixel(x,y),shown.getPixel(x,y))
        for(y in 0 until 42)for(x in 0..125)assertEquals(base.getPixel(x,y),shown.getPixel(x,y))
    }

    @Test fun longMenuKeepsTheOriginalWhenMovingAtTheAnchor(){
        for(hand in listOf("center","left","right")){
            setup("light","en",hand,320)
            val h=keys.hits.first{it.key.value=="O"}
            event(MotionEvent.ACTION_DOWN,h)
            keys.alternatives=KeyboardModel.alternatives(h.key.value)
            event(MotionEvent.ACTION_MOVE,h)
            assertEquals("O",keys.alternatives[keys.altIndex])
            if(hand=="center")shot("hold-right")
            event(MotionEvent.ACTION_CANCEL,h)
        }
    }
}

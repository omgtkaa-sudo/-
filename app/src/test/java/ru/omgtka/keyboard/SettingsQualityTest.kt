package ru.omgtka.keyboard

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w320dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsQualityTest {
    private lateinit var controller:ActivityController<SetupActivity>
    private val activity get()=controller.get()
    private val prefs get()=activity.prefs
    @Before fun init(){
        RuntimeEnvironment.getApplication().getSharedPreferences("keyboard",0).edit().clear().commit()
        controller=Robolectric.buildActivity(SetupActivity::class.java).setup()
    }
    @After fun close(){
        controller.pause().stop().destroy()
    }
    private fun views(view:View):List<View> = listOf(view)+if(view is ViewGroup)
        (0 until view.childCount).flatMap{views(view.getChildAt(it))} else emptyList()
    private fun row(name:String)=views(activity.box).first{it.contentDescription==name}
    private fun labels(root:View)=views(root).filterIsInstance<TextView>()
    private fun editor(root:View)=views(root).filterIsInstance<EditText>().single()

    @Test fun themedLauncherKeepsTheKeysAndSpacebarCutOut(){
        val icon=activity.getDrawable(R.mipmap.launcher) as AdaptiveIconDrawable
        val glyph=checkNotNull(icon.monochrome)
        val pixels=Bitmap.createBitmap(432,432,Bitmap.Config.ARGB_8888)
        glyph.setBounds(0,0,pixels.width,pixels.height)
        glyph.draw(Canvas(pixels))
        fun alpha(x:Float,y:Float)=Color.alpha(pixels.getPixel(
            (216+(x-54)*2.8f).toInt(),(216+(y-54)*2.8f).toInt()))
        assertEquals(0,alpha(54f,12f))
        assertEquals(255,alpha(54f,54f))
        for(i in 0..4)assertEquals(0,alpha(27f+13.5f*i,41f))
        for(i in 0..3)assertEquals(0,alpha(33.75f+13.5f*i,54f))
        for(x in 38..70)assertEquals(0,alpha(x.toFloat(),67f))
    }

    @Test fun changingT9AdviceDoesNotClearTheSampleOrRebuildTheScreen(){
        val sample=editor(activity.box)
        sample.setText("Тест")
        sample.setSelection(2)
        assertTrue(sample.hint.contains("пробел"))
        row("Автозамена").performClick()
        assertFalse(sample.hint.contains("пробел"))
        assertTrue(sample.hint.contains("выберите «Привет»"))
        assertTrue(labels(activity.box).any{it.text.startsWith("Автозамена выключена.")})
        row("Проверка орфографии").performClick()
        assertTrue(sample.hint.contains("выберите слово"))
        row("Подсказки слов").performClick()
        assertFalse(sample.hint.contains("выберите"))
        assertTrue(labels(activity.box).any{it.text.contains("проверка орфографии выключены")})
        row("Автозамена").performClick()
        assertTrue(sample.hint.contains("пробел"))
        assertFalse(labels(activity.box).any{it.text.contains("вариант слева")})
        assertSame(sample,editor(activity.box))
        assertEquals("Тест",sample.text.toString())
        assertEquals(2,sample.selectionStart)
        assertEquals(2,sample.selectionEnd)
    }

    @Test fun trialEditorFollowsTheLanguageAndAutocorrectionPreferences(){
        prefs.edit().putString("language","en").putBoolean("autocorrect",false).commit()
        activity.render()
        assertTrue(editor(activity.box).hint.contains("Thsi"))
        val trial=Robolectric.buildActivity(TestActivity::class.java).setup()
        try{
            val texts=labels(trial.get().window.decorView).map{it.text.toString()}
            assertTrue(texts.any{it.contains("Thsi") && it.contains("This")})
            assertFalse(texts.any{it.contains("пробел")})
            val note=trial.get().findViewById<EditText>(100)
            note.setText("Hello");note.setSelection(3)
            prefs.edit().putString("language","ru").commit()
            assertTrue(labels(trial.get().window.decorView).any{it.text.contains("Превет")})
            assertTrue(editor(activity.box).hint.contains("Превет"))
            assertEquals("Hello",note.text.toString())
            assertEquals(3,note.selectionStart)
        }finally{trial.pause().stop().destroy()}
    }

    private fun editShortcuts():Dialog{
        activity.editReplacements()
        return checkNotNull(ShadowDialog.getLatestDialog())
    }
    private fun save(dialog:Dialog){
        labels(dialog.window!!.decorView).single{it.text=="Сохранить"}.performClick()
    }
    @Test fun incompleteOrRepeatedShortcutKeepsTheOriginalAndSelectsTheProblemLine(){
        val original=JSONObject().put("спс","Спасибо!").toString()
        prefs.edit().putString("replacements",original).commit()
        val dialog=editShortcuts()
        try{
            val input=editor(dialog.window!!.decorView)
            for(bad in listOf("нет разделителя","=текст","абв=  ","  спс =другая замена","два слова=текст")){
                input.setText("спс=Спасибо!\n\n$bad\nдд=Добрый день")
                save(dialog)
                assertTrue(bad,dialog.isShowing)
                assertEquals(original,prefs.getString("replacements",null))
                assertTrue(input.error.toString().startsWith("Строка 3."))
                assertEquals(bad,input.text.substring(input.selectionStart,input.selectionEnd))
            }
        }finally{dialog.dismiss()}
    }
    @Test fun shortcutValuesSurviveSavingReopeningAndCancelling(){
        val dialog=editShortcuts()
        val input=editor(dialog.window!!.decorView)
        assertFalse(input.isSaveEnabled)
        input.setText("ф=2+2=4\n\nurl=https://example.test/?x=1&y=2\nм=  Мой пример 🎉  ")
        save(dialog)
        assertFalse(dialog.isShowing)
        val encoded=prefs.getString("replacements","{}")!!
        val saved=JSONObject(encoded)
        assertEquals(3,saved.length())
        assertEquals("2+2=4",saved.getString("ф"))
        assertEquals("https://example.test/?x=1&y=2",saved.getString("url"))
        assertEquals("  Мой пример 🎉  ",saved.getString("м"))
        val second=editShortcuts()
        val root=second.window!!.decorView
        assertTrue(editor(root).text.toString().contains("ф=2+2=4"))
        editor(root).text.clear()
        val cancel=labels(root).single{it.text=="Отмена"}
        assertEquals("android.widget.Button",cancel.createAccessibilityNodeInfo().className.toString())
        cancel.performClick()
        assertFalse(second.isShowing)
        assertEquals(encoded,prefs.getString("replacements",null))
        val third=editShortcuts()
        editor(third.window!!.decorView).text.clear()
        save(third)
        assertEquals(0,JSONObject(prefs.getString("replacements","{}")!!).length())
    }

    @Test fun narrowRowsStackFullValuesAndWidenAgainWithoutTruncation(){
        prefs.edit().putString("emoji_style","noto").commit()
        activity.render()
        val row=row("Оформление, Классическое")
        val name=labels(row).single{it.text=="Оформление"}
        val value=labels(row).single{it.text=="Классическое"}
        fun measure(width:Int){
            row.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            row.layout(0,0,width,row.measuredHeight)
            assertTrue(row.measuredHeight>=48)
            assertTrue(value.width>0)
            assertEquals(0,value.layout.getEllipsisCount(0))
        }
        measure(250)
        assertTrue(value.top>=name.bottom)
        measure(500)
        assertTrue(value.left>=name.right)
        measure(250)
        assertTrue(value.top>=name.bottom)
    }
}

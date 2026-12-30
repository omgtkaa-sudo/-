package ru.omgtka.keyboard

import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class SavedSpellingTest {
    private val typing=KeyboardV02Test()
    private val ime get()=typing.ime
    private val saved="Кванторика"
    private val loop get()=Shadows.shadowOf(Looper.getMainLooper())
    private val text get()=typing.text.toString()
    @Before fun init(){
        typing.setup()
        ime.prefs.edit().putString("language","ru").putBoolean("caps",false).commit()
        open()
    }
    @After fun close()=typing.teardown()

    private fun open(inputType:Int=InputType.TYPE_CLASS_TEXT,options:Int=0){
        typing.set("")
        ime.editor.inputType=inputType
        ime.editor.imeOptions=options
        ime.editor.initialSelStart=0;ime.editor.initialSelEnd=0
        ime.onStartInput(ime.editor,false)
    }
    private fun buttons():List<TextView>{
        val row=ime.panel.getChildAt(0) as ViewGroup
        return (0 until row.childCount).map{row.getChildAt(it)}.filterIsInstance<TextView>().filter{it.isClickable}
    }
    private fun row(source:String,at:Int=source.length):List<TextView>{
        ime.panel.forgetCandidates()
        typing.set(source,at)
        ime.refreshCandidates()
        loop.idleFor(Duration.ofMillis(35))
        // Complete the pending worker calculation without relying on a delay.
        val exec=org.robolectric.util.ReflectionHelpers.getField<java.util.concurrent.ExecutorService>(ime,"worker")
        exec.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS)
        loop.idle()
        return buttons()
    }
    @Test fun explicitFormIsOfferedOnlyByPrefixAndNeverForcedOnSpace(){
        ime.keepPersonalWord(saved)
        loop.idleFor(Duration.ofMillis(1250))
        val before=ime.prefs.all.toMap()
        open()
        val picked=row("проект кван").single{it.contentDescription==saved}
        assertNotEquals("Заменить по пробелу",picked.stateDescription)
        picked.performClick()
        assertEquals("проект Кванторика ",text)
        ime.key("delete")
        assertEquals("проект кван",text)
        typing.set("проект кванторика");ime.key("space")
        assertEquals("проект кванторика ",text)
        assertEquals(before,ime.prefs.all)
    }
    @Test fun noPersonalWordsAcrossSensitiveModesOrInsideIdentifiers(){
        ime.keepPersonalWord(saved)
        loop.idleFor(Duration.ofMillis(1250))
        fun hidden(source:String,at:Int=source.length){
            assertFalse(source,row(source,at).any{it.contentDescription==saved})
        }
        for(source in listOf("кв","@кван","#кван","https://кван","a/кван","кван@","один кван "))hidden(source)
        hidden("квантор",4)
        for((type,flags) in listOf(
          (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) to 0,
          (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) to 0,
          (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) to 0,
          (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
             InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) to 0,
          InputType.TYPE_CLASS_TEXT to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
          InputType.TYPE_CLASS_TEXT to EditorInfo.IME_ACTION_SEARCH)){
            open(type,flags)
            hidden("кван")
        }
        open()
        assertTrue(row("кван").any{it.contentDescription==saved})
        ime.prefs.edit().putBoolean("suggestions",false).commit()
        hidden("кван")
    }
    @Test fun noResurfacingOfOldOrDeletedEntries(){
        val forms=setOf("Кванторика","кванторики","DevCloud","AbC","тест123")
        val keys=forms.map(ContextLanguageModel::normalize).toSet()
        fun selected(prefix:String,lang:String="ru")=PersonalWords.completion(prefix,lang,keys,forms)
        assertEquals("Кванторика",selected("кван"))
        assertEquals("КВАНТОРИКА",selected("КВАН"))
        assertEquals("DevCloud",selected("dev","en"))
        assertNull(selected("Кв"))
        assertNull(selected("кванторика"))
        assertNull(selected("dev"))
        assertNull(selected("тест"))
        assertNull(PersonalWords.completion("кван","ru",keys,emptySet()))
        assertNull(PersonalWords.completion("кван","ru",emptySet(),forms))
        ime.prefs.edit().putStringSet("personalWords",keys).commit()
        assertFalse(row("кван").any{it.contentDescription==saved})
        ime.prefs.edit().putStringSet(PersonalWords.FORMS,forms).commit()
        assertTrue(row("кван").any{it.contentDescription==saved})
        ime.prefs.edit().remove("personalWords").commit()
        assertFalse(row("кван").any{it.contentDescription==saved})
    }
    @Test fun editingTheDictionaryPreservesMixedCaseAndClearsBothSets(){
        val controller=Robolectric.buildActivity(SetupActivity::class.java).setup()
        try{
            fun edit(expected:String,entry:String){
                controller.get().editPersonalWords()
                val dialog=checkNotNull(ShadowDialog.getLatestDialog())
                fun tree(v:android.view.View):List<android.view.View> = listOf(v)+if(v is ViewGroup)
                  (0 until v.childCount).flatMap{tree(v.getChildAt(it))} else emptyList()
                val views=tree(dialog.window!!.decorView)
                val input=views.filterIsInstance<EditText>().single()
                assertEquals(expected,input.text.toString())
                input.setText(entry)
                views.filterIsInstance<TextView>().single{it.text=="Сохранить"}.performClick()
                assertFalse(dialog.isShowing)
            }
            edit("","  Кванторика\nDevCloud\ndevcloud ")
            assertEquals(setOf("кванторика","devcloud"),ime.prefs.getStringSet("personalWords",null))
            edit("DevCloud\nКванторика","")
            assertEquals(emptySet<String>(),ime.prefs.getStringSet(PersonalWords.FORMS,null))
            assertEquals(emptySet<String>(),ime.prefs.getStringSet("personalWords",null))
        }finally{controller.pause().stop().destroy()}
    }
}

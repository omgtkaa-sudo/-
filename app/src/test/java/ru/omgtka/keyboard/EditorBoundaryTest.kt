package ru.omgtka.keyboard

import android.os.Looper
import android.text.InputType
import android.text.InputFilter
import android.text.Selection
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.SurroundingText
import android.widget.TextView
import java.time.Duration
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class EditorBoundaryTest {
    private val typing=KeyboardV02Test()
    private val ime get()=typing.ime
    private val draft get()=typing.text
    private val loop get()=shadowOf(Looper.getMainLooper())
    private val normal=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

    @Before fun init(){
        typing.setup()
        ime.prefs.edit().putString("language","ru").putBoolean("caps",false)
            .putBoolean("period",false).putBoolean("autocorrect",true).commit()
        open()
    }
    @After fun finish()=typing.teardown()

    private fun open(inputType:Int=normal,options:Int=0){
        typing.set("")
        ime.editor.inputType=inputType; ime.editor.imeOptions=options
        ime.editor.initialSelStart=0;ime.editor.initialSelEnd=0
        ime.onStartInput(ime.editor,false)
    }
    private fun row():List<TextView>{
        val panel=ime.panel.getChildAt(0) as ViewGroup
        return (0 until panel.childCount).map{panel.getChildAt(it)}.filterIsInstance<TextView>().filter{it.isClickable}
    }
    private fun fresh(text:String,pos:Int=text.length):List<TextView>{
        typing.set(text,pos);ime.panel.forgetCandidates();ime.refreshCandidates()
        repeat(40){loop.idleFor(Duration.ofMillis(25));Thread.sleep(4)}
        return row()
    }
    private fun descriptions(list:List<TextView>)=list.joinToString { it.contentDescription.toString()+":"+it.stateDescription }
    private fun missingRight(){
        val v=object:BaseInputConnection(View(ime),true){
            override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):SurroundingText?=null
            override fun getTextAfterCursor(length:Int,flags:Int):CharSequence?=null
        }
        ime.input=v;typing.text=v.editable!!;Selection.setSelection(draft,0)
        open()
    }

    @Test fun missingRightContextMustNotTurnAPartialTokenIntoAnAutoCorrection(){
        missingRight()
        val buttons=fresh("ашибкаXYZ",6)
        ime.key("space")
        assertEquals(descriptions(buttons),"ашибка XYZ",draft.toString())
    }

    @Test fun unavailableRightSideMustNotRevealSavedWordsInsideIdentifiers(){
        missingRight()
        ime.keepPersonalWord("Кванторика");loop.idleFor(Duration.ofMillis(1300))
        val buttons=fresh("кван@example.org",4)
        assertFalse(descriptions(buttons),buttons.any{it.contentDescription=="Кванторика"})
    }

    @Test fun currentContextProtectsTheSameSuffix(){
        val buttons=fresh("ашибкаXYZ",6)
        ime.key("space")
        assertEquals(descriptions(buttons),"ашибка XYZ",draft.toString())
    }

    @Test fun manualWordAndNameMatchWhatIsAdvertised(){
        ime.prefs.edit().putString("replacements","""{"иван":"Иван Петрович","както":"вручную"}""").commit()
        for((raw,expected) in listOf("иван" to "Иван Петрович","както" to "вручную","из за" to "из-за",
            "нижний новгород" to "Нижний Новгород","мне написал саша" to "мне написал Саша")){
            open()
            val buttons=fresh(raw)
            val actual=buttons.single{it.stateDescription=="Заменить по пробелу"}.contentDescription.toString()
            ime.key("space")
            assertEquals(descriptions(buttons),expected+" ",draft.toString())
            assertTrue(expected.endsWith(actual))
            open()
            val picked=fresh(raw).single{it.stateDescription=="Заменить по пробелу"}
            picked.performClick()
            assertEquals(expected+" ",draft.toString())
            open()
            typing.set(raw)
            ime.key("enter")
            assertEquals(expected+"\n",draft.toString())
        }
    }

    @Test fun declinedTwiceEvenWhenPostingBeforeTheRowHasLoaded(){
        repeat(2){
            typing.set("это ашибка")
            ime.key("space");ime.key("delete");ime.key("space")
            assertEquals("это ашибка ",draft.toString())
        }
        typing.set("ещё ашибка")
        ime.key("enter")
        assertEquals("ещё ашибка\n",draft.toString())
        val choices=fresh("каждая ашибка")
        assertNull(choices.single{it.contentDescription=="ошибка"}.stateDescription)
        ime.key("space")
        assertEquals("каждая ашибка ",draft.toString())
    }

    @Test fun changedManualSingleWordMustNotUseStaleSuggestion(){
        ime.prefs.edit().putString("replacements","""{"прр":"старый вариант"}""").commit()
        val stale=fresh("прр").first{it.contentDescription=="старый вариант"}
        ime.prefs.edit().putString("replacements","{}").commit()
        stale.performClick()
        assertEquals("прр",draft.toString())
    }

    @Test fun changedPersonalDictionaryMustNotDuplicateAnEarlierPlaceName(){
        val source="еду в нижний новгород"
        val stale=fresh(source).first{it.contentDescription=="Нижний Новгород"}
        ime.prefs.edit().putStringSet("personalWords",setOf("новгород")).commit()
        stale.performClick()
        assertEquals(source,draft.toString())
    }

    @Test fun noSavedSpellingAfterItIsDeletedEvenIfCursorIsUnchanged(){
        ime.keepPersonalWord("Кванторика");loop.idleFor(Duration.ofMillis(1300))
        val stale=fresh("кван").single{it.contentDescription=="Кванторика"}
        ime.prefs.edit().remove("personalWords").remove(PersonalWords.FORMS).commit()
        stale.performClick()
        assertEquals("кван",draft.toString())
    }

    @Test fun ordinaryProseAndDirectDoNotBypassLiteralBoundaries(){
        for (type in listOf(normal, normal or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
              InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)){
            for (input in listOf("@ашибка","https://ашибка","prefix_ашибка","объект.ашибка","0ашибка")){
                open(type);typing.set(input);ime.key("space")
                assertEquals(input+" ",draft.toString())
            }
            open(type);typing.set("не нало");ime.key("space")
            assertEquals("не надо ",draft.toString())
            open(type);typing.set("не нало");ime.key("enter")
            assertEquals(if(type==normal)"не надо\n" else "не нало\n",draft.toString())
        }
    }

    @Test fun passwordAndCodeFieldsKeepTextOnly(){
        for(type in listOf(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)){
            open(type)
            ime.prefs.edit().putString("replacements","""{"ашибка":"личная замена"}""").commit()
            val buttons=fresh("ашибка")
            assertTrue(descriptions(buttons),buttons.isEmpty())
            ime.key("space")
            assertEquals("ашибка ",draft.toString())
        }
        ime.editor.hintText="Код подтверждения"
        open()
        assertTrue(fresh("ашибка").isEmpty())
        ime.key("space")
        assertEquals("ашибка ",draft.toString())
    }

    @Test fun rapidInputBeforeCandidateCollectionUsesCurrentWord(){
        val stale=fresh("както").single{it.contentDescription=="как-то"}
        typing.set("")
        val source="не нало, мой друг иван в нижнем новгороде"
        for(c in source)ime.key(if(c==' ')"space" else c.toString())
        stale.performClick()
        ime.key("enter")
        assertEquals("не надо, мой друг Иван в Нижнем Новгороде\n",draft.toString())
    }

    @Test fun noManualExpansionInASelectedSuffix(){
        ime.prefs.edit().putString("replacements","""{"тест":"раз два"}""").commit()
        typing.set("тестабв")
        Selection.setSelection(draft,4,7)
        ime.selectedStart=4;ime.selectedEnd=7
        ime.key("space")
        assertEquals("тест ",draft.toString())
    }

    @Test fun editorFilteringAShortcutMustNotEraseLiteral(){
        typing.set("это встреча")
        ime.prefs.edit().putString("replacements","""{"встреча":"XYZ"}""").commit()
        draft.filters=arrayOf(InputFilter { value,_,_,_,_,_-> if(value.toString().startsWith("XYZ")) "" else null })
        ime.key("space")
        assertEquals("это встреча ",draft.toString())
    }

    @Test fun editorRejectingAnAutomaticShorteningMustNotEraseWord(){
        typing.set("это приветт")
        draft.filters=arrayOf(InputFilter { value,_,_,_,_,_-> if(value.toString()=="привет ") "" else null })
        ime.key("space")
        assertEquals("это приветт ",draft.toString())
    }

    @Test fun editorTruncatingAShorterReplacementMustNotLeaveItsBeginning(){
        typing.set("это приветт")
        draft.filters=arrayOf(InputFilter { value,_,_,_,_,_-> if(value.toString()=="привет ") "при" else null })
        ime.key("space")
        assertEquals("это приветт ",draft.toString())
    }

    @Test fun undoRejectedByEditorMustNotEraseExistingWord(){
        typing.set("это ашибка")
        ime.key("space")
        assertEquals("это ошибка ",draft.toString())
        draft.filters=arrayOf(InputFilter { value,_,_,_,_,_-> if(value.toString()=="ашибка") "" else null })
        ime.key("delete")
        assertEquals("это ошибка ",draft.toString())
    }
}

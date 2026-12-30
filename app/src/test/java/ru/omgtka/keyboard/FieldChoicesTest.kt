package ru.omgtka.keyboard

import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

class FieldChoicesTest {
    @Test fun neverSuggestsAnAbsentWordOrLeaksAcrossLanguageAndPurpose() {
        val options=listOf("want","can","will")
        val original=FieldChoices.EMPTY
        val pick=FieldChoices.pick("en",true,options,"will")!!
        val state=original.prefer(pick)
        assertSame(options,original.rank("en",true,options))
        assertEquals(listOf("will","want","can"),state.rank("en",true,options))
        assertEquals(listOf("Will","Want","Can"),state.rank("en",true,listOf("Want","Can","Will")))
        assertSame(options,state.rank("en",false,options))
        assertSame(options,state.rank("ru",true,options))
        assertEquals(listOf("want","go","will"),state.rank("en",true,listOf("want","go","will")))
        assertSame(options,state.remove(pick).rank("en",true,options))
        assertNull(FieldChoices.pick("en",true,options,"ghost"))
        for(bad in listOf("two words","url.com","2fa","123456","some@one","i♥","@tag","a".repeat(34))){
            assertNull(bad,FieldChoices.pick("en",false,listOf("well",bad),bad))
        }
    }

    @Test fun twoRejectionsAffectOnlyOnePairOfWords() {
        val first=FieldChoices.EMPTY.decline("ru","амлет","омлет")
        assertFalse(first.declinedTwice("ru","Амлет","Омлет"))
        val second=first.decline("ru","Амлет","Омлет")
        assertTrue(second.declinedTwice("ru","амлет","омлет"))
        assertFalse(second.declinedTwice("ru","амлет","амулет"))
        assertFalse(second.declinedTwice("en","амлет","омлет"))
        assertFalse(second.accept("ru","амлет","омлет").declinedTwice("ru","Амлет","Омлет"))
        for((raw,target)in listOf("иван" to "Иван","както" to "как-то","ghbdtn" to "привет",
             "как то" to "как-то","привет" to "Привет","12" to "123","моЙ" to "мой")){
            assertSame(raw,second,second.decline("ru",raw,target))
        }
    }

    @Test fun onlyRecentChoicesAreKept(){
        var s=FieldChoices.EMPTY
        for(i in 0..25){
            val suffix=('a'+i).toString()
            s=s.decline("en","suf$suffix","fix").decline("en","suf$suffix","fix")
            val menu=listOf("one","word$suffix")
            s=s.prefer(FieldChoices.pick("en",false,menu,"word$suffix")!!)
        }
        assertFalse(s.declinedTwice("en","sufa","fix"))
        assertTrue(s.declinedTwice("en","sufz","fix"))
        assertEquals("one",s.rank("en",false,listOf("one","worda")).first())
        assertEquals("wordz",s.rank("en",false,listOf("one","wordz")).first())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class FieldChoiceEditorTest {
    private val typing=KeyboardV02Test()
    private val ime get()=typing.ime
    private val text get()=typing.text
    private val loop get()=shadowOf(Looper.getMainLooper())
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
        ime.editor.initialSelStart=0
        ime.editor.initialSelEnd=0
        ime.onStartInput(ime.editor,false)
    }

    private fun buttons():List<TextView>{
        val row=ime.panel.getChildAt(0) as ViewGroup
        return (0 until row.childCount).map{row.getChildAt(it)}.filterIsInstance<TextView>().filter{it.isClickable}
    }
    private fun row(source:String,min:Int=2):List<TextView>{
        ime.panel.forgetCandidates()
        typing.set(source)
        ime.refreshCandidates()
        repeat(250){
            loop.idleFor(Duration.ofMillis(30))
            val current=buttons()
            if(current.size>=min)return current
            Thread.sleep(6)
        }
        error("Missing suggestions for $source, saw "+buttons().map{it.contentDescription})
    }
    private fun labels(views:List<TextView>)=views.map{it.contentDescription.toString()}

    @Test fun nextWordTapPromotesARealChoiceAndFocusChangeClearsIt(){
        val saved=ime.prefs.all.toMap()
        val source="спасибо "
        val before=row(source,3)
        val offered=labels(before)
        val choice=offered.last()
        before.last().performClick()
        assertEquals(source+choice+" ",text.toString())
        assertEquals(choice,labels(row(source,3)).first())
        assertEquals(saved,ime.prefs.all)
        ime.onFinishInputView(false)
        open()
        assertEquals(offered,labels(row(source,3)))
    }

    @Test fun completedWordPromotedWhileOriginalStaysInFrontAndUndoCancelsThePreference(){
        val before=row("при",3)
        val offered=labels(before)
        val chosen=offered[2]
        assertEquals("при",offered.first())
        assertTrue(chosen.startsWith("при"))
        before[2].performClick()
        assertEquals("$chosen ",text.toString())
        val after=labels(row("при",3))
        assertEquals(listOf("при",chosen,offered[1]),after)
        open()
        row("при",3)[2].performClick()
        ime.key("delete")
        assertEquals("при",text.toString())
        assertEquals(offered,labels(row("при",3)))
    }

    @Test fun ignoredAndTruncatedChoicesNeverReorderTheStrip(){
        val source="спасибо "
        val before=row(source,3)
        val offered=labels(before)
        typing.set("другая строка")
        before.last().performClick()
        assertEquals("другая строка",text.toString())
        assertEquals(offered,labels(row(source,3)))
        text.filters=arrayOf(InputFilter.LengthFilter(source.length+1))
        buttons().last().performClick()
        assertEquals(source,text.toString())
        text.filters=emptyArray()
        assertEquals(offered,labels(row(source,3)))
        repeat(3){typing.set(source+offered.last());ime.key("space")}
        assertEquals(offered,labels(row(source,3)))
    }

    private fun declineTwice(){
        repeat(2){
            typing.set("моя ашибка")
            ime.key("space")
            assertEquals("моя ошибка ",text.toString())
            ime.key("delete")
            assertEquals("моя ашибка",text.toString())
            ime.key("space")
            assertEquals("моя ашибка ",text.toString())
        }
    }

    @Test fun repeatedUndoKeepsTheLiteralButStillOffersASingleTapCorrection(){
        val saved=ime.prefs.all.toMap()
        declineTwice()
        typing.set("ещё ашибка")
        ime.key("space")
        assertEquals("ещё ашибка ",text.toString())
        typing.set("превет");ime.key("space");assertEquals("привет ",text.toString())
        val button=row("эта ашибка").single{it.contentDescription=="ошибка"}
        assertNull(button.stateDescription)
        button.performClick()
        assertEquals("эта ошибка ",text.toString())
        typing.set("моя ашибка");ime.key("space")
        assertEquals("моя ошибка ",text.toString())
        assertEquals(saved,ime.prefs.all)
    }

    @Test fun shorterSpellingAfterConfirmationIsRememberedEvenWithASpace(){
        repeat(2){
            typing.set("вот приветт");ime.key("space")
            assertEquals("вот привет ",text.toString())
            ime.key("delete")
            assertEquals("вот приветт",text.toString())
            ime.key("space")
            assertEquals("вот приветт ",text.toString())
        }
        typing.set("опять приветт");ime.key("space")
        assertEquals("опять приветт ",text.toString())
        val choice=row("ещё приветт").first{it.contentDescription=="привет"}
        assertNull(choice.stateDescription)
        choice.performClick()
        assertEquals("ещё привет ",text.toString())
        typing.set("вот приветт");ime.key("space")
        assertEquals("вот привет ",text.toString())
    }

    @Test fun keepingSpellingTwiceAndNeverTouchingSpaceIgnoresNoOtherRules(){
        repeat(2){
            val buttons=row("снова ашибка")
            assertEquals("Заменить по пробелу",buttons[1].stateDescription)
            buttons.first().performClick()
            assertEquals("снова ашибка ",text.toString())
        }
        typing.set("опять ашибка");ime.key("!");assertEquals("опять ашибка!",text.toString())
        typing.set("мой друг иван");ime.key("space");assertEquals("мой друг Иван ",text.toString())
        typing.set("както");ime.key("space");assertEquals("как-то ",text.toString())
        ime.prefs.edit().putString("replacements","""{"ашибка":"мой вариант"}""").commit()
        typing.set("ашибка");ime.key("space");assertEquals("мой вариант ",text.toString())
    }

    @Test fun hiddenPrivateAndDifferentFieldsHaveNoSharedFeedback(){
        declineTwice()
        for((type,flags) in listOf(
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) to 0,
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) to 0,
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) to 0,
            InputType.TYPE_CLASS_TEXT to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)){
            open(type,flags)
            typing.set("ашибка");ime.refreshCandidates()
            loop.idleFor(Duration.ofMillis(150))
            assertTrue(buttons().isEmpty())
            ime.key("space");assertEquals("ашибка ",text.toString())
        }
        open()
        typing.set("моя ашибка");ime.key("space")
        assertEquals("моя ошибка ",text.toString())
    }
}

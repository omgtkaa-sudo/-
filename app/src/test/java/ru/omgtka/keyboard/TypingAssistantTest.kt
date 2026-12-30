package ru.omgtka.keyboard

import android.graphics.Typeface
import android.text.Selection
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.SuggestionSpan
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class TypingAssistantTest {
    private lateinit var ctl:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
    private lateinit var ime:KeyboardUnitTest.FakeIme
    private val dictionary get()=ime.lexicon!!
    private val text get()=ime.input.editable!!
    @Before fun init(){
        ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create()
        ime=ctl.get()
        ime.prefs.edit().clear().commit()
        ime.input=BaseInputConnection(View(ime),true)
        Selection.setSelection(text,0)
        ime.onStartInput(ime.editor,false)
        ime.onCreateInputView()
        ime.lang="ru"
        ime.shift=0
        ime.lexicon=LexiconCache.get(ime)
        ime.panel.keys.layout(0,0,390,216)
    }
    @After fun close(){ctl.destroy()}
    @Test fun publicSuggestionsKeepUserInputAndDoNotOfferBlockedCompletions(){
        if(!BuildConfig.STORE_EDITION)return
        for((raw,blocked) in listOf("бля" to "блядь","fuc" to "fuck","пи" to "пизда","ши" to "шлюха")){
            val language=if(raw.first() in 'a'..'z')"en" else "ru"
            assertFalse(SuggestedWords.allow(blocked))
            assertFalse(blocked in dictionary.suggestions(raw,language))
            assertTrue(dictionary.spellingSuggestions(raw,language).all{SuggestedWords.allow(it)})
        }
        assertTrue(SuggestedWords.allow("рубить"))
        assertTrue(SuggestedWords.allow("сукно"))
        assertTrue(SuggestedWords.allow("пицца"))
        set("сука");key("space");equal("сука ")
    }
    private fun sync(){ime.selectedStart=Selection.getSelectionStart(text);ime.selectedEnd=Selection.getSelectionEnd(text)}
    private fun set(value:String,pos:Int=value.length){
        text.clear();text.clearSpans()
        text.append(value);Selection.setSelection(text,pos)
        sync()
    }
    private fun key(value:String){sync();ime.key(value);sync()}
    private fun type(value:String){value.forEach{key(if(it==' ')"space" else it.toString())}}
    private fun equal(expected:String){assertEquals(expected,text.toString());assertEquals(expected.length,Selection.getSelectionEnd(text))}
    private fun buttons():List<TextView>{
        val row=ime.panel.getChildAt(0) as ViewGroup
        return (0 until row.childCount).map{row.getChildAt(it)}.filterIsInstance<TextView>().filter{it.isClickable}
    }
    private fun awaitButton(label:String,ready:(TextView)->Boolean={true}):TextView {
        ime.refreshCandidates()
        repeat(150){
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
            buttons().firstOrNull{it.contentDescription==label && ready(it)}?.let{return it}
            Thread.sleep(6)
        }
        error("Missing $label, saw "+buttons().map{it.contentDescription})
    }
    @Test fun sentenceStartsWithUserTyposAndPreservesOriginalCase(){
        for((raw,correct) in listOf("Ашибка" to "Ошибка","Амлет" to "Омлет","Превет" to "Привет","Спосибо" to "Спасибо","Пожалуста" to "Пожалуйста","Потомучто" to "Потому что","Какойто" to "Какой-то","Незнаю" to "Не знаю")){
            set("Да! $raw")
            key("space");equal("Да! $correct ")
            key("delete");equal("Да! $raw")
        }
    }
    @Test fun adjacentMissingRepeatedAndTransposedLetters(){
        for ((language,pairs) in mapOf(
            "ru" to listOf("првиет" to "привет","привт" to "привет","приветт" to "привет","пртвет" to "привет",
                "клавитаура" to "клавиатура","сегондя" to "сегодня","спсибо" to "спасибо","завтрв" to "завтра"),
            "en" to listOf("recieve" to "receive","teh" to "the","tomorow" to "tomorrow","thnaks" to "thanks",
                "keybaord" to "keyboard","keyboad" to "keyboard","dont" to "don't","realy" to "really"))){
            for ((word,fixed) in pairs){
                assertEquals(word,fixed,dictionary.correction(word,language))
                assertEquals(word,fixed,dictionary.suggestions(word,language).first())
            }
        }
    }
    @Test fun legitimateInflectionsAndNamesRemainUntouched(){
        for(w in listOf("Безе","блан","вазе","постом","способу","минуя","питаюсь","устать","горок","муть","слог","Мыли","воют","Марьяна","Светлана","Алёна","Александр","Тарасов","Данил","Петрова","Екатерина","Макс","Ксюша","Юлия","Олег","сегодня","вконтакте","дизайн","чтобы","также","привит","все","всё","может","сдавайте","завтра")){
            assertNull(w,dictionary.correction(w,"ru"))
        }
        for(w in listOf("Danil","Daniel","Alex","James","Pavel","Samsung","iPhone","GitHub","well","were","their","they’re","cant","shell","Word","read","write","its","ill","will","form","from","OpenAI","HTTP","Kotlin","API")){
            assertNull(w,dictionary.correction(w,"en"))
        }
    }
    @Test fun ambiguityStillHasTapChoices(){
        assertNull(dictionary.correction("hellp","en"))
        assertTrue(dictionary.suggestions("hellp","en").toSet().containsAll(listOf("help","hello")))
        assertNull(dictionary.correction("keyb","en"))
        assertTrue(dictionary.spellingSuggestions("keyb","en").isEmpty())
    }
    @Test fun guardedInFieldAndInlineIdentifiers(){
        for(s in listOf("#превет","@превет","https://превет","префикс-превет","foo.превет","mail@превет","123превет","user_превет","Тест Превет","ПРЕВЕТ","преВет","Прeвет","item=превет","привет\u0301превет")){
            set(s);key("space");equal("$s ")
        }
        for(tail in listOf("а","’s","_name","@test.ru",".ru","25","-user","\u0301",":443","%20","&arg")){
            set("превет$tail",6);key("space");assertEquals("превет $tail",text.toString())
        }
    }
    @Test fun layoutRecoveryForRealConversationAndUndo(){
        ime.lang="en"
        type("aeyrwbjyfk b lbpfqy ")
        equal("функционал и дизайн ")
        key("delete");equal("функционал и lbpfqy")
        key("space");equal("функционал и lbpfqy ")
        assertNull(dictionary.correction("b","en"))
        assertEquals("Привет",dictionary.correction("Ghbdtn","en"))
        assertEquals("hello",dictionary.correction("руддщ","ru"))
        assertNull(dictionary.correction("ghbdtn","en","@",layout=true))
        assertNull(dictionary.correction("ghbdtn","en","",layout=false))
        ime.prefs.edit().putBoolean("layoutCorrection",false).commit()
        set("ghbdtn");key("space");equal("ghbdtn ")
    }
    @Test fun undoPreventsLoopButExpiresOnNewTyping(){
        set("Ашибка");key("space");equal("Ошибка ")
        key("delete");equal("Ашибка")
        key("space");equal("Ашибка ")
        type("ашибка ");equal("Ашибка ошибка ")
        key("delete");key("!");equal("Ашибка ашибка!")
    }
    @Test fun firstWordBeforeFullDictionaryIsReadyStillHasT9(){
        val old=dictionary
        try{
            ime.lexicon=null
            set("Превет");key("space");equal("Привет ")
            key("delete");equal("Превет")
            set("адрес@превет");key("space");equal("адрес@превет ")
            set("Пожалуста");awaitButton("Пожалуйста");key("space");equal("Пожалуйста ")
            ime.prefs.edit().putBoolean("autocorrect",false).commit()
            set("Превет");key("space");equal("Превет ")
        }finally{ime.lexicon=old}
    }
    @Test fun preparedCorrectionNeverCrossesDifferentWordOrDictionarySetting(){
        set("Превет");awaitButton("Привет")
        set("Ашибка");key("space");equal("Ошибка ")
        set("Амлет");awaitButton("Омлет")
        ime.prefs.edit().putStringSet("personalWords",setOf("амлет")).commit()
        key("space");equal("Амлет ")
    }
    @Test fun newlineAlwaysStartsANewWord(){
        for(boundary in listOf("\n","\r\n","\u2028")){
            assertEquals("",TextUnits.wordBefore("Потому что$boundary"))
            assertEquals("слово",TextUnits.wordBefore("Привет$boundary"+"слово"))
        }
        set("Превет");key("enter");key("space");equal("Привет\n ")
        set("превет\n");key("space");equal("превет\n ")
    }
    @Test fun undoViaHeaderKeepsSpaceAndPunctuation(){
        for((key,boundary) in listOf("space" to " ","!" to "!","enter" to "\n")){
            set("Потомучто");awaitButton("Потому что");key(key);equal("Потому что$boundary")
            awaitButton("Вернуть «Потомучто»").performClick();sync()
            equal("Потомучто$boundary")
        }
    }
    @Test fun staleUndoCannotChangeAnotherCursorOrField(){
        set("Превет");key("space");equal("Привет ")
        set("Привет мир",7)
        ime.restoreOriginal()
        assertEquals("Привет мир",text.toString())
        ime.onStartInput(ime.editor,false);set("Привет ")
        ime.restoreOriginal();equal("Привет ")
    }
    @Test fun nativeUndoAndPunctuationDoNotConsumeUserSelection(){
        set("Ашибка");key("!");equal("Ошибка!")
        Selection.setSelection(text,2,7)
        key("delete");equal("Ош")
        set("превет слово")
        Selection.setSelection(text,6,text.length)
        key("space");equal("превет ")
    }
    @Test fun boldNotesKeepFormattingIncludingLongerCorrectionAndUndo(){
        set("Пожалуста")
        text.setSpan(StyleSpan(Typeface.BOLD),0,text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ime.applySpelling(ime.candidateContext(),listOf("Пожалуйста"))
        key("space");equal("Пожалуйста ")
        val bold=text.getSpans(0,text.length,StyleSpan::class.java).single()
        assertEquals(Typeface.BOLD,bold.style);assertEquals(10,text.getSpanEnd(bold))
        assertTrue(text.getSpans(0,text.length,SuggestionSpan::class.java).isEmpty())
        key("delete");equal("Пожалуста")
        assertEquals(9,text.getSpanEnd(text.getSpans(0,text.length,StyleSpan::class.java).single()))
    }
    @Test fun manualShortcutsAreIndependentAndHavePriority(){
        ime.prefs.edit().putString("replacements","{\"превет\":\"Добрый день\"}").putBoolean("autocorrect",false).commit()
        set("превет");key("space");equal("Добрый день ")
        key("delete");equal("превет");key("space");equal("превет ")
    }
    @Test fun suggestedCorrectionMatchesSpaceEvenWhenSpellingDisabled(){
        ime.prefs.edit().putBoolean("spellcheck",false).commit()
        set("Ашибка");val candidate=awaitButton("Ошибка")
        assertEquals("Заменить по пробелу",candidate.stateDescription)
        key("space");equal("Ошибка ")
        ime.prefs.edit().putBoolean("autocorrect",false).commit()
        set("Ашибка");val manual=awaitButton("Ошибка"){it.stateDescription==null}
        assertNull(manual.stateDescription)
        key("space");equal("Ашибка ")
    }
    @Test fun chooseLiteralAndAddWordAreExplicit(){
        set("Амлет");awaitButton("Амлет").performClick();sync();equal("Амлет ")
        assertTrue(ime.prefs.getStringSet("personalWords",emptySet()).isNullOrEmpty())
        set("Ашибка");assertTrue(awaitButton("Ашибка").performLongClick())
        assertEquals(setOf("ашибка"),ime.prefs.getStringSet("personalWords",null))
        key("space");equal("Ашибка ")
        set("ашибка");key("!");equal("ашибка!")
        ime.prefs.edit().remove("personalWords").commit()
        set("ашибка");key("!");equal("ошибка!")
    }
    @Test fun incorrectLayoutDoesNotLeakAcrossEditors(){
        ime.lang="en";type("ghbdtn ");equal("привет ")
        ime.onFinishInput();ime.onStartInput(ime.editor,false);ime.lang="en"
        set("привет b");key("space");equal("привет b ")
    }
    @Test fun titleCaseAndDelimitersDoNotBreakNormalEnterActions(){
        set("Амлет");key("enter");equal("Омлет\n");key("delete");equal("Амлет")
        ime.editor.imeOptions=EditorInfo.IME_ACTION_SEARCH
        set("Ашибка");key("enter");equal("Ашибка")
    }
    @Test fun doubleSpaceAndCorrectionAreOneReversibleEdit(){
        set("Превет");key("space");key("space");equal("Привет. ")
        key("delete");equal("Превет")
    }
    @Test fun rejectedEditorDoesNotDuplicateWord(){
        ime.input=object:BaseInputConnection(View(ime),true){override fun deleteSurroundingText(beforeLength:Int,afterLength:Int)=false}
        set("Амлет");key("space");equal("Амлет ")
    }
    @Test fun liveTypingUsesAccurateCursorBeforeEditorCallback(){
        set("Амлет")
        ime.selectedStart=0;ime.selectedEnd=0
        ime.key("space")
        equal("Омлет ")
        ime.key("delete")
        equal("Амлет")
    }
    @Test fun noPredictionsStillCorrectsAndPrivateFieldsStayLiteral(){
        ime.prefs.edit().putBoolean("suggestions",false).commit()
        set("Превет");key("space");equal("Привет ")
        for(v in listOf(android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME,android.text.InputType.TYPE_TEXT_VARIATION_URI,android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)){
            ime.editor.inputType=android.text.InputType.TYPE_CLASS_TEXT or v
            ime.onStartInput(ime.editor,false);ime.lang="ru"
            set("Превет");key("space");equal("Превет ")
        }
    }
    @Test fun fastConsecutiveCorrectionsDoNotDependOnSuggestionWorker(){
        val raw="превет спасиба пожалуста ашибка потомучто клавитаура "
        type(raw.repeat(12))
        equal("привет спасибо пожалуйста ошибка потому что клавиатура ".repeat(12))
    }
    @Test fun shortFormsDoNotRewriteIdentifiersOrClickableText(){
        ime.prefs.edit().putString("replacements","{\"превет\":\"Добрый день\"}").commit()
        for(raw in listOf("@превет","#превет","site.превет","https://превет","example@превет")){
            set(raw);key("space");equal("$raw ")
        }
        set("превет")
        text.setSpan(android.text.style.URLSpan("https://example.test/"),0,text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ime.applySpelling(ime.candidateContext(),listOf("привет"))
        assertTrue(text.getSpans(0,text.length,SuggestionSpan::class.java).isEmpty())
        key("space");equal("превет ")
        assertEquals(1,text.getSpans(0,text.length,android.text.style.URLSpan::class.java).size)
    }
    @Test fun lateSelectionUpdateDoesNotRemoveUndo(){
        set("Ашибка");key("space");equal("Ошибка ")
        ime.onUpdateSelection(4,4,5,5,-1,-1)
        ime.onUpdateSelection(5,5,7,7,-1,-1)
        key("delete");equal("Ашибка")
    }
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{descendants(view.getChildAt(it))}else emptyList()
    @Test fun emojiSearchAndHeaderDeleteNeverTouchMessageOrChangeCaps(){
        set("Превет");ime.shift=1;ime.layer=1
        ime.panel.showEmoji()
        val views=descendants(ime.panel)
        views.first{it.contentDescription=="Поиск эмодзи"}.performClick()
        val search=views.filterIsInstance<KeysView>().single{it.customKey!=null}
        val erase=views.first{it.contentDescription=="Стереть в поиске"}
        assertFalse(erase.isEnabled)
        assertEquals(0,search.keyLayer)
        search.emit("к");search.emit("о");search.emit("т")
        assertTrue(views.any{it.contentDescription=="Поиск эмодзи, кот"})
        erase.performClick()
        assertTrue(views.any{it.contentDescription=="Поиск эмодзи, ко"})
        assertTrue(erase.performLongClick())
        search.emit("delete");search.emit("layer");search.emit("symbol")
        assertEquals(1,ime.layer)
        assertEquals(1,ime.shift)
        assertEquals(2,search.keyLayer)
        search.emit("enter")
        views.first{it.contentDescription=="Вернуться к буквам"}.performClick()
        equal("Превет")
        awaitButton("Привет")
    }
    @Test fun bilingualEmojiSearchRanksConceptsAndSupportsMultiWordAndYo(){
        val catalog=EmojiKeywordsCache.get(ime)
        for((query,icon)in listOf("СЕРДЦЕ" to "❤️","cat" to "🐱","палец вверх" to "👍","день рождения" to "🎂","пёс" to "🐶")){
            assertEquals(query,icon,catalog.search(query).first().emoji)
            assertEquals(icon,catalog.suggest(query))
        }
        assertTrue(catalog.search("черное сердце").any{it.emoji=="🖤"})
        assertTrue(catalog.search("кот").none{it.emoji=="💃"})
        assertTrue(catalog.search("цщхъэююхъ").isEmpty())
    }
    @Test fun differentModesAndPreferenceKeys(){
        assertNull(dictionary.correction("ghbdtn","en",level=T9Level.CAREFUL))
        assertEquals("привет",dictionary.correction("ghbdtn","en",level=T9Level.ACTIVE))
        for(level in T9Level.entries)assertEquals("Омлет",dictionary.correction("Амлет","ru",level=level))
        assertEquals(T9Level.BALANCED,T9Level.from("unknown"))
    }
}

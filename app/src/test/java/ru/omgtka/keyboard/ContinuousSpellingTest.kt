package ru.omgtka.keyboard

import android.graphics.Typeface
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.SuggestionSpan
import android.view.View
import android.view.inputmethod.BaseInputConnection
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class ContinuousSpellingTest {
    private lateinit var ime:KeyboardUnitTest.FakeIme
    private lateinit var controller:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
    private val text get()=ime.input.editable!!
    private val strange="лвтсчпамтсбичитсььс"
    private val normal=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

    @Before fun init(){
        controller=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create()
        ime=controller.get()
        ime.prefs.edit().clear().putBoolean("haptic",false).commit()
        ime.input=BaseInputConnection(View(ime),true)
        ime.lexicon=LexiconCache.get(ime)
        ime.onCreateInputView()
        put("")
    }
    @After fun close(){controller.destroy()}
    private fun put(value:String,pos:Int=value.length,type:Int=normal,language:String="ru"){
        text.clear()
        text.clearSpans()
        text.append(value)
        Selection.setSelection(text,pos)
        ime.editor.inputType=type
        ime.editor.initialSelStart=pos
        ime.editor.initialSelEnd=pos
        ime.onStartInput(ime.editor,false)
        ime.lang=language
        ime.refresh()
    }
    private fun key(value:String){
        ime.key(value)
        ime.selectedStart=Selection.getSelectionStart(text)
        ime.selectedEnd=Selection.getSelectionEnd(text)
    }
    private fun type(value:String){value.forEach{key(if(it==' ')"space" else it.toString())}}
    // Advance the debounce clock and synchronize with the worker before checking its result.
    private fun settle(){
        val loop=Shadows.shadowOf(Looper.getMainLooper())
        val field=KeyboardService::class.java.getDeclaredField("worker").apply{isAccessible=true}
        val worker=field.get(ime) as java.util.concurrent.ExecutorService
        repeat(5){
            loop.idleFor(Duration.ofMillis(250))
            worker.submit{}.get(10,java.util.concurrent.TimeUnit.SECONDS)
        }
        loop.idleFor(Duration.ofMillis(250))
    }
    private fun marks()=text.getSpans(0,text.length,SuggestionSpan::class.java).filter{
        it.flags and SuggestionSpan.FLAG_MISSPELLED!=0
    }.sortedBy{text.getSpanStart(it)}
    private fun unchanged(value:String,pos:Int=value.length){
        assertEquals(value,text.toString())
        assertEquals(pos,Selection.getSelectionStart(text))
        assertEquals(pos,Selection.getSelectionEnd(text))
        assertEquals(-1,BaseInputConnection.getComposingSpanStart(text))
        assertEquals(-1,BaseInputConnection.getComposingSpanEnd(text))
    }
    private fun marked(vararg ranges:IntRange){
        val actual=marks().map{text.getSpanStart(it) until text.getSpanEnd(it)}
        assertEquals(ranges.toList(),actual)
    }

    private fun suggestion(label:String):View?{
        val row=ime.panel.getChildAt(0) as android.widget.LinearLayout
        return (0 until row.childCount).map(row::getChildAt).firstOrNull{it.contentDescription==label}
    }

    private fun typeAmbiguousPrefix(level:T9Level=T9Level.BALANCED){
        ime.prefs.edit().putBoolean("caps",false).putString("t9Level",level.id).commit()
        put("")
        type("не нало")
    }
    @Test fun contextualCorrectionCanBeChosenBeforeSpaceAndUndoneWithDelete(){
        typeAmbiguousPrefix();settle()
        unchanged("не нало");marked(3 until 7)
        assertEquals("надо",marks().single().suggestions.firstOrNull())
        val revision=ime.panel.candidateLayoutRevision
        ime.panel.setInlineSuggestions(emptyList())
        assertEquals(revision,ime.panel.candidateLayoutRevision)
        suggestion("надо")!!.performClick();settle()
        unchanged("не надо ");marked()
        key("delete");settle()
        unchanged("не нало")
    }
    @Test fun contextualCorrectionOnSpaceDoesNotNeedAPauseAndCanBeUndone(){
        typeAmbiguousPrefix();key("space");settle()
        unchanged("не надо ");marked()
        suggestion("Вернуть «нало»")!!.performClick();settle()
        unchanged("не нало ");marked(3 until 7)
    }
    @Test fun carefulModeKeepsTheOriginalAndOffersTheCorrectionAfterSpace(){
        typeAmbiguousPrefix(T9Level.CAREFUL);key("space");settle()
        unchanged("не нало ");marked(3 until 7)
        suggestion("надо")!!.performClick();settle()
        unchanged("не надо ");marked()
    }
    @Test fun completingTheLongerWordClearsTheTemporaryMark(){
        typeAmbiguousPrefix();settle()
        marked(3 until 7)
        type("ги");settle()
        unchanged("не налоги");marked()
        key("space");settle()
        unchanged("не налоги ");marked()
    }

    @Test fun conflictingChatFlagsOfferOnlyExplicitCorrections(){
        val chat=0x2ac001
        ime.prefs.edit().putBoolean("caps",false).putBoolean("autocorrect",true).commit()
        put("Нет, не ",type=chat);type("нало");settle()
        unchanged("Нет, не нало")
        val choice=suggestion("надо")
        assertNotNull(choice)
        choice!!.performClick();settle()
        unchanged("Нет, не надо ")
        key("delete");settle();unchanged("Нет, не нало")
        key("space");settle();unchanged("Нет, не нало ")
        suggestion("надо")!!.performClick();settle();unchanged("Нет, не надо ")
        put("не ",type=chat);type("нало");key("space");settle()
        unchanged("не нало ")
        assertNotNull(suggestion("надо"))
        put("не ",type=chat);type("налоги");settle()
        unchanged("не налоги");assertNull(suggestion("надо"));marked()
        for(variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,InputType.TYPE_TEXT_VARIATION_FILTER,
            InputType.TYPE_TEXT_VARIATION_URI,InputType.TYPE_TEXT_VARIATION_PERSON_NAME)){
            put("не нало",type=chat or variation);settle()
            unchanged("не нало");assertNull(suggestion("надо"));marked()
        }
        put("не нало",type=normal or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);settle()
        assertNull(suggestion("надо"));marked()
        ime.prefs.edit().putBoolean("spellcheck",false).commit()
        put("не нало",type=chat);settle()
        assertNull(suggestion("надо"));marked()
    }

    // Synthetic editor metadata. No connection to a third-party application.
    private fun direct(value:String="",pos:Int=value.length,lang:String="ru",
                       flags:Int=0x2ac001,options:Int=0x02000001,owner:String="com.instagram.android"){
        ime.editor.packageName=owner
        ime.editor.imeOptions=options
        ime.prefs.edit().putBoolean("caps",false).commit()
        put(value,pos,flags,lang)
    }

    @Test fun directSpaceAcceptsTheHighlightedWordAndUndoIsStable(){
        direct();type("не нало");settle()
        unchanged("не нало");marked(3 until 7)
        assertEquals("Заменить по пробелу",suggestion("надо")!!.stateDescription)
        key("space");settle();unchanged("не надо ");marked()
        suggestion("Вернуть «нало»")!!.performClick();settle()
        unchanged("не нало ");marked(3 until 7)
        direct("Нет, не ");type("нало ");unchanged("Нет, не надо ")
        key("delete");settle();unchanged("Нет, не нало")
        key("space");settle();unchanged("Нет, не нало ")
        assertNotNull(suggestion("надо"))
        direct("не ");type("нало ");unchanged("не надо ")
    }

    @Test fun directFastTypingUsesBothLanguagesWithoutNeedingTheSuggestionWorker(){
        direct()
        type("не нало превет спасиба ашибка ".repeat(10))
        unchanged("не надо привет спасибо ошибка ".repeat(10))
        direct(lang="en");type("thsi ");unchanged("this ")
        key("delete");unchanged("thsi")
        direct("не ");type("нало");settle()
        type("ги ");settle();unchanged("не налоги ");marked()
    }

    @Test fun directIsReadyForTheFirstSpaceWhileTheIndexIsLoading(){
        val saved=ime.lexicon
        try {
            ime.lexicon=null
            direct();type("не нало ");unchanged("не надо ")
            key("delete");unchanged("не нало")
            direct("@не нало");key("space");unchanged("@не нало ")
            direct("не налоги");key("space");unchanged("не налоги ")
            ime.prefs.edit().putString("t9Level","careful").commit()
            direct("не нало");key("space");unchanged("не нало ")
        }finally{ime.lexicon=saved}
    }

    @Test fun directDoesNotOverrideExplicitPreferencesAndReservesSpaceForCorrection(){
        ime.prefs.edit().putBoolean("autocorrect",false).commit()
        direct("не нало");key("space");settle();unchanged("не нало ")
        suggestion("надо")!!.performClick();settle();unchanged("не надо ")
        ime.prefs.edit().putBoolean("autocorrect",true).putString("t9Level","careful").commit()
        direct("не нало");key("space");settle();unchanged("не нало ")
        assertNotNull(suggestion("надо"))
        ime.prefs.edit().putString("t9Level","balanced").putBoolean("suggestions",false)
            .putBoolean("spellcheck",false).commit()
        direct("не нало");key("space");unchanged("не надо ")
        key("delete");unchanged("не нало")
        ime.prefs.edit().putStringSet("personalWords",setOf("нало","превет")).commit()
        direct("не нало");key("space");unchanged("не нало ")
        direct("превет");key("space");unchanged("превет ")
    }

    @Test fun directPreservesHandlesHashtagsLinksAndExistingWords(){
        for(word in listOf("@превет","#превет","https://превет","test.превет","фото_превет",
            "123превет","превет42","не налог","не налоги","не наложить","не надо","не мало","ПРЕВЕТ",
            "не\nнало","@не нало","#не нало","https://не нало","@уже ствло","на\nэнтущиащме")){
            direct(word);key("space");unchanged(word+" ")
        }
        direct("преветик",pos=6);key("space");unchanged("превет ик",7)
        direct("не нало");key("?");unchanged("не нало?")
        direct("не нало");key("space");key("?");unchanged("не надо?")
        key("delete");unchanged("не нало")
        direct("не нало");settle();suggestion("надо")!!.performClick()
        key("space");unchanged("не надо ")
    }

    @Test fun directIsScopedToTheIntendedFieldAndResetBetweenSessions(){
        direct("не нало");key("space");unchanged("не надо ")
        for(other in listOf("test.editor","com.instagram.android.other","my.com.instagram.android")){
            direct("не нало",owner=other);key("space");unchanged("не нало ")
        }
        for(flags in listOf(0x2ac001 or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            0x2ac001 or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            0x2ac001 or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            0x2ac001 or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            0x2ac001 or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            0x2ac001 or InputType.TYPE_TEXT_VARIATION_URI,0x2ac001 or InputType.TYPE_TEXT_VARIATION_FILTER,
            0x2ac001 or InputType.TYPE_TEXT_VARIATION_PERSON_NAME,0x2ac001 or InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE,
            0x2ac001 and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT.inv(),0x2ac001 and InputType.TYPE_TEXT_FLAG_MULTI_LINE.inv(),
            InputType.TYPE_CLASS_NUMBER,InputType.TYPE_CLASS_PHONE)){
            direct("не нало",flags=flags);key("space");unchanged("не нало ")
        }
        for(option in listOf(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
            android.view.inputmethod.EditorInfo.IME_FLAG_FORCE_ASCII,android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)){
            direct("не нало",options=option);key("space");unchanged("не нало ")
        }
        direct("не нало");key("space");unchanged("не надо ")
        direct("не надо ",owner="test.editor");key("delete");unchanged("не надо")
    }

    @Test fun completedTypoCanBeFixedOnceWithFormattingAndUndo(){
        ime.prefs.edit().putBoolean("autocorrect",false).commit()
        put("Вот ашибка")
        val bold=StyleSpan(Typeface.BOLD)
        text.setSpan(bold,4,10,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        key("space");settle()
        unchanged("Вот ашибка ")
        suggestion("ошибка")!!.performClick();settle()
        unchanged("Вот ошибка ");marked()
        assertEquals(4,text.getSpanStart(bold))
        assertEquals(10,text.getSpanEnd(bold))
        suggestion("Вернуть «ашибка»")!!.performClick();settle()
        unchanged("Вот ашибка ")
        marked(4 until 10)
    }
    @Test fun fixingBehindSpacePreservesFollowingTextAndLengthChange(){
        put("Вот пожалуста  ещё",14);settle()
        suggestion("пожалуйста")!!.performClick()
        unchanged("Вот пожалуйста  ещё",15)
    }
    @Test fun staleCompletedSuggestionCannotInsertOrReplaceAfterNewInput(){
        put("Вот ашибка ");settle()
        val button=suggestion("ошибка")!!
        key("д")
        button.performClick();settle()
        unchanged("Вот ашибка д")
        assertNull(suggestion("ошибка"))
    }
    @Test fun noCompletedCorrectionAcrossParagraphOrWhenSuggestionsDisabled(){
        put("Вот ашибка\n");settle()
        assertNull(suggestion("ошибка"))
        ime.prefs.edit().putBoolean("suggestions",false).commit()
        put("Вот ашибка ");settle()
        assertNull(suggestion("ошибка"))
        marked(4 until 10)
    }
    @Test fun correctedPreviousWordJoinsPunctuationAndRespectsNextCapital(){
        put("Вот ашибка ");settle()
        suggestion("ошибка")!!.performClick()
        key(".");key("space");key("д")
        unchanged("Вот ошибка. Д")
    }
    @Test fun changingLabelDuringFingerPressCancelsThatTap(){
        put("Вот ашибка ");settle()
        val button=suggestion("ошибка")!!
        button.layout(0,0,180,90)
        val time=android.os.SystemClock.uptimeMillis()
        fun event(action:Int,dt:Long){
            val e=android.view.MotionEvent.obtain(time,time+dt,action,40f,40f,0)
            try{button.dispatchTouchEvent(e)}finally{e.recycle()}
        }
        event(android.view.MotionEvent.ACTION_DOWN,0)
        ime.panel.setCandidates(listOf("слово","другое","новое"),false,snapshot=ime.candidateContext())
        event(android.view.MotionEvent.ACTION_UP,50)
        settle()
        unchanged("Вот ашибка ")
    }
    @Test fun noGuessNeededForAnUnderline(){
        put(strange);settle()
        unchanged(strange);marked(strange.indices)
        assertTrue(marks().single().suggestions.isEmpty())
        assertEquals("ru",marks().single().localeObject?.language)
        assertEquals(null,ime.lexicon!!.correction(strange,"ru"))
    }
    @Test fun noPauseAtBoundaryDoesNotDropTheUnderline(){
        put("Вот ")
        type("$strange с")
        settle()
        unchanged("Вот $strange с")
        marked(4 until 4+strange.length)
        type("лово");settle()
        unchanged("Вот $strange слово")
        marked(4 until 4+strange.length)
    }
    @Test fun fastTypingChecksSeveralCompletedWordsWhenAutocorrectIsOff(){
        ime.prefs.edit().putBoolean("autocorrect",false).commit()
        put("Вот ")
        type("превет мир $strange текст да")
        settle()
        val value="Вот превет мир $strange текст да"
        unchanged(value)
        val start=value.indexOf(strange)
        marked(4 until 10,start until start+strange.length)
        assertTrue(marks().first().suggestions.contains("привет"))
    }
    @Test fun olderWordAndCurrentWordCanBothHaveMarks(){
        ime.prefs.edit().putBoolean("autocorrect",false).commit()
        put("Ещё ")
        type("$strange ашибка")
        settle()
        unchanged("Ещё $strange ашибка")
        marked(4 until 4+strange.length,text.length-6 until text.length)
    }
    @Test fun changesToFocusSelectionOrSettingsCancelPendingStyling(){
        put(strange);type(" с")
        Selection.setSelection(text,0,3)
        ime.onUpdateSelection(text.length,text.length,0,3,-1,-1)
        settle();marked()
        assertEquals(0,Selection.getSelectionStart(text))
        assertEquals(3,Selection.getSelectionEnd(text))
        put(strange);type(" с");put("Другое поле");settle()
        unchanged("Другое поле");marked()
        put(strange);type(" с")
        ime.prefs.edit().putBoolean("spellcheck",false).commit()
        settle();unchanged("$strange с");marked()
    }
    @Test fun longWordAndCursorStayIntactInsideAnExistingParagraph(){
        val value="Раз $strange конец"
        put(value,7)
        val bold=StyleSpan(Typeface.BOLD)
        text.setSpan(bold,4,4+strange.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        settle()
        unchanged(value,7);marked(4 until 4+strange.length)
        val style=text.getSpans(4,4+strange.length,StyleSpan::class.java).single()
        assertEquals(Typeface.BOLD,style.style)
        assertEquals(4,text.getSpanStart(style))
        assertEquals(4+strange.length,text.getSpanEnd(style))
    }
    @Test fun personalAndSensitiveTextNeverReceivesFallbackMarks(){
        for(type in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)){
            put(strange,type=normal or type);settle();unchanged(strange);marked()
        }
        for(value in listOf("@$strange","#$strange","https://$strange","user_$strange","123$strange")){
            put(value);type(" с");settle();unchanged("$value с");marked()
        }
        put(strange+".com",strange.length);settle();marked()
        ime.prefs.edit().putStringSet("personalWords",setOf(strange)).commit()
        put(strange);type(" с");settle();unchanged("$strange с");marked()
    }
    @Test fun suggestionsSwitchDoesNotDisableSpelling(){
        ime.prefs.edit().putBoolean("suggestions",false).commit()
        put("qwrdxvnklxmd",language="en");type(" a");settle()
        unchanged("qwrdxvnklxmd a");marked(0 until 12)
    }
    @Test fun punctuationJoinsAnOwnedSpaceWithoutEatingIntentionalIndentation(){
        for(mark in listOf("?",".","!",",",":",";","…")){
            put("Как дела");key("space");key("layer");key(mark);key("space");key("д");key("а")
            unchanged("Как дела"+mark+if(mark in listOf("?",".","!","…"))" Да" else " да")
        }
        put("Слово ");key("?");unchanged("Слово ?")
        put("Новая строка\n");key("space");key("?");unchanged("Новая строка\n ?")
        put("Начало");key("space");key("enter");unchanged("Начало \n")
        put("строка");key("space");put("другая ");key("?");unchanged("другая ?")
    }
    @Test fun punctuationJoinsAutoCorrectionAndKeepsUndo(){
        put("Превет");key("space");key("layer");key("?")
        unchanged("Привет?")
        key("delete");unchanged("Превет")
        key("space");key("!");unchanged("Превет!")
        put("Прив");ime.pickCandidate("Привет");key("space");key("layer");key("?")
        unchanged("Привет?")
    }
    @Test fun doNotTrimASelectionAnotherEditorOrAPassword(){
        put("Один");key("space")
        text.replace(0,text.length,"Два  ")
        Selection.setSelection(text,text.length)
        key("?");unchanged("Два  ?")
        for(type in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)){
            put("Набор",type=normal or type);key("space");key("?");unchanged("Набор ?")
        }
    }

    private fun spaced(start:Long,gap:Long,third:String){
        ime.keyAt("space",start)
        ime.keyAt("space",start+gap)
        ime.keyAt(third,start+gap+120)
    }
    @Test fun smartSpacingOnlyJoinsRecentGapsBetweenWords(){
        val now=android.os.SystemClock.uptimeMillis()
        put("Вижу");spaced(now,430,"т");unchanged("Вижу т")
        put("Вижу");spaced(now,430,"?");unchanged("Вижу?")
        put("Вижу");spaced(now,150,"в");unchanged("Вижу. В")
        put("Вижу");spaced(now,1100,"т");unchanged("Вижу  т")
        put("Вижу");ime.keyAt("space",now);ime.keyAt("space",now+430)
        ime.keyAt("в",now+2500);unchanged("Вижу  в")
        put("\n");spaced(now,430,"д");unchanged("\n  Д")
        put("Слово");ime.keyAt("space",now);ime.keyAt("space",now+430);ime.keyAt("space",now+900)
        ime.keyAt("д",now+1050);unchanged("Слово   д")
        put("Начало  ");key("в");unchanged("Начало  в")
        put("Пример");ime.keyAt("space",now);ime.keyAt("space",now+510)
        text.replace(0,text.length,"Второй  ")
        Selection.setSelection(text,text.length);ime.keyAt("в",now+580);unchanged("Второй  в")
        ime.prefs.edit().putBoolean("smartSpacing",false).commit()
        put("Снова");spaced(now,430,"д");unchanged("Снова  д")
        put("Снова");key("space");key("layer");key("?");unchanged("Снова ?")
    }
    @Test fun touchedPunctuationLeavesAWordAndARealAddressIntact(){
        for(token in listOf("https://site.test","@пример","user_id","555","15:00")){
            put(token);key("space");key("layer");key("?")
            unchanged("$token ?")
        }
        put("Было");key("space");key("layer");key("?");key("space");type("да")
        unchanged("Было? Да")
    }
    @Test fun savingAnUnknownWordAndContinuingRemovesTheMark(){
        put(strange);settle();marked(strange.indices)
        ime.keepPersonalWord(strange)
        settle();unchanged(strange);marked()
        key("space");key("с");settle();unchanged("$strange с");marked()
    }
    @Test fun asynchronousOldResultCannotTouchAChangedContext(){
        put("Раз ");type("$strange с")
        text.replace(0,3,"Два")
        Selection.setSelection(text,text.length)
        ime.refreshCandidates();settle()
        unchanged("Два $strange с");marked()
    }
    @Test fun switchingToAnotherFieldCancelsOldResultsEvenIfTheTextMatches(){
        put(strange);type(" с")
        ime.onFinishInput()
        put("$strange с",type=normal or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        settle();unchanged("$strange с");marked()
    }
    @Test fun linksAreNeverReplacedWithStyledText(){
        put(strange)
        val link=android.text.style.URLSpan("https://example.org")
        text.setSpan(link,0,text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        type(" с");settle()
        unchanged("$strange с");marked()
        assertEquals(0,text.getSpanStart(link));assertEquals(strange.length,text.getSpanEnd(link))
    }
}

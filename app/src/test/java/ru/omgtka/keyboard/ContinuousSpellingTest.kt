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

    private fun moveTo(pos:Int) {
        val old=Selection.getSelectionEnd(text)
        Selection.setSelection(text,pos)
        ime.onUpdateSelection(old,old,pos,pos,-1,-1)
        ime.refresh()
        settle()
    }
    @Test fun fullFormsAreOfferedWithoutOverwritingAnInformalMessage(){
        val dict=ime.lexicon!!
        for((raw,full) in listOf("спс" to "спасибо","седня" to "сегодня","щас" to "сейчас",
            "ничё" to "ничего","ваще" to "вообще","пжлст" to "пожалуйста","чёто" to "что-то")){
            for(level in T9Level.entries)assertNull(raw,dict.correction(raw,"ru",level=level))
            assertEquals(raw,full,dict.suggestions(raw,"ru").first())
            put("так $raw");settle();marked()
            assertNotNull(raw,suggestion(full));key("space");unchanged("так $raw ")
        }
        put("Щас");settle();suggestion("Сейчас")!!.performClick();unchanged("Сейчас ")
        put("@спс");settle();assertNull(suggestion("спасибо"));key("space");unchanged("@спс ")
    }

    @Test fun questionEndingsNeedDictionaryEvidenceAndAnUnambiguousForm(){
        val dict=ime.lexicon!!
        for((raw,full) in listOf("можеш" to "можешь","напишеш" to "напишешь","видиш" to "видишь",
            "помниш" to "помнишь","слышиш" to "слышишь","подскажеш" to "подскажешь",
            "встречаешся" to "встречаешься","общаються" to "общаются","кажеться" to "кажется")){
            assertEquals(raw,full,dict.correction(raw,"ru"))
            assertNull(raw,dict.correction(raw,"ru",level=T9Level.CAREFUL))
            put("ты $raw");key("?");unchanged("ты $full?")
            key("delete");unchanged("ты $raw")
        }
        for (raw in listOf("малыш","камыш","афиш","крыш","лишь","хочешь","решишься","нравиться",
            "нравится","учиться","учится","приходиться","готовиться","смеяться","стараться","болеть",
            "находиться","понадобиться","встретиться","получится","получиться","смеётся","бояться")){
            assertNull(raw,dict.correction(raw,"ru"))
        }
        put("он @видиш");key("space");unchanged("он @видиш ")
        ime.prefs.edit().putStringSet("personalWords",setOf("видиш")).commit()
        put("ты видиш");key("space");unchanged("ты видиш ")
    }

    @Test fun frequentWordsKeepInflectionsDuringFastInputAndColdStart(){
        val dict=ime.lexicon!!
        for((raw,full) in listOf("прийдём" to "придём","прийдешь" to "придешь","прийдётся" to "придётся",
            "прийдя" to "придя","колличество" to "количество","колличеством" to "количеством",
            "количесто" to "количество","следущему" to "следующему","будующую" to "будущую",
            "рассчёт" to "расчёт","рассчет" to "расчет","оффициально" to "официально")){
            assertEquals(raw,full,dict.correction(raw,"ru"))
            assertEquals(raw,full,CommonCorrections.lookup(ime.assets,raw,"ru","").automatic)
        }
        for (raw in listOf("прийти","прийтись","прийти-то","след","рассчитывать","расчёт","будущая","количество"))
            assertNull(raw,dict.correction(raw,"ru"))
    }

    @Test fun typicalVerbMistakesKeepTensePersonAndNumber(){
        val dict=ime.lexicon!!
        for((raw,expected) in listOf("зделают" to "сделают","зделает" to "сделает","зделанная" to "сделанная",
            "пробывала" to "пробовала","попробывали" to "попробовали","зависило" to "зависело",
            "зависить" to "зависеть","пришол" to "пришёл","ушол" to "ушёл","нашол" to "нашёл",
            "дошол" to "дошёл","вышол" to "вышел","людми" to "людьми")){
            assertEquals(raw,expected,dict.correction(raw,"ru"))
            assertEquals(raw,expected,CommonCorrections.lookup(ime.assets,raw,"ru","").automatic)
            put("вот $raw");key("space");unchanged("вот $expected ")
            key("delete");unchanged("вот $raw")
        }
        for(raw in listOf("зависит","зависим","зависишь","пробы","пробует","пробую","делают","делаешь",
            "прошло","нашли","сделала","сделают","местоимение","ченить","чёнить","чонить")){
            assertNull(raw,dict.correction(raw,"ru"))
        }
        assertEquals("что-нибудь",dict.suggestions("ченить","ru").first())
    }

    @Test fun englishPronounIsCapitalizedAndUndoableInsideASentence(){
        for(raw in listOf("i","i'm","i’ll","i’d","i've")){
            put("and $raw",language="en");key("space")
            unchanged("and I"+raw.drop(1)+" ")
            key("delete");unchanged("and $raw")
            key("space");unchanged("and $raw ")
        }
        for (raw in listOf("https://a/i","@i","foo.i","name_i","iOS","iPhone","I","I’m")){
            put(raw,language="en");key("space");unchanged("$raw ")
        }
        put("i@example.com",1,language="en");key("space");unchanged("i @example.com",2)
    }

    @Test fun revisitingTheLastAutocorrectionRestoresItWithoutTouchingTheNextWord(){
        ime.prefs.edit().putBoolean("caps",false).commit()
        for((raw,corrected) in listOf("превет" to "привет","пожалуста" to "пожалуйста",
            "както" to "как-то","иван" to "Иван","санкт петербург" to "Санкт-Петербург",
            "в нижнем новгороде" to "в Нижнем Новгороде")){
            val keep=if(raw.startsWith("в "))"в " else ""
            val original=raw.removePrefix(keep)
            put("вот "+raw);key("space");type("мир");settle()
            unchanged("вот "+corrected+" мир")
            moveTo(4+keep.length+2)
            assertNotNull(raw,suggestion("Вернуть «$original»"))
            suggestion("Вернуть «$original»")!!.performClick();settle()
            unchanged("вот "+raw+" мир",4+raw.length)
            assertNull(suggestion("Вернуть «$original»"))
        }
    }

    @Test fun staleUndoCannotFollowAnEditAnotherFieldOrExpiredTimer(){
        ime.prefs.edit().putBoolean("caps",false).commit()
        put("я превет");key("space");type("люди");moveTo(3)
        val button=suggestion("Вернуть «превет»")!!
        text.replace(0,1,"а")
        button.performClick();settle();unchanged("а привет люди",3)
        put("я привет люди",3);settle();assertNull(suggestion("Вернуть «превет»"))
        put("вот иван");key("space");type("здесь");moveTo(6)
        assertNotNull(suggestion("Вернуть «иван»"))
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(46))
        ime.refresh();settle();assertNull(suggestion("Вернуть «иван»"))
        ime.restoreOriginal();unchanged("вот Иван здесь",6)
        put("иван");key("space");type("както есть");moveTo(2)
        assertNull(suggestion("Вернуть «иван»"))
        moveTo(8);assertNotNull(suggestion("Вернуть «както»"))
        put("вот иван");key("space");type("здесь");moveTo(6)
        text.setSpan(android.text.style.URLSpan("https://example.test"),4,8,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ime.restoreOriginal();unchanged("вот Иван здесь",6)
    }

    @Test fun editorMayDeclineNativeCorrectionFeedbackWithoutRepeatingText(){
        val corrections=mutableListOf<android.view.inputmethod.CorrectionInfo>()
        ime.input=object:BaseInputConnection(View(ime),true){
            override fun commitCorrection(value:android.view.inputmethod.CorrectionInfo):Boolean {
                corrections.add(value)
                if(corrections.size>1)throw UnsupportedOperationException()
                return false
            }
        }
        put("вот иван");key("space");unchanged("вот Иван ")
        assertEquals(4,corrections.single().offset)
        assertEquals("иван",corrections.single().oldText.toString())
        assertEquals("Иван",corrections.single().newText.toString())
        put("вот както");key("space");unchanged("вот как-то ")
        assertEquals(2,corrections.size)
        put("@иван");key("space");unchanged("@иван ")
        put("иван",type=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        key("space");unchanged("иван ")
        assertEquals(2,corrections.size)
    }
    @Test fun capitalizationPreviewsCommitTogetherAndUndoOnce(){
        ime.prefs.edit().putBoolean("caps",false).commit()
        put("я пишу ");type("сергею");settle()
        unchanged("я пишу сергею");marked()
        assertEquals("Заменить по пробелу",suggestion("Сергею")!!.stateDescription)
        key("space");settle();unchanged("я пишу Сергею ");marked()
        key("delete");settle();unchanged("я пишу сергею")
        key("space");unchanged("я пишу сергею ")
        type("иван ");unchanged("я пишу сергею Иван ")
        put("живу в ");type("нижнем новгороде");settle()
        suggestion("Нижнем Новгороде")!!.performClick();unchanged("живу в Нижнем Новгороде ")
        key("delete");unchanged("живу в нижнем новгороде")
        key("space");unchanged("живу в нижнем новгороде ")
        put("я в нижнем новгороде");settle()
        suggestion("нижнем новгороде")!!.performClick();unchanged("я в нижнем новгороде ")
    }

    @Test fun readyAtStartupWithOrWithoutSuggestionsAndWithAllThreeLevels(){
        val saved=ime.lexicon
        try {
            for(index in listOf(null,saved))for(level in T9Level.entries){
                ime.lexicon=index
                ime.prefs.edit().putBoolean("caps",false).putString("t9Level",level.id)
                    .putBoolean("suggestions",false).putBoolean("spellcheck",false).commit()
                put("");type("иван из москвы както напишет комунибудь порусски ")
                unchanged("Иван из Москвы как-то напишет кому-нибудь по-русски ")
                put("наконецто");key("!");unchanged("наконец-то!")
                key("delete");unchanged("наконецто")
                put("ветер из санкт-петербурга");key("space");unchanged("ветер из Санкт-Петербурга ")
                put("тут кто нибудь");key("space");unchanged("тут кто-нибудь ")
                put("",language="en");type("hi john in new york ");unchanged("hi John in New York ")
            }
        }finally{ime.lexicon=saved}
    }

    @Test fun namesAndHyphensWorkWithEveryMessageEditorRegardlessOfItsPackage(){
        for(owner in listOf("org.example.one","org.example.two","com.instagram.android","")){
            for(flags in listOf(normal,0x2ac001,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)){
                direct(owner=owner,flags=flags);type("привет иван из казани ктонибудь не нало ")
                unchanged("привет Иван из Казани кто-нибудь не надо ")
            }
        }
        direct("по русски");key("space");unchanged("по-русски ")
        direct("живу в санкт петербурге");key("space");unchanged("живу в Санкт-Петербурге ")
        key("delete");unchanged("живу в санкт петербурге")
        key("space");unchanged("живу в санкт петербурге ")
    }

    @Test fun separateAmbiguousWordsRequireExplicitChoiceAndUndoRestoresTheWholeTail(){
        put("знаю как то");settle();unchanged("знаю как то")
        assertNotNull(suggestion("как-то"))
        key("space");unchanged("знаю как то ")
        put("знаю как то");settle();suggestion("как-то")!!.performClick();settle()
        unchanged("знаю как-то ")
        suggestion("Вернуть «как то»")!!.performClick();unchanged("знаю как то ")
        key(",");unchanged("знаю как то,")
        put("по новому");key("space");type("адресу ");unchanged("по новому адресу ")
        put("по моему");key("space");type("плану ");unchanged("по моему плану ")
        put("окно давно не мыто");key("space");unchanged("окно давно не мыто ")
    }

    @Test fun dictionaryExceptionsShortcutsAndDisabledAutocorrectTakePriority(){
        ime.prefs.edit().putBoolean("autocorrect",false).commit()
        put("здесь иван");settle();assertNotNull(suggestion("Иван"))
        key("space");unchanged("здесь иван ")
        put("напиши комунибудь");key("space");unchanged("напиши комунибудь ")
        ime.prefs.edit().putBoolean("autocorrect",true).putStringSet("personalWords",setOf("иван","както","москва")).commit()
        put("здесь иван");key("space");unchanged("здесь иван ")
        put("както");key("space");unchanged("както ")
        put("москва");key("space");unchanged("москва ")
        ime.prefs.edit().remove("personalWords").putString("replacements","{\"иван\":\"Иван Иванович\",\"както\":\"так\"}").commit()
        put("там иван");key("space");unchanged("там Иван Иванович ")
        put("вот както");key("space");unchanged("вот так ")
    }

    @Test fun clippedOrStaleOffsetsMustNeverMarkAnUnrelatedPartOfTheDraft(){
        ime.input=object:BaseInputConnection(View(ime),true){
            override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText?=null
        }
        put("thsi ABCDE",4,language="en")
        ime.selectedStart=10;ime.selectedEnd=10
        ime.applySpelling(ime.candidateContext(),listOf("this"))
        unchanged("thsi ABCDE",4);marked()
        ime.selectedStart=4;ime.selectedEnd=4
        ime.applySpelling(ime.candidateContext(),listOf("this"))
        unchanged("thsi ABCDE",4);marked(0 until 4)
        ime.input=object:BaseInputConnection(View(ime),true){
            override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int)=
                android.view.inputmethod.SurroundingText("иван",4,4,1)
        }
        for(v in listOf("диван","@иван")){
            put(v);ime.pickCandidate("Иван");unchanged(v)
            key("space");unchanged("$v ")
        }
    }

    @Test fun aRejectedNextWordDoesNotEatExistingSpacesOrLeaveAFragment(){
        for(v in listOf("thank ", "thank  Tom")){
            for(extra in 0..2){
                text.filters=emptyArray()
                put(v,6,language="en")
                text.filters=arrayOf(android.text.InputFilter.LengthFilter(v.length+extra))
                ime.pickCandidate("you")
                assertEquals(v,text.toString())
            }
        }
        for(v in listOf("иван","превет")){
            text.filters=emptyArray()
            put(v)
            text.filters=arrayOf(android.text.InputFilter.LengthFilter(v.length))
            key("space");unchanged(v)
            ime.restoreOriginal();unchanged(v)
        }
    }

    @Test fun aFilteredSwipeCannotClaimAnExistingWordOrLeaveAPartialDuplicate(){
        for(extra in 0..5){
            text.filters=emptyArray()
            put("say hello",language="en")
            text.filters=arrayOf(android.text.InputFilter.LengthFilter(9+extra))
            ime.swipe("helo".toList());settle()
            unchanged("say hello")
            key("delete");unchanged("say hell")
        }
        text.filters=emptyArray()
        put("say hello",language="en");ime.swipe("helo".toList());settle()
        unchanged("say hello hello");key("delete");unchanged("say hello")
    }

    @Test fun aSwipeBetweenWordsDoesNotConsumeTheWordToTheRight(){
        put("say there",4,language="en")
        ime.swipe("helo".toList());settle()
        unchanged("say hello there",10)
        ime.pickCandidate("hello");unchanged("say hello there",10)
        key("delete");unchanged("say there",4)
        put("say there",4,language="en")
        ime.swipe("helo".toList());settle()
        key(".");unchanged("say hello. there",11)
    }

    @Test fun doubleSpaceNextToAnExistingWordPreservesTheSeparatorWhenFull(){
        for(limit in listOf(11,12)){
            text.filters=emptyArray()
            put("hel world",3,language="en")
            text.filters=arrayOf(android.text.InputFilter.LengthFilter(limit))
            ime.pickCandidate("hello");unchanged("hello world",6)
            ime.keyAt("space",1000);ime.keyAt("space",1150)
            if(limit==11)unchanged("hello world",6) else unchanged("hello. world",7)
            key("delete");unchanged("hel world",4)
        }
    }

    @Test fun legacySlidingWindowsCanProveARealSwipeButNeverClaimAnIdenticalOldTail(){
        ime.input=object:BaseInputConnection(View(ime),true){
            override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText?=null
        }
        val intro=(1..128).joinToString(" "){ "entry"+it }
        put(intro,language="en");ime.swipe("helo".toList());settle()
        unchanged(intro+" hello");key("delete");unchanged(intro)
        val repeated=" hello".repeat(100)
        put(repeated,language="en")
        text.filters=arrayOf(android.text.InputFilter.LengthFilter(repeated.length))
        ime.swipe("helo".toList());settle()
        unchanged(repeated);key("delete");unchanged(repeated.dropLast(1))
    }

    @Test fun punctuationAfterPickingAMiddleWordKeepsItsSeparator(){
        for(v in listOf("hel world","hellp world")){
            for(mark in listOf(".",",","?")){
                put(v,3,language="en")
                ime.pickCandidate("hello")
                key(mark);unchanged("hello$mark world",7)
                key("delete");unchanged(v,v.indexOf(' ')+1)
                put(v,3,language="en")
                ime.pickCandidate("hello")
                key(mark);key("space");unchanged("hello$mark world",7)
            }
        }
    }

    @Test fun lengthLimitNeverTurnsACorrectionIntoATruncatedWord(){
        for((raw,correction) in listOf("както" to "как-то","пожалуста" to "пожалуйста",
            "немогу" to "не могу","небыло" to "не было")){
            for(extra in 0..2){
                text.filters=emptyArray()
                val start="здесь "
                val suffix="!"
                val value=start+raw
                put(value+suffix,value.length)
                text.filters=arrayOf(android.text.InputFilter.LengthFilter(value.length+suffix.length+extra))
                key("space")
                val expected=start+if(extra==2)correction+" " else raw+if(extra==1)" " else ""
                unchanged(expected+suffix,expected.length)
                if(extra==2){key("delete");unchanged(value+suffix,value.length)}
            }
        }
        text.filters=emptyArray()
        put("начало прив")
        text.filters=arrayOf(android.text.InputFilter.LengthFilter(text.length+1))
        ime.pickCandidate("привет")
        unchanged("начало прив")
        text.filters=emptyArray()
        put("Пожалуста ")
        text.filters=arrayOf(android.text.InputFilter.LengthFilter(text.length))
        ime.pickCompleted(ime.candidateContext(),"Пожалуста","Пожалуйста")
        unchanged("Пожалуста ")
    }

    @Test fun revisitingAShorterCorrectionInAFullFieldCannotDamageTheWordOrItsNeighbors(){
        for((raw,corrected) in listOf("прийду" to "приду","спасибоо" to "спасибо")){
            val start="тут "
            val tail="!"
            val original=start+raw
            text.filters=emptyArray()
            put(original+tail,original.length)
            text.filters=arrayOf(android.text.InputFilter.LengthFilter(text.length))
            key("space");unchanged(start+corrected+" "+tail,original.length)
            moveTo(start.length+2)
            suggestion("Вернуть «$raw»")!!.performClick();settle()
            unchanged(start+corrected+" "+tail,start.length+corrected.length)
            text.filters=emptyArray()
            put(original+tail,original.length)
            key("space");moveTo(start.length+2)
            suggestion("Вернуть «$raw»")!!.performClick();settle()
            unchanged(original+" "+tail,original.length)
        }
    }

    @Test fun aFullFieldCannotSplitAnImmediateUndoOrRemoveAnExtraLetter(){
        for(keyName in listOf("strip","delete")){
            text.filters=emptyArray()
            put("я прийду!",8)
            text.filters=arrayOf(android.text.InputFilter.LengthFilter(9))
            key("space");unchanged("я приду !",8)
            if(keyName=="strip"){
                ime.restoreOriginal()
                unchanged("я приду !",8)
            }else{
                key("delete");unchanged("я прийду!",8)
            }
        }
    }

    @Test fun nameFieldsCapitalizeInitialsWithoutReplacingNamesOrLearning(){
        val name=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
        put("",type=name)
        type("анна-мария превет алексеевна ");settle()
        unchanged("Анна-Мария Превет Алексеевна ")
        marked();assertNull(suggestion("Привет"))
        put("",type=name or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,language="en")
        type("anne o'neil");unchanged("Anne O'Neil")
        put("Уже ",type=name)
        key("shift");type("де голль");unchanged("Уже де Голль")
        put("Аня Олег",type=name)
        moveTo(4);assertEquals(1,ime.shift)
        moveTo(5);assertEquals(0,ime.shift)
        moveTo(0);assertEquals(1,ime.shift)
        ime.prefs.edit().putBoolean("caps",false).commit()
        put("",type=name)
        type("анна-мария превет");unchanged("анна-мария превет")
    }

    @Test fun capitalizationRequestedByFormsStopsAtPrivateFieldsAndDoesNotLeak(){
        val words=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        put("",type=words)
        type("новая улица");unchanged("Новая Улица")
        for(variation in listOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,InputType.TYPE_TEXT_VARIATION_URI,
                InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_FILTER)){
            put("",type=words or variation);type("новая улица");unchanged("новая улица")
        }
        ime.editor.hintText="Код подтверждения"
        put("",type=words);type("код здесь");unchanged("код здесь")
        ime.editor.hintText=null
        put("",type=normal);type("новая улица");unchanged("Новая улица")
    }

    @Test fun metadataForTextualCodesBlocksPredictionsAndLeavesAutofillToAndroid(){
        for((id,hint) in listOf("otp" to null,"sms_code" to null,"verificationCodeInput" to null,"pinField" to null,
            "2fa_code" to null, null to "Код подтверждения",null to "Введите код из СМС",
            null to "One-time code", null to "Enter your verification code",null to "Код безопасности")){
            ime.editor.fieldName=id
            ime.editor.hintText=hint
            direct("ivan",lang="en",flags=normal,options=android.view.inputmethod.EditorInfo.IME_FLAG_FORCE_ASCII)
            assertTrue(id?:hint,ime.privateField)
            settle();assertNull(suggestion("Ivan"));key("space");unchanged("ivan ")
            direct("thsi",lang="en");key("space");unchanged("thsi ")
            direct("москва");key("space");unchanged("москва ")
        }
        ime.editor.fieldName="pinnedComment"
        ime.editor.hintText="Напишите сообщение"
        direct("иван");assertFalse(ime.privateField);key("space");unchanged("Иван ")
        for(raw in listOf("https://example.test/(ivan","example[ivan","id123(ivan","@name«ivan")){
            direct(raw,lang="en");key("space");unchanged(raw+" ")
        }
    }

    @Test fun linksAreProtectedDuringManualCorrectionAndUndoAndFormattingSurvivesMidword(){
        put("превет",3)
        val linked=android.text.style.URLSpan("https://example.test")
        text.setSpan(linked,0,6,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ime.pickCandidate("привет");unchanged("превет",3)
        assertEquals(0,text.getSpanStart(linked))
        put("превет",3)
        val bold=StyleSpan(Typeface.BOLD)
        text.setSpan(bold,0,6,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ime.pickCandidate("привет");unchanged("привет ")
        assertEquals(0,text.getSpanStart(bold));assertEquals(6,text.getSpanEnd(bold))
        put("иван");key("space");unchanged("Иван ")
        text.setSpan(linked,0,4,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        ime.restoreOriginal();unchanged("Иван ")
        assertEquals(0,text.getSpanStart(linked))
    }
    @Test fun ordinaryWordsLinksCredentialsAndSelectionsRemainUnderUserControl(){
        for(raw in listOf("нет света","новый роман","появилась надежда","вера в себя","я машу","в мире",
            "на этом поле","напиши @иван","#москва","https://санкт-петербург","123москва","фото_както","НАПРИМЕР","КаКТо")){
            put(raw);key("space");unchanged(raw+" ")
        }
        for(flag in listOf(InputType.TYPE_TEXT_VARIATION_URI,InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,InputType.TYPE_TEXT_VARIATION_FILTER,
            InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE,InputType.TYPE_TEXT_VARIATION_PERSON_NAME)){
            for(raw in listOf("иван","както","санкт петербург")){
                put(raw,type=normal or flag);key("space");unchanged(raw+" ")
            }
        }
        put("москва.ру",6);key("space");unchanged("москва .ру",7)
        put("иванов",4);key("space");unchanged("иван ов",5)
        put("в иван xxx");Selection.setSelection(text,6,text.length)
        key("space");unchanged("в иван ")
    }

    @Test fun richTextKeepsBoldAndNeverReplacesClickableText(){
        put("мой друг иван")
        val bold=StyleSpan(Typeface.BOLD)
        text.setSpan(bold,9,13,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        key("space");unchanged("мой друг Иван ")
        assertEquals(9,text.getSpanStart(bold));assertEquals(13,text.getSpanEnd(bold))
        key("delete");unchanged("мой друг иван")
        assertEquals(9,text.getSpanStart(bold));assertEquals(13,text.getSpanEnd(bold))
        put("здесь иван")
        val link=android.text.style.URLSpan("https://example.test")
        text.setSpan(link,6,10,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        key("space");unchanged("здесь иван ");assertEquals(6,text.getSpanStart(link))
    }

    @Test fun suggestionsNeverEraseTheNextWordOrBreakLinksAndContractions(){
        for((raw,at) in listOf("thank Tom" to 6,"hello" to 0,"test@example.com" to 5,
            "@hel" to 4,"hel.com" to 3,"https://hel" to 11,"id_hel" to 6)){
            put(raw,at,language="en");settle()
            ime.pickCandidate("you");unchanged(raw,at)
        }
        for(raw in listOf("hel world","hellp world")){
            put(raw,3,language="en");ime.pickCandidate("hello");unchanged("hello world",6)
            key("delete");unchanged(raw,raw.indexOf(' ')+1)
            put(raw,3,language="en");ime.pickCandidate("hello");key("space");unchanged("hello world",6)
        }
        assertEquals("don’t",SpellingTarget.at("don","’t agree")!!.word)
        assertEquals("don't",SpellingTarget.at("don","'t agree")!!.word)
        assertEquals("yes",SpellingTarget.at("‘yes","’")!!.word)
        assertEquals("лайков",RussianChatCompletions.suggest("лай","сколько ").first())
        assertNotEquals("лайков",RussianChatCompletions.suggest("лай","@сколько ").first())
        assertNotEquals("лайков",RussianChatCompletions.suggest("лай","сколько\n").first())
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

    @Test fun conflictingChatFlagsOfferCorrectionsAndRespectDisabledAutocorrect(){
        val chat=0x2ac001
        ime.prefs.edit().putBoolean("caps",false).putBoolean("autocorrect",false).commit()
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

    @Test fun identicalMessageFieldsWorkAcrossApplicationsAndResetBetweenSessions(){
        direct("не нало");key("space");unchanged("не надо ")
        for(other in listOf("test.editor","com.instagram.android.other","my.com.instagram.android")){
            direct("не нало",owner=other);key("space");unchanged("не надо ")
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

package ru.omgtka.keyboard

import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34,35],qualifiers="w390dp-h844dp-mdpi")
class EverydayTypingTest {
    private lateinit var ime: KeyboardUnitTest.FakeIme
    private lateinit var controller: org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
    private val keys get() = ime.panel.keys
    private val text get() = ime.input.editable!!

    @Before fun init() {
        controller = Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create()
        ime = controller.get()
        ime.prefs.edit().clear().putBoolean("haptic",false).commit()
        ime.input = BaseInputConnection(View(ime),true)
        Selection.setSelection(text,0)
        ime.onStartInput(ime.editor,false)
        ime.onCreateInputView()
        ime.lexicon = LexiconCache.get(ime)
        keys.layout(0,0,390,216)
        set("Привет")
    }
    @After fun close() { controller.destroy() }
    private fun set(value:String) {
        text.replace(0,text.length,value)
        Selection.setSelection(text,text.length)
        ime.editor.initialSelStart=text.length
        ime.editor.initialSelEnd=text.length
        ime.onStartInput(ime.editor,false)
        ime.refresh()
    }
    private fun key(value:String) {
        ime.key(value)
        ime.selectedStart=Selection.getSelectionStart(text)
        ime.selectedEnd=Selection.getSelectionEnd(text)
    }
    private fun hit(value:String) = keys.hits.first { it.key.value == value }.rect
    private fun touch(x:Float,y:Float,dx:Float=0f,dy:Float=0f) {
        val start = SystemClock.uptimeMillis()
        fun event(action:Int,dt:Long,px:Float,py:Float) {
            val e=MotionEvent.obtain(start,start+dt,action,px,py,0)
            try { keys.onTouchEvent(e) } finally { e.recycle() }
        }
        event(MotionEvent.ACTION_DOWN,0,x,y)
        if (dx!=0f || dy!=0f) event(MotionEvent.ACTION_MOVE,25,x+dx,y+dy)
        event(MotionEvent.ACTION_UP,45,x+dx,y+dy)
    }
    private fun tap(value:String) = hit(value).let { touch(it.centerX(),it.centerY()) }

    @Test fun everyVisibleKeyOwnsItsWholeWidthInAllLayouts() {
        for (width in listOf(320,390,460,840)) {
            keys.layout(0,0,width,216)
            for (language in listOf("ru","en")) for (page in 0..2) {
                ime.lang=language
                ime.layer=page
                ime.panel.updateKeys()
                for (h in keys.hits) for (x in listOf(h.rect.left+0.5f,h.rect.centerX(),h.rect.right-0.5f)) {
                    assertEquals("$width $language $page at $x",h.key.value,keys.nearest(x,h.rect.centerY())?.key?.value)
                }
            }
        }
    }

    @Test fun spaceBothEdgesTypeSpacesAndEnterStillWorks() {
        val space=hit("space")
        touch(space.right-1,space.centerY())
        assertEquals("Привет ",text.toString())
        tap("м")
        touch(space.left+1,space.centerY())
        assertEquals("Привет м ",text.toString())
        tap("enter")
        assertTrue(text.toString().endsWith("\n"))
    }

    @Test fun driftFromSpaceCannotTurnIntoEnter() {
        val space=hit("space")
        touch(space.right-4,space.centerY(),19f)
        assertEquals("Привет ",text.toString())
    }

    @Test fun shortDriftAcrossTwoKeysIsAnOrdinaryTap() {
        val p=hit("п")
        touch(p.centerX(),p.centerY(),32f)
        assertFalse(ime.isDecodingGesture)
        assertEquals("Приветп",text.toString())
    }

    @Test fun fullStopSpaceReturnsToLettersAndCapitalizesExactlyOnce() {
        tap("layer")
        tap(".")
        tap("space")
        assertEquals(0,ime.layer)
        tap("П")
        tap("р")
        assertEquals("Привет. Пр",text.toString())
    }

    @Test fun accessibilityReceivesTheCurrentLayoutIncludingCaseChanges() {
        val provider=checkNotNull(keys.accessibilityNodeProvider)
        fun labels()=keys.hits.indices.map { checkNotNull(provider.createAccessibilityNodeInfo(keys.virtualIdFor(it))).text.toString() }
        fun changed() {
            val event=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            event.contentChangeTypes=AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT
            keys.onInitializeAccessibilityEvent(event)
            assertTrue(event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE != 0)
            assertTrue(event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT != 0)
        }
        for(lang in listOf("ru","en")){
            ime.prefs.edit().putString("language",lang).commit()
            set(if(lang=="ru")"Привет" else "Hello")
            val initial=if(lang=="ru")"м" else "w"
            val first=labels()
            assertTrue(initial in first)
            assertFalse("." in first)
            tap("layer")
            changed()
            assertTrue("." in labels())
            assertTrue((if(lang=="ru")"АБВ" else "ABC") in labels())
            tap(".");tap("space")
            changed()
            assertEquals(initial.uppercase(),labels()[first.indexOf(initial)])
            tap(initial.uppercase())
            changed()
            assertEquals(initial,labels()[first.indexOf(initial)])
        }
        val click=AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED)
        keys.onInitializeAccessibilityEvent(click)
        assertEquals(0,click.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE)
    }

    @Test fun accessibilityFocusMovesClearsAndCannotActivateAnOldLayout() {
        val provider=checkNotNull(keys.accessibilityNodeProvider)
        fun id(s:String)=keys.virtualIdFor(keys.hits.indexOfFirst { it.key.value==s }.also { assertTrue(it>=0) })
        fun info(i:Int)=checkNotNull(provider.createAccessibilityNodeInfo(i))
        fun focus(i:Int)=provider.performAction(i,AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null)
        fun clear(i:Int)=provider.performAction(i,AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS,null)
        fun focused()=provider.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        val first=id("п")
        val second=id("р")
        assertNull(focused())
        assertTrue(focus(first))
        assertTrue(info(first).isAccessibilityFocused)
        assertFalse(focus(first))
        assertTrue(focus(second))
        assertFalse(info(first).isAccessibilityFocused)
        assertEquals("р",focused()?.text?.toString())
        assertFalse(clear(first))
        assertTrue(clear(second))
        assertNull(focused())
        assertFalse(clear(second))
        assertTrue(focus(first))
        val last=keys.virtualIdFor(keys.hits.lastIndex)
        assertTrue(provider.performAction(id("layer"),AccessibilityNodeInfo.ACTION_CLICK,null))
        assertNull(focused())
        assertNull(provider.createAccessibilityNodeInfo(last))
        assertFalse(provider.performAction(last,AccessibilityNodeInfo.ACTION_CLICK,null))
        assertTrue(provider.performAction(id("."),AccessibilityNodeInfo.ACTION_CLICK,null))
        assertTrue(provider.performAction(id("space"),AccessibilityNodeInfo.ACTION_CLICK,null))
        assertTrue(provider.performAction(id("М"),AccessibilityNodeInfo.ACTION_CLICK,null))
        assertEquals("Привет. М",text.toString())
    }

    @Test fun capitalizationIsAppliedToTheCommittedLetter() {
        key(".")
        key("space")
        key("м")
        key("и")
        assertEquals("Привет. Ми",text.toString())
    }

    @Test fun closingPunctuationAndOpeningQuotesKeepCapitalization() {
        for (ending in listOf(".» ", "?” ", "!\u00a0", "… ", ". «", ". (", "\u2028", "\n  ")) {
            set("Привет"+ending)
            assertEquals(ending,1,ime.shift)
            key("д")
            key("а")
            assertEquals(ending,"Привет"+ending+"Да",text.toString())
        }
    }

    @Test fun fastDoubleSpaceAndNewlineCapitalizeNextWord() {
        key("space");key("space");key("в");key("о")
        assertEquals("Привет. Во",text.toString())
        key("enter");key("д");key("а")
        assertEquals("Привет. Во\nДа",text.toString())
    }

    @Test fun disabledCapsManualOverrideAndPrivateInputAreRespected() {
        key(".");key("space");key("shift");key("д")
        assertEquals("Привет. д",text.toString())
        ime.prefs.edit().putBoolean("caps",false).commit()
        set("Привет. ");key("п")
        assertEquals("Привет. п",text.toString())
        ime.prefs.edit().putBoolean("caps",true).commit()
        for (flag in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            ime.editor.inputType=InputType.TYPE_CLASS_TEXT or flag
            set("п. ");key("а")
            assertEquals("п. а",text.toString())
        }
    }

    @Test fun suggestionsDisabledByEditorDoNotDisableSentenceCaps() {
        ime.editor.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE
        set("превет")
        key(".");key("space");key("в")
        assertEquals("превет. В",text.toString())
    }

    @Test fun virtualSpaceFromSuggestionDoesNotLeavePunctuationOnAnotherLine() {
        for (mark in listOf(".",",","!","?","…",":",";")) {
            set("Прив")
            ime.pickCandidate("Привет")
            key(mark)
            assertEquals(mark,"Привет"+mark,text.toString())
        }
        set("Прив");ime.pickCandidate("Привет");key("space");key("д")
        assertEquals("Привет д",text.toString())
        set("Прив");ime.pickCandidate("Привет");key("enter");key("д")
        assertEquals("Привет\nД",text.toString())
        set("Привет ");key(".")
        assertEquals("Привет .",text.toString())
    }

    @Test fun guardOrdinaryRussianInflectionsAndConversation() {
        val words=listOf("встречку","сменку","огроменный","задолбали","рождений","приглушения",
            "мейк","интернетам","клаву","Ашан","алиас","чуть","ооочень","впрямь","наработает")
        val changed=words.mapNotNull { word->ime.lexicon!!.correction(word,"ru")?.let { word+" → "+it } }
        assertTrue(changed.toString(),changed.isEmpty())
    }

    @Test fun commonTyposCorrectButAmbiguousWordsOnlyOfferChoices() {
        val dictionary=ime.lexicon!!
        for ((raw,correct) in mapOf("заглавня" to "заглавная", "полсе" to "после","клавитаура" to "клавиатура",
            "првиет" to "привет","превет" to "привет","ашибка" to "ошибка","пожалуста" to "пожалуйста")) {
            assertEquals(raw,correct,dictionary.correction(raw,"ru"))
        }
        for (word in listOf("Бурит","дали","Мейк","Таню","Петю","норм","буит","чтоль")) {
            assertNull(word,dictionary.correction(word,"ru"))
        }
    }

    @Test fun changingDelimiterAfterUndoRespectsTheOriginal() {
        for (next in listOf("!", "?", ",", "enter", "space")) {
            set("Превет")
            key(".")
            assertEquals("Привет.",text.toString())
            key("delete")
            assertEquals("Превет",text.toString())
            key(next)
            assertEquals("Превет"+when(next){"enter"->"\n";"space"->" ";else->next},text.toString())
        }
    }

    @Test fun aSecondSpaceInAnotherPlaceCannotInsertAPeriod() {
        set("Привет")
        key("space")
        text.replace(0,text.length,"Друзья ")
        Selection.setSelection(text,text.length)
        key("space")
        assertEquals("Друзья  ",text.toString())
    }

    @Test fun editorChangesResyncCaseWithoutOverridingTheShiftKey() {
        set("Дом")
        fun replace(value:String) {
            val old=text.length
            text.replace(0,text.length,value)
            Selection.setSelection(text,text.length)
            ime.onUpdateSelection(old,old,text.length,text.length,-1,-1)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
        }
        replace("Дом. ")
        assertEquals(1,ime.shift)
        replace("Дом. Да")
        assertEquals(0,ime.shift)
        replace("Дом. ")
        key("shift")
        ime.onUpdateSelection(3,3,5,5,-1,-1)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
        key("и")
        assertEquals("Дом. и",text.toString())
    }

    @Test fun queuedSwipesAfterPeriodConsumeTheCapitalExactlyOnce() {
        ime.prefs.edit().putString("language","en").commit()
        set("Hello")
        ime.swipe("world".toList())
        key(".");key("space")
        ime.swipe("helo".toList())
        key("a")
        val end=System.nanoTime()+12_000_000_000L
        while(System.nanoTime()<end && !text.endsWith(" a")) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals("Hello world. Hello a",text.toString())
        assertEquals(0,ime.shift)
    }

    @Test fun decimalsAddressesAndExistingWhitespaceStayLiteral() {
        for (value in listOf("www.", "https://example.", "example@host.", "3.")) {
            set(value)
            assertEquals(value,0,ime.shift)
        }
        for (value in listOf("3. ", "Вопрос? ", "Привет.", "…\u00a0«", "Hi!\r\n")) {
            set(value)
            assertEquals(value,1,ime.shift)
        }
        set("Тут  ");key(",")
        assertEquals("Тут  ,",text.toString())
    }

    @Test fun cancellationAndCaseSurviveLateSelectionUpdates() {
        set("Превет")
        key("space")
        key("space")
        assertEquals("Привет. ",text.toString())
        ime.onUpdateSelection(6,6,7,7,-1,-1)
        ime.onUpdateSelection(7,7,8,8,-1,-1)
        key("delete")
        assertEquals("Превет",text.toString())
        key(".");key("space");key("а")
        assertEquals("Превет. А",text.toString())
    }

    @Test fun keysAndPunctuationDoNotGenerateSpuriousLineBreaksDuringABurst() {
        set("Начало")
        val expected=StringBuilder("Начало")
        for (i in 0 until 40) {
            key(".")
            val space=hit("space")
            touch(if(i%2==0)space.right-1 else space.left+1,space.centerY())
            "проверка".forEach { key(it.toString()) }
            expected.append(". Проверка")
        }
        assertEquals(expected.toString(),text.toString())
        assertFalse(text.contains('\n'))
    }

    @Test fun uppercaseLockSurvivesSpaceAndPunctuation() {
        key("shift");key("shift")
        assertEquals(2,ime.shift)
        key("в");key(".");key("space");key("а");key("б")
        assertEquals("ПриветВ. АБ",text.toString())
        key("shift");key("в")
        assertEquals("ПриветВ. АБв",text.toString())
    }

    private fun contact(value:String,start:Long) {
        val r=hit(value)
        for(action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e=MotionEvent.obtain(start,if(action==MotionEvent.ACTION_DOWN)start else start+30,
                action,r.centerX(),r.centerY(),0)
            try { keys.onTouchEvent(e) } finally { e.recycle() }
        }
    }

    @Test fun delayedAndroidEventsRespectTheContactIntervalNotTheProcessingTime() {
        val t=SystemClock.uptimeMillis()
        contact("space",t)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        contact("space",t+150)
        assertEquals("Привет. ",text.toString())
        assertEquals(1,ime.shift)
        set("Привет")
        // A queue can deliver two slow taps in one frame. Preserve the user's spaces.
        contact("space",t)
        contact("space",t+350)
        assertEquals("Привет  ",text.toString())
        set("Привет")
        contact("space",t)
        contact("space",t+349)
        assertEquals("Привет. ",text.toString())
    }

    @Test fun shiftLockUsesContactTimeAndDoesNotTriggerOnSlowTaps() {
        val t=SystemClock.uptimeMillis()
        contact("shift",t);contact("shift",t+320)
        assertEquals(0,ime.shift)
        set("Привет")
        contact("shift",t)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(480))
        contact("shift",t+120)
        assertEquals(2,ime.shift)
    }

    @Test fun correctionDoesNotChangeEarlierTextAfterExternalCursorMove() {
        set("превет и мир")
        Selection.setSelection(text,6)
        ime.onUpdateSelection(12,12,6,6,-1,-1)
        key(".")
        assertEquals("превет. и мир",text.toString())
    }
}

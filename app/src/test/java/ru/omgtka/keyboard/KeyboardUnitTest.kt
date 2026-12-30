package ru.omgtka.keyboard

import android.os.Looper
import android.text.*
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class KeyboardUnitTest {
 @Test fun gestureButtonsCanBeTallerThanNavigationInset(){
  assertEquals(108,imeBottomPadding(54,108,0))
  assertEquals(54,imeBottomPadding(54,108,54))
  assertEquals(0,imeBottomPadding(54,108,108))
  assertEquals(0,imeBottomPadding(54,108,120))
 }
 @Test fun missingOrPreInsetNavigationDoesNotAddAGap(){
  assertEquals(0,imeBottomPadding(0,0,0))
  assertEquals(0,imeBottomPadding(0,0,-12))
  assertEquals(0,imeBottomPadding(96,0,96))
  assertEquals(0,imeBottomPadding(0,0,96))
  assertEquals(96,imeBottomPadding(96,0,0))
 }
 @Test fun navigationGapSurvivesTypingAndEmojiModeChanges(){
  val panel=ime.panel
  panel.setPadding(0,0,0,48)
  fun assertSafe(){
   panel.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.AT_MOST))
   panel.layout(0,0,390,panel.measuredHeight)
   assertEquals(48,panel.paddingBottom)
   assertEquals(panel.height-48,panel.getChildAt(panel.childCount-1).bottom)
  }
  assertSafe()
  panel.showEmoji()
  assertSafe()
  panel.showKeys()
  assertSafe()
 }
 companion object {var dictionary:Lexicon?=null}
 class FakeIme:KeyboardService(){lateinit var input:BaseInputConnection;val editor=EditorInfo().apply{packageName="test.editor";inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;initialSelStart=0;initialSelEnd=0}
  var hideRequests=0
  override fun requestHideSelf(flags:Int){hideRequests++}
  override fun getCurrentInputConnection():InputConnection?=if(::input.isInitialized)input else null
  override fun getCurrentInputEditorInfo()=editor
  fun simulateSubtype(subtype:InputMethodSubtype){onCurrentInputMethodSubtypeChanged(subtype)}
 }
 lateinit var ime:FakeIme;lateinit var editable:Editable;lateinit var controller:org.robolectric.android.controller.ServiceController<FakeIme>
 @Before fun setup(){controller=Robolectric.buildService(FakeIme::class.java).create();ime=controller.get();ime.prefs.edit().clear().putBoolean("haptic",false).commit();ime.input=BaseInputConnection(View(ime),true);editable=ime.input.editable!!;Selection.setSelection(editable,0);ime.onStartInput(ime.editor,false);ime.onCreateInputView();ime.lang="en";ime.shift=0;if(dictionary==null)dictionary=LexiconCache.get(ime);ime.lexicon=dictionary}
 @After fun close(){controller.destroy()}
 fun sync(){ime.selectedStart=Selection.getSelectionStart(editable);ime.selectedEnd=Selection.getSelectionEnd(editable)}
 fun text(value:String){editable.replace(0,editable.length,value);Selection.setSelection(editable,editable.length);sync()}
 fun key(value:String){sync();ime.key(value);sync()}
 @Test fun dictionaryIsReal(){assertTrue(dictionary!!.count("ru")>40000);assertTrue(dictionary!!.count("en")>40000)}
 @Test fun tapSequence(){"Привет, World!".forEach{key(it.toString())};assertEquals("Привет, World!",editable.toString())}
 @Test fun normalTypingKeepsHitGeometryAndShiftStillRebuildsLabels(){val view=ime.panel.keys;view.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(216,View.MeasureSpec.EXACTLY));view.layout(0,0,390,216);val first=view.hits.first();key("h");assertSame(first,view.hits.first());key("shift");assertEquals("Q",view.hits.first().key.value);assertNotSame(first,view.hits.first())}
 @Test fun fastInputHasNoDrops(){val s="абвгд hello 123 ".repeat(80);s.forEach{key(it.toString())};assertEquals(s,editable.toString())}
 @Test fun deleteSelection(){text("Hello world");Selection.setSelection(editable,6,11);key("delete");assertEquals("Hello ",editable.toString())}
 @Test fun unicodeClusters(){for(e in listOf("👨‍👩‍👧‍👦","👍🏽","🇷🇺","е\u0301","❤️","1️⃣")){text("a"+e);key("delete");assertEquals(e,"a",editable.toString())}}
 @Test fun deleteBeginning(){text("");key("delete");assertEquals("",editable.toString())}
 @Test fun shiftAndLock(){key("shift");assertEquals(1,ime.shift);key("A");assertEquals(0,ime.shift);key("shift");key("shift");assertEquals(2,ime.shift);key("B");assertEquals(2,ime.shift)}
 @Test fun doubleSpace(){text("hello");key("space");key("space");assertEquals("hello. ",editable.toString())}
 @Test fun doubleSpaceDoesNotChangeBlank(){text("");key("space");key("space");assertEquals("  ",editable.toString())}
 @Test fun noDoubleSpaceAfterPunctuation(){text("hello!");key("space");key("space");assertEquals("hello!  ",editable.toString())}
 @Test fun correctAndUndo(){text("thsi");key("space");assertEquals("this ",editable.toString());key("delete");assertEquals("thsi",editable.toString())}
 @Test fun replacementsAndUndo(){ime.prefs.edit().putString("replacements","{\"addr\":\"Street 12\"}").commit();text("addr");key("space");assertEquals("Street 12 ",editable.toString());key("delete");assertEquals("addr",editable.toString())}
 @Test fun knownWordsNotCorrected(){text("keyboard");key("space");assertEquals("keyboard ",editable.toString())}
 @Test fun dictationResultRequiresTheSameActiveEditorSelectionAndText(){
  text("Текст ")
  val here=ime.candidateContext()
  assertFalse(ime.commitDictation(here,"из речи"))
  ime.voiceActive=true
  assertFalse(ime.commitDictation(here," "))
  text("Текст другой")
  assertFalse(ime.commitDictation(here,"из речи"))
  text("Текст ")
  Selection.setSelection(editable,0);sync()
  assertFalse(ime.commitDictation(here,"из речи"))
  Selection.setSelection(editable,editable.length);sync()
  assertTrue(ime.commitDictation(here,"из речи"))
  assertEquals("Текст из речи",editable.toString())
  assertFalse(ime.commitDictation(here,"из речи"))
 }
 @Test fun dictationCannotCrossFieldChangesOrEnterPasswords(){
  text("")
  val old=ime.candidateContext()
  ime.voiceActive=true
  ime.onStartInput(ime.editor,false)
  assertFalse(ime.voiceActive)
  ime.voiceActive=true
  assertFalse(ime.commitDictation(old,"test"))
  ime.editor.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
  ime.onStartInput(ime.editor,false)
  val password=ime.candidateContext()
  ime.voiceActive=true
  assertFalse(ime.commitDictation(password,"test"))
  assertEquals("",editable.toString())
 }
 @Test fun typingAfterDictationCancelsAndRejectsLateResults(){
  val old=ime.candidateContext()
  ime.voiceActive=true
  key("x")
  assertFalse(ime.voiceActive)
  assertFalse(ime.commitDictation(old,"late"))
  assertEquals("x",editable.toString())
 }
 @Test fun safePassword(){ime.editor.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;ime.onStartInput(ime.editor,false);assertTrue(ime.privateField);text("helo");key("space");assertEquals("helo ",editable.toString())}
 @Test fun safeNumberPassword(){ime.editor.inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD;ime.onStartInput(ime.editor,false);assertTrue(ime.privateField)}
 @Test fun emailNotCorrected(){ime.editor.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;ime.onStartInput(ime.editor,false);assertFalse(ime.prose);text("helo");key("space");assertEquals("helo ",editable.toString())}
 @Test fun noPersonalizedLearning(){ime.editor.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;ime.onStartInput(ime.editor,false);assertTrue(ime.privateField)}
 @Test fun cursorGraphemeMovement(){text("a👍🏽b");ime.moveCursor(-1,0,null);assertEquals(5,ime.selectedEnd);ime.moveCursor(-1,0,null);assertEquals(1,ime.selectedEnd)}
 @Test fun cursorSelection(){text("hello");ime.moveCursor(-2,0,5);assertEquals(5,Selection.getSelectionStart(editable));assertEquals(3,Selection.getSelectionEnd(editable))}
 @Test fun trackpadReversesAcrossEmojiAndCombiningLettersWithoutSplittingThem(){
  for(unit in listOf("🙂","👍🏽","👨‍👩‍👧‍👦","е\u0301","🇷🇺")){
   text("a"+unit+"b")
   val middle=1+unit.length
   fun move(dx:Int,anchor:Int,expected:Int){
    ime.moveCursor(dx,0,anchor)
    assertEquals(unit,anchor,Selection.getSelectionStart(editable))
    assertEquals(unit,expected,Selection.getSelectionEnd(editable))
   }
   Selection.setSelection(editable,1);sync()
   move(1,1,middle);move(-1,1,1)
   move(2,1,middle+1);move(-3,1,0);move(1,1,1)
   Selection.setSelection(editable,middle);sync()
   move(-1,middle,1);move(1,middle,middle)
   move(-2,middle,0);move(3,middle,middle+1)
  }
 }
 @Test fun languageSwitch(){key("language");assertEquals("ru",ime.lang);key("language");assertEquals("en",ime.lang)}
 @Test fun emojiPersistence(){ime.insertEmoji("👍🏽");assertEquals("👍🏽",editable.toString());assertTrue(ime.prefs.getString("recent","")!!.startsWith("👍🏽"))}
 @Test fun protectedEmojiNotStored(){ime.privateField=true;ime.insertEmoji("🔥");assertNull(ime.prefs.getString("recent",null))}
 @Test fun englishSuggestions(){assertTrue(dictionary!!.suggestions("keyb","en").any{it.startsWith("keyb")})}
 @Test fun russianSuggestions(){assertTrue(dictionary!!.suggestions("приве","ru").any{it.startsWith("приве")})}
 @Test fun transposeDistance(){assertEquals(1,Lexicon.distance("teh","the"));assertEquals(0,Lexicon.distance("привет","привет"))}
 @Test fun alternativeLetters(){assertTrue(KeyboardModel.alternatives("е").contains("ё"));assertTrue(KeyboardModel.alternatives("E").contains("É"))}
 @Test fun rowLayouts(){assertEquals(11,KeyboardModel.rows("ru",0,0,"↵")[0].size);assertEquals(10,KeyboardModel.rows("en",0,0,"↵")[0].size)}
 @Test fun touchTapAndCancel(){val view=ime.panel.keys;view.layout(0,0,390,216);val first=view.hits.first();val t=android.os.SystemClock.uptimeMillis();fun event(action:Int)=MotionEvent.obtain(t,t,action,first.rect.centerX(),first.rect.centerY(),0)
 view.onTouchEvent(event(0));view.onTouchEvent(event(1));assertEquals("q",editable.toString());text("");view.onTouchEvent(event(0));view.onTouchEvent(event(3));assertEquals("",editable.toString())}
 @Test fun heldSpaceDoesNotType(){val view=ime.panel.keys;view.layout(0,0,390,216);val h=view.hits.first{it.key.value=="space"};val t=android.os.SystemClock.uptimeMillis();view.onTouchEvent(MotionEvent.obtain(t,t,0,h.rect.centerX(),h.rect.centerY(),0));Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));assertTrue(view.track);view.onTouchEvent(MotionEvent.obtain(t,t+600,1,h.rect.centerX(),h.rect.centerY(),0));assertEquals("",editable.toString())}
 @Test fun emojiCatalog(){val a=org.json.JSONArray(ime.assets.open("emoji.json").bufferedReader().readText());assertTrue(a.length()>3700);assertTrue((0 until a.length()).any{a.getJSONObject(it).getString("keywords").contains("сердце")})}
 @Test fun buildEmojiPanel(){ime.panel.showEmoji();assertTrue(ime.panel.childCount>0);ime.panel.showKeys();assertTrue(ime.panel.keys.hits.isEmpty())}

 @Test fun repeatDeleteDoesNotDeleteOnRelease(){text("abcdefghijklmnopqrst");val view=ime.panel.keys;view.layout(0,0,390,216);val h=view.hits.first{it.key.value=="delete"};val t=android.os.SystemClock.uptimeMillis();view.onTouchEvent(MotionEvent.obtain(t,t,0,h.rect.centerX(),h.rect.centerY(),0));Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));val held=editable.toString();view.onTouchEvent(MotionEvent.obtain(t,t+600,1,h.rect.centerX(),h.rect.centerY(),0));assertEquals(held,editable.toString());assertTrue(held.length<20)}
 @Test fun gestureDecoderEnglish(){assertEquals("hello",dictionary!!.gesture("helo".toList(),"en").first())}
 @Test fun gestureDecoderRussian(){assertEquals("привет",dictionary!!.gesture("привет".toList(),"ru").first())}
 @Test fun capsPreferenceOff(){ime.prefs.edit().putBoolean("caps",false).commit();text("");ime.onStartInput(ime.editor,false);assertEquals(0,ime.shift)}
 @Test fun forceAscii(){ime.prefs.edit().putString("language","ru").commit();ime.editor.imeOptions=EditorInfo.IME_FLAG_FORCE_ASCII;ime.onStartInput(ime.editor,false);assertEquals("en",ime.lang)}
 @Test fun emojiSearchLanguageSwitch(){ime.panel.showEmoji();fun find(view:View):View?{if(view is TextView&&view.text=="RU/EN")return view;if(view is ViewGroup)for(i in 0 until view.childCount){val found=find(view.getChildAt(i));if(found!=null)return found};return null}
 val button=find(ime.panel);assertNotNull(button);val previous=ime.lang;button!!.performClick();assertNotEquals(previous,ime.lang)}
 @Test fun nextWordEnglish(){assertEquals(listOf("you"),NextWords.predict("thank ","en"))}
 @Test fun nextWordRussian(){assertEquals(listOf("утро"),NextWords.predict("Доброе ","ru"))}
 @Test fun emojiWordSuggestions(){assertNotNull(EmojiKeywordsCache.get(ime).suggest("сердце"));assertNotNull(EmojiKeywordsCache.get(ime).suggest("heart"))}
 @Test fun smallFingerMotionDoesNotDropLetter(){val view=ime.panel.keys;view.layout(0,0,390,216);val h=view.hits.first();val t=android.os.SystemClock.uptimeMillis();view.onTouchEvent(MotionEvent.obtain(t,t,0,h.rect.centerX(),h.rect.centerY(),0));view.onTouchEvent(MotionEvent.obtain(t,t+50,2,h.rect.centerX()+15,h.rect.centerY(),0));view.onTouchEvent(MotionEvent.obtain(t,t+100,1,h.rect.centerX()+15,h.rect.centerY(),0));assertEquals("q",editable.toString())}
 @Test fun systemSubtypeSelection(){ime.simulateSubtype(InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeLocale("en_US").build());assertEquals("en",ime.lang);ime.simulateSubtype(InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeLocale("ru_RU").build());assertEquals("ru",ime.lang)}
 @Test fun passwordSpacesAreLiteral(){ime.editor.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;ime.onStartInput(ime.editor,false);text("secret");key("space");key("space");assertEquals("secret  ",editable.toString())}
 @Test fun releasedOutsideDoesNotType(){val v=ime.panel.keys;v.layout(0,0,390,216);val h=v.hits.first();val t=android.os.SystemClock.uptimeMillis();v.onTouchEvent(MotionEvent.obtain(t,t,0,h.rect.centerX(),h.rect.centerY(),0));v.onTouchEvent(MotionEvent.obtain(t,t+50,1,-50f,h.rect.centerY(),0));assertEquals("",editable.toString())}
 @Test fun paragraphStartsSentence(){assertTrue(TextUnits.sentenceStart("hello\n"));assertTrue(TextUnits.sentenceStart("hello\n  "));assertTrue(TextUnits.sentenceStart("hello. "));assertFalse(TextUnits.sentenceStart("hello "))}
}


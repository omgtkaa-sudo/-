package ru.omgtka.keyboard

import android.text.*
import android.text.style.SuggestionSpan
import android.view.View
import android.view.inputmethod.BaseInputConnection
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class SpellingTest {
 private lateinit var ctl:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
 private lateinit var ime:KeyboardUnitTest.FakeIme
 private val text get()=ime.input.editable!!
 @Before fun setup(){
  ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();ime=ctl.get()
  ime.prefs.edit().clear().commit();ime.input=BaseInputConnection(View(ime),true)
  Selection.setSelection(text,0);ime.onStartInput(ime.editor,false);ime.onCreateInputView();ime.lang="en";ime.shift=0;ime.lexicon=LexiconCache.get(ime)
 }
 @After fun close(){ctl.destroy()}
 private fun set(value:String,cursor:Int=value.length){text.replace(0,text.length,value);Selection.setSelection(text,cursor);ime.selectedStart=cursor;ime.selectedEnd=cursor}
 private fun spans()=text.getSpans(0,text.length,SuggestionSpan::class.java)
 private fun mark(){ime.applySpelling(ime.candidateContext(),listOf("this"))}
 @Test fun identifiesEnglishAndRussianTypos(){assertTrue(ime.lexicon!!.spellingSuggestions("thsi","en").contains("this"));assertTrue(ime.lexicon!!.spellingSuggestions("превет","ru").contains("привет"))}
 @Test fun unknownAbsoluteOffsetsStillUseOneSnapshot(){
  var readCount=0
  ime.input=object:BaseInputConnection(View(ime),true){
   override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText {
    readCount++
    return android.view.inputmethod.SurroundingText("before word after",7,11,-1)
   }
  }
  val snapshot=ime.candidateContext()
  assertEquals(1,readCount);assertEquals("before ",snapshot.before);assertEquals(" after",snapshot.after)
  assertEquals("word",snapshot.selected);assertNull(snapshot.cursor)
 }
 @Test fun unsupportedSnapshotIsNotRetriedWithinOneRefresh(){
  var reads=0
  ime.input=object:BaseInputConnection(View(ime),true){
   override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText?{reads++;return null}
  }
  set("hello world",5)
  val snapshot=ime.candidateContext()
  assertEquals(1,reads);assertEquals("hello",snapshot.before);assertEquals(" world",snapshot.after)
 }
 @Test fun userScreenshotExamplesHaveCorrections(){assertTrue(ime.lexicon!!.spellingSuggestions("Амлет","ru").contains("Омлет"));assertTrue(ime.lexicon!!.spellingSuggestions("Ашибка","ru").contains("Ошибка"))}
 @Test fun atomicContextPreservesReverseSelectionAndAbsoluteOffset(){ime.input=object:BaseInputConnection(View(ime),true){override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int)=android.view.inputmethod.SurroundingText("leftwordright",8,4,100)};val context=ime.candidateContext();assertEquals("left",context.before);assertEquals("word",context.selected);assertEquals("right",context.after);assertEquals(108 to 104,context.cursor)}
 @Test fun editorsWithoutSurroundingTextKeepLegacyContextSupport(){ime.input=object:BaseInputConnection(View(ime),true){override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText?=null};set("hello world",5);val context=ime.candidateContext();assertEquals("hello",context.before);assertEquals(" world",context.after);assertNull(context.selected)}
 @Test fun preservesBoldNoteFormattingWhenAddingAndRemovingError(){set("thsi");text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,4,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);mark();assertEquals(android.graphics.Typeface.BOLD,text.getSpans(0,4,android.text.style.StyleSpan::class.java).single().style);ime.applySpelling(ime.candidateContext(),emptyList());assertTrue(spans().isEmpty());assertEquals(android.graphics.Typeface.BOLD,text.getSpans(0,4,android.text.style.StyleSpan::class.java).single().style);assertEquals("thsi",text.toString())}
 @Test fun acceptsKnownWordsAndUnfinishedPrefixes(){for((word,lang)in listOf("hello" to "en","keyb" to "en","привет" to "ru","приве" to "ru"))assertTrue(word,ime.lexicon!!.spellingSuggestions(word,lang).isEmpty())}
 @Test fun protectsNamesHandlesDomainsAndMixedScripts(){for((word,before)in listOf("Danil" to "meet ","API" to "","thsi" to "@","thsi" to "site.","thsi" to "user_","teст" to ""))assertFalse(word,SpellingPolicy.permits(word,before));assertTrue(SpellingPolicy.permits("Превет",""))}
 @Test fun marksWithoutChangingTextOrCursorAndLeavesNoComposition(){set("thsi");mark();assertEquals("thsi",text.toString());assertEquals(4,Selection.getSelectionEnd(text));assertEquals(-1,BaseInputConnection.getComposingSpanStart(text));assertEquals(1,spans().size);assertTrue(spans()[0].flags and SuggestionSpan.FLAG_MISSPELLED!=0);assertArrayEquals(arrayOf("this"),spans()[0].suggestions)}
 @Test fun middleOfWordPreservesSuffixFollowingTextAndCursor(){set("say thsi today",6);mark();assertEquals("say thsi today",text.toString());assertEquals(6,Selection.getSelectionEnd(text));assertEquals(4,text.getSpanStart(spans().single()));assertEquals(8,text.getSpanEnd(spans().single()))}
 @Test fun staleResultCannotRewriteNewTextOrNewSession(){set("thsi");val old=ime.candidateContext();set("world");ime.applySpelling(old,listOf("this"));assertEquals("world",text.toString());assertTrue(spans().isEmpty());set("thsi");val prior=ime.candidateContext();ime.session++;ime.applySpelling(prior,listOf("this"));assertTrue(spans().isEmpty())}
 @Test fun privateAndSelectedFieldsAreNotAnnotated(){set("thsi");ime.privateField=true;mark();assertTrue(spans().isEmpty());ime.privateField=false;Selection.setSelection(text,0,4);ime.selectedStart=0;ime.selectedEnd=4;mark();assertTrue(spans().isEmpty())}
 @Test fun disablingSpellingClearsCurrentOwnedMark(){set("thsi");mark();ime.prefs.edit().putBoolean("spellcheck",false).commit();ime.applySpelling(ime.candidateContext(),emptyList());assertTrue(spans().isEmpty());assertEquals("thsi",text.toString())}
 @Test fun typingAfterMarkedWordAppendsAndDeleteStillWorks(){set("thsi");mark();ime.key("x");assertEquals("thsix",text.toString());ime.selectedStart=5;ime.selectedEnd=5;ime.key("delete");assertEquals("thsi",text.toString())}
 @Test fun choosingCorrectionAndUndoKeepExistingBehavior(){set("thsi");mark();ime.pickCandidate("this");assertEquals("this ",text.toString());ime.selectedStart=5;ime.selectedEnd=5;ime.key("delete");assertEquals("thsi",text.toString())}
 @Test fun completedWordIsUnderlinedWithoutMovingDelimiterOrCursor(){for(value in listOf("thsi ","say thsi, ","say thsi.\n")){set(value);mark();val span=spans().last();assertEquals(value,text.toString());assertEquals(value.length,Selection.getSelectionEnd(text));assertEquals(value.indexOf("thsi"),text.getSpanStart(span));assertEquals(value.indexOf("thsi")+4,text.getSpanEnd(span))}}
 @Test fun editorWithoutComposingRegionsUsesSelectionAndPreservesText(){ime.input=object:BaseInputConnection(View(ime),true){override fun setComposingRegion(start:Int,end:Int)=false};set("say thsi today",6);mark();assertEquals("say thsi today",text.toString());assertEquals(6,Selection.getSelectionEnd(text));assertEquals(1,spans().size)}
 @Test fun targetDoesNotJumpAcrossLongWhitespaceOrIntoAnotherToken(){assertNull(SpellingTarget.at("word         ",""));assertNull(SpellingTarget.at("word @",""));assertNull(SpellingTarget.at("1234 ",""));assertEquals(SpellingTarget("thsi","say ",-5,-1),SpellingTarget.at("say thsi ",""))}
}

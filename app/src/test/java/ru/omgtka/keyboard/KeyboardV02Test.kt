package ru.omgtka.keyboard

import android.os.*
import android.text.*
import android.view.*
import android.view.inputmethod.BaseInputConnection
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.Duration
import java.io.File
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class KeyboardV02Test {
 lateinit var ime:KeyboardUnitTest.FakeIme;lateinit var text:Editable;lateinit var ctl:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
 @Before fun setup(){ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();ime=ctl.get();ime.prefs.edit().clear().putBoolean("haptic",false).commit();ime.input=BaseInputConnection(View(ime),true);text=ime.input.editable!!;Selection.setSelection(text,0);ime.onStartInput(ime.editor,false);ime.onCreateInputView();ime.lang="en";ime.shift=0;ime.lexicon=LexiconCache.get(ime);ime.panel.keys.layout(0,0,390,216)}
 @After fun teardown(){ctl.destroy()}
 fun set(value:String,cursor:Int=value.length){text.replace(0,text.length,value);Selection.setSelection(text,cursor);ime.selectedStart=cursor;ime.selectedEnd=cursor}
 fun pump(until:()->Boolean){val deadline=System.currentTimeMillis()+12000;while(!until()&&System.currentTimeMillis()<deadline){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10)};Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue("Timed out waiting for input transaction",until())}
 fun hit(v:String)=ime.panel.keys.hits.first{it.key.value==v}
 fun single(action:Int,x:Float,y:Float)=MotionEvent.obtain(0,SystemClock.uptimeMillis(),action,x,y,0)
 fun multi(action:Int,index:Int,positions:List<Pair<Float,Float>>,ids:List<Int> = positions.indices.toList()):MotionEvent{
  val properties=Array(positions.size){i->MotionEvent.PointerProperties().apply{id=ids[i];toolType=MotionEvent.TOOL_TYPE_FINGER}}
  val coords=Array(positions.size){i->MotionEvent.PointerCoords().apply{x=positions[i].first;y=positions[i].second;pressure=1f;size=1f}}
  return MotionEvent.obtain(0,SystemClock.uptimeMillis(),action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),positions.size,properties,coords,0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
 }
 fun point(v:String)=hit(v).rect.let{it.centerX() to it.centerY()}
 @Test fun downwardHeaderDragHidesWithoutTyping(){
  val panel=ime.panel;panel.layout(0,0,390,302)
  assertFalse(panel.onInterceptTouchEvent(single(0,180f,12f)))
  assertTrue(panel.onInterceptTouchEvent(single(2,182f,85f)))
  panel.onTouchEvent(single(1,182f,100f))
  assertEquals(1,ime.hideRequests);assertEquals("",text.toString());assertEquals(0f,panel.translationY)
 }
 @Test fun typingAndHorizontalHeaderMotionDoNotHide(){
  val panel=ime.panel;panel.layout(0,0,390,302)
  panel.onInterceptTouchEvent(single(0,180f,80f));assertFalse(panel.onInterceptTouchEvent(single(2,180f,200f)))
  panel.onInterceptTouchEvent(single(0,180f,12f));assertFalse(panel.onInterceptTouchEvent(single(2,230f,90f)))
  assertEquals(0,ime.hideRequests)
 }
 @Test fun cancelledAndShortDismissDragDoNotHide(){
  val panel=ime.panel;panel.layout(0,0,390,302)
  panel.onInterceptTouchEvent(single(0,180f,12f));assertTrue(panel.onInterceptTouchEvent(single(2,180f,57f)))
  panel.onTouchEvent(single(1,180f,60f));assertEquals(0,ime.hideRequests)
  panel.onInterceptTouchEvent(single(0,180f,12f));assertTrue(panel.onInterceptTouchEvent(single(2,180f,90f)))
  panel.onTouchEvent(single(3,180f,100f));assertEquals(0,ime.hideRequests)
 }
 @Test fun overlappingThumbsBothReleaseOrders(){for(order in listOf(0,1)){set("");val v=ime.panel.keys;val q=point("q");val w=point("w");v.onTouchEvent(multi(0,0,listOf(q)));v.onTouchEvent(multi(5,1,listOf(q,w)));v.onTouchEvent(multi(6,order,listOf(q,w)));v.onTouchEvent(multi(1,0,listOf(if(order==0)w else q),listOf(if(order==0)1 else 0)));assertEquals("qw",text.toString())}}
 @Test fun heldShiftWithSecondThumb(){for(order in listOf(0,1)){set("");val v=ime.panel.keys;val shift=point("shift");val q=point("q");v.onTouchEvent(multi(0,0,listOf(shift)));v.onTouchEvent(multi(5,1,listOf(shift,q)));v.onTouchEvent(multi(6,order,listOf(shift,q)));v.onTouchEvent(multi(1,0,listOf(if(order==0)q else shift),listOf(if(order==0)1 else 0)));assertEquals("Q",text.toString());assertEquals(0,ime.shift)}}
 @Test fun numberDragShortcut(){val v=ime.panel.keys;val key=point("layer");v.onTouchEvent(single(0,key.first,key.second));assertEquals(1,ime.layer);val digit=point("1");v.onTouchEvent(single(2,digit.first,digit.second));v.onTouchEvent(single(1,digit.first,digit.second));assertEquals("1",text.toString());assertEquals(0,ime.layer)}
 @Test fun numberTapKeepsLayer(){val v=ime.panel.keys;val key=point("layer");v.onTouchEvent(single(0,key.first,key.second));v.onTouchEvent(single(1,key.first,key.second));assertEquals(1,ime.layer);assertEquals("",text.toString())}
 @Test fun cancelledNumberShortcutRestoresLetters(){val v=ime.panel.keys;val key=point("layer");v.onTouchEvent(single(0,key.first,key.second));v.onTouchEvent(single(3,key.first,key.second));assertEquals(0,ime.layer);assertEquals("",text.toString())}
 @Test fun heldNumbersWithSecondThumb(){for(order in listOf(0,1)){set("");ime.layer=0;ime.panel.updateKeys();val v=ime.panel.keys;val layer=point("layer");v.onTouchEvent(multi(0,0,listOf(layer)));val digit=point("1");v.onTouchEvent(multi(5,1,listOf(layer,digit)));v.onTouchEvent(multi(6,order,listOf(layer,digit)));v.onTouchEvent(multi(1,0,listOf(if(order==0)digit else layer),listOf(if(order==0)1 else 0)));assertEquals("1",text.toString());assertEquals(0,ime.layer)}}
 @Test fun candidateReplacesWordAroundCursor(){set("helloworld",5);ime.pickCandidate("hello");assertEquals("hello ",text.toString())}
 @Test fun staleCandidateButtonCannotReplaceNewText(){
  set("hel");ime.panel.setCandidates(listOf("hel","hello"))
  val button=(0 until ime.panel.childCount).map{ime.panel.getChildAt(it)}.filterIsInstance<android.view.ViewGroup>().flatMap{group->(0 until group.childCount).map{group.getChildAt(it)}}.filterIsInstance<android.widget.TextView>().first{it.contentDescription=="hello"}
  set("world");button.performClick();assertEquals("world",text.toString())
 }
 @Test fun currentCandidateButtonStillAcceptsCompletion(){
  set("hel");ime.panel.setCandidates(listOf("hel","hello"))
  val button=(0 until ime.panel.childCount).map{ime.panel.getChildAt(it)}.filterIsInstance<android.view.ViewGroup>().flatMap{group->(0 until group.childCount).map{group.getChildAt(it)}}.filterIsInstance<android.widget.TextView>().first{it.contentDescription=="hello"}
  button.performClick();assertEquals("hello ",text.toString())
 }
 @Test fun candidateDoesNotDuplicateSpace(){set("hel world",3);ime.pickCandidate("hello");assertEquals("hello world",text.toString());assertEquals(6,Selection.getSelectionEnd(text))}
 @Test fun candidateDoesNotAddGapBeforePunctuation(){set("hel!",3);ime.pickCandidate("hello");assertEquals("hello!",text.toString())}
 @Test fun interveningKeyBreaksDoubleSpace(){set("hello");ime.key("space");ime.key("shift");ime.key("space");assertEquals("hello  ",text.toString())}
 @Test fun interveningKeyBreaksShiftDoubleTap(){ime.key("shift");ime.key("A");ime.key("shift");assertEquals(1,ime.shift)}
 @Test fun longPrefixCompletion(){assertTrue(ime.lexicon!!.suggestions("программирован","ru").any{it.startsWith("программирован")});assertTrue(ime.lexicon!!.suggestions("keyboar","en").contains("keyboard"))}
 @Test fun gestureThenTypingKeepsOrder(){ime.swipe("helo".toList());ime.key("x");pump{text.toString()=="hello x"}}
 @Test fun queuedGesturesDoNotCancelEarlierWord(){ime.swipe("helo".toList());ime.swipe("world".toList());ime.key("x");pump{text.toString()=="hello world x"}}
 @Test fun deleteRemovesWholeGestureWord(){ime.swipe("helo".toList());ime.key("delete");pump{!ime.isDecodingGesture};assertEquals("",text.toString())}
 @Test fun deleteAfterSwipeOnlyRemovesTheSpaceOwnedByThatSwipe(){
  for(original in listOf("before","before ","before  ")){
   set(original);ime.swipe("helo".toList());pump{text.toString().endsWith("hello")}
   ime.key("delete");pump{!ime.isDecodingGesture};assertEquals(original,text.toString())
  }
 }
 @Test fun finishInputCancelsQueuedText(){ime.swipe("helo".toList());ime.key("x");ime.onFinishInput();Thread.sleep(200);Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals("",text.toString())}
 @Test fun movedCursorRejectsDelayedWord(){ime.swipe("helo".toList());set("other");pump{!ime.isDecodingGesture};assertEquals("other",text.toString())}
 @Test fun resamplingKeepsEndpoints(){val result=SpatialGestureDecoder.resample(listOf(GesturePoint(1f,2f),GesturePoint(1f,2f),GesturePoint(9f,2f)),24);assertEquals(24,result.size);assertEquals(GesturePoint(1f,2f),result.first());assertEquals(GesturePoint(9f,2f),result.last());assertTrue(result.all{it.x.isFinite()})}
 private fun path(word:String,layout:GestureLayout,noise:Float=0f):List<GesturePoint>{val centers=word.fold(emptyList<GesturePoint>()){acc,ch->val p=layout.centers.getValue(ch);if(acc.lastOrNull()==p)acc else acc+p};return SpatialGestureDecoder.resample(centers,48).mapIndexed{i,p->GesturePoint(p.x+sin(i*1.7).toFloat()*noise,p.y+cos(i*.9).toFloat()*noise)}}
 @Test fun spatialGestureUsesActualGeometry(){for((language,word)in listOf("en" to "keyboard","en" to "hello","ru" to "привет","ru" to "клавиатура")){ime.lang=language;ime.panel.updateKeys();val geometry=ime.panel.keys.gestureLayout();assertTrue(word,ime.lexicon!!.spatialGesture(path(word,geometry,geometry.unit*.12f),geometry,language).contains(word))}}
 @Test fun spatialGestureWorksAfterResizing(){ime.lang="en";val v=ime.panel.keys;for(width in listOf(320,460,840)){v.layout(0,0,width,216);val g=v.gestureLayout();assertEquals("keyboard",ime.lexicon!!.spatialGesture(path("keyboard",g,g.unit*.08f),g,"en").first())}}
 @Test fun secondThumbAfterSwipePreservesWordOrder(){
  val v=ime.panel.keys;val geometry=v.gestureLayout();val route=path("hello",geometry);val first=route.first();v.onTouchEvent(single(0,first.x,first.y));for(p in route.drop(1))v.onTouchEvent(single(2,p.x,p.y));val last=route.last();val x=point("x");v.onTouchEvent(multi(5,1,listOf(last.x to last.y,x)));v.onTouchEvent(multi(6,1,listOf(last.x to last.y,x)));v.onTouchEvent(single(1,last.x,last.y));pump{text.toString()=="hello x"}
 }
 @Test fun loopGestureEndingOnStartingKeyIsNotATap(){val v=ime.panel.keys;val route=path("test",v.gestureLayout());val first=route.first();v.onTouchEvent(single(0,first.x,first.y));for(p in route.drop(1))v.onTouchEvent(single(2,p.x,p.y));val last=route.last();v.onTouchEvent(single(1,last.x,last.y));pump{text.toString()=="test"}}
 @Test fun modifierChangesImmediatelyWhileSwipeIsDecoding(){ime.swipe("helo".toList());ime.key("shift");assertEquals(1,ime.shift);ime.key("layer");assertEquals(1,ime.layer)}
 @Test fun queuedSwipeRetainsLanguageAtGestureTime(){ime.swipe("helo".toList());ime.key("language");ime.swipe("привет".toList());pump{!ime.isDecodingGesture&&text.toString().contains(" ")};assertEquals("hello привет",text.toString())}
 @Test fun queuedOneShotShiftIsConsumedByFirstLetter(){ime.swipe("helo".toList());ime.key("shift");ime.key("A");assertEquals(0,ime.shift);ime.key("b");pump{text.toString()=="hello Ab"}}
 @Test fun earlierGestureDoesNotConsumeNewShift(){ime.swipe("helo".toList());ime.key("shift");pump{!ime.isDecodingGesture};assertEquals(1,ime.shift)}
 @Test fun standardNumberEditorUsesAcceptedAsciiDecimal(){ime.editor.inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL;ime.editor.hintLocales=null;ime.onStartInput(ime.editor,false);assertEquals(".",ime.inputLayout.separator);val input=ime.inputLayout.separator;val result=android.text.method.DigitsKeyListener.getInstance(false,true).filter(input,0,input.length,SpannableStringBuilder(),0,0);assertTrue(result==null||result.toString()==input)}
 @Test fun refreshedCandidateButtonCommitsCurrentLabel(){set("hel");ime.panel.setCandidates(listOf("hel","help","hello"));ime.panel.setCandidates(listOf("hel","hello","help"));val row=ime.panel.getChildAt(0)as android.widget.LinearLayout;row.getChildAt(2).performClick();assertEquals("hello ",text.toString())}
 @Test fun candidatePreservesClosingQuote(){set("'hel'",4);ime.pickCandidate("hello");assertEquals("'hello'",text.toString())}
 @Test fun candidateAddsGapAfterPunctuation(){set("hello,");ime.pickCandidate("world");assertEquals("hello, world ",text.toString())}
 @Test fun candidateAddsGapAfterClosingCurlyQuote(){set("‘hello’");ime.pickCandidate("world");assertEquals("‘hello’ world ",text.toString())}
 @Test fun candidateReplacesWholeContractionAroundCursor(){set("don’t",3);ime.pickCandidate("don't");assertEquals("don’t ",text.toString())}
 @Test fun contextualLayoutsRespectInputFlags(){
  val integer=InputLayout.from(InputType.TYPE_CLASS_NUMBER);assertEquals(InputKind.NUMBER,integer.kind);assertFalse(integer.rows().flatten().any{it.value=="."||it.value=="-"})
  val decimal=InputLayout.from(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED,",");assertTrue(decimal.rows().flatten().map{it.value}.containsAll(listOf(",","-","0","delete")))
  val phone=InputLayout.from(InputType.TYPE_CLASS_PHONE);assertEquals(InputKind.PHONE,phone.kind);assertEquals(listOf("0","+"),phone.alternatives("0"))
  assertEquals(InputKind.DATE,InputLayout.from(InputType.TYPE_CLASS_DATETIME).kind);assertEquals(InputKind.TEXT,InputLayout.from(InputType.TYPE_CLASS_TEXT).kind)
 }
 @Test fun materialFallsBackWhenUnavailableOrHostWindowTooLarge(){
  fun allowed(api:Int=34,requested:Boolean=true,enabled:Boolean=true,power:Boolean=false,window:Int=300,panel:Int=280)=KeyboardMaterialPolicy.canBlur(api,requested,enabled,power,window,panel,1f)
  assertTrue(allowed());assertFalse(allowed(api=30));assertFalse(allowed(requested=false));assertFalse(allowed(enabled=false));assertFalse(allowed(power=true));assertFalse(allowed(window=844));assertFalse(allowed(panel=0));assertFalse(allowed(window=200))
 }
 @Test fun numericEditorUsesLocaleAndDisablesProse(){ime.editor.inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL;ime.editor.hintLocales=LocaleList(java.util.Locale.forLanguageTag("ru-RU"));ime.onStartInput(ime.editor,false);assertEquals(",",ime.inputLayout.separator);assertFalse(ime.prose);ime.panel.updateKeys();assertTrue(ime.panel.keys.hits.any{it.key.value==","});assertFalse(ime.panel.keys.hits.any{it.key.value=="a"})}
 @Test fun syntheticSpatialBenchmark(){
  val rows=ArrayList<String>();var matched=0;var total=0
  for(language in listOf("ru","en")){ime.lang=language;ime.panel.updateKeys();val g=ime.panel.keys.gestureLayout();val words=ime.assets.open("$language.txt").bufferedReader().readLines().map{it.substringBefore(' ')}.filter{it.length in 4..10&&it.all{c->c.isLetter()&&g.centers.containsKey(c)}}.take(600).filterIndexed{i,_->i%7==0}.take(60)
   for(word in words){val points=path(word,g,g.unit*.12f);val start=System.nanoTime();val result=ime.lexicon!!.spatialGesture(points,g,language);val ms=(System.nanoTime()-start)/1000000.0;val yes=word in result;if(yes)matched++;total++;rows.add("$language,$word,${result.joinToString("|")},$yes,$ms")}
  }
  val folder=checkNotNull(File(checkNotNull(System.getProperty("keyboard.previewDir"))).parentFile).resolve("verification")
  folder.mkdirs()
  File(folder,"synthetic-gesture-benchmark.csv").writeText("language,word,candidates,top3,host_ms\n"+rows.joinToString("\n"))
  assertTrue("Synthetic top-3 $matched/$total",matched.toDouble()/total>=.85)
 }
}

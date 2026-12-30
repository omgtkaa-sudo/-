package ru.omgtka.keyboard

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.os.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.*
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Opt-in instrumentation, packaged separately. Touches only TestActivity. */
class DeviceTestRunner:Instrumentation(){
 lateinit var activity:TestActivity
 lateinit var automation:UiAutomation
 val records=JSONArray()
 private val avd=Build.HARDWARE in setOf("ranchu","goldfish")
 private var noCapture=!avd
 private val ime:KeyboardService get(){
  val service=KeyboardService.current?:error("IME not running")
  check(activity.hasWindowFocus() && editor().hasFocus() &&
   service.currentInputEditorInfo?.packageName==targetContext.packageName &&
   service.currentInputEditorInfo?.fieldId==fieldId){"Test editor lost focus"}
  return service
 }
 private fun ownWindow()=automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName
 private fun checkTouch(){
  check(ownWindow() && main{ime.panel.isShown}){"Own test keyboard is no longer visible"}
 }
 lateinit var output:File
 var selectedCases:List<String> = emptyList()
 var requestedRestoreLanguage:String?=null
 var requestedRestoreTheme:String?=null
 var requestedEnableSpelling=false
 var performanceLabel="run"
 var performanceTypos=false
 var fieldId=100
 fun <T> main(block:()->T):T {val result=AtomicReference<T>();val failure=AtomicReference<Throwable>();runOnMainSync{try{result.set(block())}catch(t:Throwable){failure.set(t)}};failure.get()?.let{throw it};return result.get()}
 fun await(label:String,timeout:Long=if(avd)24000 else 6000,condition:()->Boolean){val deadline=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<deadline){if(condition())return;SystemClock.sleep(30)};error("Timeout: $label")}
 fun editor()=activity.findViewById<EditText>(fieldId)
 fun text()=main{editor().text.toString()}
 fun focus(id:Int=100,value:String="",language:String="en",keepCase:Boolean=false){
  fieldId=id
  check(automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName){"Test interrupted: own app is not foreground"}
  val restartFrom=main{
   check(activity.hasWindowFocus()){"Test activity lost focus"}
   val field=editor()
   val manager=activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
   val previousSession=KeyboardService.current?.takeIf{field.hasFocus() && manager.isActive(field)}?.session
   field.setText(value)
   field.setSelection(value.length)
   field.requestFocus()
   // A previous case may have moved the cursor or left a pending correction.
   // Request the same fresh EditorInfo as when opening a different editor.
   if(previousSession!=null)manager.restartInput(field)
   manager.showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
   previousSession
  }
  await("IME field $id"){
   main{KeyboardService.current?.let{service->runCatching{
    service.currentInputEditorInfo?.packageName==targetContext.packageName &&
     service.currentInputEditorInfo?.fieldId==id && service.session!=restartFrom &&
     service.panel.isShown && service.panel.keys.width>0
   }.getOrDefault(false)}==true}
  }
  SystemClock.sleep(300)
  main{check(ime.panel.isShown);ime.lang=language;if(!keepCase)ime.shift=0;ime.layer=if(ime.inputLayout.kind==InputKind.TEXT)0 else 1;ime.panel.showKeys();ime.refresh()};waitForIdleSync();SystemClock.sleep(180)
 }
 fun point(key:String):Pair<Float,Float> {
  var center:Pair<Float,Float>?=null
  await("Visible key '$key' in test editor"){
   center=main{
    val view=activeKeys()
    val keyHit=view.hits.firstOrNull{it.key.value==key}?:return@main null
    val loc=IntArray(2)
    view.getLocationOnScreen(loc)
    keyHit.rect.centerX()+loc[0] to keyHit.rect.centerY()+loc[1]
   }
   center!=null
  }
  return checkNotNull(center)
 }
 private var longestPressMs=0L
 private var longPressCount=0
 fun inject(action:Int,p:Pair<Float,Float>,down:Long,burst:Boolean=false){
  checkTouch()
  val time=SystemClock.uptimeMillis()
  if(burst && action==MotionEvent.ACTION_UP){
   longestPressMs=maxOf(longestPressMs,time-down)
   if(time-down>=ViewConfiguration.getLongPressTimeout())longPressCount++
  }
  val event=MotionEvent.obtain(down,time,action,p.first,p.second,0)
  event.source=InputDevice.SOURCE_TOUCHSCREEN
  // A slow software renderer may take a full long-press timeout to deliver
  // a DOWN acknowledgement. Queue UP normally and synchronize on its result.
  val sync=!(avd && burst && action==MotionEvent.ACTION_DOWN)
  try{check(automation.injectInputEvent(event,sync)){"Touch injection failed"}}finally{event.recycle()}
 }
 fun tap(key:String){val p=point(key);val down=SystemClock.uptimeMillis();inject(0,p,down);SystemClock.sleep(35);inject(1,p,down);SystemClock.sleep(35)}
 fun multi(action:Int,index:Int,positions:List<Pair<Float,Float>>,ids:List<Int>,down:Long){
  checkTouch()
  val props=Array(positions.size){i->MotionEvent.PointerProperties().apply{id=ids[i];toolType=MotionEvent.TOOL_TYPE_FINGER}}
  val coords=Array(positions.size){i->MotionEvent.PointerCoords().apply{x=positions[i].first;y=positions[i].second;pressure=1f;size=1f}}
  val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),positions.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
  try{check(automation.injectInputEvent(e,true))}finally{e.recycle()};SystemClock.sleep(35)
 }
 fun overlap(first:String,second:String,release:Int){val a=point(first);val down=SystemClock.uptimeMillis();multi(0,0,listOf(a),listOf(0),down);val b=point(second);multi(5,1,listOf(a,b),listOf(0,1),down);multi(6,release,listOf(a,b),listOf(0,1),down);multi(1,0,listOf(if(release==0)b else a),listOf(if(release==0)1 else 0),down)}
 fun descendants(view:android.view.ViewGroup):List<View> = (0 until view.childCount).flatMap{val child=view.getChildAt(it);listOf(child)+if(child is android.view.ViewGroup)descendants(child)else emptyList()}
 fun tapView(view:View){val p=main{check(view.isShown && view.rootView===ime.panel.rootView && view.width>0 && view.height>0){"Detached test button"};val loc=IntArray(2);view.getLocationOnScreen(loc);loc[0]+view.width/2f to loc[1]+view.height/2f};val down=SystemClock.uptimeMillis();inject(0,p,down);inject(1,p,down);waitForIdleSync()}
 fun swipe(word:String){val route=main{val v=ime.panel.keys;val loc=IntArray(2);v.getLocationOnScreen(loc);val g=v.gestureLayout();val centers=word.fold(emptyList<GesturePoint>()){a,c->val p=g.centers.getValue(c);if(a.lastOrNull()==p)a else a+p};SpatialGestureDecoder.resample(centers,40).map{it.x+loc[0] to it.y+loc[1]}};val down=SystemClock.uptimeMillis();inject(0,route.first(),down);for(p in route.drop(1)){SystemClock.sleep(9);inject(2,p,down)};inject(1,route.last(),down)}
 fun expect(value:String,stage:String=""){
  try{await("Expected synthetic text '$value'"){text()==value}}
  catch(problem:IllegalStateException){
   // The test editor contains only fixed examples. Report lengths and the
   // first mismatching index without ever copying a field's contents.
   val actual=text()
   val index=value.commonPrefixWith(actual).length
   throw IllegalStateException("$stage mismatch at index $index of ${value.length}, actual length ${actual.length}",problem)
  }
 }
 fun chooseCandidate(value:String){
  var candidate:TextView?=null
  await("candidate '$value'"){main{
   candidate=descendants(ime.panel).filterIsInstance<TextView>().firstOrNull{
    it.isShown&&it.isClickable&&it.contentDescription?.toString()==value
   };candidate!=null
  }}
  tapView(candidate?:error("Candidate disappeared: $value"))
 }
 // Test positions are taken from the visible keys, independent of the hit detector.
 private fun activeKeys():KeysView {
  check(activity.hasWindowFocus() && editor().hasFocus() &&
   ime.currentInputEditorInfo?.packageName==targetContext.packageName &&
   ime.currentInputEditorInfo?.fieldId==fieldId && ime.panel.keys.isShown) {
   "Test keyboard or field lost focus"
  }
  return ime.panel.keys
 }
 private fun tapSpaceEdge(right:Boolean,drift:Boolean=false) {
  val (start,end)=main {
   val keys=activeKeys()
   val space=keys.hits.single{it.key.value==KeyboardModel.SPACE}.rect
   val at=IntArray(2)
   keys.getLocationOnScreen(at)
   val inset=(if(drift)4f else 2f)*keys.d
   val x=at[0]+(if(right)space.right-inset else space.left+inset)
   val y=at[1]+space.centerY()
   (x to y) to ((if(drift)x+19f*keys.d else x) to y)
  }
  val down=SystemClock.uptimeMillis()
  inject(MotionEvent.ACTION_DOWN,start,down)
  SystemClock.sleep(24)
  if(drift)inject(MotionEvent.ACTION_MOVE,end,down)
  inject(MotionEvent.ACTION_UP,end,down)
  waitForIdleSync()
  main{activeKeys()}
 }
 private fun expectSentence(prefix:String,word:String){
  val initial=word.first().toString()
  await("Automatic return to alphabet and capital $initial"){
   main{ime.layer==0 && ime.shift==1 && activeKeys().hits.any{it.key.value==initial}}
  }
  tap(initial)
  expect(prefix+initial)
  await("One-shot capital consumed"){
   main{ime.shift==0 && activeKeys().hits.any{it.key.value==word[1].toString()}}
  }
  word.drop(1).forEach{tap(it.toString())}
  expect(prefix+word)
  check(main{editor().selectionStart==editor().length() && editor().selectionEnd==editor().length()})
 }
 // A slow emulator can spend more than 350 ms on a single frame. Give its
 // replay a fresh time range that cannot overlap the preceding tap. On a
 // physical phone use the actual contact times and wait between the taps.
 private fun spacePair(intervalMs:Long) {
  require(intervalMs in 70L..900L)
  val p=point("space")
  if(avd)SystemClock.sleep(intervalMs+36)
  val first=SystemClock.uptimeMillis()-(if(avd)intervalMs+36 else 0L)
  val contacts=LongArray(2)
  for(index in 0..1) {
   val scheduled=if(index==0)first else contacts[0]+intervalMs
   val remaining=scheduled-SystemClock.uptimeMillis()
   if(remaining>0)SystemClock.sleep(remaining)
   for(action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)){
    if(!avd && action==MotionEvent.ACTION_UP)SystemClock.sleep(24)
    checkTouch()
    val time=if(!avd)SystemClock.uptimeMillis() else if(action==MotionEvent.ACTION_DOWN)scheduled else scheduled+36
    if(action==MotionEvent.ACTION_DOWN)contacts[index]=time
    val event=MotionEvent.obtain(contacts[index],time,action,p.first,p.second,0)
    event.source=InputDevice.SOURCE_TOUCHSCREEN
    try{check(automation.injectInputEvent(event,!avd || action==MotionEvent.ACTION_UP)){"Pair injection failed at $index / $action"}}finally{event.recycle()}
   }
  }
  waitForIdleSync()
  val actual=contacts[1]-contacts[0]
  sendStatus(0,Bundle().apply{putString("contactIntervalMs",actual.toString())})
  check((actual<350L)==(intervalMs<350L)){"Missed contact interval $intervalMs, measured $actual"}
 }
 private fun typingChecks(){
  case("D40 Visible space edges cannot activate Enter or emoji"){
   focus(language="ru",value="Привет")
   tapSpaceEdge(right=true)
   expect("Привет ")
   tap("и")
   tapSpaceEdge(right=false)
   expect("Привет и ")
   tap("я")
   tapSpaceEdge(right=true,drift=true)
   expect("Привет и я ")
  }
  case("D41 Period via 123 returns to letters and capitalizes exactly one RU and EN letter"){
   for((language,first,next) in listOf(Triple("ru","Привет","Мир"),Triple("en","Hello","World"))){
    focus(language=language,value=first)
    tap("layer")
    tap(".")
    expect("$first.")
    tap("space")
    expect("$first. ")
    expectSentence("$first. ",next)
   }
  }
  case("D42 Choosing a word leaves no gap before punctuation or duplicate spaces"){
   focus(language="ru",value="Превет")
   chooseCandidate("Привет")
   expect("Привет ")
   tap("layer");tap(".");tap("space")
   expect("Привет. ")
   expectSentence("Привет. ","Да")
   focus(language="en",value="thsi")
   chooseCandidate("this")
   expect("this ")
   tap("space")
   tap("a")
   expect("this a")
  }
  case("D43 T9 preserves Russian inflections and still fixes obvious typos"){
   for(word in listOf("встречку","сменку","рождений","задолбали","приглушения","ооочень")){
    focus(language="ru",value=word)
    tap("space")
    expect("$word ")
   }
   focus(language="ru",value="полсе")
   tap("space");expect("после ")
   tap("delete");expect("полсе")
   tap("space");expect("полсе ")
  }
  case("D44 Intentional Enter inserts a single newline and activates one capital"){
   focus(language="ru",value="Первая")
   tap("enter")
   expect("Первая\n")
   expectSentence("Первая\n","Да")
  }
  case("D45 Double space inserts a period and capitalizes the actual next letter"){
   focus(language="ru",value="Привет")
   spacePair(150)
   expect("Привет. ")
   expectSentence("Привет. ","Мир")
   focus(language="ru",value="Привет")
   spacePair(600)
   expect("Привет  ")
   check(main{ime.shift==0}){"Slow spaces must not start a new sentence"}
  }
  case("D46 Soft wrapping leaves only ordinary spaces in the text"){
   focus(language="ru",value="Слова для проверки переноса строки ".repeat(3)+"мир")
   val value=text()
   tapSpaceEdge(right=true)
   "мир".forEach{tap(it.toString())}
   expect("$value мир")
   await("Text wraps in the test editor"){main{editor().lineCount>1}}
   check(text().none{it=='\n'||it=='\r'||it=='\u2028'||it=='\u2029'})
  }
  case("D47 Paced Android key-view taps with exact text, spacing and case"){
   // UI automation cannot sustain phone-rate down/up pairs when the emulator
   // renders in software. Dispatch inside our own IME and measure achieved time.
   // D32 and D37 still test the complete input path through the system.
   val measurements=JSONArray()
   fun burst(language:String,initial:String,raw:String,expected:String){
    focus(language=language,value=initial)
    val intervals=ArrayList<Long>()
    val started=SystemClock.uptimeMillis()
    var previous=started
    for((index,char) in raw.withIndex()){
     val due=started+index*45L
     val remaining=due-SystemClock.uptimeMillis()
     if(remaining>0)SystemClock.sleep(remaining)
     val down=main{
      val view=activeKeys()
      val value=if(char==' ')"space" else if(char=='#')"layer" else char.toString()
      val rect=view.hits.single{it.key.value.equals(value,ignoreCase=true)}.rect
      val at=SystemClock.uptimeMillis()
      for(action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)){
       val event=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,rect.centerX(),rect.centerY(),0)
       event.source=InputDevice.SOURCE_TOUCHSCREEN
       try{check(view.dispatchTouchEvent(event))}finally{event.recycle()}
      }
      at
     }
     if(index>0)intervals.add(down-previous)
     previous=down
    }
    val elapsed=SystemClock.uptimeMillis()-started
    expect(expected)
    check(main{editor().selectionEnd==expected.length && editor().selectionStart==expected.length})
    measurements.put(JSONObject().put("language",language).put("taps",raw.length)
     .put("expectedLength",expected.length).put("targetIntervalMs",45).put("elapsedMs",elapsed)
     .put("firstToLastMs",previous-started).put("intervalP50Ms",intervals.sorted()[intervals.size/2])
     .put("intervalP95Ms",intervals.sorted()[((intervals.size-1)*.95).toInt()]).put("matched",true))
   }
   burst("en","Say ","hello world ".repeat(8),"Say "+"hello world ".repeat(8))
   burst("ru","Начало","#. мир превет спасибо".repeat(4)+" ","Начало"+". Мир привет спасибо".repeat(4)+" ")
   File(output,"paced-burst.json").writeText(measurements.toString(2))
   sendStatus(0,Bundle().apply{putString("pacedResults",measurements.toString())})
  }
  case("D48 A doubtful token remains underlined without a guessed replacement"){
   val word="лвтсчпамтсбичитсььс"
   val first="Проверка "
   val original=main{ime.prefs.getBoolean("spellcheck",true)}
   try{
    main{ime.prefs.edit().putBoolean("spellcheck",true).commit()}
    focus(language="ru",value=first+word.dropLast(1))
    main{
     activeKeys()
     // One main-thread transaction forces the no-idle boundary case on slow devices.
     ime.key(word.last().toString());ime.key("space");ime.key("с")
    }
    val expected="$first$word с"
    expect(expected)
    fun valid()=main{
     activeKeys()
     val field=editor()
     val text=field.text
     val spans=text.getSpans(0,text.length,android.text.style.SuggestionSpan::class.java).filter{
      it.localeObject?.language=="ru" && it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0
     }
     text.toString()==expected && field.selectionStart==expected.length && field.selectionEnd==expected.length &&
       android.view.inputmethod.BaseInputConnection.getComposingSpanStart(text)<0 &&
       spans.size==1 && spans.single().suggestions.isEmpty() && text.getSpanStart(spans.single())==first.length &&
       text.getSpanEnd(spans.single())==first.length+word.length
    }
    await("Only the unknown word is underlined with an empty suggestions list"){valid()}
    SystemClock.sleep(450)
    check(valid())
    if(avd)captureSettings(activity,"spelling-after-next-initial")
    tap("л");tap("о");tap("в");tap("о")
    expect("$first$word слово")
    check(main{editor().selectionEnd==editor().length()})
   }finally{main{ime.prefs.edit().putBoolean("spellcheck",original).commit()}}
  }
  case("D49 Manual space before question mark preserves undo and one capital"){
   focus(language="ru",value="Превет")
   tap("space");expect("Привет ")
   tap("layer");tap("?");expect("Привет?")
   tap("delete");expect("Превет")
   focus(language="ru",value="Как дела")
   tap("space");tap("layer");tap("?");tap("space")
   expect("Как дела? ")
   expectSentence("Как дела? ","Да")
  }
  case("D50 Two rejected palm contacts leave only the intended letter"){
   if(Build.VERSION.SDK_INT>=33){
    for(cancelled in 0..1){
     focus(language="ru",value="сло")
     main{
      val view=activeKeys()
      val values=if(cancelled==0)listOf("space","в")else listOf("в","space")
      val at=SystemClock.uptimeMillis()
      fun touch(action:Int,index:Int,ids:List<Int>,flags:Int=0){
       val properties=ids.map{id->MotionEvent.PointerProperties().also{it.id=id;it.toolType=MotionEvent.TOOL_TYPE_FINGER}}.toTypedArray()
       val positions=ids.map{id->
        val r=view.hits.single{it.key.value==values[id]}.rect
        MotionEvent.PointerCoords().apply{x=r.centerX();y=r.centerY();pressure=1f;size=1f}
       }.toTypedArray()
       val e=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
        ids.size,properties,positions,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,flags)
       try{check(view.dispatchTouchEvent(e))}finally{e.recycle()}
      }
      touch(MotionEvent.ACTION_DOWN,0,listOf(0))
      touch(MotionEvent.ACTION_POINTER_DOWN,1,listOf(0,1))
      touch(MotionEvent.ACTION_POINTER_UP,cancelled,listOf(0,1),MotionEvent.FLAG_CANCELED)
      touch(MotionEvent.ACTION_UP,0,listOf(1-cancelled))
     }
     expect("слов")
    }
   }
  }
  case("D51 All nine lower letters keep their position around gaps"){
   focus(language="ru",value="а")
   val row="ячсмитьбю"
   main{
    val v=activeKeys()
    val d=v.d
    // Each of the 11 columns has the same width and centre on all RU rows.
    for(i in 0..10){
     val top=v.hits[i].rect
     for(index in intArrayOf(i+11,i+22)){
      val key=v.hits[index].rect
      check(kotlin.math.abs(top.centerX()-key.centerX())<.2f &&
       kotlin.math.abs(top.width()-key.width())<.2f){"Misaligned column $i"}
     }
    }
    val rects=row.map{letter->v.hits.single{it.key.value==letter.toString()}.rect}
    fun stroke(x:Float,y:Float,toX:Float,toY:Float){
     val down=SystemClock.uptimeMillis()
     for(action in intArrayOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
      val start=action==MotionEvent.ACTION_DOWN
      val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,if(start)x else toX,if(start)y else toY,0)
      event.source=InputDevice.SOURCE_TOUCHSCREEN
      try{check(v.dispatchTouchEvent(event))}finally{event.recycle()}
     }
    }
    for(r in rects)stroke(r.centerX(),r.bottom+6*d,r.centerX(),r.bottom-4*d)
    for(r in rects)stroke(r.centerX(),r.top-6*d,r.centerX(),r.top+4*d)
    for(r in rects)stroke(r.left-4*d,r.centerY(),r.left+4*d,r.centerY())
    for(r in rects.asReversed())stroke(r.right+4*d,r.centerY(),r.right-4*d,r.centerY())
   }
   val expected="а"+row.repeat(3)+row.reversed()
   expect(expected)
   check(main{editor().selectionEnd==expected.length && ime.shift==0 && !ime.isDecodingGesture})
  }
  case("D52 Rolling across two lower letters onto Space stays a single tap"){
   focus(language="ru",value="ал")
   main{
    val v=activeKeys()
    val i=v.hits.single{it.key.value=="и"}.rect
    val t=v.hits.single{it.key.value=="т"}.rect
    val space=v.hits.single{it.key.value==KeyboardModel.SPACE}.rect
    // Same physical path relative to the actual buttons in any display mode.
    val d=v.d
    val down=SystemClock.uptimeMillis()
    fun send(action:Int,ms:Long,x:Float,y:Float){
     val event=MotionEvent.obtain(down,down+ms,action,x,y,0)
     event.source=InputDevice.SOURCE_TOUCHSCREEN
     try{check(v.dispatchTouchEvent(event))}finally{event.recycle()}
    }
    send(MotionEvent.ACTION_DOWN,0,i.centerX(),i.centerY())
    send(MotionEvent.ACTION_MOVE,30,t.left+2*d,i.centerY()+10*d)
    send(MotionEvent.ACTION_MOVE,60,t.left+3*d,space.top+2*d)
    check(!v.swiping)
    send(MotionEvent.ACTION_UP,72,t.left+3*d,space.top+2*d)
    check(!ime.isDecodingGesture)
   }
   expect("али")
  }
 }
 private fun snapshotSettings(prefs:SharedPreferences):Map<String,Any?> {
  val keys=listOf("theme","language","recent","hand","spellcheck","autocorrect",
    "suggestions","popup","haptic","personalWords",PersonalWords.FORMS,"layoutCorrection","caps","period","smartSpacing","t9Level")
  val values=prefs.all
  return keys.associateWith{key->values[key].let{if(it is Set<*>)it.toSet() else it}}
 }
 private fun restoreSettings(prefs:SharedPreferences,previous:Map<String,Any?>) {
  val edit=prefs.edit()
  for((key,value) in previous)when(value){
   null->edit.remove(key)
   is Boolean->edit.putBoolean(key,value)
   is String->edit.putString(key,value)
   is Set<*>->edit.putStringSet(key,value.filterIsInstance<String>().toSet())
  }
  if(avd){
   requestedRestoreLanguage?.let{edit.putString("language",it)}
   requestedRestoreTheme?.let{edit.putString("theme",it)}
  }
  check(edit.commit()){"Failed to persist original preferences"}
  KeyboardService.current?.takeIf{service->
   ::activity.isInitialized && activity.hasWindowFocus() && service.currentInputEditorInfo?.packageName==targetContext.packageName
  }?.let{service->
   service.lang=prefs.getString("language","ru")?:"ru"
   if(service.isInputViewShown)service.panel.showKeys()
  }
 }
 private fun copyPanel(headerOnly:Boolean=false):Bitmap {
  check(avd && !noCapture)
  waitForIdleSync();SystemClock.sleep(150)
  val source=main{
   check(ime.currentInputEditorInfo?.packageName==targetContext.packageName&&editor().hasFocus())
   val panel=ime.panel;val loc=IntArray(2);panel.getLocationInWindow(loc)
   val height=if(headerOnly)panel.dp(42f).toInt() else panel.height
   ime.window!!.window!! to android.graphics.Rect(loc[0],loc[1],loc[0]+panel.width,loc[1]+height)
  }
  val bitmap=Bitmap.createBitmap(source.second.width(),source.second.height(),Bitmap.Config.ARGB_8888)
  val completed=java.util.concurrent.CountDownLatch(1);val result=java.util.concurrent.atomic.AtomicInteger(-1)
  PixelCopy.request(source.first,source.second,bitmap,{code->result.set(code);completed.countDown()},Handler(Looper.getMainLooper()))
  check(completed.await(3,java.util.concurrent.TimeUnit.SECONDS)&&result.get()==PixelCopy.SUCCESS){"Own-window capture failed"}
  return bitmap
 }
 fun capture(name:String){
  if(noCapture)return
  val bitmap=copyPanel()
  File(output,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
 }
 // Use only the synthetic editor on an opted-in emulator. Inspect the rendered
 // glyph in memory, independently of the preview's own layout calculation.
 private fun checkTopRowPreview(prefs:SharedPreferences){
  check(avd && !noCapture)
  main{prefs.edit().putString("theme","dark").putString("hand","center")
   .putBoolean("popup",true).putBoolean("suggestions",false).commit()}
  focus(language="ru")
  main{ime.panel.forgetCandidates()}
  for(key in listOf("й","н","х")){
   val p=point(key)
   val (expected,d)=main{
    val loc=IntArray(2);ime.panel.getLocationOnScreen(loc)
    (p.first-loc[0]) to ime.panel.density
   }
   val down=SystemClock.uptimeMillis()
   try{
    inject(MotionEvent.ACTION_DOWN,p,down)
    val bitmap=copyPanel(headerOnly=true)
    try{
     val bounds=android.graphics.Rect()
     var count=0
     for(y in 0 until bitmap.height)for(x in 0 until bitmap.width){
      val pixel=bitmap.getPixel(x,y)
      if(android.graphics.Color.alpha(pixel)>245 &&
         android.graphics.Color.red(pixel)>218 && android.graphics.Color.green(pixel)>218){
       bounds.union(x,y,x+1,y+1);count++
      }
     }
     check(count>=30*d*d && bounds.height()>=12*d && bounds.top>0 && bounds.bottom<bitmap.height){
      "Missing or clipped preview for $key, ink=$count bounds=$bounds"
     }
     val offset=(bounds.exactCenterX()-expected)/d
     check(kotlin.math.abs(offset)<=2f){"Preview for $key shifted by $offset dp, bounds=$bounds"}
    }finally{bitmap.recycle()}
   }finally{inject(MotionEvent.ACTION_CANCEL,p,down)}
   check(main{activeKeys().pressed==null})
   expect("")
  }
 }
 private fun typeBurst(raw:String){
  for(c in raw){
   val p=point(if(c==' ')"space" else c.toString())
   val down=SystemClock.uptimeMillis()
   inject(MotionEvent.ACTION_DOWN,p,down,burst=true)
   inject(MotionEvent.ACTION_UP,p,down,burst=true)
  }
 }
 private fun interactionChecks(prefs:SharedPreferences){
  val original=snapshotSettings(prefs).filterKeys{it in setOf("caps","autocorrect","suggestions","spellcheck","t9Level","language","personalWords",PersonalWords.FORMS)}
  fun candidates():List<TextView>{
   val row=ime.panel.getChildAt(0)as ViewGroup
   return descendants(row).filterIsInstance<TextView>().filter{it.isClickable && it.isShown && it.width>0}
  }
  fun waitForMenu(first:String){
   await("First expected suggestion in synthetic editor"){main{
    candidates().firstOrNull()?.contentDescription?.toString()==first
   }}
  }
  try{
   main{check(prefs.edit().putBoolean("caps",false).putBoolean("autocorrect",true)
      .putBoolean("suggestions",true).putBoolean("spellcheck",true)
      .putString("t9Level","balanced").commit())}
   case("D69 Multilingual continuations follow the phrase, including negation"){
    for((language,lead,expected)in listOf(
       Triple("ru","Как у вас ","дела"),Triple("ru","У нас нет ","времени"),
       Triple("ru","У нас есть ","время"),Triple("en","How are you ","doing"))){
     focus(value=lead,language=language)
     waitForMenu(expected)
     chooseCandidate(expected)
     expect(lead+expected+" ","single continuation")
    }
   }
   case("D70 Two independent typing errors and safe alternatives with real keys"){
    focus(language="ru")
    typeBurst("инфромцаия ");expect("информация ","double Russian typo")
    tap("delete");expect("инфромцаия","restore both errors")
    focus(language="en")
    typeBurst("keyblsrd ");expect("keyboard ","double English typo")
    focus(value="собщнеие",language="ru")
    tap("space");expect("собщнеие ","uncertain word stays")
   }
   case("D71 Only deliberate next-word choices affect the current field"){
    val start="Как у тебя "
    focus(value=start,language="ru")
    waitForMenu("дела")
    val initial=main{candidates().map{it.contentDescription.toString()}}
    check(initial.size==3){"Incomplete next-word menu"}
    val pick=initial.last()
    val generation=main{ime.session}
    chooseCandidate(pick)
    expect(start+pick+" ","selected continuation")
    main{check(ime.session==generation);editor().setSelection(editor().length())}
    typeBurst("как у тебя ")
    waitForMenu(pick)
    check(main{ime.session==generation && candidates().map{it.contentDescription.toString()}.toSet()==initial.toSet()})
    focus(value=start,language="ru")
    waitForMenu("дела")
    check(main{ime.session!=generation})
   }
   case("D72 Two undos stop one automatic replacement, manual acceptance re-enables it"){
    focus(value="вот ",language="ru")
    val written=StringBuilder("вот ")
    repeat(2){
     typeBurst("ашибка ")
     expect(written.toString()+"ошибка ","confident correction")
     tap("delete");expect(written.toString()+"ашибка","undo")
     tap("space");written.append("ашибка ")
     expect(written.toString(),"literal space")
    }
    typeBurst("ашибка ")
    written.append("ашибка ")
    expect(written.toString(),"after two rejections")
    typeBurst("ашибка")
    await("Manual correction after two rejections"){main{
     candidates().any{it.contentDescription=="ошибка" && (Build.VERSION.SDK_INT<30 || it.stateDescription==null)}
    }}
    chooseCandidate("ошибка");written.append("ошибка ")
    expect(written.toString(),"manual acceptance")
    typeBurst("ашибка ")
    expect(written.toString()+"ошибка ","ordinary correction again")
   }
   case("D73 No loss of a draft on Delete behind a length-limited swipe"){
    val field=main{activity.findViewById<EditText>(100)}
    val filters=main{field.filters}
    try{
     focus(value="hello",language="en")
     main{
      field.filters=arrayOf(android.text.InputFilter.LengthFilter(5))
      ime.swipe("world".toList())
      check(ime.isDecodingGesture)
      ime.key("delete")
     }
     await("Filtered gesture finishes"){main{!ime.isDecodingGesture}}
     waitForIdleSync()
     expect("hello","rejected gesture did not steal preceding word")
     tap("delete");expect("hell","new delete still works")
    }finally{main{field.filters=filters}}
   }
   case("D74 A language change keeps the space after a completed swipe"){
    focus(language="en")
    main{ime.swipe("helo".toList())}
    expect("hello","English gesture")
    val globe=main{descendants(ime.panel).single{it.isShown && it.isClickable && it.contentDescription=="Переключить русский и английский"}}
    tapView(globe)
    await("Russian grid"){main{ime.lang=="ru" && activeKeys().hits.any{it.key.value=="д"}}}
    tap("д");expect("hello д","next language")
   }
   case("D75 Deliberate taps after a centred two-thumb pattern stay on the lower row"){
    focus(language="ru",value="а")
    val seed=point("и")
    val density=main{activeKeys().d}
    repeat(12){i->
     val p=seed.first+(if(i%2==0)-5f else 5f)*density to seed.second
     val down=SystemClock.uptimeMillis()
     inject(MotionEvent.ACTION_DOWN,p,down,burst=true)
     inject(MotionEvent.ACTION_UP,p,down,burst=true)
    }
    typeBurst("ячсмитьбю")
    expect("а"+"и".repeat(12)+"ячсмитьбю","no neighbouring action")
   }
   case("D76 Explicit personal spelling is a suggestion only in ordinary text"){
    val sample="Кванторика"
    main{
     // Exercise the new spelling without temporarily discarding any saved entry.
     val words=prefs.getStringSet("personalWords",emptySet()).orEmpty()+sample.lowercase()
     val forms=prefs.getStringSet(PersonalWords.FORMS,emptySet()).orEmpty()+sample
     check(prefs.edit().putStringSet("personalWords",words).putStringSet(PersonalWords.FORMS,forms).commit())
    }
    focus(language="ru",value="проект кван")
    chooseCandidate(sample);expect("проект Кванторика ","preserve saved spelling")
    tap("delete");expect("проект кван","restore original prefix")
    focus(language="ru",value="проект кванторика")
    tap("space");expect("проект кванторика ","do not force spelling")
    focus(id=104,language="ru",value="кван")
    await("Protected field does not show saved spellings"){main{ime.privateField && candidates().none{it.contentDescription==sample}}}
   }
   case("D77 Filtered replacement and undo preserve the word and its neighbours"){
    val field=main{activity.findViewById<EditText>(100)}
    val prior=main{field.filters}
    fun block(word:String){main{
     field.filters=prior+android.text.InputFilter{source,start,end,_,_,_->
      if(source.subSequence(start,end).toString()==word)"" else null
     }
    }}
    try{
     focus(language="ru",value="это приветт")
     block("привет ")
     tap("space");expect("это приветт ","editor refused the shorter correction")
     main{field.filters=prior}
     focus(language="ru",value="тут ашибка")
     tap("space");expect("тут ошибка ","correction")
     block("ашибка")
     tap("delete");expect("тут ошибка ","undo declined by editor")
     main{field.filters=prior}
     tap("delete");expect("тут ошибка","delete remains available")
    }finally{main{field.filters=prior}}
   }
  }finally{main{restoreSettings(prefs,original)}}
 }
 private fun writingChecks(prefs:SharedPreferences){
  val previous=snapshotSettings(prefs).filterKeys{it in setOf("caps","autocorrect","suggestions","spellcheck","t9Level")}
  val field=main{activity.findViewById<EditText>(100)}
  val originalType=main{field.inputType}
  try{
   main{check(prefs.edit().putBoolean("caps",false).putBoolean("autocorrect",true).putBoolean("suggestions",true)
     .putBoolean("spellcheck",true).putString("t9Level","balanced").commit())}
   case("D61 Russian names and cities with inflection, preview, undo and rejection"){
    focus(value="привет ",language="ru")
    typeBurst("иван")
    await("Capitalized name offered before Space"){main{
     descendants(ime.panel).filterIsInstance<TextView>().any{
      it.isShown && it.isClickable && it.contentDescription?.toString()=="Иван" &&
       (Build.VERSION.SDK_INT<30 || it.stateDescription?.toString()=="Заменить по пробелу")
     }
    }}
    tap("space");expect("привет Иван ","name on space")
    tap("delete");expect("привет иван","restore typed name")
    tap("space");expect("привет иван ","confirmed lowercase")
    typeBurst("из москвы ");expect("привет иван из Москвы ","city case")
   }
   case("D62 Full city names and English capitalization"){
    focus(value="живу в ",language="ru");typeBurst("нижнем новгороде ")
    expect("живу в Нижнем Новгороде ","multiword city")
    tap("delete");expect("живу в нижнем новгороде","full city undo")
    focus(value="я в санкт-петербурге",language="ru");tap("space");expect("я в Санкт-Петербурге ","hyphenated city")
    // Confirm the starting state independently from the casing of subsequent
    // words. Record flags only. Never copy text out of an editor for diagnosis.
    val seed="hi "
    focus(value=seed,language="en")
    check(main{val field=editor()
     field.text.toString()==seed && field.selectionStart==seed.length && field.selectionEnd==seed.length
    }){"English starter was not ready before the first key"}
    typeBurst("john in new york ")
    try{expect("hi John in New York ","English")}
    catch(problem:IllegalStateException){
     val flags=main{
      val field=editor()
      val value=field.text.toString()
      "prefix=${value.startsWith(seed)} trailing=${value.endsWith(seed)} " +
       "onlyInitialCase=${value=="Hi John in New York "} cursorAtEnd=${field.selectionEnd==value.length}"
     }
     throw IllegalStateException("${problem.message}, $flags",problem)
    }
   }
   case("D63 Fast joined and spaced hyphens, safe homonyms and one-tap opt-in"){
    focus(language="ru");typeBurst("както ктонибудь коечто порусски ")
    expect("как-то кто-нибудь кое-что по-русски ","hyphen family")
    tap("delete");expect("как-то кто-нибудь кое-что порусски","restore joined word")
    focus(value="как ",language="ru");typeBurst("то");chooseCandidate("как-то");expect("как-то ","two-word tap")
    chooseCandidate("Вернуть «как то»");expect("как то ","two-word undo")
    focus(value="по ",language="ru");typeBurst("новому адресу ");expect("по новому адресу ","preposition")
   }
   case("D64 Same Space rules in a message editor advertising conflicting flags"){
    try{
     main{field.setRawInputType(0x2ac001)}
     focus(language="ru")
     check(main{!ime.prose && ime.currentInputEditorInfo?.packageName==targetContext.packageName})
     typeBurst("иван както приехал из казани ")
     expect("Иван как-то приехал из Казани ","message field")
     tap("delete");expect("Иван как-то приехал из казани","message undo")
    }finally{main{field.setRawInputType(originalType)}}
   }
   case("D65 Lowercase nouns and handles survive ordinary Space"){
    focus(language="ru");typeBurst("вера в себя и новый роман ")
    expect("вера в себя и новый роман ","homonyms")
    focus(value="ссылка @москва",language="ru");tap("space");expect("ссылка @москва ","handle")
    focus(value="окно не мыто",language="ru");tap("space");expect("окно не мыто ","adjective")
   }
   case("D66 Whole phrase correction on tap preserves the rest of the draft"){
    focus(value="был в нижнем ",language="ru")
    typeBurst("новгороде");chooseCandidate("Нижнем Новгороде")
    expect("был в Нижнем Новгороде ","whole city picked")
    tap("delete");expect("был в нижнем новгороде","whole city restored")
    tap("space");expect("был в нижнем новгороде ","whole city rejected")
   }
   case("D67 Name fields capitalize each initial without dictionary replacement"){
    try{
     main{
      check(prefs.edit().putBoolean("caps",true).commit())
      field.setRawInputType(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME)
     }
     focus(language="ru",keepCase=true)
     expectSentence("","Иван");tap("space")
     expectSentence("Иван ","Превет");tap("space")
     expect("Иван Превет ","original spelling preserved")
     check(main{!ime.prose})
    }finally{
     main{field.setRawInputType(originalType);check(prefs.edit().putBoolean("caps",false).commit())}
    }
   }
   case("D68 A full editor cannot truncate a correction or a longer undo"){
    val filters=main{field.filters}
    try{
     main{field.filters=arrayOf(android.text.InputFilter.LengthFilter(6))}
     focus(value="както",language="ru");tap("space");expect("както ","no partial word")
     focus(value="прийду",language="ru");tap("space");expect("приду ","correction fits")
     // Immediate undo and cursor undo have the same label. The old button
     // deliberately discards stale clicks until the new selection is rendered.
     val rendered=KeyboardPanel::class.java.getDeclaredField("candidateContext").apply{isAccessible=true}
     main{field.setSelection(2)}
     val waitingAt=SystemClock.uptimeMillis()
     var sawStale=false
     await("Undo belongs to the new cursor position"){main{
      val selection=ime.candidateContext()
      val button=descendants(ime.panel).filterIsInstance<TextView>().firstOrNull{
       it.isShown && it.isClickable && it.contentDescription?.toString()=="Вернуть «прийду»"
      }
      val current=selection.before=="пр" && selection.after=="иду " && selection.selected.isNullOrEmpty() &&
        field.selectionStart==2 && field.selectionEnd==2 && rendered.get(ime.panel)==selection
      if(button!=null && !current)sawStale=true
      current && button!=null && button.width>0 && button.height>0 && !button.isLayoutRequested
     }}
     sendStatus(0,Bundle().apply{
      putString("undoSelectionReadyMs",(SystemClock.uptimeMillis()-waitingAt).toString())
      putString("staleUndoLabel",sawStale.toString())
     })
     chooseCandidate("Вернуть «прийду»")
     try{await("Cursor has left the middle of the word"){main{field.selectionStart==5 && field.selectionEnd==5}}}
     catch(problem:IllegalStateException){
      val diagnostic=main{"start="+field.selectionStart+" end="+field.selectionEnd+
        " length="+field.length()+" intact="+(field.text.toString()=="приду ")}
      throw IllegalStateException("Full field undo: "+diagnostic,problem)
     }
     expect("приду ","undo would truncate")
     focus(value="превет",language="ru");tap("space");expect("превет","no room for separator")
     main{field.filters=arrayOf(android.text.InputFilter.LengthFilter(10))}
     focus(value="thank  Tom",language="en")
     main{field.setSelection(6)}
     await("cursor between spaces"){main{ime.candidateContext().before=="thank "}}
     main{ime.pickCandidate("you")};waitForIdleSync()
     expect("thank  Tom","preserve both spaces")
     main{field.filters=arrayOf(android.text.InputFilter.LengthFilter(9))}
     focus(value="say hello",language="en")
     main{check(!ime.isDecodingGesture);ime.swipe("helo".toList())}
     await("full field swipe"){main{!ime.isDecodingGesture}}
     tap("delete");expect("say hell","no deletion of existing word")
     main{field.filters=filters}
     focus(value="say there",language="en")
     main{field.setSelection(4)}
     await("cursor before right word"){main{ime.candidateContext().before=="say "}}
     main{ime.swipe("helo".toList())}
     expect("say hello there","swipe into draft")
     main{ime.pickCandidate("hello");ime.key(".")}
     expect("say hello. there","preserve next word")
    }finally{main{field.filters=filters}}
   }
  }finally{main{field.setRawInputType(originalType);restoreSettings(prefs,previous)}}
 }
 private fun checkLiveContextCorrection(prefs:SharedPreferences,chat:Boolean=false){
  val previous=snapshotSettings(prefs).filterKeys{it in setOf("caps","suggestions","spellcheck","autocorrect","t9Level")}
  val field=main{activity.findViewById<EditText>(100)}
  val originalType=main{field.inputType}
  try{
   if(chat)main{field.setRawInputType(0x2ac001)}
   main{check(prefs.edit().putBoolean("caps",false).putBoolean("suggestions",true)
    .putBoolean("spellcheck",true).putBoolean("autocorrect",true).putString("t9Level","balanced").commit())}
   focus(language="ru")
   if(chat)check(main{ime.currentInputEditorInfo?.inputType?.and(0x28000)==0x28000 && !ime.prose})
   val raw="не нало"
   typeBurst(raw)
   expect(raw)
   if(!chat)await("Only the second word is marked before Space"){main{
    val text=editor().text
    val marked=text.getSpans(0,text.length,android.text.style.SuggestionSpan::class.java)
     .filter{it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0}
    marked.size==1 && text.getSpanStart(marked.first())==3 && text.getSpanEnd(marked.first())==raw.length
   }}
   chooseCandidate("надо")
   expect("не надо ")
   check(main{editor().selectionStart==editor().length() && editor().selectionEnd==editor().length()})
  }finally{main{if(chat)field.setRawInputType(originalType);restoreSettings(prefs,previous)}}
 }
 // Feed only the editor metadata to our in-process IME. The actual field, window,
 // connection and every touch remain in TestActivity and retain their ownership checks.
 private fun checkDirectSpace(prefs:SharedPreferences,fast:Boolean){
  val previous=snapshotSettings(prefs).filterKeys{it in setOf("caps","suggestions","spellcheck","autocorrect","t9Level")}
  val field=main{activity.findViewById<EditText>(100)}
  val originalType=main{field.inputType}
  try{
   main{
    field.setRawInputType(0x2ac001)
    check(prefs.edit().putBoolean("caps",false).putBoolean("suggestions",true)
     .putBoolean("spellcheck",true).putBoolean("autocorrect",true).putString("t9Level","balanced").commit())
   }
   focus(language="ru")
   main{
    val service=ime
    check(!service.prose)
    val sample=EditorInfo().apply{
     packageName="com.instagram.android"
     inputType=0x2ac001
     imeOptions=0x02000001
     fieldId=field.id
     initialSelStart=field.selectionStart
     initialSelEnd=field.selectionEnd
    }
    service.onStartInput(sample,false)
    service.lang="ru";service.shift=0;service.panel.showKeys();service.refresh()
   }
   if(fast){
    typeBurst("не нало ")
    expect("не надо ")
    tap("delete");expect("не нало")
    tap("space");expect("не нало ")
    // Re-open our actual editor with the same input flags and its own package.
    focus(value="не нало",language="ru")
    tap("space");expect("не надо ")
   }else{
    typeBurst("не нало")
    expect("не нало")
    await("Space correction offered before tapping Space"){main{
     descendants(ime.panel).filterIsInstance<TextView>().any{
      it.isShown && it.isClickable && it.contentDescription?.toString()=="надо" &&
       (Build.VERSION.SDK_INT<30 || it.stateDescription?.toString()=="Заменить по пробелу")
     }
    }}
    tap("space");expect("не надо ")
    chooseCandidate("Вернуть «нало»");expect("не нало ")
   }
   check(main{editor().selectionStart==editor().length() && editor().selectionEnd==editor().length()})
  }finally{main{
   field.setRawInputType(originalType)
   restoreSettings(prefs,previous)
   KeyboardService.current?.takeIf{activity.hasWindowFocus() && field.hasFocus() &&
    it.currentInputEditorInfo?.packageName==targetContext.packageName && it.currentInputEditorInfo?.fieldId==field.id
   }?.let{(activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(field)}
  }}
 }
 fun captureSettings(settings:Activity,name:String){
  if(noCapture)return
  waitForIdleSync();SystemClock.sleep(150)
  val source=main{check(settings.hasWindowFocus() && ownWindow());val view=settings.window.decorView;Triple(settings.window,view.width,view.height)}
  val bitmap=Bitmap.createBitmap(source.second,source.third,Bitmap.Config.ARGB_8888)
  val completed=java.util.concurrent.CountDownLatch(1);val result=java.util.concurrent.atomic.AtomicInteger(-1)
  PixelCopy.request(source.first,bitmap,{code->result.set(code);completed.countDown()},Handler(Looper.getMainLooper()))
  check(completed.await(3,java.util.concurrent.TimeUnit.SECONDS)&&result.get()==PixelCopy.SUCCESS)
  File(output,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
 }
 // Explicitly requested, clean AVD only. Never run this capture on a personal device.
 private fun storeScreen(name:String,host:Activity,withKeyboard:Boolean){
  check(BuildConfig.STORE_EDITION && Build.HARDWARE in setOf("ranchu","goldfish"))
  waitForIdleSync();SystemClock.sleep(650)
  fun ownWindow()=automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName
  check(ownWindow())
  val bounds=main{
   check(host.hasWindowFocus())
   val root=host.window.decorView
   val at=IntArray(2)
   root.getLocationOnScreen(at)
   val system=root.rootWindowInsets
   val top=at[1]+system.stableInsetTop
   val bottom=if(withKeyboard){
    check(ime.currentInputEditorInfo?.packageName==targetContext.packageName&&ime.panel.isShown)
    val p=IntArray(2)
    ime.panel.getLocationOnScreen(p)
    val safeBottom=p[1]+ime.panel.height-ime.panel.paddingBottom
    check(safeBottom<=at[1]+root.height-system.stableInsetBottom){"Keyboard overlaps navigation bar"}
    safeBottom
   }else at[1]+root.height-system.stableInsetBottom
   android.graphics.Rect(at[0],top,at[0]+root.width,bottom)
  }
  val screen=automation.takeScreenshot()?:error("Capture unavailable")
  try {
   check(ownWindow())
   check(bounds.height()>bounds.width() && bounds.bottom<=screen.height && bounds.right<=screen.width)
   val height=minOf(bounds.height(),bounds.width()*16/9)
   val width=height*9/16
   val left=bounds.left+(bounds.width()-width)/2
   val y=if(withKeyboard)bounds.bottom-height else bounds.top
   val bitmap=Bitmap.createBitmap(screen,left,y,width,height)
   File(output,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
   File(output,"store-sizes.txt").appendText("$name $bounds image=$width x $height screen="+screen.width+"x"+screen.height+"\n")
   bitmap.recycle()
  } finally {screen.recycle()}
 }
 private fun storeIcon(){
  val bitmap=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
  val canvas=android.graphics.Canvas(bitmap)
  val surface=targetContext.getDrawable(R.drawable.ic_launcher_surface)!!
  surface.setBounds(0,0,512,512)
  surface.draw(canvas)
  // Reproduce the standard adaptive launcher's 72 dp viewport inside its 108 dp artboard.
  val glyph=targetContext.getDrawable(R.drawable.ic_launcher_keycaps)!!
  glyph.setBounds(-128,-128,640,640)
  glyph.draw(canvas)
  for(x in 0..511)for(y in intArrayOf(0,511))check(bitmap.getPixel(x,y) ushr 24==255)
  File(output,"icon-512.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
  bitmap.recycle()
 }
 private fun storeScreens(){
  check(!noCapture && BuildConfig.STORE_EDITION && avd && ownWindow())
  val prefs=targetContext.getSharedPreferences("keyboard",0)
  val previousHand=prefs.getString("hand","center")
  try{
   main{prefs.edit().putString("recent","").putString("theme","light").putString("hand","center").commit()}
   storeIcon()
   fun trial(theme:String){
    main{prefs.edit().putString("theme",theme).commit()}
    activity=startActivitySync(Intent(targetContext,TestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))as TestActivity
    await("Own trial screen",15000){main{activity.hasWindowFocus()}&&automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName}
   }
   trial("light")
   focus(language="ru")
   tap("shift")
   "Превет".forEach{tap(it.toString())}
   expect("Превет")
   await("Highlighted correction",15000){main{descendants(ime.panel).any{it.contentDescription=="Привет"}}}
   await("Underline",15000){main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).isNotEmpty()}}
   storeScreen("01-typing",activity,true)
   tap("space");expect("Привет ")
   storeScreen("02-corrected",activity,true)
   focus(language="ru",value="Встречаемся в пять? ")
   tap("emoji")
   await("Visible Fluent faces",12000){main{descendants(ime.panel).filterIsInstance<EmojiCell>().count{it.isShown&&it.useArtwork}>=18}}
   storeScreen("03-emoji",activity,true)
   trial("dark")
   focus(value="Thank you ",language="en")
   await("English next word",12000){main{descendants(ime.panel).any{it.contentDescription=="for"}}}
   storeScreen("04-english",activity,true)
   focus(language="ru",value="Поедем в парк после обеда?")
   tap("emoji")
   await("Search header",8000){main{descendants(ime.panel).any{it is TextView&&it.text.toString().contains("Поиск эмодзи")}}}
   val header=main{descendants(ime.panel).filterIsInstance<TextView>().first{it.text.toString().contains("Поиск эмодзи")}}
   tapView(header)
   main{val search=descendants(ime.panel).filterIsInstance<KeysView>().first{it.customKey!=null&&it.isShown};"сердце".forEach{search.emit(it.toString())}}
   await("Emoji search results",12000){main{descendants(ime.panel).filterIsInstance<EmojiCell>().any{it.isShown&&it.emoji.contains("❤")}}}
   storeScreen("05-emoji-search",activity,true)
   for(theme in listOf("light","dark")){
    main{prefs.edit().putString("theme",theme).commit()}
    val settings=startActivitySync(Intent(targetContext,SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))as SetupActivity
    await("Settings",10000){main{settings.hasWindowFocus()}&&automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName}
    waitForIdleSync()
    storeScreen("06-settings-$theme",settings,false)
    val mode=main{descendants(settings.box).first{it.contentDescription?.startsWith("Режим Т9,")==true}}
    main{mode.performClick()}
    waitForIdleSync()
    check(automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
    sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
    await("Settings after dialog"){main{settings.hasWindowFocus()}}
   }
  }finally{main{prefs.edit().putString("hand",previousHand).commit()}}
 }
 fun case(name:String,block:()->Unit){if(selectedCases.isNotEmpty()&&selectedCases.none{name.startsWith(it)})return;val started=SystemClock.elapsedRealtime();val row=JSONObject().put("case",name);try{block();row.put("status","PASS")}catch(t:Throwable){row.put("status","FAIL").put("error",t.toString());runCatching{capture("failure-${records.length()}")}};row.put("durationMs",SystemClock.elapsedRealtime()-started);records.put(row);sendStatus(0,Bundle().apply{putString("case",row.toString())})}
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);noCapture=!avd || arguments?.getString("noCapture")=="true";selectedCases=arguments?.getString("cases")?.split(",").orEmpty();requestedRestoreLanguage=arguments?.getString("restoreLanguage");requestedRestoreTheme=arguments?.getString("restoreTheme");requestedEnableSpelling=arguments?.getString("enableSpelling")=="true";performanceLabel=arguments?.getString("performanceLabel")?.replace(Regex("[^a-zA-Z0-9_-]"),"")?:"run";performanceTypos=arguments?.getString("performanceTypos")=="true";start()}
 override fun onStart(){
  val prefs=targetContext.getSharedPreferences("keyboard",0)
  val savedSettings=snapshotSettings(prefs)
  val originalTheme=requestedRestoreTheme?:prefs.getString("theme","system")
  try{
   output=File(targetContext.getExternalFilesDir(null),"keyboard-qa").apply{mkdirs()}
   automation=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)?:error("UI automation unavailable")
   activity=startActivitySync(Intent(targetContext,TestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))as TestActivity
   await("own test activity window after launch"){automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName&&main{activity.hasWindowFocus()}}
   if(requestedEnableSpelling)main{prefs.edit().putBoolean("spellcheck",true).commit()}
   val runTyping=selectedCases.isEmpty() || selectedCases.any { id-> (40..52).any{("D"+it).startsWith(id)} }
   if(runTyping)main{
    prefs.edit().putBoolean("caps",true).putBoolean("period",true).putBoolean("smartSpacing",true)
     .putBoolean("autocorrect",true).putBoolean("suggestions",true)
     .putString("t9Level","balanced").commit()
   }
   focus()
   if(runTyping)typingChecks()
   case("D01 English native taps"){focus();"hello".forEach{tap(it.toString())};expect("hello")}
   case("D02 Russian native taps"){focus(language="ru");tap("shift");"Привет".forEach{tap(it.toString())};expect("Привет")}
   case("D03 Space punctuation and auto-capital"){focus(value="hello");spacePair(180);expect("hello. ");check(main{ime.shift==1})}
   case("D04 Real swipe then whole-word delete"){focus();swipe("hello");expect("hello");tap("delete");expect("")}
   case("D05 Closed swipe path"){focus();swipe("test");expect("test")}
   case("D06 Consecutive swipes and native letter"){focus();swipe("hello");swipe("world");tap("x");expect("hello world x")}
   case("D07 Trackpad changes cursor without text"){focus(value="hello world");val p=point("space");val down=SystemClock.uptimeMillis();inject(0,p,down);SystemClock.sleep(650);check(main{ime.panel.trackpadActive});for(i in 1..8){inject(2,p.first-i*12f to p.second,down);SystemClock.sleep(20)};inject(1,p.first-96 to p.second,down);await("cursor moved"){main{editor().selectionEnd<11}};check(text()=="hello world");check(main{!ime.panel.trackpadActive})}
   case("D08 Decimal native keypad and Next"){focus(id=103);val sep=main{ime.inputLayout.separator};check(main{ime.panel.keys.hits.none{it.key.value=="a"}});tap("1");tap("2");tap(sep);tap("0");expect("12${sep}0");capture("number");val next=main{descendants(ime.panel).filterIsInstance<TextView>().first{it.isShown&&it.isClickable&&it.contentDescription=="Далее"}};tapView(next);await("Next focuses password"){main{activity.findViewById<EditText>(104).hasFocus()}}}
   case("D09 Password privacy and literal spaces"){focus(id=104);check(main{ime.privateField&&!ime.prose});tap("a");tap("space");tap("space");expect("a  ")}
   case("D10 Emoji insertion and grapheme delete"){focus();tap("emoji");waitForIdleSync();val p=main{val grid=(0 until ime.panel.childCount).map{ime.panel.getChildAt(it)}.filterIsInstance<android.view.ViewGroup>().flatMap{findGrids(it)}.first();val child=grid.getChildAt(0)?:error("No emoji visible");val loc=IntArray(2);child.getLocationOnScreen(loc);loc[0]+child.width/2f to loc[1]+child.height/2f};val down=SystemClock.uptimeMillis();inject(0,p,down);inject(1,p,down);await("emoji inserted"){text().isNotEmpty()};main{ime.panel.showKeys()};tap("delete");expect("")}
   case("D11 Dark/light keyboard geometry and captures"){focus();for(theme in listOf("dark","light")){main{ime.prefs.edit().putString("theme",theme).apply();ime.panel.showKeys()};waitForIdleSync();capture(theme);check(main{val view=ime.panel.keys;val loc=IntArray(2);view.getLocationOnScreen(loc);loc[1]+view.height<=activity.resources.displayMetrics.heightPixels})}}
   case("D12 Overlapping native thumbs both release orders"){for(order in listOf(0,1)){focus();overlap("q","w",order);expect("qw")}}
   case("D13 Held Shift and number modifier native thumbs"){for(order in listOf(0,1)){focus();overlap("shift","q",order);expect("Q");focus();overlap("layer","1",order);expect("1");check(main{ime.layer==0})}}
   case("D14 Number drag shortcut returns alphabet"){focus();val start=point("layer");val down=SystemClock.uptimeMillis();inject(0,start,down);waitForIdleSync();val digit=point("1");inject(2,digit,down);inject(1,digit,down);expect("1");check(main{ime.layer==0})}
   case("D15 Russian long-press yo"){focus(language="ru");val start=point("е");val down=SystemClock.uptimeMillis();inject(0,start,down);SystemClock.sleep(650);check(main{ime.panel.keys.alternatives.contains("ё")});val end=start.first+34*activity.resources.displayMetrics.density to start.second;inject(2,end,down);inject(1,end,down);expect("ё")}
   case("D16 Native family emoji is one deletion"){focus(value="a👨‍👩‍👧‍👦");tap("delete");expect("a")}
   case("D17 Emoji search stays out of host editor"){focus(language="ru");tap("emoji");waitForIdleSync();val label=main{descendants(ime.panel).filterIsInstance<TextView>().first{it.text.toString().contains("Поиск эмодзи")}};tapView(label);val search=main{descendants(ime.panel).filterIsInstance<KeysView>().first{it.customKey!=null&&it.isShown}};for(ch in "кот"){val p=main{val h=search.hits.first{it.key.value==ch.toString()};val loc=IntArray(2);search.getLocationOnScreen(loc);h.rect.centerX()+loc[0] to h.rect.centerY()+loc[1]};val down=SystemClock.uptimeMillis();inject(0,p,down);inject(1,p,down)};check(text().isEmpty());val grid=main{descendants(ime.panel).filterIsInstance<GridView>().first()};await("emoji search results"){main{grid.childCount>0}};tapView(main{grid.getChildAt(0)});await("selected search emoji"){text().isNotEmpty()};capture("emoji-search")}
   case("D18 Context continuation preserves previous words"){focus(value="thank you ");chooseCandidate("for");expect("thank you for ")}
   case("D53 Tap a correction after Space, undo and keep punctuation attached"){
    val original=main{ime.prefs.getBoolean("autocorrect",true)}
    try{
     main{ime.prefs.edit().putBoolean("autocorrect",false).putBoolean("suggestions",true).putBoolean("spellcheck",true).commit()}
     focus(language="ru",value="Вот ашибка")
     waitForIdleSync()
     tap("space");expect("Вот ашибка ","initial space")
     chooseCandidate("ошибка");expect("Вот ошибка ","pick after space")
     chooseCandidate("Вернуть «ашибка»");expect("Вот ашибка ","undo on strip")
     chooseCandidate("ошибка");expect("Вот ошибка ","pick again")
     tap("layer");tap(".");expect("Вот ошибка.","punctuation")
    }finally{main{ime.prefs.edit().putBoolean("autocorrect",original).commit()}}
   }
   case("D54 Correct a short typo and preserve the original on undo"){
    main{ime.prefs.edit().putBoolean("autocorrect",true).putBoolean("suggestions",true).commit()}
    focus(language="ru",value="И ещк")
    tap("space");expect("И ещё ")
    tap("delete");expect("И ещк")
    tap("space");expect("И ещк ")
   }
   case("D55 Contextual chat completions and conservative multi-key errors"){
    focus(language="ru",value="Согоаче")
    chooseCandidate("Согласен");expect("Согласен ")
    focus(language="ru",value="Ставил лайк")
    chooseCandidate("лайки");expect("Ставил лайки ")
   }
   case("D33 T9 sentence capitals punctuation and undo"){
    main{ime.prefs.edit().putBoolean("autocorrect",true).putBoolean("suggestions",true).commit()}
    focus(value="Thsi");tap("space");expect("This ");tap("delete");expect("Thsi")
    focus(value="test thsi");tap("layer");tap("!");expect("test this!");tap("delete");expect("test thsi")
    focus(language="ru",value="Првиет");tap("space");expect("Привет ");tap("delete");expect("Првиет")
   }
   case("D34 Russian screenshot examples correct, highlight and undo"){
    for((word,fixed) in listOf("Амлет" to "Омлет","Ашибка" to "Ошибка","Превет" to "Привет","Пожалуста" to "Пожалуйста")){
     focus(language="ru")
     tap("shift")
     word.forEach{tap(it.toString())}
     expect(word)
     await("highlighted correction $fixed"){main{descendants(ime.panel).filterIsInstance<TextView>().any{
      it.contentDescription?.toString()==fixed && (Build.VERSION.SDK_INT<30 || it.stateDescription?.toString()=="Заменить по пробелу")
     }}}
     if(word=="Пожалуста")capture("t9-before")
     tap("space")
     expect("$fixed ")
     if(word=="Пожалуста"){
      await("undo button"){main{descendants(ime.panel).any{it.contentDescription?.toString()=="Вернуть «Пожалуста»"}}}
      capture("t9-after")
      chooseCandidate("Вернуть «Пожалуста»");expect("Пожалуста ")
     }else{
      tap("delete");expect(word)
      tap("space");expect("$word ")
     }
    }
   }
   case("D35 T9 wrong layout and multiple words"){
    focus()
    for(c in "aeyrwbjyfk b lbpfqy "){tap(if(c==' ')"space" else c.toString())}
    expect("функционал и дизайн ")
    tap("delete");expect("функционал и lbpfqy")
    tap("space");expect("функционал и lbpfqy ")
    focus(language="ru",value="Потомучто");tap("space");expect("Потому что ")
    tap("delete");expect("Потомучто")
    focus(language="ru",value="Какойто");tap("layer");tap("!");expect("Какой-то!")
   }
   case("D36 Explicit literal, personal word and no accidental learning"){
    val original=main{ime.prefs.getStringSet("personalWords",emptySet()).orEmpty().toSet()}
    val originalForms=main{ime.prefs.getStringSet(PersonalWords.FORMS,null)?.toSet()}
    try {
     focus(language="ru",value="Ашибка")
     chooseCandidate("Ашибка");expect("Ашибка ")
     check(main{ime.prefs.getStringSet("personalWords",emptySet()).orEmpty()==original})
     focus(language="ru",value="Ашибка")
     chooseCandidate("Добавить в словарь")
     await("manual word saved"){main{"ашибка" in ime.prefs.getStringSet("personalWords",emptySet()).orEmpty()}}
     tap("space");expect("Ашибка ")
     focus(language="ru",value="ашибка");tap("space");expect("ашибка ")
    }finally{
     main{ime.prefs.edit().putStringSet("personalWords",original).putStringSet(PersonalWords.FORMS,originalForms).commit()}
    }
   }
   case("D37 Native fast input including real substitutions"){
    focus(language="ru")
    longestPressMs=0L;longPressCount=0
    val raw="превет спасиба пожалуста ашибка потомучто ".repeat(2)
    val expected="привет спасибо пожалуйста ошибка потому что ".repeat(2)
    val started=SystemClock.uptimeMillis()
    var taps=0
    for(c in raw){
     val p=point(if(c==' ')"space" else c.toString())
     val down=SystemClock.uptimeMillis()
     inject(MotionEvent.ACTION_DOWN,p,down,burst=true)
     inject(MotionEvent.ACTION_UP,p,down,burst=true)
     val elapsed=SystemClock.uptimeMillis()-down
     if(elapsed<45)SystemClock.sleep(45-elapsed)
     taps++
    }
    sendStatus(0,Bundle().apply{putString("longestPressMs",longestPressMs.toString());putString("longPressCount",longPressCount.toString())})
    expect(expected)
    check(main{editor().selectionEnd==expected.length})
    val report=JSONObject().put("taps",taps).put("expectedLength",expected.length).put("elapsedMs",SystemClock.uptimeMillis()-started)
     .put("matched",text()==expected).put("corrections",10).put("targetIntervalMs",45)
     .put("longestPressMs",longestPressMs).put("longPressCount",longPressCount)
    File(output,"t9-typing.json").writeText(report.toString(2))
   }
   case("D38 Separate editor protections and valid word forms"){
    for(w in listOf("питаюсь","минуя","постом","@превет","Данил","вконтакте")){
     focus(language="ru",value=w);tap("space");expect("$w ")
    }
    focus(id=102,language="en",value="thsi");tap("space");expect("thsi ")
    focus(language="ru",value="Превет");tap("enter");expect("Привет\n")
    tap("delete");expect("Превет")
   }
   case("D19 Native autocorrection and Delete undo"){focus();"thsi".forEach{tap(it.toString())};tap("space");expect("this ");tap("delete");expect("thsi")}
   case("D20 Names identifiers handles and domains stay literal"){
    for(value in listOf("Danil","API","@thsi","site.thsi")){focus(value=value);tap("space");expect("$value ")}
   }
   case("D21 Candidate inside quotes preserves closing quote"){
    focus(value="‘hel’");main{editor().setSelection(4)};waitForIdleSync()
    chooseCandidate("hello");expect("‘hello’")
   }
   case("D22 Downward header swipe hides without changing text"){
    focus(value="swipe test")
    val start=main{val loc=IntArray(2);ime.panel.getLocationOnScreen(loc);loc[0]+ime.panel.width/2f to loc[1]+15*activity.resources.displayMetrics.density}
    val down=SystemClock.uptimeMillis();inject(0,start,down)
    for(i in 1..12){inject(2,start.first to start.second+i*9*activity.resources.displayMetrics.density,down);SystemClock.sleep(18)}
    inject(1,start.first to start.second+108*activity.resources.displayMetrics.density,down)
    await("IME hidden after swipe"){main{!ime.isInputViewShown}}
    check(text()=="swipe test")
    focus(value="swipe test");tap("x");expect("swipe testx")
   }
   case("D23 Native emoji grid and accessible categories"){
    focus();tap("emoji");waitForIdleSync()
    val cells=main{descendants(ime.panel).filterIsInstance<EmojiCell>()}
    check(cells.isNotEmpty());check(cells.first().useArtwork);check(main{EmojiArtwork.bitmap(targetContext,cells.first().emoji)!=null})
    val categories=main{descendants(ime.panel).filterIsInstance<EmojiCategoryView>()}
    check(categories.size==10);check(categories.all{it.contentDescription.isNotBlank()})
    capture("emoji-${BuildConfig.ART_DIRECTORY}")
    val before=text();tapView(cells.first());await("Emoji inserts Unicode"){text()==before+cells.first().emoji}
   }
   case("D32 Fast native typing preserves every character and measures frames"){
    focus();val frames=java.util.concurrent.ConcurrentLinkedQueue<Long>();val dispatch=ArrayList<Long>()
    val thread=HandlerThread("KeyboardFrameMetrics").apply{start()};val window=main{ime.window!!.window!!}
    val listener=Window.OnFrameMetricsAvailableListener{_,metrics,_->frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION))}
    main{window.addOnFrameMetricsAvailableListener(listener,Handler(thread.looper))}
    longestPressMs=0L;longPressCount=0
    val expected=if(performanceTypos)"thsix ".repeat(16)else "hello world ".repeat(8);val started=SystemClock.uptimeMillis()
    try{
     for(char in expected){val key=if(char==' ')"space"else char.toString();val p=point(key);val down=SystemClock.uptimeMillis()
      for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
       inject(action,p,down,burst=true)
      }
      val elapsed=SystemClock.uptimeMillis()-down;dispatch.add(elapsed);if(elapsed<45)SystemClock.sleep(45-elapsed)
     }
     sendStatus(0,Bundle().apply{putString("longestPressMs",longestPressMs.toString());putString("longPressCount",longPressCount.toString())})
     expect(expected);SystemClock.sleep(400)
    }finally{main{window.removeOnFrameMetricsAvailableListener(listener)};thread.quitSafely()}
    fun percentile(values:List<Long>,fraction:Double):Double{val sorted=values.sorted();return if(sorted.isEmpty())0.0 else sorted[((sorted.size-1)*fraction).toInt()]/1_000_000.0}
    val durations=frames.toList();val refresh=main{ime.panel.display?.refreshRate?:60f};val budget=1_000_000_000.0/refresh
    val report=JSONObject().put("label",performanceLabel).put("characters",expected.length).put("actualCharacters",text().length).put("elapsedMs",SystemClock.uptimeMillis()-started).put("targetIntervalMs",45).put("longestPressMs",longestPressMs).put("longPressCount",longPressCount).put("imeFrames",durations.size).put("refreshRate",refresh).put("frameP50Ms",percentile(durations,.5)).put("frameP95Ms",percentile(durations,.95)).put("framesOverBudget",durations.count{it>budget}).put("dispatchP95Ms",dispatch.sorted().let{it[((it.size-1)*.95).toInt()]})
    File(output,"typing-performance-$performanceLabel.json").writeText(report.toString(2));sendStatus(0,Bundle().apply{putString("typingPerformance",report.toString())})
   }
   case("D31 Synthetic editor styled text transport diagnostics"){
    focus(value="thsi")
    val detail=main{val snapshot=ime.candidateContext();val target=SpellingTarget.at(snapshot.before,snapshot.after)!!;val left=ime.currentInputConnection?.getTextBeforeCursor(-target.startFromCursor,1);JSONObject().put("spellcheck",ime.prefs.getBoolean("spellcheck",true)).put("prose",ime.prose).put("private",ime.privateField).put("styledLength",left?.length?:-1).put("targetLength",target.word.length).put("sameText",left?.toString()==target.word)}
    sendStatus(0,Bundle().apply{putString("syntheticSpellingDiagnostics",detail.toString())})
   }
   case("D30 User screenshot words are marked in editor"){
    focus(language="ru")
    for(word in listOf("Амлет","Ашибка")){
     focus(language="ru");tap("shift");word.forEach{tap(it.toString())};expect(word)
     await("$word underline in actual editor"){main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).any{it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0}}}
     captureSettings(activity,if(word=="Амлет")"spelling-omlet-editor"else "spelling-error-editor")
    }
   }
   case("D29 Completed typo stays underlined after immediate space"){
    focus();val original=main{ime.prefs.getBoolean("autocorrect",true)}
    try{
     main{ime.prefs.edit().putBoolean("autocorrect",false).apply()}
     "thsi".forEach{tap(it.toString())};tap("space");expect("thsi ")
     await("completed error is marked in editor"){main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).any{editor().text.getSpanStart(it)==0&&editor().text.getSpanEnd(it)==4}}}
     check(main{editor().selectionEnd==5});captureSettings(activity,"spelling-completed-editor")
     "hello".forEach{tap(it.toString())};expect("thsi hello")
    }finally{main{ime.prefs.edit().putBoolean("autocorrect",original).commit()}}
   }
   case("D27 Inline host synthetic code tap without extra space"){
    focus()
    val chip=main{Button(targetContext).apply{text="Тестовый код 042681";contentDescription="Тестовый код 042681";setOnClickListener{val service=runCatching{ime}.getOrNull()?:return@setOnClickListener;service.currentInputConnection?.commitText("042681",1);service.panel.setInlineSuggestions(emptyList());service.refreshCandidates()}}.also{ime.panel.setInlineSuggestions(listOf(it))}}
    waitForIdleSync();check(text().isEmpty());capture("inline-test-code");tapView(chip);expect("042681")
   }
   case("D28 Inline host clears across field changes"){
    focus();val token=main{ime.inlineAutofill.begin(1)}
    val chip=main{Button(targetContext).apply{text="Тестовый код"}.also{ime.inlineAutofill.accept(token,0,it);ime.panel.setInlineSuggestions(listOf(it))}}
    focus(id=101)
    check(main{ime.inlineAutofill.views.isEmpty()&&!ime.inlineAutofill.accept(token,0,chip)&&descendants(ime.panel).none{it===chip}})
    check(text().isEmpty())
   }
   case("D25 Live spelling English Russian underline and correction"){
    fun marked()=main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).any{it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0}}
    focus();"thsi".forEach{tap(it.toString())};await("English spelling underline"){marked()};check(text()=="thsi")
    capture("spelling-keyboard");captureSettings(activity,"spelling-editor")
    chooseCandidate("this");expect("this ")
    focus(language="ru");"превет".forEach{tap(it.toString())};await("Russian spelling underline"){marked()};check(text()=="превет")
    chooseCandidate("привет");expect("привет ")
   }
   case("D26 Spelling preserves middle cursor and respects setting"){
    focus(value="say thsi today");main{editor().setSelection(6)}
    await("midword spelling span"){main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).any{editor().text.getSpanStart(it)==4&&editor().text.getSpanEnd(it)==8}}}
    check(text()=="say thsi today"){"Styling changed synthetic text"}
    check(main{editor().selectionStart==6 && editor().selectionEnd==6}){"Styling moved the cursor"}
    chooseCandidate("this");expect("say this today")
    val original=main{ime.prefs.getBoolean("spellcheck",true)}
    try{
     main{ime.prefs.edit().putBoolean("spellcheck",false).apply()}
     focus(value="thsi")
     SystemClock.sleep(700)
     val spans=main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).map{it.localeObject?.language?:"unknown"}}
     check(spans.isEmpty()){"Independent spelling marks with keyboard check off: $spans"}
    }
    finally{main{ime.prefs.edit().putBoolean("spellcheck",original).commit()}}
   }
   if(avd && !noCapture && selectedCases.contains("D56"))
    case("D56 Top row preview ink follows the left, middle and right keys"){checkTopRowPreview(prefs)}
   if(selectedCases.any{it in listOf("D57","D58","D59","D60","D61","D62","D63","D64","D65","D66","D67","D68")}){
    val previousNoCapture=noCapture
    noCapture=true
    try{
     case("D57 Live contextual correction before Space in the test editor"){checkLiveContextCorrection(prefs)}
     case("D58 Tap correction in a multiline chat field with conflicting flags"){checkLiveContextCorrection(prefs,true)}
     case("D59 Direct metadata in the test editor, accept on Space and undo via suggestion"){checkDirectSpace(prefs,false)}
     case("D60 Fast Space, undo via Delete and identical behavior across chat editors"){checkDirectSpace(prefs,true)}
     if(selectedCases.any{it in listOf("D61","D62","D63","D64","D65","D66","D67","D68")})writingChecks(prefs)
    }
    finally{noCapture=previousNoCapture}
   }
   if(selectedCases.any{it in listOf("D69","D70","D71","D72","D73","D74","D75","D76","D77")})interactionChecks(prefs)
   if(selectedCases.contains("D39"))case("D39 RuStore preview on an emulator only"){storeScreens()}
   case("D24 Grouped settings light dark and switch persistence"){
    check(ownWindow()){"Test interrupted before settings"}
    val settings=startActivitySync(Intent(targetContext,SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))as SetupActivity
    await("Test settings window"){main{settings.hasWindowFocus()}&&ownWindow()}
    for(theme in listOf("light","dark")){
     main{settings.prefs.edit().putString("theme",theme).apply();settings.render()};waitForIdleSync()
     main{
      val toggles=descendants(settings.box).filterIsInstance<IosToggle>()
      val expected=if(Build.VERSION.SDK_INT>=30)12 else 11
      check(toggles.size==expected){"Expected $expected settings switches, found ${toggles.size}"}
      val spacing=toggles.single{(it.parent as View).contentDescription=="Умные пробелы"}
      check(spacing.checked==settings.prefs.getBoolean("smartSpacing",true))
     }
     captureSettings(settings,"settings-$theme")
    }
    val previous=main{settings.prefs.getBoolean("haptic",true)}
    val row=main{descendants(settings.box).first{it.contentDescription=="Тактильный отклик"}}
    main{check(settings.hasWindowFocus());row.performClick()};check(main{settings.prefs.getBoolean("haptic",true)!=previous})
    main{settings.prefs.edit().putBoolean("haptic",previous).putString("theme",originalTheme?:"system").commit();settings.render()}
   }
  }catch(t:Throwable){records.put(JSONObject().put("case","SETUP").put("status","FAIL").put("error",t.stackTraceToString()))}
  finally{
   runCatching{main{restoreSettings(prefs,savedSettings)}}.onFailure{
    records.put(JSONObject().put("case","RESTORE").put("status","FAIL").put("error",it.toString()))
   }
   val report=JSONObject().put("device",Build.MODEL).put("sdk",Build.VERSION.SDK_INT).put("cases",records);runCatching{File(output,"device-report.json").writeText(report.toString(2))}
   val failed=(0 until records.length()).count{records.getJSONObject(it).getString("status")=="FAIL"}
   finish(if(failed==0)Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString(2));putInt("failures",failed)})
  }
 }
 private fun findGrids(view:android.view.ViewGroup):List<GridView> = (0 until view.childCount).flatMap{val child=view.getChildAt(it);when(child){is GridView->listOf(child);is android.view.ViewGroup->findGrids(child);else->emptyList()}}
}


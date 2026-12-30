package ru.omgtka.keyboard.qa

import android.app.*
import android.content.*
import android.graphics.Rect
import android.os.*
import android.provider.Settings
import android.text.InputType
import android.view.*
import android.view.accessibility.*
import android.view.inputmethod.*
import android.widget.*
import org.json.*
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Independent host: no dependency on, access to, or signature of the keyboard app. */
class QaActivity:Activity() {
 lateinit var text:EditText; lateinit var number:EditText; lateinit var password:EditText
 override fun onCreate(state:Bundle?) {
  super.onCreate(state)
  val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,48,24,24);importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS}
  box.addView(TextView(this).apply{text="Только тестовые поля · текст не сохраняется";textSize=19f})
  fun field(label:String,type:Int)=EditText(this).apply{
   hint=label;inputType=type;imeOptions=EditorInfo.IME_FLAG_FORCE_ASCII or EditorInfo.IME_FLAG_NO_EXTRACT_UI
   importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
   isSaveEnabled=false
   customInsertionActionModeCallback=object:ActionMode.Callback{
    override fun onCreateActionMode(mode:ActionMode,menu:Menu)=false
    override fun onPrepareActionMode(mode:ActionMode,menu:Menu)=false
    override fun onActionItemClicked(mode:ActionMode,item:MenuItem)=false
    override fun onDestroyActionMode(mode:ActionMode){}
   }
   box.addView(this,LinearLayout.LayoutParams(-1,-2))
  }
  text=field("Тест текста",InputType.TYPE_CLASS_TEXT)
  number=field("Тест числа",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
  number.imeOptions=number.imeOptions or EditorInfo.IME_ACTION_NEXT
  password=field("Тест пароля",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
  setContentView(box)
 }
}

class QaRunner:Instrumentation() {
 lateinit var host:QaActivity; lateinit var ui:UiAutomation; lateinit var field:EditText
 private val avd=Build.HARDWARE in setOf("ranchu","goldfish")
 val records=JSONArray(); var keyboard="ru.omgtka.keyboard"
 var step="setup";val actions=JSONArray()
 var selectedCases:List<String> = emptyList()
 var performanceLabel="run";var performanceTypos=false
 fun <T> main(block:()->T):T {
  val value=AtomicReference<T>();val failure=AtomicReference<Throwable>()
  runOnMainSync{try{value.set(block())}catch(t:Throwable){failure.set(t)}}
  failure.get()?.let{throw it};return value.get()
 }
 fun await(label:String,block:()->Boolean){val end=SystemClock.uptimeMillis()+(if(avd)24000L else 6000L);while(SystemClock.uptimeMillis()<end){if(block())return;SystemClock.sleep(40)};error("Timeout: $label")}
 fun ownHost(){check(main{host.hasWindowFocus()&&field.hasFocus()}){"Own test editor lost window focus; input stopped"}}
 fun nodes(root:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> {
  if(root==null)return emptyList()
  return listOf(root)+(0 until root.childCount).flatMap{nodes(root.getChild(it))}
 }
 private fun keyboardWindow():AccessibilityWindowInfo? {
  ownHost()
  return ui.windows.firstOrNull{
   it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.root?.packageName?.toString()==keyboard
  }
 }
 fun keyboardNodes():List<AccessibilityNodeInfo> =
  nodes(keyboardWindow()?.root).filter{it.isVisibleToUser}
 private fun checkTouch(x:Float,y:Float){
  val window=checkNotNull(keyboardWindow()){"Test keyboard closed"}
  val rect=Rect()
  window.getBoundsInScreen(rect)
  check(rect.contains(x.toInt(),y.toInt())){"Touch outside test keyboard"}
  ownHost()
 }
 fun find(label:String):AccessibilityNodeInfo? {
  val nodes=keyboardNodes()
  fun matches(n:AccessibilityNodeInfo)=n.isClickable && (n.contentDescription?.toString()==label || n.text?.toString()==label)
  if(label.length!=1 || !label[0].isLetter())return nodes.firstOrNull(::matches)
  // A prediction such as "и" or "я" is also clickable. Letter taps must
  // land in the key grid even when the prediction has the exact same label.
  val shift=nodes.firstOrNull{it.contentDescription?.toString()=="Регистр"}?:return null
  val shiftBounds=Rect().also{shift.getBoundsInScreen(it)}
  return nodes.firstOrNull{node->
   if(!matches(node))false else {
    val rect=Rect().also{node.getBoundsInScreen(it)}
    rect.bottom<=shiftBounds.bottom+1 && rect.bottom>shiftBounds.bottom-shiftBounds.height()*3
   }
  }
 }
 fun tap(label:String){
  var node:AccessibilityNodeInfo?=null
  await("keyboard button $label"){ownHost();node=find(label);node!=null}
  val bounds=Rect();node!!.getBoundsInScreen(bounds)
  check(!bounds.isEmpty){"Empty bounds for $label"}
  step="tap $label at $bounds"
  actions.put(JSONObject().put("step",step).put("hostFocus",main{host.hasWindowFocus()}).put("fieldFocus",main{field.hasFocus()}))
  tapAt(step,bounds.exactCenterX(),bounds.exactCenterY())
 }
 private fun tapAt(description:String,x:Float,y:Float){
  ownHost()
  step=description
  val down=SystemClock.uptimeMillis()
  for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
   checkTouch(x,y)
   val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
   event.source=InputDevice.SOURCE_TOUCHSCREEN
   try{check(ui.injectInputEvent(event,true))}finally{event.recycle()}
   SystemClock.sleep(40)
  }
 }
 private fun language():String? {
  // Both space keys use the Russian accessibility description. Read the
  // actual rows instead, independently of case or one-letter suggestions.
  val keys=keyboardNodes()
  val shift=keys.firstOrNull{it.contentDescription?.toString()=="Регистр"}?:return null
  val shiftBounds=Rect().also{shift.getBoundsInScreen(it)}
  fun visible(letter:String)=keys.any{node->
   if(!node.isClickable || node.contentDescription?.toString()?.equals(letter,true)!=true)false else {
    val rect=Rect().also{node.getBoundsInScreen(it)}
    rect.bottom<=shiftBounds.bottom+1 && rect.bottom>shiftBounds.bottom-shiftBounds.height()*3
   }
  }
  return when {
   visible("ф") && visible("ы")->"ru"
   visible("a") && visible("w")->"en"
   else -> null
  }
 }
 fun focus(next:EditText,value:CharSequence="",cursor:Int=value.length){
  field=next
  val manager=host.getSystemService(Context.INPUT_METHOD_SERVICE)as InputMethodManager
  val ascii=main{
   check(host.hasWindowFocus()){"Lost test window"}
   val wasCurrent=field.hasFocus() && manager.isActive(field)
   field.setText(value)
   check(field.requestFocus())
   field.setSelection(cursor)
   host.getSystemService(android.view.autofill.AutofillManager::class.java)?.cancel()
   // Only restart a reused editor, after installing its intended cursor.
   if(wasCurrent)manager.restartInput(field)
   manager.showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
   field.imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII!=0
  }
  await("Own editor and selection"){
   main{field.hasFocus() && host.hasWindowFocus() && manager.isActive(field) &&
    field.selectionStart==cursor && field.selectionEnd==cursor}
  }
  // The initial show request may run before Android has connected this
  // editor to the IME. Request visibility again only after that connection.
  main{
   check(host.hasWindowFocus() && field.hasFocus() && manager.isActive(field))
   manager.showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
  }
  await("Keyboard ready for test field"){
   when{
    next===host.number -> find("Далее")!=null && find("Регистр")==null
    ascii -> language()=="en"
    else -> language()!=null
   }
  }
  SystemClock.sleep(700)
  ownHost()
 }
 fun text()=main{field.text.toString()}
 fun expect(value:String){
  try{await("Expected synthetic text '$value'"){text()==value}}
  catch(problem:IllegalStateException){
   // The test editor contains only fixed examples. Report lengths and the
   // first mismatching index without ever copying a field's contents.
   val actual=text()
   val index=value.commonPrefixWith(actual).length
   throw IllegalStateException("Mismatch at index $index of ${value.length}, actual length ${actual.length}",problem)
  }
 }
 private fun expectCursorAtEnd(value:String){
  expect(value)
  await("Collapsed cursor after the last character"){
   main{field.selectionStart==value.length && field.selectionEnd==value.length}
  }
 }
 private fun afterPeriod(first:String,second:String,language:String){
  focus(host.text,first)
  await("Alphabet ready for $language"){
   this.language()==language && find("123")!=null &&
    main{field.text.toString()==first && field.selectionEnd==first.length}
  }
  tap("123")
  await("Symbols visible for $language"){find(".")!=null && find(if(language=="ru")"АБВ" else "ABC")!=null}
  tap(".")
  expect("$first.")
  tap("Пробел")
  expectCursorAtEnd("$first. ")
  val initial=second.first().toString()
  await("Capital $initial visible on $language keyboard"){
   ownHost()
   find(initial)!=null && find("123")!=null
  }
  tap(initial)
  expect("$first. $initial")
  second.drop(1).forEach{tap(it.toString())}
  expectCursorAtEnd("$first. $second")
 }
 private fun visibleSpaceEdge(right:Boolean) {
  var space:AccessibilityNodeInfo?=null
  await("Visible space key"){ownHost();space=find("Пробел");space!=null}
  val rect=Rect()
  space!!.getBoundsInScreen(rect)
  val inset=2f*host.resources.displayMetrics.density
  check(rect.width()>2*inset && rect.height()>0)
  val x=if(right)rect.right-inset else rect.left+inset
  tapAt("space edge",x,rect.exactCenterY())
 }
 private fun rapidWordBoundary() {
  val word="лвтсчпамтсбичитсььс"
  val expected="$word с"
  // Two letters cannot already carry the full error span. Cache key centres
  // once so accessibility traversal never pauses input at the word boundary.
  val seed=word.take(2)
  focus(host.text,seed)
  await("Lowercase Russian keys ready"){find("с")!=null}
  val nodes=keyboardNodes().filter{it.isClickable}
  fun bounds(node:AccessibilityNodeInfo)=Rect().also{node.getBoundsInScreen(it)}
  val first=bounds(nodes.first{it.contentDescription?.toString()=="й"})
  val space=bounds(nodes.first{it.contentDescription?.toString()=="Пробел"})
  val tail=expected.drop(seed.length)
  val positions=tail.toSet().associateWith{letter->
   val rect=if(letter==' ')space else bounds(nodes.first{
    it.contentDescription?.toString()==letter.toString() && bounds(it).top>=first.top
   })
   check(!rect.isEmpty){"Empty test key bounds"}
   rect
  }
  expectCursorAtEnd(seed)
  val starts=LongArray(tail.length)
  step="Q41 continuous word, space and next initial"
  for((index,letter) in tail.withIndex()){
   val key=positions.getValue(letter)
   val x=key.exactCenterX()
   val y=key.exactCenterY()
   for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
    checkTouch(x,y)
    val now=SystemClock.uptimeMillis()
    if(action==MotionEvent.ACTION_DOWN)starts[index]=now
    val event=MotionEvent.obtain(starts[index],now,action,x,y,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
    // In particular, never wait for the word or its trailing space to be
    // underlined before the next letter reaches the keyboard.
    val last=index==tail.lastIndex && action==MotionEvent.ACTION_UP
    try{check(ui.injectInputEvent(event,last))}finally{event.recycle()}
   }
  }
  val last=tail.lastIndex
  actions.put(JSONObject().put("step",step).put("touches",tail.length)
   .put("letterToSpaceMs",starts[last-1]-starts[last-2])
   .put("spaceToLetterMs",starts[last]-starts[last-1]))
  expectCursorAtEnd(expected)
  fun exactMark()=main{
   check(host.hasWindowFocus() && field===host.text && field.hasFocus()){"Lost synthetic editor"}
   val value=field.text
   val errors=value.getSpans(0,value.length,android.text.style.SuggestionSpan::class.java).filter{
    it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0 && it.localeObject?.language!="en"
   }
   value.toString()==expected && field.selectionStart==expected.length && field.selectionEnd==expected.length &&
    BaseInputConnection.getComposingSpanStart(value)<0 && BaseInputConnection.getComposingSpanEnd(value)<0 &&
    errors.isNotEmpty() && errors.all{
     it.localeObject?.language=="ru" && value.getSpanStart(it)==0 && value.getSpanEnd(it)==word.length
    }
  }
  await("Only the completed word has a Russian error span, cursor after the next initial"){exactMark()}
  // Give pending styling callbacks a chance to run only after input is complete.
  SystemClock.sleep(450)
  check(exactMark()){"Russian underline, text or cursor changed after the next letter"}
 }
 private fun bottomRowStroke(letter:String,below:String,windowId:Int) {
  step="Q43 bottom row $letter"
  var key:AccessibilityNodeInfo?=null
  var lower:AccessibilityNodeInfo?=null
  await("Visible lower-row letter $letter and $below"){
   ownHost()
   key=find(letter)
   lower=find(below)
   key!=null && lower!=null
  }
  fun bounds(node:AccessibilityNodeInfo):Rect {
   check(node.windowId==windowId && node.isEnabled){"Test keyboard changed"}
   return Rect().also{node.getBoundsInScreen(it)}
  }
  val upperRect=bounds(checkNotNull(key))
  val lowerRect=bounds(checkNotNull(lower))
  val dp=host.resources.displayMetrics.density
  val x=upperRect.exactCenterX()
  // The keyboard exposes the painted key faces, rounded out to full pixels.
  // Use their gap, not an assumed row height or the IME window's bottom.
  val contact=(upperRect.bottom+lowerRect.top)/2f+dp
  val release=upperRect.bottom-4f*dp
  check(x>lowerRect.left && x<lowerRect.right && contact>upperRect.bottom &&
   contact<lowerRect.top && upperRect.contains(x.toInt(),release.toInt())){"Invalid test key geometry"}
  actions.put(JSONObject().put("step",step).put("gapDp",(lowerRect.top-upperRect.bottom)/dp))
  var down=0L
  for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP)){
   val y=if(action==MotionEvent.ACTION_DOWN)contact else release
   val window=checkNotNull(keyboardWindow()){"Test keyboard closed"}
   val area=Rect().also{window.getBoundsInScreen(it)}
   check(window.id==windowId && area.contains(x.toInt(),y.toInt())){"Test keyboard moved"}
   check(main{field===host.text && host.hasWindowFocus() && field.hasFocus()}){"Test field changed"}
   val now=SystemClock.uptimeMillis()
   if(action==MotionEvent.ACTION_DOWN)down=now
   val event=MotionEvent.obtain(down,now,action,x,y,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
   try{check(ui.injectInputEvent(event,!avd || action==MotionEvent.ACTION_UP))}finally{event.recycle()}
   if(action!=MotionEvent.ACTION_UP)SystemClock.sleep(16)
  }
 }
 private fun typingChecks(){
  case("Q37 Physical touches after a period in English and Russian editors"){
   // Start with a distinct view. A pending initial focus event on the
   // already focused text field can otherwise restart the IME mid-tap.
   focus(host.number)
   afterPeriod("Hello","World","en")
   inRussianTextEditor { afterPeriod("Привет","Мир","ru") }
  }
  case("Q38 Pick a correction, then use a period and one ordinary space"){
   inRussianTextEditor {
    focus(host.text,"Превет")
    tap("Привет")
    expectCursorAtEnd("Привет ")
    tap("123");tap(".");tap("Пробел")
    expectCursorAtEnd("Привет. ")
    tap("Д");tap("а")
    expectCursorAtEnd("Привет. Да")
   }
  }
  case("Q39 Space edges in an independent editor preserve the paragraph"){
   inRussianTextEditor {
    focus(host.text,"Вот")
    visibleSpaceEdge(right=true)
    expectCursorAtEnd("Вот ")
    tap("и")
    visibleSpaceEdge(right=false)
    expectCursorAtEnd("Вот и ")
    tap("я")
    expectCursorAtEnd("Вот и я")
   }
  }
  case("Q40 Russian inflections, deliberate Enter and a single capital"){
   inRussianTextEditor(forceReturn=true) {
    focus(host.text,"Даты рождений")
    tap("Пробел")
    expectCursorAtEnd("Даты рождений ")
    focus(host.text,"Взял сменку")
    tap("Пробел")
    expectCursorAtEnd("Взял сменку ")
    focus(host.text,"Первая")
    tap("↵")
    expectCursorAtEnd("Первая\n")
    tap("Д");tap("а")
    expectCursorAtEnd("Первая\nДа")
   }
  }
  case("Q41 Russian misspelling survives continuous input into the next word"){
   inRussianTextEditor{rapidWordBoundary()}
  }
  case("Q42 One manual space before a question mark and one after it"){
   inRussianTextEditor{
    focus(host.text,"Как дела")
    tap("Пробел")
    expectCursorAtEnd("Как дела ")
    tap("123")
    await("Russian punctuation layer"){find("АБВ")!=null && find("?")!=null}
    tap("?")
    expectCursorAtEnd("Как дела?")
    tap("Пробел")
    expectCursorAtEnd("Как дела? ")
    tap("Д");tap("а")
    expectCursorAtEnd("Как дела? Да")
   }
  }
  case("Q43 Bottom-row letters recovered from the gap above Space and Enter"){
   inRussianTextEditor(forceReturn=true){
    focus(host.text,"В")
    val windowId=checkNotNull(keyboardWindow()).id
    var expected="В"
    for(letter in listOf("и","т","ю")){
     bottomRowStroke(letter,if(letter=="ю")"↵" else "Пробел",windowId)
     expected+=letter
     expectCursorAtEnd(expected)
    }
    // Ordinary taps must still work without an unexpected space or newline.
    for(letter in listOf("ш","а")){
     check(keyboardWindow()?.id==windowId && main{field===host.text}){"Test input changed"}
     tap(letter)
    }
    expectCursorAtEnd("Витюша")
   }
  }
  if("Q45" in selectedCases)case("Q45 Next word follows grammar and can be tapped outside the keyboard app"){
   inRussianTextEditor{
    for((lead,word) in listOf("Как у тебя " to "дела","У нас нет " to "времени","У нас есть " to "время")){
     focus(host.text,lead)
     await("Phrase in own editor"){language()=="ru" && find(word)!=null}
     tap(word)
     expectCursorAtEnd(lead+word+" ")
    }
   }
  }
  if("Q46" in selectedCases)case("Q46 Double typo on space with immediate undo, then protect everyday words"){
   inRussianTextEditor{
    focus(host.text,"Вот инфромцаия")
    tap("Пробел");expectCursorAtEnd("Вот информация ")
    tap("Вернуть «инфромцаия»")
    expectCursorAtEnd("Вот инфромцаия ")
    for(raw in listOf("Я слушаю каверы","Пишу мессенджеру","Вот бадлон")){
     focus(host.text,raw)
     tap("Пробел");expectCursorAtEnd(raw+" ")
    }
   }
  }
  if("Q47" in selectedCases)case("Q47 Explicit spelling choice applies only to the same external field"){
   inRussianTextEditor{
    val lead="Вот "
    focus(host.text,lead)
    val part="ашибка"
    repeat(2){index->
     for(letter in part)tap(letter.toString())
     await("Both spelling choices visible"){find("ошибка")!=null && find(part)!=null}
     tap(part)
     expectCursorAtEnd(lead+(part+" ").repeat(index+1))
    }
    for(letter in part)tap(letter.toString())
    tap("Пробел")
    expectCursorAtEnd(lead+(part+" ").repeat(3))
    focus(host.number)
    focus(host.text,lead+part)
    tap("Пробел")
    expectCursorAtEnd(lead+"ошибка ")
   }
  }
  if("Q44" in selectedCases)case("Q44 Names, compound city, hyphen and undo after returning to a corrected word"){
   inRussianTextEditor{
    // A nonempty sentence prevents automatic sentence case from masking a missed name.
    focus(host.text,"В ")
    await("Russian lowercase keys ready"){language()=="ru" && find("н")!=null}
    val windowId=checkNotNull(keyboardWindow()).id
    fun sameEditor(){
     check(keyboardWindow()?.id==windowId && main{field===host.text}){"Q44 test input changed"}
    }
    fun typeKeys(value:String){
     for(c in value){
      sameEditor()
      tap(if(c==' ')"Пробел" else c.toString())
     }
    }
    typeKeys("нижнем новгороде")
    expectCursorAtEnd("В нижнем новгороде")
    typeKeys(" ")
    val place="В Нижнем Новгороде "
    expectCursorAtEnd(place)
    typeKeys("иван из москвы ")
    val prefix=place+"Иван из Москвы "
    expectCursorAtEnd(prefix)
    typeKeys("както ")
    val correctedAt=SystemClock.uptimeMillis()
    expectCursorAtEnd(prefix+"как-то ")
    typeKeys("жил")
    expectCursorAtEnd(prefix+"как-то жил")
    sameEditor()
    // Move the existing selection without restarting the editor or replacing any text.
    main{
     check(host.hasWindowFocus() && field===host.text && field.hasFocus())
     field.setSelection(prefix.length+2)
    }
    await("Q44 undo at the corrected word"){
     sameEditor()
     main{field.selectionStart==prefix.length+2 && field.selectionEnd==prefix.length+2} &&
      find("Вернуть «както»")!=null
    }
    check(SystemClock.uptimeMillis()-correctedAt<45000L){"Q44 correction expired"}
    tap("Вернуть «както»")
    expect(prefix+"както жил")
    await("Q44 cursor at the restored spelling, following word intact"){
     sameEditor()
     main{field.selectionStart==prefix.length+5 && field.selectionEnd==prefix.length+5}
    }
   }
  }
 }
 private fun inRussianTextEditor(forceReturn:Boolean=false,block:()->Unit){
  val original=main{host.text.imeOptions to host.text.inputType}
  var originalLanguage:String?=null
  var switched=false
  try{
   // Leave the forced-ASCII editor before reading the saved alphabet.
   // The number pad cannot be mistaken for a stale English keyboard.
   focus(host.number)
   val action=if(forceReturn)EditorInfo.IME_ACTION_NONE else EditorInfo.IME_ACTION_UNSPECIFIED
   main{
    host.text.imeOptions=EditorInfo.IME_FLAG_NO_EXTRACT_UI or action
    host.text.inputType=0x224001
   }
   focus(host.text)
   originalLanguage=checkNotNull(language()){"No alphabet in test field"}
   if(originalLanguage=="en"){
    switched=true
    tap("Переключить русский и английский")
    await("Russian ready"){language()=="ru"}
   }
   block()
  }finally{
   try{
    if(switched){
     ownHost()
     // Restore the actual saved alphabet, not an unconditional toggle.
     // A failed punctuation test can still be on the symbol layer.
     if(language()==null)focus(host.text)
     if(language()=="ru")tap("Переключить русский и английский")
     await("Original alphabet restored"){language()==originalLanguage}
    }
   }finally{
    main{
     host.text.imeOptions=original.first
     host.text.inputType=original.second
     if(host.hasWindowFocus()&&host.text.hasFocus())
      (host.getSystemService(Context.INPUT_METHOD_SERVICE)as InputMethodManager).restartInput(host.text)
    }
   }
  }
 }
 fun case(name:String,block:()->Unit){
  if(selectedCases.isNotEmpty()&&selectedCases.none{name.startsWith(it)})return
  val result=JSONObject().put("case",name)
  step="setup"
  try{block();result.put("status","PASS")}catch(t:Throwable){
   // No window inventory, system menus or prediction labels in reports.
   result.put("status","FAIL").put("error",t.toString()).put("step",step)
   main{
    if(host.hasWindowFocus() && field.hasFocus()){
     result.put("fieldLength",field.length()).put("cursor",field.selectionEnd)
    }
   }
  }
  records.put(result);sendStatus(0,Bundle().apply{putString("case",result.toString())})
 }
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);if(arguments?.getString("edition")=="rustore")keyboard="ru.omgtka.keyboard.rustore";selectedCases=arguments?.getString("cases")?.split(",").orEmpty();performanceLabel=arguments?.getString("performanceLabel")?.replace(Regex("[^a-zA-Z0-9_-]"),"")?:"run";performanceTypos=arguments?.getString("performanceTypos")=="true";start()}
 override fun onStart(){
  try{
   check(Settings.Secure.getString(targetContext.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')==keyboard){"Select the existing omg_tka keyboard before testing"}
   ui=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
   ui.serviceInfo=ui.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
   host=startActivitySync(Intent(targetContext,QaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))as QaActivity
   field=host.text
   await("host window"){main{host.hasWindowFocus()}}
   typingChecks()
   case("Q32 Fast typing input latency across processes"){
    focus(host.text);await("English keyboard ready"){find("h")!=null||find("H")!=null}
    val raw=if(performanceTypos)"thsix ".repeat(16)else "hello world ".repeat(8)
    val expected=if(find("H")!=null)raw.replaceFirstChar{it.titlecase()}else raw
    val starts=LongArray(expected.length);val seen=BooleanArray(expected.length);val latencies=java.util.concurrent.ConcurrentLinkedQueue<Long>()
    val watcher=object:android.text.TextWatcher{
     override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
     override fun afterTextChanged(s:android.text.Editable?){}
     override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){val size=s?.length?:0;if(size in 1..expected.length&&expected.startsWith(s.toString())&&!seen[size-1]&&starts[size-1]>0){seen[size-1]=true;latencies.add(SystemClock.uptimeMillis()-starts[size-1])}}
    }
    val nodes=keyboardNodes();val firstRow=Rect().also{rect->nodes.first{it.contentDescription?.toString()?.equals("q",true)==true}.getBoundsInScreen(rect)}
    // A next-word candidate can itself be "I"; restrict coordinates to the key grid.
    val keyNodes=nodes.filter{node->val rect=Rect();node.getBoundsInScreen(rect);rect.top>=firstRow.top}
    val centers=expected.toSet().associateWith{char->val label=if(char==' ')"Пробел"else char.toString();val node=keyNodes.first{it.isClickable&&(it.contentDescription?.toString()?.equals(label,true)==true||it.text?.toString()?.equals(label,true)==true)};Rect().also{node.getBoundsInScreen(it)}}
    var longestPressMs=0L
    var longPressCount=0
    val dispatch=ArrayList<Long>();val started=SystemClock.uptimeMillis()
    main{field.addTextChangedListener(watcher)}
    try{for((index,char)in expected.withIndex()){
     ownHost();val rect=centers.getValue(char);val down=SystemClock.uptimeMillis();starts[index]=down
     for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
      checkTouch(rect.exactCenterX(),rect.exactCenterY())
      val now=SystemClock.uptimeMillis()
      if(action==MotionEvent.ACTION_UP){
       longestPressMs=maxOf(longestPressMs,now-down)
       if(now-down>=ViewConfiguration.getLongPressTimeout())longPressCount++
      }
      val event=MotionEvent.obtain(down,now,action,rect.centerX().toFloat(),rect.centerY().toFloat(),0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
      // On the software emulator, synchronize at UP to avoid holding Space through a slow frame.
      try{check(ui.injectInputEvent(event,!avd || action==MotionEvent.ACTION_UP))}finally{event.recycle()}
     }
     val elapsed=SystemClock.uptimeMillis()-down;dispatch.add(elapsed);if(elapsed<45)SystemClock.sleep(45-elapsed)
    }
     sendStatus(0,Bundle().apply{putString("longestPressMs",longestPressMs.toString());putString("longPressCount",longPressCount.toString())})
     expect(expected)
    }finally{main{field.removeTextChangedListener(watcher)}}
    fun p95(values:List<Long>)=values.sorted().let{if(it.isEmpty())0L else it[((it.size-1)*.95).toInt()]}
    val report=JSONObject().put("label",performanceLabel).put("characters",expected.length).put("actualCharacters",text().length).put("elapsedMs",SystemClock.uptimeMillis()-started).put("targetIntervalMs",45).put("longestPressMs",longestPressMs).put("longPressCount",longPressCount).put("inputLatencySamples",latencies.size).put("inputLatencyP50Ms",latencies.sorted().let{it.getOrNull(it.size/2)?:0}).put("inputLatencyP95Ms",p95(latencies.toList())).put("dispatchP95Ms",p95(dispatch))
    File(targetContext.getExternalFilesDir(null),"typing-$performanceLabel.json").writeText(report.toString(2));sendStatus(0,Bundle().apply{putString("crossProcessPerformance",report.toString())})
   }
   case("Q30 Cross-process spelling preserves bold note formatting"){
    inRussianTextEditor{
    for(word in listOf("Амлет","Ашибка")){
     val value=android.text.SpannableString(word).apply{setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,word.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
     focus(host.text,value)
     await("$word marked across InputConnection IPC"){main{field.text.getSpans(0,field.length(),android.text.style.SuggestionSpan::class.java).any{it.localeObject?.language=="ru" && it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0}}}
     check(text()==word);check(main{field.selectionEnd==word.length&&field.text.getSpans(0,field.length(),android.text.style.StyleSpan::class.java).any{it.style==android.graphics.Typeface.BOLD}})
    }
   }
   }
   case("Q34 Live underlining, correction and undo keep bold formatting across processes"){
    inRussianTextEditor{
     for((word,fixed)in listOf("Амлет" to "Омлет","Ашибка" to "Ошибка","Пожалуста" to "Пожалуйста")){
      val value=android.text.SpannableString(word).apply{
       setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,word.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      }
      fun bold(length:Int)=main{
       field.text.getSpans(0,field.length(),android.text.style.StyleSpan::class.java).any{
        it.style==android.graphics.Typeface.BOLD && field.text.getSpanStart(it)==0 && field.text.getSpanEnd(it)==length
       }
      }
      focus(host.text,value)
      await("Highlight and misspelling in separate editor"){
       find(fixed)!=null && main{field.text.getSpans(0,field.length(),android.text.style.SuggestionSpan::class.java).any{
        it.localeObject?.language=="ru" && it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0
       }}
      }
      tap("Пробел");expect("$fixed ")
      check(bold(fixed.length)){"Corrected word lost its style"}
      // In an English Android image the system checker may concurrently add
      // its own English span to Cyrillic text. Preserve this evidence in the
      // report, but still reject any remaining Russian or unlabelled error.
      val marks=main{
       field.text.getSpans(0,field.length(),android.text.style.SuggestionSpan::class.java)
        .filter{it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0}
        .map{it.localeObject?.language.orEmpty()}
      }
      actions.put(JSONObject().put("step","Q34 corrected $fixed")
       .put("misspellingLanguages",JSONArray(marks)).put("englishMarks",marks.count{it=="en"}))
      check(marks.all{it=="en"}){"Russian or unidentified error remains on $fixed: $marks"}
      if(word=="Пожалуста"){
       tap("Вернуть «$word»");expect("$word ")
      }else{
       tap("Удалить");expect(word)
       tap("Пробел");expect("$word ")
      }
      check(bold(word.length)){"Restored word lost its style"}
     }
    }
   }
   if(selectedCases.contains("Q36"))case("Q36 Identify origin of Russian underlines on corrected text"){
    // Only the synthetic QA field is observed. No editor or system settings are changed.
    inRussianTextEditor{
     fun recordMarks(stage:String){
      val marks=main{
       val contents=field.text
       val spans=contents.getSpans(0,contents.length,android.text.style.SuggestionSpan::class.java)
       JSONArray().apply{for(s in spans){
        put(JSONObject().put("language",s.localeObject?.language?:"")
         .put("start",contents.getSpanStart(s)).put("end",contents.getSpanEnd(s))
         .put("misspelled",(s.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED)!=0)
         .put("easyCorrection",(s.flags and android.text.style.SuggestionSpan.FLAG_EASY_CORRECT)!=0))
       }}
      }
      actions.put(JSONObject().put("step",stage).put("marks",marks))
     }
     for((word,fixed)in listOf("Амлет" to "Омлет","Ашибка" to "Ошибка","Пожалуста" to "Пожалуйста")){
      val value=android.text.SpannableString(word).apply{
       setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,word.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      }
      focus(host.text,value)
      await("Replacement present before correction"){find(fixed)!=null}
      recordMarks("before "+word)
      tap("Пробел");expect("$fixed ")
      recordMarks("corrected "+fixed)
      SystemClock.sleep(1200)
      recordMarks("settled "+fixed)
      expect("$fixed ")
      check(main{field.text.getSpans(0,field.length(),android.text.style.StyleSpan::class.java).any{
       it.style==android.graphics.Typeface.BOLD && field.text.getSpanStart(it)==0 && field.text.getSpanEnd(it)==fixed.length
      }}){"Bold style lost"}
      tap("Удалить");expect(word)
      tap("Пробел");expect("$word ")
     }
    }
   }
   case("Q35 Layout recovery in an independent text editor"){
    focus(host.text,"aeyrwbjyfk")
    tap("Пробел");expect("функционал ")
    tap("b");tap("Пробел");expect("функционал и ")
    for(c in "lbpfqy")tap(c.toString())
    tap("Пробел");expect("функционал и дизайн ")
    tap("Удалить");expect("функционал и lbpfqy")
   }
   case("Q08 Decimal and Next in independent editor"){focus(host.number);tap("1");tap("2");tap(".");tap("0");expect("12.0");tap("Далее");await("Next focuses password"){main{host.password.hasFocus()}}}
   case("Q09 Password literal spaces"){focus(host.password);tap("a");tap("Пробел");tap("Пробел");expect("a  ")}
   case("Q18 Next-word candidate preserves previous words"){focus(host.text,"thank you ");tap("for");expect("thank you for ")}
   case("Q19 Correction and native Delete undo"){focus(host.text,"test ");for(c in "thsi")tap(c.toString());tap("Пробел");expect("test this ");tap("Удалить");expect("test thsi")}
   case("Q20 Names handles identifiers domains stay literal"){for(value in listOf("Danil","API","@thsi","site.thsi")){focus(host.text,value);tap("Пробел");expect("$value ")}}
   case("Q21 Candidate preserves curly quotes"){focus(host.text,"‘hel’",4);tap("hello");expect("‘hello’")}
  }catch(t:Throwable){records.put(JSONObject().put("case","SETUP").put("status","FAIL").put("error",t.toString()))}
  val report=JSONObject().put("device",Build.MODEL).put("sdk",Build.VERSION.SDK_INT).put("keyboardPackage",keyboard).put("cases",records).put("actions",actions)
  File(targetContext.getExternalFilesDir(null),"report.json").writeText(report.toString(2))
  finish(if((0 until records.length()).all{records.getJSONObject(it).optString("status")=="PASS"})Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString(2))})
 }
}

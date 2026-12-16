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
 val records=JSONArray(); val keyboard="ru.omgtka.keyboard.rustore"
 var step="setup";val actions=JSONArray()
 var selectedCases:List<String> = emptyList()
 var performanceLabel="run";var performanceTypos=false
 fun <T> main(block:()->T):T {
  val value=AtomicReference<T>();val failure=AtomicReference<Throwable>()
  runOnMainSync{try{value.set(block())}catch(t:Throwable){failure.set(t)}}
  failure.get()?.let{throw it};return value.get()
 }
 fun await(label:String,block:()->Boolean){val end=SystemClock.uptimeMillis()+6000;while(SystemClock.uptimeMillis()<end){if(block())return;SystemClock.sleep(40)};error("Timeout: $label")}
 fun ownHost(){check(main{host.hasWindowFocus()&&field.hasFocus()}){"Own test editor lost window focus; input stopped"}}
 fun nodes(root:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> {
  if(root==null)return emptyList()
  return listOf(root)+(0 until root.childCount).flatMap{nodes(root.getChild(it))}
 }
 fun keyboardNodes():List<AccessibilityNodeInfo> = ui.windows.asSequence().filter{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}
  .mapNotNull{it.root}.filter{it.packageName?.toString()==keyboard}.flatMap{nodes(it).asSequence()}.filter{it.isVisibleToUser}.toList()
 fun find(label:String):AccessibilityNodeInfo?=keyboardNodes().firstOrNull{it.isClickable&&(it.contentDescription?.toString()==label||it.text?.toString()==label)}
 fun tap(label:String){
  var node:AccessibilityNodeInfo?=null
  await("keyboard button $label"){ownHost();node=find(label);node!=null}
  val bounds=Rect();node!!.getBoundsInScreen(bounds)
  check(!bounds.isEmpty){"Empty bounds for $label"}
  step="tap $label at $bounds"
  actions.put(JSONObject().put("step",step).put("hostFocus",main{host.hasWindowFocus()}).put("fieldFocus",main{field.hasFocus()}))
  ownHost()
  val down=SystemClock.uptimeMillis()
  for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
   ownHost()
   val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,bounds.centerX().toFloat(),bounds.centerY().toFloat(),0)
   event.source=InputDevice.SOURCE_TOUCHSCREEN
   try{check(ui.injectInputEvent(event,true))}finally{event.recycle()}
   SystemClock.sleep(40)
  }
 }
 fun focus(next:EditText,value:CharSequence="",cursor:Int=value.length){
  field=next
  main{check(host.hasWindowFocus());field.setText(value);field.requestFocus();field.setSelection(cursor);host.getSystemService(android.view.autofill.AutofillManager::class.java)?.cancel();(host.getSystemService(Context.INPUT_METHOD_SERVICE)as InputMethodManager).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)}
  await("own editor focus"){main{field.hasFocus()&&host.hasWindowFocus()}}
  SystemClock.sleep(700)
 }
 fun text()=main{field.text.toString()}
 fun expect(value:String){await("expected '$value', actual '${text()}'"){text()==value}}
 private fun inRussianTextEditor(block:()->Unit){
  val original=main{host.text.imeOptions to host.text.inputType}
  fun configure(options:Int,type:Int)=main{
   host.text.imeOptions=options
   host.text.inputType=type
   (host.getSystemService(Context.INPUT_METHOD_SERVICE)as InputMethodManager).restartInput(host.text)
  }
  var switched=false
  try{
   configure(EditorInfo.IME_FLAG_NO_EXTRACT_UI,0x224001)
   focus(host.text)
   await("Language ready"){listOf("ф","Ф","a","A").any{find(it)!=null}}
   if(find("ф")==null && find("Ф")==null){
    tap("Переключить русский и английский")
    switched=true
    await("Russian ready"){find("ф")!=null || find("Ф")!=null}
   }
   block()
  }finally{
   if(switched && main{host.hasWindowFocus()&&field.hasFocus()})tap("Переключить русский и английский")
   configure(original.first,original.second)
  }
 }
 fun case(name:String,block:()->Unit){
  if(selectedCases.isNotEmpty()&&selectedCases.none{name.startsWith(it)})return
  val result=JSONObject().put("case",name)
  try{block();result.put("status","PASS")}catch(t:Throwable){result.put("status","FAIL").put("error",t.toString()).put("step",step).put("windows",JSONArray(ui.windows.map{"type=${it.type}, active=${it.isActive}, focused=${it.isFocused}, package=${it.root?.packageName}"})).put("credentialMenuVisible",ui.windows.filter{it.isActive&&it.root?.packageName?.toString()=="android"}.flatMap{nodes(it.root)}.any{it.text?.toString()=="Идентификаторы и пароли"})}
  if(result.optString("status")=="FAIL"&&name.startsWith("Q30"))result.put("syntheticKeyboardLabels",JSONArray(keyboardNodes().filter{it.isClickable}.map{it.contentDescription?.toString()?:it.text?.toString()}.take(70)))
  records.put(result);sendStatus(0,Bundle().apply{putString("case",result.toString())})
 }
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);selectedCases=arguments?.getString("cases")?.split(",").orEmpty();performanceLabel=arguments?.getString("performanceLabel")?.replace(Regex("[^a-zA-Z0-9_-]"),"")?:"run";performanceTypos=arguments?.getString("performanceTypos")=="true";start()}
 override fun onStart(){
  try{
   check(Settings.Secure.getString(targetContext.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')==keyboard){"Select the existing omg_tka keyboard before testing"}
   ui=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
   ui.serviceInfo=ui.serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
   host=startActivitySync(Intent(targetContext,QaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))as QaActivity
   field=host.text
   await("host window"){main{host.hasWindowFocus()}}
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
    main{field.addTextChangedListener(watcher)}
    val nodes=keyboardNodes();val firstRow=Rect().also{rect->nodes.first{it.contentDescription?.toString()?.equals("q",true)==true}.getBoundsInScreen(rect)}
    // A next-word candidate can itself be "I"; restrict coordinates to the key grid.
    val keyNodes=nodes.filter{node->val rect=Rect();node.getBoundsInScreen(rect);rect.top>=firstRow.top}
    val centers=expected.toSet().associateWith{char->val label=if(char==' ')"Пробел"else char.toString();val node=keyNodes.first{it.isClickable&&(it.contentDescription?.toString()?.equals(label,true)==true||it.text?.toString()?.equals(label,true)==true)};Rect().also{node.getBoundsInScreen(it)}}
    val dispatch=ArrayList<Long>();val started=SystemClock.uptimeMillis()
    try{for((index,char)in expected.withIndex()){
     ownHost();val rect=centers.getValue(char);val down=SystemClock.uptimeMillis();starts[index]=down
     for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,rect.centerX().toFloat(),rect.centerY().toFloat(),0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};try{check(ui.injectInputEvent(event,true))}finally{event.recycle()}}
     val elapsed=SystemClock.uptimeMillis()-down;dispatch.add(elapsed);if(elapsed<45)SystemClock.sleep(45-elapsed)
    };expect(expected)}finally{main{field.removeTextChangedListener(watcher)}}
    fun p95(values:List<Long>)=values.sorted().let{if(it.isEmpty())0L else it[((it.size-1)*.95).toInt()]}
    val report=JSONObject().put("label",performanceLabel).put("characters",expected.length).put("actualCharacters",text().length).put("elapsedMs",SystemClock.uptimeMillis()-started).put("targetIntervalMs",45).put("inputLatencySamples",latencies.size).put("inputLatencyP50Ms",latencies.sorted().let{it.getOrNull(it.size/2)?:0}).put("inputLatencyP95Ms",p95(latencies.toList())).put("dispatchP95Ms",p95(dispatch))
    File(targetContext.getExternalFilesDir(null),"typing-$performanceLabel.json").writeText(report.toString(2));sendStatus(0,Bundle().apply{putString("crossProcessPerformance",report.toString())})
   }
   case("Q30 Cross-process spelling preserves bold note formatting"){
    inRussianTextEditor{
    for(word in listOf("Амлет","Ашибка")){
     val value=android.text.SpannableString(word).apply{setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,word.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
     focus(host.text,value)
     await("$word marked across InputConnection IPC"){main{field.text.getSpans(0,field.length(),android.text.style.SuggestionSpan::class.java).any{it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0}}}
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
        it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0
       }}
      }
      tap("Пробел");expect("$fixed ")
      check(bold(fixed.length)){"Corrected word lost its style"}
      check(main{field.text.getSpans(0,field.length(),android.text.style.SuggestionSpan::class.java).none{
       it.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0
      }})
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

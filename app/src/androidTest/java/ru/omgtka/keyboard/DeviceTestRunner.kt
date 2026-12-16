package ru.omgtka.keyboard

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.os.*
import android.view.*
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
 val ime get()=KeyboardService.current?:error("IME not running")
 lateinit var output:File
 var selectedCases:List<String> = emptyList()
 var requestedRestoreLanguage:String?=null
 var requestedRestoreTheme:String?=null
 var requestedEnableSpelling=false
 var performanceLabel="run"
 var performanceTypos=false
 var fieldId=100
 fun <T> main(block:()->T):T {val result=AtomicReference<T>();val failure=AtomicReference<Throwable>();runOnMainSync{try{result.set(block())}catch(t:Throwable){failure.set(t)}};failure.get()?.let{throw it};return result.get()}
 fun await(label:String,timeout:Long=if(Build.HARDWARE in setOf("ranchu","goldfish"))24000 else 6000,condition:()->Boolean){val deadline=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<deadline){if(condition())return;SystemClock.sleep(30)};error("Timeout: $label")}
 fun editor()=activity.findViewById<EditText>(fieldId)
 fun text()=main{editor().text.toString()}
 fun focus(id:Int=100,value:String="",language:String="en"){
  fieldId=id
  check(automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName){"Test interrupted: own app is not foreground"}
  main{targetContext.getSharedPreferences("keyboard",0).edit().putString("language",language).apply();editor().setText(value);editor().setSelection(value.length);editor().requestFocus();(activity.getSystemService(Context.INPUT_METHOD_SERVICE)as InputMethodManager).showSoftInput(editor(),InputMethodManager.SHOW_IMPLICIT)}
  await("IME field $id"){main{KeyboardService.current?.let{service->runCatching{service.currentInputEditorInfo?.fieldId==id&&service.panel.isShown&&service.panel.keys.width>0}.getOrDefault(false)}==true}}
  SystemClock.sleep(300)
  main{ime.lang=language;ime.shift=0;ime.layer=if(ime.inputLayout.kind==InputKind.TEXT)0 else 1;ime.panel.showKeys();ime.refresh()};waitForIdleSync();SystemClock.sleep(180)
 }
 fun point(key:String):Pair<Float,Float> = main{check(ime.currentInputEditorInfo?.packageName==targetContext.packageName&&editor().hasFocus()){ "Test editor lost focus; no touch injected" };val view=ime.panel.keys;val h=view.hits.first{it.key.value==key};val loc=IntArray(2);view.getLocationOnScreen(loc);h.rect.centerX()+loc[0] to h.rect.centerY()+loc[1]}
 fun inject(action:Int,p:Pair<Float,Float>,down:Long){check(automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName){"Test interrupted: own app is not foreground"};val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,p.first,p.second,0);e.source=InputDevice.SOURCE_TOUCHSCREEN;try{check(automation.injectInputEvent(e,true)){"Touch injection failed"}}finally{e.recycle()}}
 fun tap(key:String){val p=point(key);val down=SystemClock.uptimeMillis();inject(0,p,down);SystemClock.sleep(35);inject(1,p,down);SystemClock.sleep(35)}
 fun multi(action:Int,index:Int,positions:List<Pair<Float,Float>>,ids:List<Int>,down:Long){
  check(automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
  val props=Array(positions.size){i->MotionEvent.PointerProperties().apply{id=ids[i];toolType=MotionEvent.TOOL_TYPE_FINGER}}
  val coords=Array(positions.size){i->MotionEvent.PointerCoords().apply{x=positions[i].first;y=positions[i].second;pressure=1f;size=1f}}
  val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),positions.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
  try{check(automation.injectInputEvent(e,true))}finally{e.recycle()};SystemClock.sleep(35)
 }
 fun overlap(first:String,second:String,release:Int){val a=point(first);val down=SystemClock.uptimeMillis();multi(0,0,listOf(a),listOf(0),down);val b=point(second);multi(5,1,listOf(a,b),listOf(0,1),down);multi(6,release,listOf(a,b),listOf(0,1),down);multi(1,0,listOf(if(release==0)b else a),listOf(if(release==0)1 else 0),down)}
 fun descendants(view:android.view.ViewGroup):List<View> = (0 until view.childCount).flatMap{val child=view.getChildAt(it);listOf(child)+if(child is android.view.ViewGroup)descendants(child)else emptyList()}
 fun tapView(view:View){val p=main{val loc=IntArray(2);view.getLocationOnScreen(loc);loc[0]+view.width/2f to loc[1]+view.height/2f};val down=SystemClock.uptimeMillis();inject(0,p,down);inject(1,p,down);waitForIdleSync()}
 fun swipe(word:String){val route=main{val v=ime.panel.keys;val loc=IntArray(2);v.getLocationOnScreen(loc);val g=v.gestureLayout();val centers=word.fold(emptyList<GesturePoint>()){a,c->val p=g.centers.getValue(c);if(a.lastOrNull()==p)a else a+p};SpatialGestureDecoder.resample(centers,40).map{it.x+loc[0] to it.y+loc[1]}};val down=SystemClock.uptimeMillis();inject(0,route.first(),down);for(p in route.drop(1)){SystemClock.sleep(9);inject(2,p,down)};inject(1,route.last(),down)}
 fun expect(value:String){await("text '$value', actual '${text()}'"){text()==value}}
 fun chooseCandidate(value:String){
  var candidate:TextView?=null
  await("candidate '$value'"){main{
   candidate=descendants(ime.panel).filterIsInstance<TextView>().firstOrNull{
    it.isShown&&it.isClickable&&it.contentDescription?.toString()==value
   };candidate!=null
  }}
  tapView(candidate?:error("Candidate disappeared: $value"))
 }
 fun capture(name:String){
  waitForIdleSync();SystemClock.sleep(150)
  val source=main{check(ime.currentInputEditorInfo?.packageName==targetContext.packageName&&editor().hasFocus());val panel=ime.panel;val loc=IntArray(2);panel.getLocationInWindow(loc);ime.window!!.window!! to android.graphics.Rect(loc[0],loc[1],loc[0]+panel.width,loc[1]+panel.height)}
  val bitmap=Bitmap.createBitmap(source.second.width(),source.second.height(),Bitmap.Config.ARGB_8888)
  val completed=java.util.concurrent.CountDownLatch(1);val result=java.util.concurrent.atomic.AtomicInteger(-1)
  PixelCopy.request(source.first,source.second,bitmap,{code->result.set(code);completed.countDown()},Handler(Looper.getMainLooper()))
  check(completed.await(3,java.util.concurrent.TimeUnit.SECONDS)&&result.get()==PixelCopy.SUCCESS){"Own-window capture failed"}
  File(output,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
 }
 fun captureSettings(settings:Activity,name:String){
  waitForIdleSync();SystemClock.sleep(150)
  val source=main{check(automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName);val view=settings.window.decorView;Triple(settings.window,view.width,view.height)}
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
  check(BuildConfig.STORE_EDITION && Build.HARDWARE in setOf("ranchu","goldfish"))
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
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);selectedCases=arguments?.getString("cases")?.split(",").orEmpty();requestedRestoreLanguage=arguments?.getString("restoreLanguage");requestedRestoreTheme=arguments?.getString("restoreTheme");requestedEnableSpelling=arguments?.getString("enableSpelling")=="true";performanceLabel=arguments?.getString("performanceLabel")?.replace(Regex("[^a-zA-Z0-9_-]"),"")?:"run";performanceTypos=arguments?.getString("performanceTypos")=="true";start()}
 override fun onStart(){
  var originalTheme:String?=null;var originalLanguage:String?=null;var originalRecent:String?=null
  try{
   output=File(targetContext.getExternalFilesDir(null),"keyboard-qa").apply{mkdirs()}
   automation=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)?:error("UI automation unavailable")
   activity=startActivitySync(Intent(targetContext,TestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))as TestActivity
   await("own test activity window after launch"){automation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName&&main{activity.hasWindowFocus()}}
   originalRecent=targetContext.getSharedPreferences("keyboard",0).getString("recent","")
   if(requestedEnableSpelling)main{targetContext.getSharedPreferences("keyboard",0).edit().putBoolean("spellcheck",true).commit()}
   originalTheme=requestedRestoreTheme?:targetContext.getSharedPreferences("keyboard",0).getString("theme","system");originalLanguage=requestedRestoreLanguage?:targetContext.getSharedPreferences("keyboard",0).getString("language","ru");focus()
   case("D01 English native taps"){focus();"hello".forEach{tap(it.toString())};expect("hello")}
   case("D02 Russian native taps"){focus(language="ru");tap("shift");"Привет".forEach{tap(it.toString())};expect("Привет")}
   case("D03 Space punctuation and auto-capital"){focus(value="hello");tap("space");tap("space");expect("hello. ");check(main{ime.shift==1})}
   case("D04 Real swipe then whole-word delete"){focus();swipe("hello");expect("hello");tap("delete");expect("")}
   case("D05 Closed swipe path"){focus();swipe("test");expect("test")}
   case("D06 Consecutive swipes and native letter"){focus();swipe("hello");swipe("world");tap("x");expect("hello world x")}
   case("D07 Trackpad changes cursor without text"){focus(value="hello world");val p=point("space");val down=SystemClock.uptimeMillis();inject(0,p,down);SystemClock.sleep(650);check(main{ime.panel.trackpadActive});for(i in 1..8){inject(2,p.first-i*12f to p.second,down);SystemClock.sleep(20)};inject(1,p.first-96 to p.second,down);await("cursor moved"){main{editor().selectionEnd<11}};check(text()=="hello world");check(main{!ime.panel.trackpadActive})}
   case("D08 Decimal native keypad and Next"){focus(id=103);val sep=main{ime.inputLayout.separator};check(main{ime.panel.keys.hits.none{it.key.value=="a"}});tap("1");tap("2");tap(sep);tap("0");expect("12${sep}0");capture("number");main{ime.key("enter")};await("Next focuses password"){main{activity.findViewById<EditText>(104).hasFocus()}}}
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
     main{ime.prefs.edit().putStringSet("personalWords",original).commit()}
    }
   }
   case("D37 Native fast input including real substitutions"){
    focus(language="ru")
    val raw="превет спасиба пожалуста ашибка потомучто ".repeat(2)
    val expected="привет спасибо пожалуйста ошибка потому что ".repeat(2)
    val started=SystemClock.uptimeMillis()
    var taps=0
    for(c in raw){
     val p=point(if(c==' ')"space" else c.toString())
     val down=SystemClock.uptimeMillis()
     inject(MotionEvent.ACTION_DOWN,p,down)
     inject(MotionEvent.ACTION_UP,p,down)
     val elapsed=SystemClock.uptimeMillis()-down
     if(elapsed<45)SystemClock.sleep(45-elapsed)
     taps++
    }
    expect(expected)
    check(main{editor().selectionEnd==expected.length})
    val report=JSONObject().put("taps",taps).put("expectedLength",expected.length).put("elapsedMs",SystemClock.uptimeMillis()-started)
     .put("matched",text()==expected).put("corrections",10).put("targetIntervalMs",45)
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
    val expected=if(performanceTypos)"thsix ".repeat(16)else "hello world ".repeat(8);val started=SystemClock.uptimeMillis()
    try{
     for(char in expected){val key=if(char==' ')"space"else char.toString();val p=point(key);val down=SystemClock.uptimeMillis()
      for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
       check(main{editor().hasFocus()&&ime.currentInputEditorInfo?.packageName==targetContext.packageName})
       val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,p.first,p.second,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
       try{check(automation.injectInputEvent(event,true))}finally{event.recycle()}
      }
      val elapsed=SystemClock.uptimeMillis()-down;dispatch.add(elapsed);if(elapsed<45)SystemClock.sleep(45-elapsed)
     }
     expect(expected);SystemClock.sleep(400)
    }finally{main{window.removeOnFrameMetricsAvailableListener(listener)};thread.quitSafely()}
    fun percentile(values:List<Long>,fraction:Double):Double{val sorted=values.sorted();return if(sorted.isEmpty())0.0 else sorted[((sorted.size-1)*fraction).toInt()]/1_000_000.0}
    val durations=frames.toList();val refresh=main{ime.panel.display?.refreshRate?:60f};val budget=1_000_000_000.0/refresh
    val report=JSONObject().put("label",performanceLabel).put("characters",expected.length).put("actualCharacters",text().length).put("elapsedMs",SystemClock.uptimeMillis()-started).put("targetIntervalMs",45).put("imeFrames",durations.size).put("refreshRate",refresh).put("frameP50Ms",percentile(durations,.5)).put("frameP95Ms",percentile(durations,.95)).put("framesOverBudget",durations.count{it>budget}).put("dispatchP95Ms",dispatch.sorted().let{it[((it.size-1)*.95).toInt()]})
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
    val chip=main{Button(targetContext).apply{text="Тестовый код 042681";contentDescription="Тестовый код 042681";setOnClickListener{ime.currentInputConnection?.commitText("042681",1);ime.panel.setInlineSuggestions(emptyList());ime.refreshCandidates()}}.also{ime.panel.setInlineSuggestions(listOf(it))}}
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
    check(text()=="say thsi today");check(main{editor().selectionEnd==6});chooseCandidate("this");expect("say this today")
    val original=main{ime.prefs.getBoolean("spellcheck",true)}
    try{main{ime.prefs.edit().putBoolean("spellcheck",false).apply()};focus(value="thsi");SystemClock.sleep(700);check(main{editor().text.getSpans(0,editor().length(),android.text.style.SuggestionSpan::class.java).isEmpty()})}
    finally{main{ime.prefs.edit().putBoolean("spellcheck",original).commit()}}
   }
   if(selectedCases.contains("D39"))case("D39 RuStore preview on an emulator only"){storeScreens()}
   case("D24 Grouped settings light dark and switch persistence"){
    val settings=startActivitySync(Intent(targetContext,SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))as SetupActivity
    for(theme in listOf("light","dark")){
     main{settings.prefs.edit().putString("theme",theme).apply();settings.render()};waitForIdleSync()
     check(main{descendants(settings.box).filterIsInstance<IosToggle>().size==11})
     captureSettings(settings,"settings-$theme")
    }
    val previous=main{settings.prefs.getBoolean("haptic",true)}
    val row=main{descendants(settings.box).first{it.contentDescription=="Тактильный отклик"}}
    main{row.performClick()};check(main{settings.prefs.getBoolean("haptic",true)!=previous})
    main{settings.prefs.edit().putBoolean("haptic",previous).putString("theme",originalTheme?:"system").commit();settings.render()}
   }
  }catch(t:Throwable){records.put(JSONObject().put("case","SETUP").put("status","FAIL").put("error",t.stackTraceToString()))}
  finally{
   // Instrumentation can terminate the process immediately; persist the user's enable request first.
   if(requestedEnableSpelling)runCatching{main{targetContext.getSharedPreferences("keyboard",0).edit().putBoolean("spellcheck",true).commit()}}
   runCatching{main{KeyboardService.current?.let{service->originalRecent?.let{service.prefs.edit().putString("recent",it).commit()};originalTheme?.let{service.prefs.edit().putString("theme",it).commit()};originalLanguage?.let{service.lang=it;service.prefs.edit().putString("language",it).commit()};service.panel.showKeys()}}}
   val report=JSONObject().put("device",Build.MODEL).put("sdk",Build.VERSION.SDK_INT).put("cases",records);runCatching{File(output,"device-report.json").writeText(report.toString(2))}
   val failed=(0 until records.length()).count{records.getJSONObject(it).getString("status")=="FAIL"}
   finish(if(failed==0)Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString(2));putInt("failures",failed)})
  }
 }
 private fun findGrids(view:android.view.ViewGroup):List<GridView> = (0 until view.childCount).flatMap{val child=view.getChildAt(it);when(child){is GridView->listOf(child);is android.view.ViewGroup->findGrids(child);else->emptyList()}}
}


package ru.omgtka.keyboard

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONObject

/** Native settings using Android widgets and local resources. */
class SetupActivity:Activity(){
 val prefs by lazy{getSharedPreferences("keyboard",MODE_PRIVATE)}
 lateinit var box:LinearLayout
 private lateinit var scroll:ScrollView
 private lateinit var typingHelp:TextView
 private lateinit var sample:EditText
 private val languageChange=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
  if(key=="language")updateTypingGuide()
 }
 private var firstResume=true
 private var dark=false
 private val bg get()=if(dark)Color.BLACK else 0xFFF2F2F7.toInt()
 private val surface get()=if(dark)0xFF1C1C1E.toInt()else Color.WHITE
 private val ink get()=if(dark)Color.WHITE else 0xFF111114.toInt()
 private val muted get()=if(dark)0xFFADADB5.toInt()else 0xFF62626B.toInt()
 private val blue get()=if(dark)0xFF63ACFF.toInt()else 0xFF005EC9.toInt()
 private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
 private fun shape(color:Int,radius:Int=19)=GradientDrawable().apply{setColor(color);cornerRadius=dp(radius).toFloat()}
 private fun label(value:String,size:Float=17f,color:Int=ink,bold:Boolean=false)=TextView(this).apply{
  text=value;textSize=size;setTextColor(color);includeFontPadding=false
  typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
 }
 override fun onCreate(state:Bundle?){ActivityTheme.apply(this);super.onCreate(state);render()}
 override fun onResume(){
  super.onResume()
  prefs.registerOnSharedPreferenceChangeListener(languageChange)
  // onCreate has already built the screen. Refresh the connection when returning from Android.
  if(firstResume)firstResume=false else render()
 }
 override fun onPause(){
  prefs.unregisterOnSharedPreferenceChangeListener(languageChange)
  super.onPause()
 }
 private fun updateTypingGuide(){
  val guide=TypingGuide(prefs)
  typingHelp.text=guide.settings
  sample.hint=guide.hint
 }
 private fun refreshKeyboard(){KeyboardService.current?.let{service->runCatching{service.panel.showKeys();service.refresh()}}}
 fun render(){
  val previous=if(::scroll.isInitialized)scroll.scrollY else 0
  dark=ActivityTheme.dark(this)
  window.statusBarColor=bg;window.navigationBarColor=bg
  window.decorView.systemUiVisibility=if(dark)0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  val root=FrameLayout(this).apply{
   setBackgroundColor(bg);fitsSystemWindows=true
   isFocusableInTouchMode=true
   importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
  }
  window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
  scroll=object:ScrollView(this){
   override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
    val width=minOf(MeasureSpec.getSize(widthMeasureSpec),dp(600))
    super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),heightMeasureSpec)
   }
  }.apply{isVerticalScrollBarEnabled=false;clipToPadding=false}
  box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(14),dp(16),dp(34))}
  scroll.addView(box)
  root.addView(scroll,FrameLayout.LayoutParams(-1,-1,Gravity.TOP or Gravity.CENTER_HORIZONTAL));setContentView(root)
  val inputManager=getSystemService(INPUT_METHOD_SERVICE)as InputMethodManager
  val enabled=inputManager.enabledInputMethodList.any{it.packageName==packageName}
  val active=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')==packageName
  val heading=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(4),dp(10),dp(4),dp(5))}
  val title=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
  val textScale=resources.configuration.fontScale
  val compact=resources.configuration.screenWidthDp<370 || textScale>1.18f
  title.addView(label("Клавиатура",if(compact)30f else 34f,ink,true).apply{
   letterSpacing=-0.035f
   if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
  })
  title.addView(label("omg_tka 3D  ·  Русский и English",14f,muted).apply{setPadding(0,dp(5),0,0)})
  heading.addView(title,LinearLayout.LayoutParams(0,-2,1f))
  val icon=ImageView(this).apply{
   setImageResource(ru.omgtka.keyboard.R.drawable.icon)
   importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
  }
  if(textScale<1.38f)heading.addView(icon,LinearLayout.LayoutParams(dp(if(compact)46 else 54),dp(if(compact)46 else 54)).apply{marginStart=dp(8)})
  box.addView(heading)
  val status=LinearLayout(this).apply{
   gravity=Gravity.CENTER_VERTICAL
   setPadding(dp(6),dp(10),dp(4),dp(3))
   val on=if(dark)0xFF34D66C.toInt() else 0xFF13933E.toInt()
   val ready=if(dark)0xFFFFB34C.toInt()else 0xFFD66C00.toInt()
   addView(View(this@SetupActivity).apply{
    background=shape(if(active)on else ready,5)
    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
   },LinearLayout.LayoutParams(dp(8),dp(8)).apply{marginEnd=dp(8)})
   val message=when{
    active -> "Выбрана для ввода"
    enabled -> "Осталось выбрать клавиатуру"
    else -> "Осталось включить в Android"
   }
   addView(label(message,14f,if(active)ink else muted),LinearLayout.LayoutParams(0,-2,1f))
  }
  box.addView(status)
  fun connection(){
   group(if(active)"ПОДКЛЮЧЕНИЕ" else "НАСТРОЙКА КЛАВИАТУРЫ"){
    action(this,"Включить клавиатуру",if(enabled)"Включена"else "",icon="keyboard"){startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))}
    action(this,"Выбрать клавиатуру",if(active)"omg_tka 3D"else "",icon="globe"){inputManager.showInputMethodPicker()}
   }
  }
  if(!active)connection()
  val level=T9Level.from(prefs.getString("t9Level","balanced"))
  group("Т9 И ОРФОГРАФИЯ"){
   toggle(this,"Автозамена","autocorrect",true)
   action(this,"Режим Т9",when(level){T9Level.CAREFUL->"Осторожный";T9Level.BALANCED->"Обычный";T9Level.ACTIVE->"Активный"}){
    correctionLevels(level)
   }
   toggle(this,"Подсказки слов","suggestions",true)
   toggle(this,"Проверка орфографии","spellcheck",true)
   toggle(this,"Исправлять раскладку","layoutCorrection",true)
   val count=prefs.getStringSet("personalWords",emptySet()).orEmpty().size
   action(this,"Личный словарь",if(count==0)"Пусто"else count.toString()){editPersonalWords()}
  }
  typingHelp=footer("")
  group("ПРОВЕРКА НАБОРА"){
   sample=EditText(this@SetupActivity).apply{
    contentDescription="Попробовать Т9"
    textSize=17f
    setTextColor(ink);setHintTextColor(muted)
    setPadding(dp(16),dp(14),dp(16),dp(14))
    background=null
    gravity=Gravity.CENTER_VERTICAL
    minHeight=dp(56)
    maxLines=3
    importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
    isSaveEnabled=false
    inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
   }
   addView(sample,LinearLayout.LayoutParams(-1,-2))
   action(this,"Попробовать набор",icon="text"){startActivity(Intent(this@SetupActivity,TestActivity::class.java))}
  }
  updateTypingGuide()
  footer(if(active)"Клавиатура активна. Пробный текст не сохраняется."else "Выберите «Клавиатура omg_tka 3D» в Android, чтобы проверить Т9.")
  group("ОФОРМЛЕНИЕ"){
   action(this,"Тема",when(prefs.getString("theme","system")){"light"->"Светлая";"dark"->"Тёмная";else->"Системная"},icon="theme"){
     chooseAppearance()}
   action(this,"Одной рукой",when(prefs.getString("hand","center")){"left"->"Левой";"right"->"Правой";else->"Выкл."},icon="hand"){
    choices("Режим одной руки",listOf("По центру","Для левой руки","Для правой руки"),listOf("center","left","right"),"hand","center")}
   toggle(this,"Полупрозрачный фон","glass",true)
  }
  footer("Размытие включается, когда его поддерживает Android. В остальных случаях фон остаётся матовым.")
  if(active)connection()
  group("ОТКЛИК КЛАВИШ"){
   toggle(this,"Тактильный отклик","haptic",true)
   toggle(this,"Звук нажатий","sound",false)
   toggle(this,"Просмотр символа","popup",true)
  }
  group("НАБОР ТЕКСТА"){
   toggle(this,"Автопрописные","caps",true)
   toggle(this,"Быстрая точка","period",true)
   toggle(this,"Умные пробелы","smartSpacing",true)
   if(Build.VERSION.SDK_INT>=30)toggle(this,"Коды и автозаполнение","inline_autofill",true)
   action(this,"Замена текста",icon="text"){editReplacements()}
  }
  footer("Умные пробелы убирают лишний пробел между словами и перед знаками препинания. Быстрая точка срабатывает по двойному пробелу. Двойное касание Shift включает постоянные заглавные.")
  if(Build.VERSION.SDK_INT>=30)footer("Коды подтверждения появляются над клавишами, если их передаёт служба автозаполнения Android.")
  group("ЭМОДЗИ"){
   action(this,"Оформление",if(prefs.getString("emoji_style","3d")=="3d")BuildConfig.ART_LABEL else "Классическое",icon="emoji"){
    choices("Оформление эмодзи",listOf(BuildConfig.ART_CHOICE,"Классические · Noto"),listOf("3d","noto"),"emoji_style","3d")}
   action(this,"Очистить недавние",icon="recent"){
    val dialog=sheet("Недавние эмодзи")
    dialog.second.addView(label("Очистить список? Остальные настройки и оттенки кожи сохранятся.",16f,muted).apply{setPadding(dp(20),dp(8),dp(20),dp(20))})
    sheetButton(dialog.second,"Очистить",if(dark)0xFFFF6961.toInt()else 0xFFD73027.toInt()){prefs.edit().putString("recent","").apply();dialog.first.dismiss()}
    sheetButton(dialog.second,"Отмена",blue){dialog.first.dismiss()};dialog.first.show()
   }
  }
  footer("Объёмные рисунки отображаются в нашей панели. Вид вставленного эмодзи задаёт приложение, в котором вы пишете.")
  group("ЖЕСТЫ"){
   action(this,"Управление клавиатурой",icon="hand"){
    info("Удобные жесты","Скрыть клавиатуру\nПотяните вниз от верхней полосы подсказок.\n\nПереместить курсор\nУдерживайте пробел и ведите пальцем.\n\nВыделить текст\nВ режиме трекпада коснитесь клавиатуры вторым пальцем.\n\nДополнительные символы\nУдерживайте букву. Для «ё» удерживайте «е».")}
  }
  group("О ПРИЛОЖЕНИИ"){
   action(this,"Конфиденциальность",icon="lock"){
    privacyPolicy()}
   action(this,"Данные и права",icon="info"){
    val names=listOf("tatoeba.txt","frequencywords.txt","t9.txt","unicode.txt","noto-emoji.txt","${BuildConfig.ART_DIRECTORY}-emoji.txt","androidx-autofill.txt")
    info("Данные и лицензии",names.mapNotNull{runCatching{assets.open("licenses/$it").bufferedReader().use{reader->reader.readText()}}.getOrNull()}.joinToString("\n\n"))}
   action(this,"Разработчик","omg_tka",icon="info"){info("Связаться","Поддержка\nomg.tka@yandex.ru")}
  }
  footer("Клавиатура omg_tka\nВерсия ${packageManager.getPackageInfo(packageName,0).versionName}",true)
  root.requestFocus()
  scroll.post{scroll.scrollTo(0,previous)}
 }
 private fun group(title:String,content:LinearLayout.()->Unit){
  box.addView(label(title,12.5f,muted).apply{
   typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
   letterSpacing=.044f
   setPadding(dp(16),dp(21),dp(8),dp(8))
   if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
  })
  val group=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=shape(surface);clipToOutline=true}
  group.content();box.addView(group,LinearLayout.LayoutParams(-1,-2))
 }
 private fun footer(value:String,center:Boolean=false)=label(value,13f,muted).apply{
  setLineSpacing(dp(3).toFloat(),1f);setPadding(dp(16),dp(9),dp(16),0);if(center)gravity=Gravity.CENTER
 }.also{box.addView(it)}
 private fun row(group:LinearLayout,icon:Boolean=false):LinearLayout{
  if(group.childCount>0)group.addView(View(this).apply{setBackgroundColor(if(dark)0xFF38383A.toInt()else 0xFFE2E2E7.toInt())},LinearLayout.LayoutParams(-1,maxOf(1,dp(1)/2)).apply{marginStart=dp(if(icon)57 else 16)})
  val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(50);setPadding(dp(16),dp(8),dp(16),dp(8));background=RippleDrawable(ColorStateList.valueOf(if(dark)0x22FFFFFF else 0x18000000),null,shape(Color.WHITE,0))}
  group.addView(row,LinearLayout.LayoutParams(-1,-2));return row
 }
 private fun action(group:LinearLayout,title:String,value:String="",icon:String?=null,block:()->Unit){
  val row=row(group,icon!=null)
  row.isBaselineAligned=false
  if(icon!=null)row.addView(SettingsGlyph(this,icon,when(icon){"theme"->0xFF5856D6.toInt();"hand"->0xFFAF52DE.toInt();"lock"->0xFF34A853.toInt();"emoji"->0xFFFF9500.toInt();"text"->0xFF8E8E93.toInt();else->0xFF007AFF.toInt()}),LinearLayout.LayoutParams(dp(29),dp(29)).apply{marginEnd=dp(12)})
  val labels=if(value.isEmpty())label(title) else actionLabels(title,value)
  row.addView(labels,LinearLayout.LayoutParams(0,-2,1f))
  row.addView(Chevron(this,muted),LinearLayout.LayoutParams(dp(10),dp(20)).apply{marginStart=dp(10)})
  row.isClickable=true;row.isFocusable=true;row.contentDescription=listOf(title,value).filter{it.isNotBlank()}.joinToString(", ")
  row.accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button"}}
  row.setOnClickListener{block()}
 }
 // Use the row's actual width after the icon and chevron, including in split screen.
 private fun actionLabels(title:String,value:String):View{
  val name=label(title)
  val detail=label(value,16f,muted)
  return object:LinearLayout(this){
   init{
    gravity=Gravity.CENTER_VERTICAL
    importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    addView(name,LayoutParams(-2,-2))
    addView(Space(context),LayoutParams(0,0,1f))
    addView(detail,LayoutParams(-2,-2))
   }
   override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
    val required=name.paint.measureText(title)+detail.paint.measureText(value)+dp(9)
    orientation=if(MeasureSpec.getMode(widthMeasureSpec)!=MeasureSpec.UNSPECIFIED &&
      required>MeasureSpec.getSize(widthMeasureSpec))VERTICAL else HORIZONTAL
    super.onMeasure(widthMeasureSpec,heightMeasureSpec)
   }
  }
 }
 private fun toggle(group:LinearLayout,title:String,key:String,default:Boolean){
  val row=row(group);val toggle=IosToggle(this,prefs.getBoolean(key,default))
  row.addView(label(title),LinearLayout.LayoutParams(0,-2,1f));row.addView(toggle,LinearLayout.LayoutParams(dp(57),dp(28)).apply{marginStart=dp(10)})
  row.isClickable=true;row.isFocusable=true;row.contentDescription=title
  row.accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Switch";info.isCheckable=true;info.isChecked=toggle.checked}}
  row.setOnClickListener{
   toggle.setChecked(!toggle.checked)
   prefs.edit().putBoolean(key,toggle.checked).apply()
   if(key=="autocorrect" || key=="suggestions" || key=="spellcheck")updateTypingGuide()
   refreshKeyboard()
   row.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
  }
 }
 private fun sheet(title:String):Pair<Dialog,LinearLayout>{
  val dialog=Dialog(this);dialog.window?.requestFeature(Window.FEATURE_NO_TITLE)
  val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=shape(surface,28);setPadding(0,dp(10),0,dp(26));clipToOutline=true}
  content.addView(View(this).apply{background=shape(if(dark)0xFF5A5A60.toInt()else 0xFFC7C7CC.toInt(),3)},LinearLayout.LayoutParams(dp(36),dp(5)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(19)})
  content.addView(label(title,21f,ink,true).apply{
   gravity=Gravity.CENTER;setPadding(dp(20),0,dp(20),dp(20))
   if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
  })
  val scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;addView(content)}
  dialog.setContentView(scroll);dialog.window?.apply{setBackgroundDrawableResource(android.R.color.transparent);setLayout(-1,-2);setGravity(Gravity.BOTTOM);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)}
  return dialog to content
 }
 private fun sheetButton(group:LinearLayout,title:String,color:Int=ink,block:()->Unit):TextView{
  val item=label(title,18f,color).apply{gravity=Gravity.CENTER;minimumHeight=dp(52);setPadding(dp(20),dp(12),dp(20),dp(12));isClickable=true;isFocusable=true;background=RippleDrawable(ColorStateList.valueOf(0x18000000),null,shape(Color.WHITE,0));setOnClickListener{block()}}
  item.accessibilityDelegate=object:View.AccessibilityDelegate(){
   override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
    super.onInitializeAccessibilityNodeInfo(host,info)
    info.className="android.widget.Button"
   }
  }
  group.addView(item,LinearLayout.LayoutParams(-1,-2))
  return item
 }
 private fun View.singleChoice(chosen:Boolean){
  isSelected=chosen
  isFocusable=true
  accessibilityDelegate=object:View.AccessibilityDelegate(){
   override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
    super.onInitializeAccessibilityNodeInfo(host,info)
    info.className="android.widget.RadioButton"
    info.contentDescription=host.contentDescription
    info.isCheckable=true
    info.isChecked=chosen
   }
  }
 }
 private fun chooseAppearance(){
  val (dialog,content)=sheet("Тема")
  val current=prefs.getString("theme","system")?:"system"
  val lang=prefs.getString("language","ru")?:"ru"
  val systemDark=(resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)==
    android.content.res.Configuration.UI_MODE_NIGHT_YES
  val values=listOf(Triple("system","Системная",systemDark),Triple("light","Светлая",false),Triple("dark","Тёмная",true))
  val compact=resources.configuration.screenWidthDp<330 || resources.configuration.fontScale>1.2f
  val modes=LinearLayout(this).apply{
   orientation=if(compact)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
   isBaselineAligned=false
   setPadding(dp(8),0,dp(8),dp(6))
  }
  content.addView(modes,LinearLayout.LayoutParams(-1,-2))
  for((key,name,night)in values){
   val chosen=key==current
   val option=LinearLayout(this).apply{
    gravity=Gravity.CENTER
    orientation=if(compact)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
    setPadding(dp(2),dp(6),dp(2),dp(6))
    background=RippleDrawable(ColorStateList.valueOf(if(dark)0x22FFFFFF else 0x14000000),null,shape(Color.WHITE,16))
    addView(ThemeSample(this@SetupActivity,night,lang,chosen,blue),
        LinearLayout.LayoutParams(if(compact)dp(94) else -1,dp(if(compact)80 else 94)))
    val text=label(name,15f,if(chosen)blue else ink).apply{
     gravity=if(compact)Gravity.START else Gravity.CENTER
     setPadding(dp(if(compact)10 else 1),dp(7),dp(2),dp(9))
     importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    addView(text,if(compact)LinearLayout.LayoutParams(0,-2,1f)else LinearLayout.LayoutParams(-1,-2))
    addView(ThemeCheck(this@SetupActivity,if(dark)0xFF0A74E7.toInt()else blue,muted,chosen),
        LinearLayout.LayoutParams(dp(24),dp(24)).apply{if(compact)marginEnd=dp(14)})
    contentDescription=name
    singleChoice(chosen)
    setOnClickListener{
     dialog.dismiss()
     if(!chosen){
      prefs.edit().putString("theme",key).apply()
      refreshKeyboard()
      render()
     }
    }
   }
   modes.addView(option,if(compact)LinearLayout.LayoutParams(-1,-2)else LinearLayout.LayoutParams(0,-2,1f))
  }
  sheetButton(content,"Отмена",blue){dialog.dismiss()}
  dialog.show()
  dialog.window?.setLayout(minOf(resources.displayMetrics.widthPixels,dp(600)),-2)
 }
 private fun choices(title:String,labels:List<String>,values:List<String>,key:String,default:String){
  val (dialog,content)=sheet(title)
  val selected=prefs.getString(key,default)
  labels.forEachIndexed{i,name->
   val chosen=selected==values[i]
   val option=sheetButton(content,if(chosen)"$name  ✓"else name,if(chosen)blue else ink){
    dialog.dismiss()
    if(!chosen){prefs.edit().putString(key,values[i]).apply();refreshKeyboard();render()}
   }
   option.contentDescription=name
   option.singleChoice(chosen)
  }
  dialog.show()
  dialog.window?.setLayout(minOf(resources.displayMetrics.widthPixels,dp(600)),-2)
 }
 private fun info(title:String,message:String){
  val (dialog,content)=sheet(title)
  content.addView(label(message,16f,ink).apply{setLineSpacing(dp(5).toFloat(),1f);setPadding(dp(22),dp(4),dp(22),dp(16));setTextIsSelectable(true)})
  sheetButton(content,"Готово",blue){dialog.dismiss()};dialog.show();dialog.window?.setLayout(-1,-2)
 }
 private fun privacyPolicy(){
  val (dialog,content)=sheet("Политика конфиденциальности")
  val policy=assets.open("privacy-ru.txt").bufferedReader(Charsets.UTF_8).use{it.readText()}.trim()
  for((index,part) in policy.split("\n\n").withIndex()){
   val heading=index!=0 && part.length<75
   content.addView(label(part,if(heading)18f else 16f,if(index==0)muted else ink,heading).apply{
    setLineSpacing(dp(4).toFloat(),1f)
    setPadding(dp(22),if(heading)dp(12)else dp(2),dp(22),dp(12))
    if(heading&&Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
    if(!heading)setTextIsSelectable(true)
   })
  }
  sheetButton(content,"Открыть в браузере",blue){
   val page=android.net.Uri.parse("https://omgtka-keyboard-privacy.omg-tkaa.chatgpt.site/")
   try{startActivity(Intent(Intent.ACTION_VIEW,page).addCategory(Intent.CATEGORY_BROWSABLE))}
   catch(_:ActivityNotFoundException){Toast.makeText(this,"Браузер не найден. Полный текст доступен здесь.",Toast.LENGTH_LONG).show()}
  }
  sheetButton(content,"Готово",blue){dialog.dismiss()}
  dialog.show()
  dialog.window?.setLayout(-1,-2)
 }
 private fun correctionLevels(active:T9Level){
  val (dialog,content)=sheet("Режим Т9")
  val descriptions=listOf(
   Triple(T9Level.CAREFUL,"Осторожный","Только самые уверенные исправления. Для другой раскладки появится подсказка."),
   Triple(T9Level.BALANCED,"Обычный","Частые опечатки, пропуски и перестановки букв. Подходит для переписки."),
   Triple(T9Level.ACTIVE,"Активный","Исправляет больше редких слов. Чаще может менять задуманное написание.")
  )
  for((mode,name,description) in descriptions){
   val item=row(content)
   val labels=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
   labels.addView(label(name,17f,ink,true))
   labels.addView(label(description,14f,muted).apply{setPadding(0,dp(4),0,dp(3));setLineSpacing(dp(2).toFloat(),1f)})
   item.addView(labels,LinearLayout.LayoutParams(0,-2,1f))
   item.addView(label(if(mode==active)"✓"else "",21f,blue,true).apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(dp(36),-2))
   item.singleChoice(mode==active)
   item.contentDescription="$name. $description"
   item.setOnClickListener{prefs.edit().putString("t9Level",mode.id).apply();dialog.dismiss();refreshKeyboard();render()}
  }
  sheetButton(content,"Готово",blue){dialog.dismiss()}
  dialog.show();dialog.window?.setLayout(-1,-2)
 }
 fun editPersonalWords(){
  val (dialog,content)=sheet("Личный словарь")
  val existing=prefs.getStringSet("personalWords",emptySet()).orEmpty()
  val forms=prefs.getStringSet(PersonalWords.FORMS,emptySet()).orEmpty()
  val description=label("Вводите по одному слову в строке. Т9 сохранит написание и предложит слово после трёх букв. Чтобы забыть слово, удалите его из списка.\n\nВаш выбор подсказок и повторные отмены Т9 учитываются до закрытия клавиатуры или смены поля.",14f,muted).apply{
   setPadding(dp(20),0,dp(20),dp(12));setLineSpacing(dp(2).toFloat(),1f)
  }
  content.addView(description)
  val input=EditText(this).apply{
   setTextColor(ink);setHintTextColor(muted)
   textSize=17f;background=shape(bg,10)
   setPadding(dp(14),dp(12),dp(14),dp(12))
   minLines=2;maxLines=5;gravity=Gravity.TOP
   inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
   importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
   isSaveEnabled=false
   hint="Имя или новое слово"
   contentDescription="Слова без автозамены"
   setText(PersonalWords.display(existing,forms))
  }
  content.addView(input,LinearLayout.LayoutParams(-1,-2).apply{marginStart=dp(16);marginEnd=dp(16)})
  sheetButton(content,"Сохранить",blue){
   val words=PersonalWords.parse(input.text.toString())
   if(words==null){
    var start=0
    for((index,raw) in input.text.toString().splitToSequence('\n').withIndex()){
     val line=raw.removeSuffix("\r")
     if(line.isNotBlank() && !PersonalWords.allowed(line.trim())){
      input.requestFocus()
      input.setSelection(start,start+line.length)
      input.error="Строка ${index+1}. "+getString(R.string.personal_word_error)
      break
     }
     start+=raw.length+1
    }
   }else{
    prefs.edit().putStringSet("personalWords",words)
      .putStringSet(PersonalWords.FORMS,PersonalWords.spellings(input.text.toString())).apply()
    dialog.dismiss();refreshKeyboard();render()
   }
  }
  sheetButton(content,"Отмена",muted){dialog.dismiss()}
  dialog.show();dialog.window?.setLayout(-1,-2)
 }
 fun editReplacements(){
  val current=runCatching{JSONObject(prefs.getString("replacements","{}")?:"{}")}.getOrDefault(JSONObject())
  val (dialog,content)=sheet("Замена текста")
  content.addView(label("Каждое сокращение пишите с новой строки. Например, спс=Спасибо!",14f,muted).apply{setPadding(dp(20),0,dp(20),dp(12))})
  val input=EditText(this).apply{
   setTextColor(ink);setHintTextColor(muted);textSize=17f;background=shape(bg,10)
   setPadding(dp(14),dp(12),dp(14),dp(12));minLines=4;maxLines=7;gravity=Gravity.TOP
   inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
   importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO;isSaveEnabled=false
   hint="адр=Ваш адрес";contentDescription="Сокращения и замены"
   setText(current.keys().asSequence().joinToString("\n"){it+"="+current.optString(it)})
  }
  content.addView(input,LinearLayout.LayoutParams(-1,-2).apply{marginStart=dp(16);marginEnd=dp(16)})
  sheetButton(content,"Сохранить",blue){
   // Validate every line before replacing the saved map. Values can contain '='.
   val result=JSONObject()
   var start=0
   for((index,raw) in input.text.toString().splitToSequence('\n').withIndex()){
    val line=raw.removeSuffix("\r")
    if(line.isNotBlank()){
     val key=line.substringBefore('=').trim()
     val value=line.substringAfter('=',"")
     val problem=when{
      '=' !in line -> "Разделите сокращение и замену знаком =."
      key.isEmpty() -> "Перед знаком = нужно сокращение."
      value.isBlank() -> "После знака = нужен текст замены."
      result.has(key) -> "Такое сокращение уже есть выше."
      TextUnits.wordBefore(key)!=key -> "Сокращение должно быть одним словом из букв."
      else -> null
     }
     if(problem!=null){
      input.requestFocus()
      input.setSelection(start,start+line.length)
      input.error="Строка ${index+1}. $problem"
      return@sheetButton
     }
     result.put(key,value)
    }
    start+=raw.length+1
   }
   prefs.edit().putString("replacements",result.toString()).apply()
   dialog.dismiss();refreshKeyboard()
  }
  sheetButton(content,"Отмена",muted){dialog.dismiss()};dialog.show();dialog.window?.setLayout(-1,-2)
 }
}

private class Chevron @JvmOverloads constructor(context:Context,val color:Int=0xFF62626B.toInt()):View(context){private val p=Paint(3);private val path=Path();override fun onDraw(c:Canvas){p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=resources.displayMetrics.density*1.8f;p.strokeCap=Paint.Cap.ROUND;path.rewind();path.moveTo(width*.28f,height*.28f);path.lineTo(width*.72f,height*.5f);path.lineTo(width*.28f,height*.72f);c.drawPath(path,p)}}

class IosToggle @JvmOverloads constructor(context:Context,initial:Boolean=false):View(context){
 var checked=initial;private set
 private var position=if(initial)1f else 0f
 private var animator:android.animation.ValueAnimator?=null
 private val p=Paint(3);private val r=RectF()
 private val colors=android.animation.ArgbEvaluator()
 private val inactive=if(ActivityTheme.dark(context))0xFF45454B.toInt()else 0xFFCBCBD1.toInt()
 init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
 fun setChecked(value:Boolean){
  if(checked==value)return
  checked=value
  animator?.cancel()
  val target=if(value)1f else 0f
  if(!android.animation.ValueAnimator.areAnimatorsEnabled()){position=target;invalidate();return}
  animator=android.animation.ValueAnimator.ofFloat(position,target).apply{
   duration=170
   interpolator=android.view.animation.PathInterpolator(.25f,.76f,.27f,1f)
   addUpdateListener{position=it.animatedValue as Float;invalidate()}
   start()
  }
 }
 override fun onDraw(c:Canvas){
  val h=height.toFloat()
  val w=width.toFloat()
  p.color=colors.evaluate(position,inactive,0xFF30C653.toInt()) as Int
  r.set(0f,0f,w,h)
  c.drawRoundRect(r,h/2,h/2,p)
  val edge=h*.08f
  val knob=w*.55f
  val left=edge+(w-knob-2*edge)*position
  r.set(left,edge+h*.035f,left+knob,h-edge+h*.04f)
  p.color=0x27000000
  c.drawRoundRect(r,h/2,h/2,p)
  r.offset(0f,-h*.04f)
  p.color=Color.WHITE
  c.drawRoundRect(r,h/2,h/2,p)
 }
 override fun onDetachedFromWindow(){
  animator?.cancel()
  animator=null
  position=if(checked)1f else 0f
  super.onDetachedFromWindow()
 }
}

private class SettingsGlyph @JvmOverloads constructor(context:Context,val name:String="info",val color:Int=0xFF007AFF.toInt()):View(context){
 private val p=Paint(3)
 init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
 override fun onDraw(canvas:Canvas){
  val save=canvas.save();canvas.scale(width/32f,height/32f);p.color=color;p.style=Paint.Style.FILL;canvas.drawRoundRect(0f,0f,32f,32f,7f,7f,p)
  p.color=Color.WHITE;p.style=Paint.Style.STROKE;p.strokeWidth=1.6f;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND
  when(name){
   "text"->{canvas.drawLine(8f,9f,24f,9f,p);canvas.drawLine(8f,14f,24f,14f,p);canvas.drawLine(8f,19f,20f,19f,p);canvas.drawLine(8f,24f,16f,24f,p)}
   "keyboard"->{canvas.drawRoundRect(6f,9f,26f,23f,2f,2f,p);for(y in 0..1)for(x in 0..3)canvas.drawPoint(10f+x*4,13f+y*4,p);canvas.drawLine(11f,20f,21f,20f,p)}
   "globe"->{canvas.drawCircle(16f,16f,10f,p);canvas.drawOval(11f,6f,21f,26f,p);canvas.drawLine(6f,16f,26f,16f,p);canvas.drawLine(8f,11f,24f,11f,p);canvas.drawLine(8f,21f,24f,21f,p)}
   "theme"->{canvas.drawCircle(16f,16f,10f,p);p.style=Paint.Style.FILL;canvas.drawArc(6f,6f,26f,26f,90f,180f,true,p)}
   "lock"->{canvas.drawRoundRect(8f,14f,24f,26f,2f,2f,p);canvas.drawArc(11f,5f,21f,21f,180f,180f,false,p);canvas.drawLine(11f,10f,11f,14f,p);canvas.drawLine(21f,10f,21f,14f,p);canvas.drawPoint(16f,19f,p)}
   "emoji"->{canvas.drawCircle(16f,16f,10f,p);canvas.drawPoint(12f,13f,p);canvas.drawPoint(20f,13f,p);canvas.drawArc(11f,13f,21f,22f,15f,150f,false,p)}
   "recent"->{canvas.drawCircle(16f,16f,10f,p);canvas.drawLine(16f,10f,16f,16f,p);canvas.drawLine(16f,16f,21f,19f,p)}
   "hand"->{canvas.drawRoundRect(10f,13f,23f,27f,5f,5f,p);canvas.drawLine(12f,17f,12f,7f,p);canvas.drawLine(16f,16f,16f,5f,p);canvas.drawLine(20f,17f,20f,8f,p);canvas.drawLine(23f,18f,25f,12f,p);canvas.drawLine(11f,20f,6f,15f,p)}
   else->{canvas.drawCircle(16f,16f,10f,p);canvas.drawPoint(16f,11f,p);canvas.drawLine(16f,15f,16f,22f,p)}
  };canvas.restoreToCount(save)
 }
}

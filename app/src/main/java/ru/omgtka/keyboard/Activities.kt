package ru.omgtka.keyboard

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*

object ActivityTheme {
 fun dark(c:android.content.Context):Boolean=when(c.getSharedPreferences("keyboard",0).getString("theme","system")){"light"->false;"dark"->true;else->c.resources.configuration.uiMode and 48==32}
 fun apply(a:Activity){a.setTheme(if(dark(a))android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)}
}

/** Both places to try the keyboard must describe the switches currently in effect. */
internal class TypingGuide(prefs:SharedPreferences) {
 private val automatic=prefs.getBoolean("autocorrect",true)
 private val spelling=prefs.getBoolean("spellcheck",true)
 private val predictions=prefs.getBoolean("suggestions",true)
 private val english=prefs.getString("language","ru")=="en"
 private val typo=if(english)"Thsi" else "Превет"
 private val corrected=if(english)"This" else "Привет"
 private val prefix=if(english)"hel" else "при"
 val hint=when{
  automatic -> "Наберите «$typo» и нажмите пробел"
  spelling -> "Наберите «$typo» и выберите «$corrected»"
  predictions -> "Наберите «$prefix» и выберите слово"
  else -> "Напишите что-нибудь…"
 }
 val settings=when{
  automatic -> "Т9 исправляет опечатки по пробелу. Чтобы отменить замену, нажмите ⌫."
  spelling -> "Автозамена выключена. Нажмите на исправление над клавишами, чтобы применить его."
  predictions -> "Автозамена выключена. Нажмите на подсказку над клавишами, чтобы дополнить слово."
  else -> "Автозамена, подсказки и проверка орфографии выключены."
 } + if(spelling || automatic && predictions)" Удерживайте свой вариант слева, чтобы добавить его в словарь." else ""
 val example=when{
  automatic -> "Введите «$typo» и нажмите пробел. Чтобы вернуть исходное слово, нажмите ⌫."
  spelling || predictions -> "$hint над клавишами."
  else -> "Введите любой текст. Т9 выключен."
 }
}

class TestActivity:Activity(){
 private val prefs by lazy{getSharedPreferences("keyboard",MODE_PRIVATE)}
 private lateinit var typingHelp:TextView
 private val guideChange=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
  if(key=="language" || key=="autocorrect" || key=="suggestions" || key=="spellcheck")
   typingHelp.text=TypingGuide(prefs).example
 }
 override fun onResume(){
  super.onResume()
  typingHelp.text=TypingGuide(prefs).example
  prefs.registerOnSharedPreferenceChangeListener(guideChange)
 }
 override fun onPause(){
  prefs.unregisterOnSharedPreferenceChangeListener(guideChange)
  super.onPause()
 }
 override fun onCreate(state:Bundle?){
  ActivityTheme.apply(this)
  super.onCreate(state)
  val dark=ActivityTheme.dark(this)
  val ink=if(dark)Color.WHITE else 0xFF151518.toInt()
  val bg=if(dark)Color.BLACK else 0xFFF2F2F7.toInt()
  val surface=if(dark)0xFF1C1C1E.toInt()else Color.WHITE
  val muted=if(dark)0xFFA8A8B1.toInt()else 0xFF63636C.toInt()
  val blue=if(dark)0xFF409CFF.toInt()else 0xFF0064D4.toInt()
  fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
  fun label(value:String,size:Float,color:Int)=TextView(this).apply{
   text=value;textSize=size;setTextColor(color);includeFontPadding=false
  }
  window.statusBarColor=bg;window.navigationBarColor=bg
  window.decorView.systemUiVisibility=if(dark)0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  val scroll=ScrollView(this).apply{
   setBackgroundColor(bg);fitsSystemWindows=true
   importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
   isVerticalScrollBarEnabled=false
  }
  val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(8),dp(16),dp(26))}
  scroll.addView(col);setContentView(scroll)
  val navigation=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
  val back=label("‹  Клавиатура",17f,blue).apply{
   minHeight=dp(48);gravity=Gravity.CENTER_VERTICAL;isFocusable=true
   contentDescription="Вернуться к настройкам"
   setOnClickListener{finish()}
  }
  navigation.addView(back,LinearLayout.LayoutParams(0,-2,1f))
  val clear=label("Очистить",16f,blue).apply{
   gravity=Gravity.CENTER;isFocusable=true;minHeight=dp(48)
   setPadding(dp(10),0,dp(4),0)
   setOnClickListener{for(field in 100..104)findViewById<EditText>(field)?.text?.clear()}
  }
  navigation.addView(clear);col.addView(navigation)
  col.addView(label("Пробный набор",31f,ink).apply{
   typeface=Typeface.DEFAULT_BOLD;letterSpacing=-.034f;setPadding(dp(2),dp(5),dp(2),dp(14))
   if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
  })
  fun caption(message:String)=label(message,14f,muted).apply{
   setLineSpacing(dp(2).toFloat(),1f);setPadding(dp(12),dp(9),dp(12),dp(18))
  }.also{col.addView(it)}
  fun editor(idValue:Int,title:String,type:Int,action:Int)=EditText(this).apply{
   id=idValue;hint=title;inputType=type;imeOptions=action
   textSize=if(idValue==100)21f else 17f
   setTextColor(ink);setHintTextColor(muted)
   setPadding(dp(15),dp(15),dp(15),dp(15))
   background=null
   minHeight=dp(52);isSaveEnabled=false
   if(idValue==100){minLines=3;gravity=Gravity.TOP}
   if(idValue<104)nextFocusForwardId=idValue+1
   importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
   customInsertionActionModeCallback=object:ActionMode.Callback{
    override fun onCreateActionMode(mode:ActionMode,menu:Menu)=false
    override fun onPrepareActionMode(mode:ActionMode,menu:Menu)=false
    override fun onActionItemClicked(mode:ActionMode,item:MenuItem)=false
    override fun onDestroyActionMode(mode:ActionMode){}
   }
   setOnFocusChangeListener{_,focused->if(focused)getSystemService(android.view.autofill.AutofillManager::class.java)?.cancel()}
   setOnEditorActionListener{_,a,_->
    if(a==EditorInfo.IME_ACTION_SEARCH){Toast.makeText(this@TestActivity,"Поиск работает. Текст остался на устройстве.",Toast.LENGTH_SHORT).show();true}
    else false
   }
  }
  fun card()=LinearLayout(this).apply{
   orientation=LinearLayout.VERTICAL
   background=GradientDrawable().apply{setColor(surface);cornerRadius=dp(15).toFloat()}
   col.addView(this,LinearLayout.LayoutParams(-1,-2))
  }
  val normal=InputType.TYPE_CLASS_TEXT
  val note=editor(100,"Напишите что-нибудь…",normal or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,EditorInfo.IME_ACTION_NONE)
  card().addView(note,LinearLayout.LayoutParams(-1,-2))
  typingHelp=caption(TypingGuide(prefs).example)
  col.addView(label("ДРУГИЕ ПОЛЯ",12f,muted).apply{letterSpacing=.04f;setPadding(dp(12),dp(4),0,dp(8))})
  val fields=card()
  listOf(
   Triple("Поиск",normal,EditorInfo.IME_ACTION_SEARCH),
   Triple("Электронная почта",normal or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,EditorInfo.IME_ACTION_NEXT),
   Triple("Число",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,EditorInfo.IME_ACTION_NEXT),
   Triple("Пароль для теста",normal or InputType.TYPE_TEXT_VARIATION_PASSWORD,EditorInfo.IME_ACTION_DONE)
  ).forEachIndexed{i,(title,type,action)->
   if(i>0)fields.addView(View(this).apply{setBackgroundColor(if(dark)0xFF38383A.toInt()else 0xFFE2E2E7.toInt())},LinearLayout.LayoutParams(-1,maxOf(1,dp(1)/2)).apply{marginStart=dp(15)})
   fields.addView(editor(101+i,title,type,action),LinearLayout.LayoutParams(-1,-2))
  }
  caption("Пробный текст не сохраняется. Используйте вымышленные адреса и пароли.")
  note.requestFocus()
 }
}
/** Requests only the permission. A different editor may be active when Android returns. */
class VoiceActivity:Activity() {
 private lateinit var message:TextView
 override fun onCreate(state:Bundle?){
  ActivityTheme.apply(this)
  super.onCreate(state)
  val dark=ActivityTheme.dark(this)
  val d=resources.displayMetrics.density
  val pad=(24*d).toInt()
  val ink=if(dark)Color.WHITE else Color.rgb(21,21,24)
  val frame=LinearLayout(this).apply{
   orientation=LinearLayout.VERTICAL
   gravity=Gravity.CENTER_VERTICAL
   fitsSystemWindows=true
   setPadding(pad,pad,pad,pad)
   setBackgroundColor(if(dark)Color.BLACK else Color.rgb(242,242,247))
  }
  frame.addView(TextView(this).apply{text="Голосовой ввод";textSize=27f;setTextColor(ink);typeface=Typeface.DEFAULT_BOLD})
  message=TextView(this).apply{
   setText(R.string.voice_privacy)
   setPadding(0,pad,0,pad);textSize=17f;setTextColor(ink)
  }
  frame.addView(message)
  frame.addView(Button(this).apply{
   text="Вернуться к набору";isAllCaps=false;setOnClickListener{finish()}
  })
  setContentView(frame)
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)finish()
  else if(state==null)requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),1)
 }
 override fun onRequestPermissionsResult(code:Int,p:Array<out String>,g:IntArray){
  super.onRequestPermissionsResult(code,p,g)
  if(code!=1)return
  if(g.firstOrNull()==PackageManager.PERMISSION_GRANTED){
   Toast.makeText(this,"Для диктовки нажмите микрофон в нужном поле",Toast.LENGTH_LONG).show()
   finish()
  }else{
   message.text="Микрофон выключен. Обычный набор доступен. Для диктовки разрешите доступ к микрофону в настройках приложения."
  }
 }
}

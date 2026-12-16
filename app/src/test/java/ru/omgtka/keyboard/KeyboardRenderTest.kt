package ru.omgtka.keyboard

import android.graphics.*
import android.view.View
import android.widget.LinearLayout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardRenderTest {
 @Test fun renderNativeKeyboard(){
  val ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();val ime=ctl.get();ime.input=android.view.inputmethod.BaseInputConnection(View(ime),true);ime.onCreateInputView();ime.lexicon=LexiconCache.get(ime)
  val output=File(System.getProperty("keyboard.previewDir")!!);output.mkdirs()
  for((name,lang,dark)in listOf(Triple("01-russian-light","ru",false),Triple("02-english-light","en",false),Triple("03-russian-dark","ru",true))){ime.prefs.edit().putString("theme",if(dark)"dark"else "light").commit();ime.lang=lang;ime.panel.showKeys();val view=ime.panel;view.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.AT_MOST));view.layout(0,0,390,view.measuredHeight);val bitmap=Bitmap.createBitmap(390,view.measuredHeight,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap));File(output,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};org.junit.Assert.assertTrue(bitmap.getPixel(195,20)!=0)}
  ime.prefs.edit().putString("theme","light").commit();ime.panel.showEmoji();val view=ime.panel;view.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.AT_MOST));view.layout(0,0,390,view.measuredHeight);val bitmap=Bitmap.createBitmap(390,view.measuredHeight,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap));File(output,"04-emoji.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
  ctl.destroy()
 }
 private fun render(name:String,view:View,width:Int,height:Int?=null){
  view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
    View.MeasureSpec.makeMeasureSpec(height?:1200,if(height==null)View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY))
  view.layout(0,0,width,view.measuredHeight)
  val bitmap=Bitmap.createBitmap(width,view.measuredHeight,Bitmap.Config.ARGB_8888)
  view.draw(Canvas(bitmap))
  if(name.startsWith("t9-")||name.startsWith("narrow-")||name.startsWith("predict-")||name.startsWith("undo-")){
   val row=(view as LinearLayout).getChildAt(0) as LinearLayout
   for(i in 0 until row.childCount step 2){
    val b=row.getChildAt(i) as android.widget.TextView
    val isDark=name.endsWith("dark")
    val pixels=(b.left+8 until b.right-8).sumOf{x->(7 until 35).count{y->
     val pixel=bitmap.getPixel(x,y)
     if(isDark)Color.red(pixel)>155 || Color.blue(pixel)>175 else Color.green(pixel)<150
    }}
    org.junit.Assert.assertTrue("$name button $i missing visible text ($pixels)",pixels>18)
   }
  }
  val folder=File(System.getProperty("keyboard.previewDir")!!).apply{mkdirs()}
  File(folder,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
  bitmap.recycle()
 }
 @Test fun renderT9BeforeAndAfterInBothThemes(){
  val ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create()
  val ime=ctl.get();ime.input=android.view.inputmethod.BaseInputConnection(View(ime),true)
  ime.onCreateInputView();ime.lexicon=LexiconCache.get(ime)
  for(theme in listOf("light","dark")){
   ime.prefs.edit().putString("theme",theme).commit()
   ime.lang="ru";ime.shift=0;ime.panel.showKeys()
   val word="Пожалуста";val automatic=ime.lexicon!!.correction(word,"ru")!!
   ime.panel.setCandidates(listOf(word,automatic),misspelled=true,automatic=automatic,canSave=true)
   render("t9-$theme",ime.panel,390)
   val row=ime.panel.getChildAt(0) as LinearLayout
   org.junit.Assert.assertEquals(5,row.childCount)
   org.junit.Assert.assertEquals("Заменить по пробелу",row.getChildAt(2).stateDescription)
   ime.panel.setCandidates(listOf("Пожалуста","напишите","скажите"),original=false,undoFirst=true)
   render("undo-$theme",ime.panel,390)
   ime.panel.setCandidates(listOf("здравствуте","здравствуйте"),misspelled=true,automatic="здравствуйте",canSave=true)
   render("narrow-$theme",ime.panel,320)
   ime.panel.setCandidates(listOf("при","привет","прийти"))
   render("predict-$theme",ime.panel,390)
   ime.panel.keys.pressed=ime.panel.keys.hits.first{it.key.value=="п"};ime.panel.keys.invalidate()
   render("tap-$theme",ime.panel,390)
   ime.panel.keys.pressed=null
   ime.panel.showEmoji()
   render("emojis-$theme",ime.panel,390)
   val box=ime.panel.getChildAt(0) as LinearLayout
   val header=box.getChildAt(0) as LinearLayout
   header.getChildAt(1).performClick()
   val search=box.getChildAt(box.childCount-1) as KeysView
   "сердце".forEach{search.emit(it.toString())}
   render("search-$theme",ime.panel,390)
  }
  ctl.destroy()
 }
 @Test fun renderSetupAndTestFieldActive(){
  val app=RuntimeEnvironment.getApplication()
  val old=android.provider.Settings.Secure.getString(app.contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
  try {
   android.provider.Settings.Secure.putString(app.contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD,app.packageName+"/.KeyboardService")
   for(theme in listOf("light","dark")){
    app.getSharedPreferences("keyboard",0).edit().putString("theme",theme).commit()
    val ctl=Robolectric.buildActivity(SetupActivity::class.java).setup()
    render("settings-active-$theme",ctl.get().window.decorView,390,844)
    render("settings-small-$theme",ctl.get().window.decorView,320,720)
     org.junit.Assert.assertTrue(ctl.get().box.width<=320)
    ctl.pause().stop().destroy()
    val editor=Robolectric.buildActivity(TestActivity::class.java).setup()
    render("editor-$theme",editor.get().window.decorView,390,844)
    editor.pause().stop().destroy()
   }
  }finally{android.provider.Settings.Secure.putString(app.contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD,old)}
 }
 @Test fun renderContextualLayouts(){
  val ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();val ime=ctl.get();ime.onCreateInputView();ime.prefs.edit().putString("theme","light").commit()
  for((name,layout)in listOf("06-number" to InputLayout(InputKind.NUMBER,true,true,","),"07-phone" to InputLayout(InputKind.PHONE),"08-date" to InputLayout(InputKind.DATE))){ime.inputLayout=layout;ime.panel.showKeys();val view=ime.panel;view.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.AT_MOST));view.layout(0,0,390,view.measuredHeight);val bitmap=Bitmap.createBitmap(390,view.measuredHeight,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap));val folder=File(System.getProperty("keyboard.previewDir")!!);folder.mkdirs();File(folder,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}
  ctl.destroy()
 }
 @Test fun renderSetup(){for(theme in listOf("light","dark")){RuntimeEnvironment.getApplication().getSharedPreferences("keyboard",0).edit().putString("theme",theme).commit();val ctl=Robolectric.buildActivity(SetupActivity::class.java).setup();val view=ctl.get().window.decorView;view.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(844,View.MeasureSpec.EXACTLY));view.layout(0,0,390,844);val bitmap=Bitmap.createBitmap(390,844,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap));val folder=File(System.getProperty("keyboard.previewDir")!!);folder.mkdirs();File(folder,"05-setup-$theme.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};ctl.pause().stop().destroy()}}
}

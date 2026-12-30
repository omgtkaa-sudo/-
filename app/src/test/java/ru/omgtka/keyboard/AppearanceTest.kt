package ru.omgtka.keyboard

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog
import java.io.File
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppearanceTest {
 private fun tree(v:View):List<View> = listOf(v)+if(v is ViewGroup)
    (0 until v.childCount).flatMap{tree(v.getChildAt(it))} else emptyList()

 private fun draw(v:View,w:Int,name:String):Bitmap{
  v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
    View.MeasureSpec.makeMeasureSpec(1400,View.MeasureSpec.AT_MOST))
  v.layout(0,0,w,v.measuredHeight)
  val bitmap=Bitmap.createBitmap(w,v.measuredHeight,Bitmap.Config.ARGB_8888)
  v.draw(Canvas(bitmap))
  val folder=File(System.getProperty("keyboard.previewDir")!!).apply{mkdirs()}
  File(folder,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
  return bitmap
 }

 private fun openTheme(root:View):Dialog{
  tree(root).first{it.contentDescription?.startsWith("Тема,")==true}.performClick()
  return checkNotNull(ShadowDialog.getLatestDialog())
 }
 private fun themes(width:Int){
  val prefs=RuntimeEnvironment.getApplication().getSharedPreferences("keyboard",0)
  prefs.edit().clear().putString("theme","system").putString("language","ru").commit()
  val ctl=Robolectric.buildActivity(SetupActivity::class.java).setup()
  val activity=ctl.get()
  try{
   for((current,choice,key)in listOf(Triple("Системная","Тёмная","dark"),
                                     Triple("Тёмная","Светлая","light"),
                                     Triple("Светлая","Системная","system"))){
    val dialog=openTheme(activity.box)
    val root=dialog.window!!.decorView
    val content=root.findViewById<View>(android.R.id.content)
    draw(content,width,"theme-$width-"+prefs.getString("theme","")).recycle()
    val choices=tree(root).filter{it.contentDescription in setOf("Системная","Светлая","Тёмная")}
    assertEquals(3,choices.size)
    val samples=tree(root).filterIsInstance<ThemeSample>()
    assertEquals(3,samples.size)
    assertTrue(samples.all{it.width>60 && it.height>60})
    for(row in choices){
     val info=row.createAccessibilityNodeInfo()
     assertEquals("android.widget.RadioButton",info.className.toString())
     assertTrue(info.isCheckable)
     assertEquals(row.contentDescription==current,info.isChecked)
     assertTrue(row.height>=48)
     assertTrue(row.width>=72)
    }
    choices.single{it.contentDescription==choice}.performClick()
    assertFalse(dialog.isShowing)
    assertEquals(key,prefs.getString("theme",""))
    assertEquals("ru",prefs.getString("language",""))
   }
   val dialog=openTheme(activity.box)
   tree(dialog.window!!.decorView).filterIsInstance<TextView>().single{it.text=="Отмена"}.performClick()
   assertFalse(dialog.isShowing)
   assertEquals("system",prefs.getString("theme",""))
  }finally{ctl.pause().stop().destroy()}
 }
 @Test fun activeThemePreviewFollowsTheChoice()=themes(390)
 @Test @Config(qualifiers="w320dp-h720dp-mdpi")
 fun compactAppearancePickerUsesTheFullWidth()=themes(320)

 @Test fun largeTextAndCompactKeyboardStillShowTheActions(){
  val app=RuntimeEnvironment.getApplication()
  val initial=app.resources.configuration.fontScale
  val ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create()
  val ime=ctl.get()
  try{
   RuntimeEnvironment.setFontScale(1.35f)
   ime.input=android.view.inputmethod.BaseInputConnection(View(ime),true)
   ime.onCreateInputView()
   ime.prefs.edit().putString("theme","dark").commit()
   ime.panel.showKeys()
   ime.panel.setCandidates(listOf("Пожалуста","Пожалуйста"),misspelled=true,
       automatic="Пожалуйста",canSave=true)
   draw(ime.panel,320,"large-font-t9").recycle()
   val row=ime.panel.getChildAt(0) as LinearLayout
   val buttons=tree(row).filterIsInstance<TextView>()
   assertEquals(listOf("Пожалуста","Пожалуйста","Добавить в словарь"),buttons.map{it.contentDescription})
   assertTrue(buttons.all{it.isClickable && it.width>=100 && it.layout.lineCount==1 && it.layout.height<=it.height})
   for(button in buttons)assertEquals("Clipped label ${button.text} at ${button.textSize}px",0,button.layout.getEllipsisCount(0))
   val sizes=buttons.map{it.textSize}
   ime.panel.setCandidates(listOf("п","при","пришли"))
   draw(ime.panel,320,"large-font-short").recycle()
   assertTrue(buttons.first().textSize>sizes.first())
   ime.panel.setCandidates(listOf("Пожалуста","Пожалуйста"),misspelled=true,
       automatic="Пожалуйста",canSave=true)
   draw(ime.panel,320,"large-font-repeat").recycle()
   for((i,button) in buttons.withIndex()){
    assertEquals("Dependent on previous label",sizes[i],button.textSize,.05f)
    assertEquals("Clipped on second render",0,button.layout.getEllipsisCount(0))
   }
   ime.panel.showEmoji()
   draw(ime.panel,320,"large-font-emoji").recycle()
   val grid=tree(ime.panel).filterIsInstance<GridView>().single()
   assertTrue("Emoji grid must be visible from frame one",grid.childCount>=28)
   val searchHint=tree(ime.panel).filterIsInstance<TextView>().single{it.text=="Поиск эмодзи"}
   assertEquals(0,searchHint.layout.getEllipsisCount(0))
   assertTrue(grid.numColumns in 7..8)
   assertTrue(grid.columnWidth>=37)
   assertTrue(tree(ime.panel).filterIsInstance<EmojiCategoryView>().count{it.isSelected}==1)
   tree(ime.panel).first{it.contentDescription=="Поиск эмодзи"}.performClick()
   val search=tree(ime.panel).filterIsInstance<KeysView>().single()
   "кот".forEach{search.emit(it.toString())}
   draw(ime.panel,320,"large-font-search").recycle()
   assertEquals("",ime.input.editable.toString())
   assertEquals("🐱",grid.adapter.getItem(0).let{(it as EmojiItem).emoji})
  }finally{RuntimeEnvironment.setFontScale(initial);ctl.destroy()}
 }

 @Test fun textContrastIsPreservedAcrossThePalette(){
  fun luminance(value:Int):Double{
   fun part(x:Int):Double{
    val c=x/255.0
    return if(c<=.04045)c/12.92 else ((c+.055)/1.055).pow(2.4)
   }
   return .2126*part(Color.red(value))+.7152*part(Color.green(value))+.0722*part(Color.blue(value))
  }
  fun readable(ink:Int,bg:Int){
   val a=luminance(ink)
   val b=luminance(bg)
   val ratio=(maxOf(a,b)+.05)/(minOf(a,b)+.05)
   assertTrue("contrast $ratio between "+ink.toUInt().toString(16)+" and "+bg.toUInt().toString(16),ratio>=4.5)
  }
  for(p in listOf(KeyboardAppearance.dark,KeyboardAppearance.light)){
   for(bg in listOf(p.key,p.pressed,p.modifier,p.top,p.bottom))readable(p.ink,bg)
   readable(Color.WHITE,p.action)
   readable(p.secondary,p.top)
   readable(p.link,p.top)
   readable(p.tintedText,p.recommendation)
   readable(p.tintedText,p.undo)
  }
 }
}

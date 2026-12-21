package ru.omgtka.keyboard

import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsUiTest {
 private lateinit var activity:SetupActivity
 private lateinit var controller:org.robolectric.android.controller.ActivityController<SetupActivity>
 @Before fun setup(){RuntimeEnvironment.getApplication().getSharedPreferences("keyboard",0).edit().clear().commit();controller=Robolectric.buildActivity(SetupActivity::class.java).setup();activity=controller.get()}
 @After fun close(){controller.pause().stop().destroy()}
 private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{descendants(view.getChildAt(it))}else emptyList()
 @Test fun allExistingInputSwitchesRemainAccessibleAndPersist(){
  val switches=mapOf("Полупрозрачный фон" to ("glass" to true),"Тактильный отклик" to ("haptic" to true),"Звук нажатий" to ("sound" to false),"Просмотр символа" to ("popup" to true),"Подсказки слов" to ("suggestions" to true),"Проверка орфографии" to ("spellcheck" to true),"Коды и автозаполнение" to ("inline_autofill" to true),"Исправлять раскладку" to ("layoutCorrection" to true),"Автозамена" to ("autocorrect" to true),"Автопрописные" to ("caps" to true),"Быстрая точка" to ("period" to true),"Умные пробелы" to ("smartSpacing" to true))
  for((label,setting)in switches){val row=descendants(activity.box).first{it.contentDescription==label};val info=row.createAccessibilityNodeInfo();assertTrue(label,info.isCheckable);assertEquals(label,setting.second,info.isChecked);row.performClick();assertEquals(label,!setting.second,activity.prefs.getBoolean(setting.first,setting.second))}
 }
 @Test fun trialFieldDoesNotStartKeyboardOrPersistUserInput(){
  val field=descendants(activity.box).filterIsInstance<EditText>().single()
  assertEquals("Попробовать Т9",field.contentDescription)
  assertFalse(field.isSaveEnabled)
  assertFalse(field.hasFocus())
  assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO,field.importantForAutofill)
  field.setText("test");activity.render()
  assertEquals("",descendants(activity.box).filterIsInstance<EditText>().single().text.toString())
 }
 @Test fun personalDictionaryCanAddRemoveAndRejectMultipleWords(){
  fun edit(words:String){
   activity.editPersonalWords()
   val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
   val views=descendants(dialog.window!!.decorView)
   val input=views.filterIsInstance<EditText>().single()
   assertTrue(input.inputType and android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS!=0)
   input.setText(words)
   views.filterIsInstance<TextView>().first{it.text=="Сохранить"}.performClick()
   if(dialog.isShowing)dialog.dismiss()
  }
  edit("Данил\nThsi\nthsi")
  assertEquals(setOf("данил","thsi"),activity.prefs.getStringSet("personalWords",null))
  edit("two words")
  assertEquals(2,activity.prefs.getStringSet("personalWords",null)!!.size)
  edit("")
  assertTrue(activity.prefs.getStringSet("personalWords",null)!!.isEmpty())
 }
 @Test fun changingCorrectionLevelLeavesOtherSettingsAlone(){
  val row=descendants(activity.box).first{it.contentDescription=="Режим Т9, Обычный"}
  row.performClick()
  val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
  descendants(dialog.window!!.decorView).first{it.contentDescription?.startsWith("Активный.")==true}.performClick()
  assertEquals("active",activity.prefs.getString("t9Level",""))
  assertTrue(activity.prefs.getBoolean("autocorrect",true))
  assertTrue(descendants(activity.box).any{it.contentDescription=="Режим Т9, Активный"})
 }
 @Test fun emojiIdentityNormalizesPresentationSelectorsAndKeepsSkinTone(){assertEquals("2764",EmojiArtwork.key("❤️"));assertEquals("1f44d-1f3fd",EmojiArtwork.key("👍🏽"));assertEquals("1f468-200d-1f469-200d-1f467-200d-1f466",EmojiArtwork.key("👨‍👩‍👧‍👦"))}
 @Test fun fullAssetIndexHasImagesAndCommonSkinToneVariants(){
  val keys=EmojiArtwork.available(activity);assertEquals(3145,keys.size)
  for(value in listOf("😀","❤️","👍🏽","👋🏿","🐱","🍎")){val bitmap=EmojiArtwork.bitmap(activity,value);assertNotNull(value,bitmap);assertEquals(96,bitmap!!.width)}
  assertNull(EmojiArtwork.bitmap(activity,"not-an-emoji"))
 }
 @Test fun onlyExpectedArtworkAndPolicyArePackaged(){
  fun readable(path:String)=try{activity.assets.open(path).use{it.read()!=-1}}catch(_:java.io.FileNotFoundException){false}
  assertTrue(BuildConfig.STORE_EDITION)
  run {
   assertEquals("ru.omgtka.keyboard.rustore",BuildConfig.APPLICATION_ID)
   assertTrue(readable("fluent-index.json"))
   assertTrue(readable("privacy-ru.txt"))
   assertEquals(3145,activity.assets.list("fluent")!!.size)
   assertTrue(activity.assets.list("apple").orEmpty().isEmpty())
   assertFalse(readable("apple-index.json"))
   assertFalse(readable("licenses/apple-emoji.txt"))
   assertTrue(readable("licenses/fluent-emoji.txt"))
   assertEquals("0031-20e3",EmojiArtwork.key("1️⃣"))
   assertNotNull(EmojiArtwork.bitmap(activity,"1️⃣"))
   assertNotNull(EmojiArtwork.bitmap(activity,"©️"))
   assertTrue(descendants(activity.box).any{it.contentDescription=="Оформление, Fluent 3D"})
  }
 }
 @Test fun privacyIsReadableOfflineAndDoesNotLaunchBrowserOnOpen(){
  descendants(activity.box).first{it.contentDescription=="Конфиденциальность"}.performClick()
  val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()!!
  val content=descendants(dialog.window!!.decorView).filterIsInstance<TextView>().joinToString(" "){it.text}
  assertTrue(content.contains("микрофон",true))
  for(fragment in listOf("Конфиденциальности","omg.tka@yandex.ru","Очистить данные","не читает SMS","Открыть в браузере","48 недавних"))assertTrue(fragment,content.contains(fragment,true))
  assertNull(Shadows.shadowOf(activity).nextStartedActivity)
  dialog.dismiss()
 }
 @Test fun nativeEmojiCellKeepsUnicodeSeparateFromArtwork(){val cell=EmojiCell(activity,android.graphics.Typeface.DEFAULT);cell.bind("👍🏽","Большой палец, средний оттенок");assertEquals("👍🏽",cell.emoji);assertEquals("Большой палец, средний оттенок",cell.contentDescription)}
 @Test fun emojiAdapterTapCommitsUnicodeAndRecordsRecent(){
  val ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();val ime=ctl.get();ime.input=android.view.inputmethod.BaseInputConnection(View(ime),true);ime.onCreateInputView();ime.panel.showEmoji()
  val grid=descendants(ime.panel).filterIsInstance<GridView>().first();val cell=grid.adapter.getView(0,null,grid)as EmojiCell
  assertFalse("Grid item focus must remain with GridView",cell.isFocusable)
  grid.performItemClick(cell,0,grid.adapter.getItemId(0));assertEquals(cell.emoji,ime.input.editable.toString());assertTrue(ime.prefs.getString("recent","")!!.startsWith(cell.emoji));ctl.destroy()
 }
}

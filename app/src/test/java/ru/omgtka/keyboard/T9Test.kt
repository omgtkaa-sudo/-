package ru.omgtka.keyboard

import android.text.Selection
import android.view.View
import android.view.inputmethod.BaseInputConnection
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class T9Test {
 private lateinit var ctl:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
 private lateinit var ime:KeyboardUnitTest.FakeIme
 private val text get()=ime.input.editable!!
 @Before fun setup(){ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();ime=ctl.get();ime.prefs.edit().clear().commit();ime.input=BaseInputConnection(View(ime),true);ime.onStartInput(ime.editor,false);ime.onCreateInputView();ime.lang="en";ime.shift=0;ime.lexicon=LexiconCache.get(ime)}
 @After fun close(){ctl.destroy()}
 private fun sync(){ime.selectedStart=Selection.getSelectionStart(text);ime.selectedEnd=Selection.getSelectionEnd(text)}
 private fun set(value:String,cursor:Int=value.length){text.replace(0,text.length,value);Selection.setSelection(text,cursor);sync()}
 private fun key(value:String){sync();ime.key(value);sync()}
 @Test fun sentenceCapitalTyposCorrectWithoutLosingCase(){for((lang,raw,expected)in listOf(Triple("en","Thsi","This "),Triple("ru","Првиет","Привет "))){ime.lang=lang;set(raw);key("space");assertEquals(expected,text.toString());key("delete");assertEquals(raw,text.toString())}}
 @Test fun punctuationCorrectsWithoutAddingSpacesAndDeleteUndoes(){
  for(mark in listOf(".",",","!","?",";",":")){
   // Each punctuation mark starts in a fresh editor. The previous case ended with an undo.
   set("test thsi")
   ime.onStartInput(ime.editor,false)
   ime.lang="en"
   key(mark);assertEquals("test this$mark",text.toString())
   key("delete");assertEquals("test thsi",text.toString())
   val other=if(mark==".")"," else "."
   key(other);assertEquals("test thsi$other",text.toString())
  }
 }
 @Test fun t9CanBeDisabledWhileSpellingRemainsEnabled(){ime.prefs.edit().putBoolean("autocorrect",false).putBoolean("spellcheck",true).commit();for(boundary in listOf("space","!")){set("thsi");key(boundary);assertEquals(if(boundary=="space")"thsi "else "thsi!",text.toString())};assertTrue(ime.prefs.getBoolean("spellcheck",false))}
 @Test fun namesDomainsAndHandlesRemainLiteralAtPunctuation(){for(value in listOf("Danil","API","GitHub","@thsi","site.thsi","https://thsi")){set(value);key(".");assertEquals("$value.",text.toString())}}
 @Test fun selectedTextIsReplacedWithoutCorrectingPreviousWord(){set("thsi word");Selection.setSelection(text,5,9);key("!");assertEquals("thsi !",text.toString())}
 @Test fun middleOfWordDoesNotRewriteSuffix(){set("thsix",4);key("!");assertEquals("thsi!x",text.toString())}
 @Test fun manualMultiwordReplacementKeepsBoundaryAndUndo(){ime.prefs.edit().putString("replacements","{\"brb\":\"be right back\"}").commit();set("brb");key("!");assertEquals("be right back!",text.toString());key("delete");assertEquals("brb",text.toString())}
 @Test fun protectedEditorDoesNotApplyAutomaticOrManualCorrections(){ime.prose=false;ime.privateField=true;set("thsi");key("!");assertEquals("thsi!",text.toString())}
}
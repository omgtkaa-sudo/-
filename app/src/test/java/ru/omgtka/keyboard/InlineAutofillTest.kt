package ru.omgtka.keyboard

import android.os.Bundle
import android.view.View
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.Button
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class InlineAutofillTest {
 private lateinit var ctl:org.robolectric.android.controller.ServiceController<KeyboardUnitTest.FakeIme>
 private lateinit var ime:KeyboardUnitTest.FakeIme
 private fun extras()=UiVersions.newStylesBuilder().addStyle(InlineSuggestionUi.newStyleBuilder().build()).build()
 @Before fun setup(){ctl=Robolectric.buildService(KeyboardUnitTest.FakeIme::class.java).create();ime=ctl.get();ime.prefs.edit().clear().commit();ime.onCreateInputView()}
 @After fun close(){ctl.destroy()}
 @Test fun requestAdvertisesVersionAndBounds(){val request=ime.onCreateInlineSuggestionsRequest(extras())!!;assertEquals(3,request.maxSuggestionCount);val spec=request.inlinePresentationSpecs.single();assertTrue(spec.minSize.width>0);assertTrue(spec.maxSize.width>=spec.minSize.width);assertTrue(UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1))}
 @Test fun disabledAndUnsupportedStyleFallBackToPlatformMenu(){ime.prefs.edit().putBoolean("inline_autofill",false).commit();assertNull(ime.onCreateInlineSuggestionsRequest(extras()));ime.prefs.edit().putBoolean("inline_autofill",true).commit();assertNull(ime.onCreateInlineSuggestionsRequest(Bundle()))}
 @Test fun callbacksFromOldResponseCannotReattachViews(){val state=InlineAutofillState();val old=state.begin(1);state.clear();assertFalse(state.accept(old,0,View(ime)));assertTrue(state.views.isEmpty())}
 @Test fun asynchronousInflationKeepsProviderOrderAndLimitsCount(){val state=InlineAutofillState();val token=state.begin(30);val first=View(ime);val second=View(ime);assertTrue(state.accept(token,1,second));assertTrue(state.accept(token,0,first));assertEquals(listOf(first,second),state.views);assertFalse(state.accept(token,3,View(ime)))}
 @Test fun hostPreservesProviderClickAndSurvivesRebuild(){var clicked=false;val button=Button(ime).apply{setOnClickListener{clicked=true}};ime.panel.setInlineSuggestions(listOf(button));ime.panel.setCandidates(listOf("word","words"));assertNotNull(button.parent);ime.panel.showKeys();assertNotNull(button.parent);button.performClick();assertTrue(clicked)}
 @Test fun fieldChangeClearsProviderState(){val token=ime.inlineAutofill.begin(1);val button=Button(ime);ime.inlineAutofill.accept(token,0,button);ime.panel.setInlineSuggestions(listOf(button));ime.onStartInput(ime.editor,false);assertTrue(ime.inlineAutofill.views.isEmpty());assertFalse(ime.inlineAutofill.accept(token,0,button))}
 @Test fun emptyResponseClearsInlineSuggestions(){ime.panel.setInlineSuggestions(listOf(Button(ime)));val response=org.robolectric.util.ReflectionHelpers.callConstructor(InlineSuggestionsResponse::class.java,org.robolectric.util.ReflectionHelpers.ClassParameter.from(List::class.java,emptyList<android.view.inputmethod.InlineSuggestion>()));assertFalse(ime.onInlineSuggestionsResponse(response));assertTrue(ime.inlineAutofill.views.isEmpty())}
}

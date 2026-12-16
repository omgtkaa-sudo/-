package ru.omgtka.keyboard

import android.annotation.TargetApi
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi

/** Hosts opaque platform views; no SMS content or credential values are read. */
class InlineAutofillState {
 private var revision=0
 private var slots=arrayOfNulls<View>(0)
 val views get()=slots.filterNotNull()
 fun clear(){revision++;slots=arrayOfNulls(0)}
 fun begin(count:Int):Int{clear();slots=arrayOfNulls(count.coerceIn(0,3));return revision}
 fun accept(token:Int,index:Int,view:View?):Boolean {
  if(token!=revision||index !in slots.indices)return false
  slots[index]=view;return true
 }
}

@TargetApi(30)
object InlineAutofill {
 fun request(context:Context,dark:Boolean,extras:Bundle):InlineSuggestionsRequest? {
  if(!UiVersions.getVersions(extras).contains(UiVersions.INLINE_UI_VERSION_1))return null
  val density=context.resources.displayMetrics.density
  fun dp(n:Int)=(n*density).toInt()
  val ink=if(dark)Color.WHITE else 0xFF18181C.toInt()
  val style=InlineSuggestionUi.newStyleBuilder()
   .setChipStyle(ViewStyle.Builder().setBackgroundColor(if(dark)0xFF4C4C52.toInt()else Color.WHITE).setPadding(dp(12),0,dp(12),0).build())
   .setTitleStyle(TextViewStyle.Builder().setTextColor(ink).setTextSize(16f).build())
   .setSubtitleStyle(TextViewStyle.Builder().setTextColor(ink).setTextSize(12f).build()).build()
  val styles=UiVersions.newStylesBuilder().addStyle(style).build()
  val width=minOf(dp(300),context.resources.displayMetrics.widthPixels-dp(16)).coerceAtLeast(dp(48))
  val spec=InlinePresentationSpec.Builder(Size(dp(48),dp(36)),Size(width,dp(40))).setStyle(styles).build()
  return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(3).build()
 }
}

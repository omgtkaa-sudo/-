package ru.omgtka.keyboard

import android.inputmethodservice.InputMethodService
import android.content.*
import android.content.res.Configuration
import android.graphics.Color
import android.os.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import org.json.*
import java.util.Locale
import java.util.concurrent.Executors

open class KeyboardService:InputMethodService() {
 companion object { var current:KeyboardService?=null }
 val prefs by lazy { getSharedPreferences("keyboard",MODE_PRIVATE) }
 @Volatile private var alive=true
 val handler=Handler(Looper.getMainLooper()); private val worker=Executors.newSingleThreadExecutor()
 @Volatile var lexicon:Lexicon?=null
 lateinit var panel:KeyboardPanel
 internal fun ownsPanel(view:KeyboardPanel)=alive && !viewRetired && ::panel.isInitialized && panel===view
 internal val inlineAutofill=InlineAutofillState()
 private fun clearInlineAutofill(){inlineAutofill.clear();if(::panel.isInitialized)panel.setInlineSuggestions(emptyList())}
 override fun onCreateInlineSuggestionsRequest(uiExtras:Bundle):InlineSuggestionsRequest? {
  if(Build.VERSION.SDK_INT<30||!prefs.getBoolean("inline_autofill",true))return null
  return InlineAutofill.request(this,dark(),uiExtras)
 }
 override fun onInlineSuggestionsResponse(response:InlineSuggestionsResponse):Boolean {
  if(Build.VERSION.SDK_INT<30||!alive||!prefs.getBoolean("inline_autofill",true)){clearInlineAutofill();return false}
  val suggestions=response.inlineSuggestions.take(3);val token=inlineAutofill.begin(suggestions.size)
  if(::panel.isInitialized)panel.setInlineSuggestions(emptyList())
  if(suggestions.isEmpty()){refreshCandidates();return false}
  val generation=session
  suggestions.forEachIndexed{index,suggestion->
   runCatching{suggestion.inflate(this,android.util.Size(-2,(40*resources.displayMetrics.density).toInt()),mainExecutor){view->
    if(alive&&generation==session&&prefs.getBoolean("inline_autofill",true)&&inlineAutofill.accept(token,index,view)&&::panel.isInitialized){panel.setInlineSuggestions(inlineAutofill.views);if(inlineAutofill.views.isEmpty())refreshCandidates()}
   }}
  }
  return true
 }
 private var sentenceField=false
 // A name editor needs the next initial, never dictionary replacement of a surname.
 private var wordCaseField=false
 private enum class ChatCorrections { NONE, TAP, SPACE }
 private var chatCorrections=ChatCorrections.NONE
 private val acceptsCorrections get()=!privateField && (prose || chatCorrections!=ChatCorrections.NONE)
 private val acceptsSpaceCorrection get()=!privateField && (prose || chatCorrections==ChatCorrections.SPACE)
 private var movedCursor:Int?=null
 private var pendingCaseSync=false
 private var manualCase=false
 // Never trim spaces inherited from an editor. Keep a short anchor for the space we typed.
 private data class CandidateGap(val cursor:Int,val left:String,val right:String)
 private var candidateGap:CandidateGap?=null
 private var lastSpace:CandidateGap?=null
 private data class TypedGap(val anchor:CandidateGap,val size:Int,val time:Long)
 private fun TypedGap.matches(s:CandidateContext)=anchor.matches(s) && s.before.endsWith(if(size==2)"  " else " ")
 private var typedGap:TypedGap?=null
 private fun smartSpacing()=acceptsSpaceCorrection && prefs.getBoolean("smartSpacing",true)
 // Only two recent space taps in this field can be condensed between words.
 // Never scan or normalize a draft, formatting whitespace, or pasted text.
 private fun letterAfterSpaces(gap:TypedGap?,typed:String,time:Long,ic:InputConnection):Boolean {
  if(gap==null || gap.size!=2 || time-gap.time !in 0L..1500L ||
     typed.singleOrNull()?.isLetter()!=true || !smartSpacing())return false
  val now=candidateContext()
  if(!gap.matches(now) || !now.canComplete() || now.editingEarlierWord())return false
  return replaceTail(ic,"  "," "+typed)
 }
 private fun CandidateGap.matches(s:CandidateContext)=s.end()==cursor &&
     s.before.endsWith(left) && s.after.take(24)==right

 var inputLayout=InputLayout()
 var glassActive=false;private set
 private var materialWindowManager:WindowManager?=null
 private val blurListener=java.util.function.Consumer<Boolean>{handler.post{configureMaterial()}}
 var lang="ru";var layer=0;var shift=0;var privateField=false;var prose=true
 private var inputRevision=0
 private sealed interface InputAction {
  data class Tap(val value:String,val shiftRevision:Int,val contactTime:Long,val language:String):InputAction
  data class Swipe(val trace:List<Char>,val samples:List<GesturePoint>?,val layout:GestureLayout?,val language:String,val caps:Int,val shiftRevision:Int):InputAction
  data class Emoji(val value:String):InputAction
 }
 private val inputQueue=java.util.ArrayDeque<InputAction>()
 private var gestureBusy=false
 private var drainScheduled=false
 private var pipelineToken=0
 private var shiftRevision=0
 val isDecodingGesture get()=gestureBusy
 private data class GestureCommit(val inserted:String,val snapshot:CandidateContext,val options:List<String>)
 private var gestureCommit:GestureCommit?=null
 private fun cancelPipeline(){
  pipelineToken++
  gestureBusy=false
  drainScheduled=false
  inputQueue.clear()
  gestureCommit=null
 }
 private fun scheduleDrain(){
  if(drainScheduled||gestureBusy||!alive||inputQueue.isEmpty())return
  drainScheduled=true
  val token=pipelineToken
  handler.post {
   if(token!=pipelineToken)return@post
   drainScheduled=false
   if(gestureBusy||!alive)return@post
   when(val action=inputQueue.pollFirst()){
    is InputAction.Tap->performKey(action.value,action.shiftRevision==shiftRevision,action.contactTime,action.language)
    is InputAction.Swipe->startGesture(action)
    is InputAction.Emoji->insertEmojiNow(action.value)
    null->return@post
   };scheduleDrain()
  }
 }
 private fun enqueue(action:InputAction){inputQueue.addLast(action);scheduleDrain()}

 var voiceActive=false
 private var speech:android.speech.SpeechRecognizer?=null
 @Volatile var session=0
 @Volatile private var suggestionTicket=0
 private var viewRetired=false
 var selectedStart=0;var selectedEnd=0
 private var spellingEdit=false

 private data class SpellingSignature(val snapshot:CandidateContext,val start:Int,val result:SpellingResult)
 private var lastSpelling:SpellingSignature?=null
 private var candidateRefreshTask:Runnable?=null
 private var spellingRefreshTask:Runnable?=null
 private var fieldChoices=FieldChoices.EMPTY
 private val mayAdapt get()=prose && !privateField && !viewRetired && inputLayout.kind==InputKind.TEXT
 private data class TypingSettings(val enabled:Boolean,val level:T9Level,val layout:Boolean,val personal:Set<String>,
                                   val choices:FieldChoices,val forms:Set<String>)
 private fun typingSettings()=TypingSettings(prefs.getBoolean("autocorrect",true),
     T9Level.from(prefs.getString("t9Level","balanced")),prefs.getBoolean("layoutCorrection",true),
     prefs.getStringSet("personalWords",emptySet()).orEmpty(),if(mayAdapt)fieldChoices else FieldChoices.EMPTY,
     if(mayAdapt) prefs.getStringSet(PersonalWords.FORMS,emptySet()).orEmpty() else emptySet())
 private data class CandidateRenderKey(val context:CandidateContext,val predictions:Boolean,val spelling:Boolean,val replacements:String,val dictionary:Lexicon?,val layout:Int,val settings:TypingSettings,val rejected:Rejected?,val undo:Correction?,val layoutTail:String?)
 // Preference updates can reach the service without a new EditorInfo, for
 // example while the editor and Settings are both visible in split screen.
 private val choicePreferences=setOf("replacements","personalWords",PersonalWords.FORMS,
   "suggestions","spellcheck","autocorrect","t9Level","layoutCorrection")
 private val preferenceObserver=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
  if(alive && (key==null || key in choicePreferences)){
   suggestionTicket++
   preparedAdvice=null
   lastCandidateRender=null
   spellingRefreshTask?.let{handler.removeCallbacks(it)}
   if(!viewRetired && ::panel.isInitialized){
    panel.setCandidates(emptyList())
    refreshCandidates()
   }
  }
 }
 private var lastCandidateRender:CandidateRenderKey?=null
 // Only the most recent result, scoped to this field and its exact selection.
 // Reuse it for a space or punctuation, without queuing a tap behind the worker.
 private var preparedAdvice:TypingAdvice?=null
 private val closedWords=LinkedHashMap<Int,CompletedWord>()
 private var reviewTask:Runnable?=null
 private val recentMarks=LinkedHashMap<Int,Pair<String,SpellingResult>>()
 private fun cancelSpelling(){
  spellingRefreshTask?.let{handler.removeCallbacks(it)};spellingRefreshTask=null
  reviewTask?.let{handler.removeCallbacks(it)};reviewTask=null
  closedWords.clear();recentMarks.clear();lastSpelling=null
 }
 private fun rememberWord(word:String,preceding:String,end:Int,language:String) {
  if(word.length !in 3..32 || !prefs.getBoolean("spellcheck",true) || !SpellingPolicy.permits(word,preceding))return
  closedWords[end]=CompletedWord(word,language,end,preceding.takeLast(16))
  if(closedWords.size>8)closedWords.remove(closedWords.keys.first())
 }
 private fun reviewClosedWords(ticket:Int,generation:Int) {
  reviewTask=null
  if(!alive || ticket!=suggestionTicket || generation!=session || closedWords.isEmpty() ||
     !acceptsSpaceCorrection || spellingEdit || gestureBusy || voiceActive || !prefs.getBoolean("spellcheck",true))return
  val dictionary=lexicon?:return
  val snapshot=candidateContext()
  val cursor=snapshot.confirmedCursor()?:return
  val current=SpellingTarget.at(snapshot.before,snapshot.after)
  val pending=closedWords.values.filter{it.end!=current?.let{q->cursor+q.endFromCursor}}
  if(pending.isEmpty())return
  val tasks=pending.mapNotNull{item->
   val target=item.target(snapshot.before,cursor)?:return@mapNotNull null
   item to target
  }
  if(tasks.isEmpty()){pending.forEach{closedWords.remove(it.end)};return}
  val options=typingSettings()
  val manual=replacements().keys+options.personal
  worker.execute {
   val results=tasks.map{(item,target)->
    if(!alive || generation!=session || ticket!=suggestionTicket)return@execute
    val advice=t9Advice(dictionary,target.word,item.language,target.preceding,options,null)
    val result=dictionary.spellingResult(target.word,item.language,target.preceding,manual,advice,
      snapshot.before.takeLast(-target.endFromCursor)+snapshot.after)
    Triple(item,target,result)
   }
   handler.post{
    if(!alive || generation!=session || ticket!=suggestionTicket || !acceptsSpaceCorrection ||
       options!=typingSettings() || !prefs.getBoolean("spellcheck",true) || snapshot!=candidateContext())return@post
    for((item,target,result) in results){
     if(ticket!=suggestionTicket || generation!=session || !alive)return@post
     if(result.misspelled || recentMarks.containsKey(item.end-item.word.length))
      styleWord(snapshot,target,result,item.language)
    }
    pending.forEach{item->if(closedWords[item.end]==item)closedWords.remove(item.end)}
   }
  }
 }
 private var doubleSpaceTime=-1000L;private var correction:Correction?=null;private var lastShiftTime=-1000L
 private data class Correction(val original:CharSequence,val replacement:String,val end:Int,val boundary:String=" ",
     val suffix:String="",val left:String="",val offerUndo:Boolean=false,val existingSpace:Boolean=false,
     val automaticLanguage:String?=null,val previousChoices:FieldChoices?=null)
 private fun reverted(c:Correction){
  if(!mayAdapt)return
  // Reverting a manual pick must restore any older preference or decline.
  c.previousChoices?.let{fieldChoices=it}
  c.automaticLanguage?.let{fieldChoices=fieldChoices.decline(it,c.original.toString(),c.replacement)}
 }
 // Bind an undo to the restored word and its neighbours. A delayed cursor
 // callback can still point past the removed space on older connections.
 private data class Rejected(val end:Int,val left:String,val right:String)
 private fun Correction.rejection(end:Int,right:String=suffix)=
  Rejected(end,left+original,right.take(24))
 private var rejected:Rejected?=null
 private var layoutTail:String?=null
 private fun forgetCorrections(keepRecent:Boolean=false){
  if(!keepRecent)rememberCorrection(null)
  lastSpace=null;typedGap=null;candidateGap=null;movedCursor=null;correction=null;rejected=null;layoutTail=null;lastCandidateRender=null;preparedAdvice=null
 }
 // A single, short-lived, in-memory undo target. Never follow a word into a
 // different editor, a different offset, or a changed surrounding token.
 private var recentCorrection:Correction?=null
 private val expireRecent=Runnable{
  val previous=recentCorrection
  recentCorrection=null
  if(previous!=null && lastCandidateRender?.undo===previous && correction!==previous && alive)refreshCandidates()
 }
 private fun rememberCorrection(c:Correction?){
  if(recentCorrection==null && c==null)return
  handler.removeCallbacks(expireRecent)
  recentCorrection=c
  if(c!=null)handler.postDelayed(expireRecent,45000)
 }
 // A legacy editor can omit surrounding offsets. Only trust its last reported
 // position if the available left context goes all the way to that position.
 private fun CandidateContext.confirmedCursor():Int?{
  if(!selected.isNullOrEmpty())return null
  val range=cursor?:return selectedEnd.takeIf{selectedStart==it && it==before.length && it<512}
  return range.second.takeIf{range.first==it && it>=before.length}
 }
 private fun correctionUnderCursor(s:CandidateContext):Correction?{
  val c=recentCorrection?:return null
  if(!s.contextKnown || !acceptsSpaceCorrection || !s.selected.isNullOrEmpty() || gestureBusy || voiceActive || c.original is android.text.Spanned &&
    c.original.getSpans(0,c.original.length,android.text.style.CharacterStyle::class.java).isNotEmpty())return null
  val position=s.confirmedCursor()?:return null
  val from=c.end-c.boundary.length-c.replacement.length
  val at=position-from
  if(at !in 0..c.replacement.length || !s.before.endsWith(c.left+c.replacement.take(at)))return null
  if(!s.after.startsWith(c.replacement.drop(at)+c.boundary+c.suffix))return null
  return c
 }
 private fun undoAtCursor(s:CandidateContext):Boolean{
  val c=correctionUnderCursor(s)?:return false
  if(s!=lastCandidateRender?.context || lastCandidateRender?.undo!==c)return false
  val ic=currentInputConnection?:return false
  val from=c.end-c.boundary.length-c.replacement.length
  val until=from+c.replacement.length
  val at=s.confirmedCursor()?:return false
  // Only restore the exact word. The separator and following words are the editor's.
  // Never overwrite style changes or links added after the original correction.
  val left=ic.getTextBeforeCursor(at-from,InputConnection.GET_TEXT_WITH_STYLES)?:return false
  val right=ic.getTextAfterCursor(until-at,InputConnection.GET_TEXT_WITH_STYLES)?:return false
  val current=android.text.SpannableStringBuilder().append(left).append(right)
  if(current.toString()!=c.replacement || current.getSpans(0,current.length,android.text.style.CharacterStyle::class.java)
      .any{it !is android.text.style.SuggestionSpan})return false
  if(s!=candidateContext())return false
  val restored=from+c.original.length
  ic.beginBatchEdit()
  try{
   if(Build.VERSION.SDK_INT>=34){
    if(!ic.replaceText(from,until,c.original,1,null))return false
   }else{
    if(!ic.setSelection(from,until))return false
    if(!ic.commitText(c.original,1)){ic.setSelection(at,at);return false}
   }
   // A forced cursor move before verification can cross into the next
   // word when an input filter silently rejects even a shorter spelling.
  }finally{ic.endBatchEdit()}
  if(!acceptedEdit(ic,s,at-from,until-at,c.original,current)){
   forgetCorrections()
   doubleSpaceTime=-1000L
   return false
  }
  reverted(c)
  forgetCorrections()
  doubleSpaceTime=-1000L
  // More text may have been typed since the replacement. Preserve the
  // neighbours at the moment of undo, including the original separator.
  rejected=c.rejection(restored,s.after.drop(until-at))
  return true
 }
 override fun onCreate(){super.onCreate();current=this;
  prefs.registerOnSharedPreferenceChangeListener(preferenceObserver)
  if(Build.VERSION.SDK_INT>=31)runCatching{val wm=getSystemService(WindowManager::class.java);wm.addCrossWindowBlurEnabledListener(mainExecutor,blurListener);materialWindowManager=wm}
lang=prefs.getString("language","ru")?:"ru";worker.execute{
   CommonCorrections.table(assets,"ru");CommonCorrections.table(assets,"en")
   WritingRules.prepare()
   lexicon=LexiconCache.get(this)
   handler.post{if(alive&&::panel.isInitialized)refresh()}
   if(alive)EmojiKeywordsCache.get(this)
  }
 }
 private fun cancelContacts(){if(::panel.isInitialized){panel.cancelGesture();panel.closeTones()}}
 override fun onDestroy(){
  prefs.unregisterOnSharedPreferenceChangeListener(preferenceObserver)
  fieldChoices=FieldChoices.EMPTY
  if(Build.VERSION.SDK_INT>=31)materialWindowManager?.removeCrossWindowBlurEnabledListener(blurListener)
  alive=false;cancelContacts();cancelPipeline();cancelVoice();cancelSpelling();forgetCorrections()
  if(current===this)current=null
  worker.shutdownNow();handler.removeCallbacksAndMessages(null);super.onDestroy()
 }
 fun dark():Boolean=when(prefs.getString("theme","system")){"light"->false;"dark"->true;else->resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES}
 override fun onCurrentInputMethodSubtypeChanged(subtype:InputMethodSubtype?){
  super.onCurrentInputMethodSubtypeChanged(subtype)
  val language=subtype?.locale?.take(2)
  if(language=="ru" || language=="en"){
   selectLanguage(language)
   refresh()
  }
 }
 internal fun selectLanguage(language:String,resetLayer:Boolean=true){
  if(language!="ru" && language!="en")return
  if(language!=lang){
   // A queued swipe still owns its original language and its word separator.
   // Edits, double-taps and rendered suggestions belong to the old layout.
   forgetCorrections()
   doubleSpaceTime=-1000L;lastShiftTime=-1000L
   suggestionTicket++
   spellingRefreshTask?.let{handler.removeCallbacks(it)}
   if(::panel.isInitialized && !viewRetired)panel.setCandidates(emptyList())
   lang=language
  }
  prefs.edit().putString("language",language).apply()
  if(resetLayer)layer=0
 }
 override fun onEvaluateFullscreenMode()=false
 override fun onCreateInputView():View {
  cancelContacts()
  panel=KeyboardPanel(this)
  panel.setInlineSuggestions(inlineAutofill.views)
  return panel
 }
 override fun onStartInput(info:EditorInfo?,restarting:Boolean){
  super.onStartInput(info,restarting)
  viewRetired=false
  fieldChoices=FieldChoices.EMPTY
  // A held Delete or a late UP must never edit the next input connection.
  cancelContacts();clearInlineAutofill();cancelSpelling();cancelPipeline();cancelVoice()
  if(::panel.isInitialized)panel.forgetCandidates()
  doubleSpaceTime=-1000L;lastShiftTime=-1000L;session++;suggestionTicket++;forgetCorrections()
  layer=0;selectedStart=info?.initialSelStart?:0;selectedEnd=info?.initialSelEnd?:0
  val type=info?.inputType?:0;val variation=type and InputType.TYPE_MASK_VARIATION;val cls=type and InputType.TYPE_MASK_CLASS
  val locale=info?.hintLocales?.takeIf{!it.isEmpty}?.get(0)
  // Standard Android numeric editors accept ASCII period unless an editor requests a locale.
  inputLayout=InputLayout.from(type,locale?.let{java.text.DecimalFormatSymbols.getInstance(it).decimalSeparator.toString()}?:".")
  lang=if((info?.imeOptions?:0) and EditorInfo.IME_FLAG_FORCE_ASCII!=0)"en" else prefs.getString("language","ru")?:"ru"
  privateField=(cls==InputType.TYPE_CLASS_TEXT && variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) || (cls==InputType.TYPE_CLASS_NUMBER && variation==InputType.TYPE_NUMBER_VARIATION_PASSWORD) || ((info?.imeOptions?:0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING!=0) || LiteralFields.isCode(info?.fieldName,info?.hintText)
  val normalText=cls==InputType.TYPE_CLASS_TEXT && variation !in listOf(
    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
    InputType.TYPE_TEXT_VARIATION_URI,InputType.TYPE_TEXT_VARIATION_PERSON_NAME,InputType.TYPE_TEXT_VARIATION_FILTER
  ) && !privateField
  prose=normalText && type and (InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE)==0
  // The field's capabilities, never the owner's identity, decide how to type.
  // Some message editors request AUTO_CORRECT and NO_SUGGESTIONS together.
  // Accept Space in free text, without enabling prediction or gesture learning.
  val chat=normalText && !prose &&
    variation in listOf(InputType.TYPE_TEXT_VARIATION_NORMAL,InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
      InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT) &&
    type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS!=0 &&
    (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE!=0 ||
      variation==InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE || variation==InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE) &&
    type and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT!=0
  val flags=info?.imeOptions?:0
  chatCorrections=when {
   !chat -> ChatCorrections.NONE
   flags and EditorInfo.IME_MASK_ACTION!=EditorInfo.IME_ACTION_SEARCH &&
      flags and EditorInfo.IME_FLAG_FORCE_ASCII==0 &&
      type and InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE==0 -> ChatCorrections.SPACE
   else -> ChatCorrections.TAP
  }
  sentenceField=normalText && (acceptsCorrections || type and (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE)!=0)
  wordCaseField=cls==InputType.TYPE_CLASS_TEXT && !privateField && type and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS==0 &&
    (variation==InputType.TYPE_TEXT_VARIATION_PERSON_NAME || normalText && type and InputType.TYPE_TEXT_FLAG_CAP_WORDS!=0)
  manualCase=false;pendingCaseSync=false
  if(cls==InputType.TYPE_CLASS_NUMBER||cls==InputType.TYPE_CLASS_PHONE||cls==InputType.TYPE_CLASS_DATETIME)layer=1
  shift=0
  autoShift()
 }
 override fun onStartInputView(info:EditorInfo?,restarting:Boolean){
  super.onStartInputView(info,restarting)
  viewRetired=false
  if(::panel.isInitialized){panel.showKeys();refresh();panel.post{configureMaterial()}}
  val night=dark()
  window?.window?.apply{
   navigationBarColor=KeyboardAppearance.of(night).bottom
   decorView.systemUiVisibility=if(night)0 else View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  }
 }
 override fun onFinishInput(){
  viewRetired=true
  fieldChoices=FieldChoices.EMPTY
  clearInlineAutofill();cancelSpelling();cancelPipeline();cancelVoice()
  session++;suggestionTicket++;forgetCorrections()
  cancelContacts()
  if(::panel.isInitialized)panel.forgetCandidates()
  super.onFinishInput()
 }
 override fun onConfigurationChanged(newConfig:Configuration){super.onConfigurationChanged(newConfig);if(::panel.isInitialized){panel.rebuild();refresh();panel.post{configureMaterial()}}}
 override fun onUpdateSelection(oldSelStart:Int,oldSelEnd:Int,newSelStart:Int,newSelEnd:Int,candidatesStart:Int,candidatesEnd:Int){super.onUpdateSelection(oldSelStart,oldSelEnd,newSelStart,newSelEnd,candidatesStart,candidatesEnd);selectedStart=newSelStart;selectedEnd=newSelEnd
  // A delayed callback from the previous character may arrive after an edit.
  // Validate the live context on undo, and eagerly discard on a selection.
  if(newSelStart!=newSelEnd){
   forgetCorrections()
  }else if(!spellingEdit && newSelEnd>=0 && (newSelEnd!=oldSelEnd || oldSelStart!=oldSelEnd)){
   pendingCaseSync=true
   if(newSelEnd<oldSelEnd){
    movedCursor=newSelEnd
    doubleSpaceTime=-1000L
   }
   candidateGap?.let{if(oldSelEnd==it.cursor && newSelEnd!=it.cursor)candidateGap=null}
   typedGap?.let{if(oldSelEnd==it.anchor.cursor && newSelEnd!=it.anchor.cursor)typedGap=null}
  }
  if(newSelStart==newSelEnd){
   correction?.let{if(oldSelEnd==it.end && newSelEnd!=it.end)correction=null}
   rejected?.let{
    if(oldSelEnd==it.end && newSelEnd!=it.end && !rejectedAt(candidateContext()))rejected=null
   }
  }
  if(!spellingEdit&&::panel.isInitialized&&!panel.trackpadActive)refreshCandidates()
 }
 private fun configureMaterial(){
  if(!alive||!::panel.isInitialized)return
  val w=window?.window?:return
  val enabled=if(Build.VERSION.SDK_INT>=31)runCatching{materialWindowManager?.isCrossWindowBlurEnabled==true}.getOrDefault(false)else false
  val power=getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode==true
  val allowed=KeyboardMaterialPolicy.canBlur(Build.VERSION.SDK_INT,prefs.getBoolean("glass",true),enabled,power,w.decorView.height,panel.height,resources.displayMetrics.density)
  glassActive=if(Build.VERSION.SDK_INT>=31)runCatching{
   w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
   w.setBackgroundBlurRadius(if(allowed)(28*resources.displayMetrics.density).toInt()else 0);allowed
  }.getOrDefault(false)else false
  panel.updateMaterial()
 }
 fun before(n:Int=128)=currentInputConnection?.getTextBeforeCursor(n,0)?.toString().orEmpty()
 data class CandidateContext(val session:Int,val language:String,val before:String,val after:String,val selected:String?,val cursor:Pair<Int,Int>?,val contextKnown:Boolean=true)
 fun candidateContext():CandidateContext {
  val ic=currentInputConnection
  if(Build.VERSION.SDK_INT>=31){
   val surrounding=ic?.getSurroundingText(512,512,0)
   if(surrounding!=null){
    val text=surrounding.text;val start=minOf(surrounding.selectionStart,surrounding.selectionEnd);val end=maxOf(surrounding.selectionStart,surrounding.selectionEnd)
    if(start>=0 && end<=text.length){
     val range=if(surrounding.offset>=0)(surrounding.offset+surrounding.selectionStart) to (surrounding.offset+surrounding.selectionEnd) else null
     return CandidateContext(session,lang,text.subSequence(0,start).toString(),text.subSequence(end,text.length).toString(),
       if(start==end)null else text.subSequence(start,end).toString(),range)
    }
   }
  }
  // An older editor may not implement getSurroundingText. Do not retry
  // the same unsupported operation just to ask for a cursor offset.
  // A null read is unavailable context, not the end of the document.
  // Never apply a partial-word correction or expose personal suggestions.
  val left=ic?.getTextBeforeCursor(512,0)
  val right=ic?.getTextAfterCursor(512,0)
  return CandidateContext(session,lang,left?.toString().orEmpty(),right?.toString().orEmpty(),
    ic?.getSelectedText(0)?.toString(),null,left!=null && right!=null)
 }
 fun after(n:Int=32)=currentInputConnection?.getTextAfterCursor(n,0)?.toString().orEmpty()
 fun dismissFromSwipe(){cancelPipeline();cancelVoice();suggestionTicket++;if(::panel.isInitialized){panel.cancelGesture();panel.resetDismissGesture()};requestHideSelf(0)}
 fun haptic(){if(prefs.getBoolean("haptic",true)&&::panel.isInitialized)panel.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)}
 fun refresh(){if(!alive)return;if(!prefs.getBoolean("inline_autofill",true))clearInlineAutofill();if(::panel.isInitialized){panel.updateKeys();refreshCandidates()}}
 private fun enterAction():Int {
  val options=currentInputEditorInfo?.imeOptions?:0
  return if(options and EditorInfo.IME_FLAG_NO_ENTER_ACTION!=0)EditorInfo.IME_ACTION_NONE
    else options and EditorInfo.IME_MASK_ACTION
 }
 fun enterLabel():String=when(enterAction()){
  EditorInfo.IME_ACTION_SEARCH->"Поиск"
  EditorInfo.IME_ACTION_SEND->"Отпр."
  EditorInfo.IME_ACTION_NEXT->"Далее"
  EditorInfo.IME_ACTION_DONE->"Готово"
  EditorInfo.IME_ACTION_GO->"Перейти"
  EditorInfo.IME_ACTION_PREVIOUS->"Назад"
  else->"↵"
 }
 fun key(value:String)=keyAt(value,SystemClock.uptimeMillis())
 // Use contact time for double taps even if a slow editor or swipe delays the commit.
 internal fun keyAt(value:String,contactTime:Long){
  if(value.isEmpty() || viewRetired)return
  if(voiceActive&&value!=KeyboardModel.VOICE){cancelVoice();refresh()}
  // Shift double tap is defined by contact order, even during gesture decoding.
  if(value!=KeyboardModel.SHIFT)lastShiftTime=-1000L
  if(value==KeyboardModel.SHIFT || value==KeyboardModel.LAYER ||
     value==KeyboardModel.SYMBOL || value==KeyboardModel.LANGUAGE){
   performKey(value,contactTime=contactTime)
   return
  }
  if(gestureBusy||drainScheduled||inputQueue.isNotEmpty()){
   val letter=value.singleOrNull()?.isLetter()==true
   enqueue(InputAction.Tap(if(letter && shift>0)value.uppercase() else value,shiftRevision,contactTime,lang))
   if(letter && shift==1){shift=0;panel.updateKeys()}
   return
  }
  performKey(value,contactTime=contactTime)
 }
 private fun performKey(value:String,updateShift:Boolean=true,contactTime:Long,language:String=lang){
  inputRevision++
  val ic=currentInputConnection?:return
  if(value!=KeyboardModel.SPACE && value!=" "){doubleSpaceTime=-1000L;lastSpace=null}
  val precedingGap=typedGap
  if(value!=KeyboardModel.LAYER && value!=KeyboardModel.SYMBOL && value!=KeyboardModel.SHIFT &&
     value!=KeyboardModel.SPACE && value!=" " &&
     (value.length!=1 || value[0] !in ".,!?;:…"))typedGap=null
  when(value){
   KeyboardModel.SHIFT->{manualCase=true;shiftRevision++;val now=contactTime;shift=if(now-lastShiftTime in 0L until 280L)2 else if(shift==0)1 else 0;lastShiftTime=now;panel.updateKeys();return}
   KeyboardModel.LAYER->{layer=if(layer==0)1 else 0;refresh();return}
   KeyboardModel.SYMBOL->{layer=if(layer==1)2 else 1;refresh();return}
   KeyboardModel.LANGUAGE->{ic.finishComposingText();selectLanguage(if(lang=="ru")"en" else "ru");refresh();return}
   KeyboardModel.EMOJI->{ic.finishComposingText();panel.showEmoji();return}
   KeyboardModel.SETTINGS->{openSettings();return}
   KeyboardModel.VOICE->{voice();return}
   KeyboardModel.DELETE->{delete(updateShift);return}
   KeyboardModel.ENTER->{gestureCommit=null;val action=enterAction()
    if(action!=EditorInfo.IME_ACTION_NONE && action!=EditorInfo.IME_ACTION_UNSPECIFIED){
     forgetCorrections();ic.performEditorAction(action)
     if(updateShift)autoShift()
    }else{
     commitWordBoundary("\n",language=language)
     if(sentenceField || wordCaseField)layer=0
     if(updateShift)autoShift("\n")
    }
    refresh();return}
   KeyboardModel.SPACE->{gestureCommit=null;space(updateShift,contactTime,language);return}
  }
  if(value==" "){gestureCommit=null;space(updateShift,contactTime,language);return}
  if(value.length==1 && value[0] in ".,!?;:…"){
   gestureCommit=null
   val s=if(sentenceField)candidateContext()else null
   commitWordBoundary(value,s,language)
   if(updateShift)autoShift(s?.let { it.before.takeLast(128)+value })
   refresh()
   return
  }
  val gesture=gestureCommit
  val separate=gesture!=null && !gesture.inserted.endsWith(' ') && value.firstOrNull()?.isLetterOrDigit()==true &&
      gesture.snapshot.copy(language=lang)==candidateContext()
  gestureCommit=null
  candidateGap=null
  movedCursor=null
  correction=null
  rejected=null
  val letter=value.singleOrNull()?.isLetter()==true
  val typed=if(updateShift && shift>0 && letter)value.uppercase() else value
  if((letterAfterSpaces(precedingGap,typed,contactTime,ic) || ic.commitText(if(separate)" "+typed else typed,1)) && updateShift && shift!=2){
   if(wordCaseField && value.length==1 && value[0] in "-‐‑'’"){
    layer=0
    autoShift(value)
   }else if(value.length==1 && value[0] in "«»“”„‘’\"'()[]{}")autoShift()
   else { shift=0;manualCase=false }
  }
  panel.updateKeys()
  refreshCandidates()
 }
 private fun autoShift(context:String?=null) {
  manualCase=false
  if(shift==2)return
  val capital=when{
   (!sentenceField && !wordCaseField) || !prefs.getBoolean("caps",true)->false
   wordCaseField->{
    // One character is enough. An unavailable context in a nonempty field
    // must not turn every character into a capital.
    val prior=context?:currentInputConnection?.getTextBeforeCursor(1,0)
    val last=prior?.lastOrNull()
    if(last==null)selectedStart==0 else last.isWhitespace() || last in "-‐‑'’«“\"([{"
   }
   else->{
    val prior=context?:currentInputConnection?.getTextBeforeCursor(128,0)?.toString()
    // A real empty string can follow deletion of the last letter before
    // the cursor callback arrives. An unavailable context is not empty.
    if(prior==null)selectedStart==0 else TextUnits.sentenceStart(prior)
   }
  }
  shift=if(capital)1 else 0
 }
 private fun CandidateContext.end():Int? {
  if(!selected.isNullOrEmpty())return null
  val range=cursor ?: (selectedStart to selectedEnd)
  if(range.second<0 || range.first!=range.second)return null
  // Legacy editors may supply a position from the previous keystroke. A collapsed
  // cursor cannot be to the left of the text we just read before it. This lower
  // bound is for relative edits only. Styling always uses a reported position.
  return maxOf(range.second,before.length)
 }
 private fun CandidateContext.canComplete()=contextKnown && SpellingPolicy.endsToken(after)
 // A clipped window starting in the middle of a token is not a word boundary.
 private fun CandidateContext.knowsStart(length:Int):Boolean =
  length<before.length || length==before.length && (cursor?.second?:selectedEnd)<=before.length
 private fun Correction.matches(s:CandidateContext):Boolean =
  s.contextKnown && s.end()==end && s.before.endsWith(left+replacement+boundary) && s.after.take(24)==suffix

 private fun undoCorrection(snapshot:CandidateContext,keepBoundary:Boolean):Boolean {
  val c=correction?:return false
  val ic=currentInputConnection?:return false
  if(!acceptsCorrections || !c.matches(snapshot))return false
  val tail=ic.getTextBeforeCursor(c.replacement.length+c.boundary.length,InputConnection.GET_TEXT_WITH_STYLES)?:return false
  if(!tail.endsWith(c.replacement+c.boundary) || tail.hasProtectedStyle())return false
  val restored=android.text.SpannableStringBuilder(c.original)
  if(keepBoundary)restored.append(c.boundary) else if(c.existingSpace)restored.append(' ')
  val replaced=c.replacement+c.boundary
  // A rejected undo consumes this Backspace. Never follow it by deleting
  // another character based on the snapshot from before the failed edit.
  val previous=tail.subSequence(tail.length-replaced.length,tail.length)
  if(!replaceTail(ic,replaced,restored) ||
     !acceptedEdit(ic,snapshot,replaced.length,0,restored,previous)){
   forgetCorrections()
   doubleSpaceTime=-1000L
   return true
  }
  reverted(c)
  rememberCorrection(null)
  correction=null
  layoutTail=null
  lastSpace=null;typedGap=null
  candidateGap=if(keepBoundary && c.boundary==" ")CandidateGap(c.end-c.replacement.length+c.original.length,
    (snapshot.before.dropLast(c.replacement.length+1)+c.original+" ").takeLast(48),snapshot.after.take(24))else null
  rejected=if(keepBoundary || c.existingSpace)null else c.rejection(c.end-c.replacement.length-c.boundary.length+c.original.length)
  doubleSpaceTime=-1000L
  return true
 }
 fun restoreOriginal()=restoreVisible(null)
 internal fun restoreVisible(expected:CandidateContext?){
  val snapshot=candidateContext()
  if(viewRetired || expected!=null && snapshot!=expected){refreshCandidates();return}
  if(undoCorrection(snapshot,true) || undoAtCursor(snapshot)){inputRevision++;autoShift()}
  refresh()
 }
 fun delete(updateShift:Boolean=true){
  candidateGap=null;typedGap=null;movedCursor=null
  inputRevision++
  val ic=currentInputConnection?:return
  val gesture=gestureCommit
  gestureCommit=null
  layoutTail=null
  rejected=null
  if(gesture!=null && gesture.snapshot==candidateContext() && gesture.snapshot.selected.isNullOrEmpty() &&
     gesture.snapshot.before.endsWith(gesture.inserted)){
   ic.deleteSurroundingText(gesture.inserted.length,0);correction=null;if(updateShift)autoShift();refresh();return
  }
  // A fast tap may have replaced a selection before onUpdateSelection is delivered.
  // Read selection and the previous grapheme together when the editor supports it.
  val snapshot=if(correction!=null)candidateContext()else null
  if(snapshot==null || !undoCorrection(snapshot,false)){
   correction=null
   // Once the corrected range has been erased, retyping the same letters
   // in the same position must not resurrect its earlier Undo action.
   if(recentCorrection!=null){
    val at=snapshot?.end()?:selectedEnd
    if(selectedStart!=selectedEnd || at<=(recentCorrection?.end?:0))rememberCorrection(null)
   }
   var selectedNow:Boolean?=snapshot?.cursor?.let{it.first!=it.second}
   var beforeNow=snapshot?.before
   if(snapshot==null && Build.VERSION.SDK_INT>=31 && !privateField){
    val surrounding=ic.getSurroundingText(256,0,0)
    if(surrounding!=null && surrounding.selectionStart in 0..surrounding.text.length &&
        surrounding.selectionEnd in 0..surrounding.text.length){
     selectedNow=surrounding.selectionStart!=surrounding.selectionEnd
     if(!selectedNow)beforeNow=surrounding.text.subSequence(0,surrounding.selectionStart).toString()
    }
   }
   val selected=selectedNow?:(!ic.getSelectedText(0).isNullOrEmpty() ||
       selectedStart>=0 && selectedEnd>=0 && selectedStart!=selectedEnd)
   if(selected){
    rememberCorrection(null)
    ic.commitText("",1)
   }else{
    val text=beforeNow?:before(256)
    val count=TextUnits.previous(text)
    if(count>0)ic.deleteSurroundingText(count,0)
    else if(selectedEnd>0){ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DEL));ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DEL))}
   }
  }
  if(updateShift)autoShift()
  refresh()
 }
 private fun space(updateShift:Boolean,now:Long,language:String){
  val ic=currentInputConnection?:return
  val s=if(sentenceField && !privateField)candidateContext()else null
  val prior=typedGap
  typedGap=null
  var prefix=s?.before?.takeLast(128)
  if(chatCorrections==ChatCorrections.TAP && s!=null && candidateGap?.matches(s)==true){
   // A selected correction has already inserted its trailing space.
   candidateGap=null;doubleSpaceTime=-1000L;lastSpace=null
  }else if(acceptsSpaceCorrection && s!=null){
   if(candidateGap?.matches(s)==true){
    // Confirm the suggested space once, and allow a second tap to insert a period.
    lastSpace=candidateGap
    if(smartSpacing())typedGap=candidateGap?.let{TypedGap(it,1,now)}
    candidateGap=null
    doubleSpaceTime=now
   }else if(prefs.getBoolean("period",true) && now-doubleSpaceTime in 0L until 350L && lastSpace?.matches(s)==true &&
      s.before.endsWith(" ") && s.before.getOrNull(s.before.lastIndex-1)?.isLetterOrDigit()==true){
    val previous=correction?.takeIf{it.matches(s)}
    if(replaceTail(ic," ",". ") && acceptedEdit(ic,s,1,0,". "," ")){
     prefix=". "
     correction=previous?.copy(end=previous.end+1,boundary=". ")
     if(previous!=null && previous===recentCorrection)rememberCorrection(correction)
    }
    rejected=null;layoutTail=null;doubleSpaceTime=-1000L;lastSpace=null
   }else{
    val end=s.end()
    commitWordBoundary(" ",s,language)
    // Only allow a second tap to modify the space this keyboard just inserted.
    val applied=correction
    if(applied!=null)prefix=(applied.left+applied.replacement).takeLast(128)
    lastSpace=when {
     applied!=null -> CandidateGap(applied.end,(applied.left+applied.replacement+" ").takeLast(48),applied.suffix)
     end!=null -> CandidateGap(end+1,(s.before.takeLast(47)+" "),s.after.take(24))
     else -> null
    }
    // A following punctuation key can join this word even through the 123 layer.
    // Keep typed spaces literal until the next character resolves the intent.
    val anchor=lastSpace
    val previous=s.before.lastOrNull()
    typedGap=when{
     !smartSpacing() || anchor==null || !s.canComplete() || !s.selected.isNullOrEmpty() -> null
     prior?.size==1 && prior.matches(s) && now-prior.time in 0L..850L ->
      TypedGap(anchor,2,now)
     previous!=null && (previous.isLetter() || previous in "»”)]}?!….,;:") &&
        s.before.takeLastWhile{!it.isWhitespace()}.none{it in "@#/\\_="} -> TypedGap(anchor,1,now)
     else -> null
    }
    doubleSpaceTime=now
   }
  }else{
   ic.commitText(" ",1);forgetCorrections()
  }
  if(prefix!=null && layer!=0 && prefix.trimEnd().lastOrNull()?.let { it in ".,!?;:…»”)]}" }==true)layer=0
  if(updateShift)autoShift(prefix?.plus(" "))
  refresh()
 }

 private fun replaceTail(ic:InputConnection,old:CharSequence,fresh:CharSequence):Boolean{
  ic.beginBatchEdit()
  try{
   if(!ic.deleteSurroundingText(old.length,0))return false
   if(ic.commitText(fresh,1))return true
   // A rejecting editor should keep the original spelling, even if it rejects styled text.
   ic.commitText(old.toString(),1)
   return false
  }finally{ic.endBatchEdit()}
 }

  // A successful commitText may still have been filtered or truncated.
  // Validate both anchors and the actual movement before remembering any
  // feedback. Only recover a verified partial prefix at the same offset.
 private fun acceptedEdit(ic:InputConnection,s:CandidateContext,prefixLength:Int,rightLength:Int,
                          fresh:CharSequence,restore:CharSequence,now:CandidateContext=candidateContext()):Boolean{
  if(!s.contextKnown || !now.contextKnown || now.session!=s.session || now.language!=s.language || !now.selected.isNullOrEmpty() ||
     s.session!=session || ic!==currentInputConnection)return false
  if(now.after.take(24)!=s.after.drop(rightLength).take(24))return false
  val added=when{
   s.cursor!=null && now.cursor!=null->{
    val base=minOf(s.cursor.first,s.cursor.second)-prefixLength
    if(base<0)return false
    now.cursor.second-base
   }
   s.before.length<512 && now.before.length<512->now.before.length-(s.before.length-prefixLength)
   else->{
    // A legacy editor can return two full, sliding windows and no offsets.
    // Only accept a unique shift of the original text. Repeated tails cannot
    // distinguish a rejected insertion from a successful identical word.
    val left=s.before.dropLast(prefixLength)
    if(left.length<24 || now.before.length!=512 || fresh.length>128)return false
    var match=-1
    for(size in 0..fresh.length){
     val kept=now.before.length-size
     if(kept>left.length || !now.before.regionMatches(0,left,left.length-kept,kept) ||
        !now.before.endsWith(fresh.subSequence(0,size)))continue
     if(match>=0)return false
     match=size
    }
    match
   }
  }
  if(added !in 0..fresh.length || added>now.before.length)return false
  val fragment=fresh.subSequence(0,added)
  val anchor=s.before.dropLast(prefixLength).takeLast(24)
  if(!now.before.endsWith(anchor+fragment))return false
  if(added==fresh.length)return true
  if(added==0){if(restore.isNotEmpty())ic.commitText(restore,1)}
  else replaceTail(ic,fragment,restore)
  return false
 }

 private fun CharSequence.hasProtectedStyle():Boolean = this is android.text.Spanned &&
  getSpans(0,length,android.text.style.CharacterStyle::class.java).any{
   it is android.text.style.ClickableSpan || it is android.text.style.ReplacementSpan ||
     getSpanFlags(it) and android.text.Spanned.SPAN_COMPOSING!=0
  }

 /** Keep normal character formatting. Never duplicate suggestion, composing or clickable spans. */
 private fun formattedWord(ic:InputConnection,word:String,replacement:String,boundary:String,existingGap:Boolean=false,
                           suffixLength:Int=0):Pair<CharSequence,CharSequence>? {
  val src=if(existingGap){
   val tail=ic.getTextBeforeCursor(word.length+1,InputConnection.GET_TEXT_WITH_STYLES)?:return null
   if(!tail.endsWith(word+" "))return null
   if(tail is android.text.Spanned && tail.getSpans(tail.length-1,tail.length,android.text.style.CharacterStyle::class.java)
       .any{it !is android.text.style.SuggestionSpan})return null
   tail.subSequence(0,tail.length-1)
  }else if(suffixLength>0){
   val left=ic.getTextBeforeCursor(word.length-suffixLength,InputConnection.GET_TEXT_WITH_STYLES)?:return null
   val right=ic.getTextAfterCursor(suffixLength,InputConnection.GET_TEXT_WITH_STYLES)?:return null
   if(left.hasProtectedStyle() || right.hasProtectedStyle() || !right.contentEquals(word.takeLast(suffixLength)))return null
   val both=android.text.SpannableStringBuilder(left).append(right)
   // A CharacterStyle that spans the cursor is returned twice. Reunite the
   // two halves before transferring normal formatting to the replacement.
   if(left is android.text.Spanned && right is android.text.Spanned){
    for(span in left.getSpans(0,left.length,android.text.style.CharacterStyle::class.java)){
     if(left.getSpanEnd(span)==left.length && right.getSpanStart(span)==0)
      both.setSpan(span,left.getSpanStart(span),left.length+right.getSpanEnd(span),left.getSpanFlags(span))
    }
   }
   both
  }else ic.getTextBeforeCursor(word.length,InputConnection.GET_TEXT_WITH_STYLES)?:return null
  if(!src.endsWith(word) || src.hasProtectedStyle())return null
  if(src !is android.text.Spanned)return word to replacement+boundary
  val original=android.text.SpannableString(word)
  val result=android.text.SpannableString(replacement+boundary)
  val start=src.length-word.length
  for(span in src.getSpans(start,src.length,android.text.style.CharacterStyle::class.java)){
   val flags=src.getSpanFlags(span)
   if(span is android.text.style.SuggestionSpan || flags and android.text.Spanned.SPAN_COMPOSING!=0)continue
   if(span is android.text.style.ClickableSpan || span is android.text.style.ReplacementSpan)return null
   val from=(src.getSpanStart(span)-start).coerceIn(0,word.length)
   val to=(src.getSpanEnd(span)-start).coerceIn(0,word.length)
   if(from>=to)continue
   original.setSpan(span,from,to,flags)
   val a=from*replacement.length/word.length
   val b=(to*replacement.length+word.length-1)/word.length
   if(a<b)result.setSpan(span,a,b,flags)
  }
  return original to result
 }

 private fun t9Advice(dict:Lexicon?,word:String,language:String,before:String,options:TypingSettings,tail:String?):TypingAdvice{
  if(options.personal.contains(ContextLanguageModel.normalize(word)))return TypingAdvice(recognized=true)
  if(options.layout && tail!=null && before.takeLast(48)==tail && options.level!=T9Level.CAREFUL){
   val small=when(language){
    "en"->when(word){"b"->"и";"d"->"в";"z"->"я";"c"->"с";"yf"->"на";"yt"->"не";"rfr"->"как";else->null}
    "ru"->when(word){"ш"->"I";"ф"->"a";"фтв"->"and";"еру"->"the";else->null}
    else->null
   }
   if(small!=null)return TypingAdvice(small,listOf(small),changedLayout=true)
  }
  return dict?.advice(word,language,before,options.level,options.layout)?:CommonCorrections.lookup(assets,word,language,before,options.level)
 }
 private fun rejectedAt(snapshot:CandidateContext):Boolean {
  val previous=rejected?:return false
  if(!snapshot.contextKnown || !snapshot.selected.isNullOrEmpty() ||
     !snapshot.before.endsWith(previous.left) || snapshot.after.take(24)!=previous.right)return false
  if(snapshot.end()==previous.end)return true
  // The actual text after a successful undo is fresher than a cached offset.
  // Never infer an absolute position from a full (possibly clipped) window.
  return snapshot.cursor==null && snapshot.before.length<512 && snapshot.before.length==previous.end
 }
 private fun CandidateContext.editingEarlierWord()=movedCursor!=null && movedCursor==end() && after.isNotEmpty()

 private fun writingEdit(snapshot:CandidateContext,options:TypingSettings,manual:Map<String,String>,
                         language:String=snapshot.language):WritingRules.Edit? {
  if(!acceptsSpaceCorrection || !snapshot.canComplete() || snapshot.editingEarlierWord() ||
     rejectedAt(snapshot))return null
  return WritingRules.edit(snapshot.before,language,options.personal,manual.keys)
   ?.takeIf{snapshot.knowsStart(it.original.length)}
 }

 private fun commitWordBoundary(boundary:String,snapshot:CandidateContext?=null,language:String=lang){
  val ic=currentInputConnection?:return
  val s=if(acceptsSpaceCorrection || acceptsCorrections && candidateGap!=null)snapshot?:candidateContext() else null
  val end=s?.end()
  val word=s?.let{TextUnits.wordBefore(it.before)}.orEmpty()
  val skip=s!=null && (rejectedAt(s) || s.editingEarlierWord())
  movedCursor=null
  val joined=typedGap?.takeIf{boundary.length==1 && boundary[0] in ".,!?;:…" && s!=null && s.contextKnown && smartSpacing() && it.matches(s)}
  val gap=candidateGap
  val previous=correction?.takeIf{s!=null && it.boundary==" " && it.matches(s)}
  typedGap=null
  candidateGap=null
  val tail=layoutTail
  correction=null;rejected=null;layoutTail=null
  if(boundary!=" " && s!=null && s.contextKnown && (joined!=null || gap?.matches(s)==true)){
   val space=if(joined?.size==2)"  " else " "
   // A predicted space can also be the only separator before an existing word.
   val keepGap=boundary!="\n" && s.after.firstOrNull()?.isLetterOrDigit()==true
   val replacement=if(keepGap)boundary+" " else boundary
   if(!replaceTail(ic,space,replacement)){
    // Some editors support insertion but decline deletion. Keep the punctuation
    // when the original gap and cursor are still exactly where we saw them.
    if(ic===currentInputConnection && s==candidateContext())ic.commitText(boundary,1)
    return
   }
   if(!acceptedEdit(ic,s,space.length,0,replacement,space))return
   if(boundary!="\n")correction=previous?.copy(end=previous.end+replacement.length-1,boundary=replacement)
   if(keepGap && end!=null)candidateGap=CandidateGap(end+replacement.length-space.length,
      (s.before.dropLast(space.length)+replacement).takeLast(48),s.after.take(24))
   if(previous!=null && previous===recentCorrection)rememberCorrection(correction)
   return
  }
  if(!acceptsSpaceCorrection || (!prose && boundary!=" ") || s==null || end==null || word.isEmpty() || word.length>end || !s.knowsStart(word.length) || !s.canComplete() || skip) {
   ic.commitText(boundary,1)
   return
  }
  val options=typingSettings()
  val shortcuts=replacements()
  val manual=shortcuts[word]?.takeIf{(prose || options.enabled) && it.isNotBlank() && CorrectionPolicy.plainToken(s.before)}
  val edit=if(manual==null && options.enabled)writingEdit(s,options,shortcuts,language)else null
  val original=edit?.original?:word
  val preceding=s.before.dropLast(original.length)
  val cached=lastCandidateRender?.takeIf{language==s.language && it.context==s && it.dictionary===lexicon && it.settings==options && it.layoutTail==tail}?.let{preparedAdvice}
  val advice=if(edit==null && manual==null && options.enabled)cached?:t9Advice(lexicon,word,language,preceding,options,tail)else null
  val replacement=manual?:edit?.takeIf{it.automatic}?.replacement?:advice?.automatic?.takeUnless{
   options.choices.declinedTwice(language,word,it)
  }
  if(replacement.isNullOrEmpty() || replacement==original){
   if(ic.commitText(boundary,1) && manual==null && edit==null &&
       (advice?.recognized!=true || word.length>=10) &&
       ContextLanguageModel.normalize(word) !in options.personal)rememberWord(word,preceding,end,language)
   return
  }
  val styled=formattedWord(ic,original,replacement,boundary)
  if(styled==null || !replaceTail(ic,styled.first,styled.second)){
   ic.commitText(boundary,1)
   return
  }
  if(!acceptedEdit(ic,s,original.length,0,styled.second,
       android.text.SpannableStringBuilder(styled.first).append(boundary)))return
  val newEnd=end-original.length+replacement.length+boundary.length
  if(advice?.changedLayout==true && boundary==" ")layoutTail=(preceding+replacement+boundary).takeLast(48)
  correction=Correction(styled.first,replacement,newEnd,boundary,s.after.take(24),preceding.takeLast(24),manual==null,
      automaticLanguage=if(advice!=null && !advice.changedLayout && mayAdapt)language else null)
  if(manual==null){
   rememberCorrection(correction)
   // Inform editors that provide their own brief highlight. The replacement is
   // already committed, so unsupported notifications never retry the text edit.
   if(s.confirmedCursor()==end)try{
    ic.commitCorrection(CorrectionInfo(end-original.length,original,replacement))
   }catch(_:RuntimeException){}catch(_:AbstractMethodError){}
  }else rememberCorrection(null)
 }
 // Read on the IME thread. Workers retain an immutable snapshot, never the
 // mutable JSON object. A settings edit invalidates even a prepared suggestion.
 private var replacementSource:String?=null
 private var replacementWords:Map<String,String> = emptyMap()
 fun replacements():Map<String,String> {
  val raw=prefs.getString("replacements","{}")?:"{}"
  if(raw!=replacementSource){
   replacementWords=if(raw=="{}")emptyMap() else runCatching{
    val data=JSONObject(raw)
    data.keys().asSequence().associateWith{data.optString(it)}
   }.getOrDefault(emptyMap())
   replacementSource=raw
  }
  return replacementWords
 }
 // A tap after Space edits only the word behind that exact space. Never fall
 // through to ordinary completion, which would insert a second word here.
 internal fun pickCompleted(snapshot:CandidateContext,word:String,value:String){
  if(viewRetired || !acceptsCorrections || voiceActive || gestureBusy || inputQueue.isNotEmpty() ||
     value.isBlank() || word.isBlank() || snapshot!=candidateContext() ||
     !snapshot.before.endsWith(word+" ") || !snapshot.knowsStart(word.length+1) || !snapshot.canComplete() ||
     SpellingTarget.at(snapshot.before,snapshot.after)?.word!=word)return
  val end=snapshot.end()?:return
  if(value==word){
   panel.setCandidates(if(prose)lexicon?.nextWords(snapshot.before,lang).orEmpty() else emptyList(),false,snapshot=snapshot)
   return
  }
  val ic=currentInputConnection?:return
  val styled=formattedWord(ic,word,value," ",existingGap=true)?:return
  if(snapshot!=candidateContext() || !replaceTail(ic,word+" ",styled.second))return
  if(!acceptedEdit(ic,snapshot,word.length+1,0,styled.second,
      android.text.SpannableStringBuilder(styled.first).append(' '))){refresh();return}
  inputRevision++
  lastSpelling=null
  recentMarks.remove(end-word.length-1)
  forgetCorrections()
  doubleSpaceTime=-1000L
  val left=snapshot.before.dropLast(word.length+1)
  val newEnd=end-word.length+value.length
  val suffix=snapshot.after.take(24)
  correction=Correction(styled.first,value,newEnd," ",suffix,left.takeLast(24),true,
    previousChoices=if(mayAdapt)fieldChoices else null)
  if(mayAdapt)fieldChoices=fieldChoices.accept(snapshot.language,word,value)
  candidateGap=CandidateGap(newEnd,(left+value+" ").takeLast(48),suffix)
  autoShift()
  refresh()
 }
 fun pickCandidate(value:String)=applyChoice(value,null,emptyList(),null)
 internal fun pickVisible(value:String,shown:CandidateContext,options:List<String>,automatic:String?,undoFirst:Boolean=false){
  if(shown.session!=session || value !in options || viewRetired || gestureBusy || inputQueue.isNotEmpty())return
  // A partial next-word menu also contains an undo label, not a preference.
  applyChoice(value,shown,if(undoFirst)emptyList()else options,automatic)
 }
 private fun applyChoice(value:String,shown:CandidateContext?,offered:List<String>,automatic:String?){
  if(!acceptsCorrections || value.isBlank() || viewRetired)return
  val ic=currentInputConnection?:return
  val snapshot=candidateContext()
  if(!snapshot.contextKnown || shown!=null && shown!=snapshot){refreshCandidates();return}
  val end=snapshot.end()?:return
  val gesture=gestureCommit?.takeIf{it.snapshot==snapshot && it.inserted.endsWith(' ')}
  if(gesture!=null){
   // In the middle of a draft, the swipe inserted its own trailing gap.
   // Only the swipe belongs to us, never any of the word on the right.
   if(value !in gesture.options || !snapshot.before.endsWith(gesture.inserted))return
   val fresh=(if(gesture.inserted.startsWith(' '))" " else "")+value+" "
   if(fresh==gesture.inserted)return
   cancelPipeline();inputRevision++
   if(replaceTail(ic,gesture.inserted,fresh)){
    val now=candidateContext()
    if(acceptedEdit(ic,snapshot,gesture.inserted.length,0,fresh,gesture.inserted,now)){
     gestureCommit=gesture.copy(inserted=fresh,snapshot=now)
     candidateGap=CandidateGap(end+fresh.length-gesture.inserted.length,now.before.takeLast(48),now.after.take(24))
    }
   }
   refresh();return
  }
  cancelPipeline();inputRevision++
  val previous=snapshot.before;val rawPrefix=TextUnits.wordBefore(previous)
  val following=snapshot.after
  // A next-word button must never erase the following word in an existing draft.
  if(!snapshot.knowsStart(rawPrefix.length) || rawPrefix.isEmpty() && !snapshot.canComplete())return
  val edit=if(rawPrefix.isEmpty())null else writingEdit(snapshot,typingSettings(),replacements())
     ?.takeIf{value==it.replacement || value==it.original}
  val prefix=edit?.original?:rawPrefix
  val suffix=if(edit!=null || prefix.isEmpty())"" else TextUnits.wordSuffix(prefix,following)
  if(edit==null && (!CorrectionPolicy.plainToken(previous+suffix) || !SpellingPolicy.endsToken(following.drop(suffix.length))))return
  val leading=if(prefix.isEmpty()&&TextUnits.completionNeedsGap(previous))" "else ""
  val next=following.drop(suffix.length).firstOrNull()
  val consumeSpace=if(next==' ')1 else 0
  val gap=if(next==null||next==' '||(!next.isWhitespace()&&next !in ".!,?:;)]}…'’\"”»"))" "else ""
  val original=prefix+suffix
  val chosen=if(original.contains('’'))value.replace('\'','’')else value
  val styled=if(original.isNotEmpty())formattedWord(ic,original,chosen,gap,suffixLength=suffix.length)?:return else null
  val old=styled?.first?:original
  val fresh=styled?.second?:leading+chosen+gap
  correction=null;rejected=null;layoutTail=null
  candidateGap=null;typedGap=null;movedCursor=null;doubleSpaceTime=-1000L
  // Keep the user's original in place when they explicitly choose it.
  if(chosen==original && suffix.isEmpty() && consumeSpace==0){
   if(gap.isNotEmpty() && !ic.commitText(gap,1))return
  }else if(suffix.isEmpty()&&consumeSpace==0 && original.isNotEmpty()) {
   if(!replaceTail(ic,old,fresh))return
  }else{
   ic.beginBatchEdit()
   try{
    if((prefix.isNotEmpty()||suffix.isNotEmpty()||consumeSpace>0) &&
        !ic.deleteSurroundingText(prefix.length,suffix.length+consumeSpace))return
    if(!ic.commitText(fresh,1)) {
     ic.commitText(android.text.SpannableStringBuilder(old).append(if(consumeSpace==1)" "else ""),1)
     return
    }
   }finally{ic.endBatchEdit()}
  }
  if(!acceptedEdit(ic,snapshot,prefix.length,
      suffix.length+consumeSpace,fresh,android.text.SpannableStringBuilder(old).append(if(consumeSpace==1)" "else ""))){
   refresh();return
  }
  if(gap==" "){
   val left=(previous.dropLast(prefix.length)+leading+chosen+gap).takeLast(48)
   candidateGap=CandidateGap(end-prefix.length+leading.length+chosen.length+1,left,following.drop(suffix.length+consumeSpace).take(24))
  }
  val manual=replacements()
  val learn=shown!=null && offered.isNotEmpty() && mayAdapt && prefs.getBoolean("suggestions",true) &&
       edit==null && suffix.isEmpty() && gap==" " && !snapshot.editingEarlierWord() &&
        original !in manual && offered.none{it in manual}
  val previousChoices=if(learn)fieldChoices else null
  if(learn){
   if(chosen==original){
    if(automatic!=null)fieldChoices=fieldChoices.decline(lang,original,automatic)
   }else{
    fieldChoices=fieldChoices.accept(lang,original,chosen)
    if(automatic==null){
     // The first button for an unfinished word means "keep my spelling".
     // It is never a completion and it never changes position.
     val menu=if(original.isEmpty())offered else offered.drop(1)
     FieldChoices.pick(lang,original.isEmpty(),menu,chosen)?.let{fieldChoices=fieldChoices.prefer(it)}
    }
   }
  }
  if(original.isNotEmpty()&&original!=chosen&&gap==" " && leading.isEmpty()){
   correction=Correction(old,chosen,end-prefix.length+chosen.length+1,
    suffix=following.drop(suffix.length+consumeSpace).take(24),left=previous.dropLast(prefix.length).takeLast(24),
    offerUndo=edit!=null,existingSpace=consumeSpace==1,previousChoices=previousChoices)
  }
  autoShift();refresh()
 }

 fun keepPersonalWord(raw:String){
  if(!alive || viewRetired || !acceptsSpaceCorrection || !PersonalWords.allowed(raw))return
  val key=ContextLanguageModel.normalize(raw)
  val old=prefs.getStringSet("personalWords",emptySet()).orEmpty()
  val forms=prefs.getStringSet(PersonalWords.FORMS,emptySet()).orEmpty()
  val updated=forms.filterTo(linkedSetOf()){ContextLanguageModel.normalize(it)!=key}
  updated.add(raw)
  prefs.edit().putStringSet("personalWords",old+key).putStringSet(PersonalWords.FORMS,updated).apply()
  haptic()
  candidateRefreshTask?.let{handler.removeCallbacks(it)}
  suggestionTicket++
  lastCandidateRender=null
  panel.showTransientMessage("Слово добавлено в словарь")
  scheduleSpelling(candidateContext(),SpellingResult.NONE)
 }
 fun insertEmoji(value:String){
  if(viewRetired || !alive || value.isEmpty())return
  if(gestureBusy||drainScheduled||inputQueue.isNotEmpty())enqueue(InputAction.Emoji(value))else insertEmojiNow(value)
 }
 private fun insertEmojiNow(value:String){
  if(viewRetired || !alive)return
  gestureCommit=null;forgetCorrections();inputRevision++
  if(currentInputConnection?.commitText(value,1)!=true || privateField)return
  val old=prefs.getString("recent","").orEmpty().split(',')
  prefs.edit().putString("recent",(listOf(value)+old.filter{it.isNotBlank()&&it!=value}).take(48).joinToString(",")).apply()
 }

 fun refreshCandidates(){
  if(!alive||viewRetired||!::panel.isInitialized||spellingEdit)return
  candidateRefreshTask?.let{handler.removeCallbacks(it)}
  val ticket=++suggestionTicket;val generation=session
  val task=Runnable{candidateRefreshTask=null;collectCandidates(ticket,generation)};candidateRefreshTask=task
  handler.postDelayed(task,24)
  reviewTask?.let{handler.removeCallbacks(it)};reviewTask=null
  if(closedWords.isNotEmpty()){
   if(!acceptsSpaceCorrection || !prefs.getBoolean("spellcheck",true))closedWords.clear()
   else reviewTask=Runnable{reviewClosedWords(ticket,generation)}.also{handler.postDelayed(it,155)}
  }
 }
 private fun collectCandidates(ticket:Int,generation:Int){
  if(!alive||ticket!=suggestionTicket||generation!=session||!::panel.isInitialized || gestureBusy)return
  val showSuggestions=prefs.getBoolean("suggestions",true)
  val checkSpelling=prefs.getBoolean("spellcheck",true)
  val resync=pendingCaseSync && (sentenceField || wordCaseField) && !manualCase && !privateField &&
      selectedStart==selectedEnd && inputQueue.isEmpty() && !drainScheduled
  if(!showSuggestions && !checkSpelling && gestureCommit==null && recentMarks.isEmpty() &&
     !prefs.getBoolean("autocorrect",true) && prose){
   if(resync){
    val old=shift
    autoShift()
    if(shift!=old)panel.updateKeys()
   }
   pendingCaseSync=false
   lastCandidateRender=null
   preparedAdvice=null
   panel.setCandidates(emptyList())
   return
  }
  val current=if(acceptsCorrections)candidateContext()else null
  if(resync){
   // A paste, app-side edit, or cursor move can change the next letter's case.
   // Reuse the live surrounding text, never the offset of a delayed callback.
   val old=shift
    autoShift(current?.before?.takeUnless{it.isEmpty() && current.cursor==null && selectedStart>0})
   if(shift!=old)panel.updateKeys()
  }
  pendingCaseSync=false
  val snapshot=current?:run{panel.setCandidates(emptyList());return}
  gestureCommit?.let{
   if(it.snapshot==snapshot && it.inserted.endsWith(' ')){
    panel.setCandidates(it.options,snapshot=snapshot)
    return
   }
  }
  val context=snapshot.before
  val prefix=TextUnits.wordBefore(context)
  val predict=prose && showSuggestions
  val showCorrection=acceptsSpaceCorrection && showSuggestions
  val options=typingSettings()
  val tail=layoutTail
  val revisit=if(showSuggestions)correctionUnderCursor(snapshot)else null
  val undo=revisit?:correction?.takeIf{it.offerUndo && it.matches(snapshot)}
  val renderKey=CandidateRenderKey(snapshot,showSuggestions,checkSpelling,prefs.getString("replacements","{}")?:"{}",lexicon,panel.candidateLayoutRevision,options,rejected,undo,tail)
  if(renderKey==lastCandidateRender)return
  preparedAdvice=null
  if(!snapshot.contextKnown || snapshot.end()==null || !snapshot.knowsStart(prefix.length)){
   panel.setCandidates(emptyList(),snapshot=snapshot)
   lastCandidateRender=renderKey
   return
  }
  val dictionary=lexicon
  val manual=replacements()
  if(revisit!=null){
   panel.setCandidates(listOf(revisit.original.toString()),false,snapshot=snapshot,undoFirst=true)
   lastCandidateRender=renderKey
   return
  }
  if(prefix.isEmpty()){
   val next=if(predict && snapshot.canComplete() && CorrectionPolicy.plainToken(context)){
    val available=(dictionary?.nextWords(context,lang)?:NextWords.predict(context,lang)).map{
     WritingRules.completion(it,lang,context,options.personal)
    }.distinct()
    options.choices.rank(lang,true,available)
   }else emptyList()
   val original=if(predict || !prose)undo?.original?.toString() else null
   val row=if(original==null)next else listOf(original)+next.filter{it!=original}.take(2)
   val target=SpellingTarget.at(snapshot.before,snapshot.after)
   // Never put next-word buttons under the finger while a correction for
   // the same snapshot is still being decided.
   val waitForReview=(predict || !prose) && checkSpelling && dictionary!=null && undo==null &&
       target?.endFromCursor == -1 && snapshot.before.endsWith(" ") && snapshot.canComplete()
   if(!waitForReview)panel.setCandidates(row,false,snapshot=snapshot,undoFirst=original!=null)
   if(target!=null&&dictionary!=null && undo==null)worker.execute{
    if(ticket!=suggestionTicket||generation!=session)return@execute
    val errors=if(checkSpelling) {
     val advice=t9Advice(dictionary,target.word,snapshot.language,target.preceding,options,null)
     dictionary.spellingResult(target.word,snapshot.language,target.preceding,manual.keys+options.personal,advice,
       snapshot.before.takeLast(-target.endFromCursor)+snapshot.after)
    }else SpellingResult.NONE
    handler.post{if(alive&&ticket==suggestionTicket&&generation==session&&snapshot==candidateContext()){
     lastCandidateRender=renderKey
     if(waitForReview && errors.misspelled && errors.alternatives.isNotEmpty()){
      panel.setCandidates(listOf(target.word)+errors.alternatives.take(2),misspelled=true,
       snapshot=snapshot,previousWord=target.word,canSave=acceptsSpaceCorrection && PersonalWords.allowed(target.word))
     }else if(waitForReview)panel.setCandidates(row,false,snapshot=snapshot)
     scheduleSpelling(snapshot,errors)
    }}
   } else lastCandidateRender=renderKey
   return
  }
  val suffix=TextUnits.wordSuffix(prefix,snapshot.after)
  val word=prefix+suffix
  val preceding=context.dropLast(prefix.length)
  val language=lang
  val dict=dictionary
  val edit=if(suffix.isEmpty())writingEdit(snapshot,options,manual)else null
  if(edit!=null){
   val automatic=edit.replacement.takeIf{edit.automatic && options.enabled}
   val row=if(showCorrection)listOf(edit.original,edit.replacement)else emptyList()
   panel.setCandidates(row,snapshot=snapshot,automatic=automatic,
    canSave=edit.original==word && PersonalWords.allowed(word))
   lastCandidateRender=renderKey
   scheduleSpelling(snapshot,SpellingResult.NONE)
   return
  }
  if(!CorrectionPolicy.plainToken(context+suffix) || !SpellingPolicy.endsToken(snapshot.after.drop(suffix.length))){
   panel.setCandidates(emptyList(),snapshot=snapshot)
   lastCandidateRender=renderKey
   scheduleSpelling(snapshot,SpellingResult.NONE)
   return
  }
  val canRewrite=acceptsSpaceCorrection && (prose || options.enabled) && suffix.isEmpty() && snapshot.canComplete() && !snapshot.editingEarlierWord() &&
      !rejectedAt(snapshot)
  if(dict==null){
   val quick=t9Advice(null,word,language,preceding,options,tail)
   val choice=if(canRewrite)manual[word]?.takeIf{it.isNotBlank()}?:quick.automatic?.takeIf{options.enabled}else null
   val automatic=choice?.takeUnless{word !in manual && options.choices.declinedTwice(language,word,it)}
   if(choice!=null && showCorrection)panel.setCandidates(listOf(word,choice),snapshot=snapshot,automatic=automatic,canSave=word !in manual && PersonalWords.allowed(word))
   else panel.setCandidates(emptyList())
   return
  }
  val useSaved=predict && mayAdapt && options.forms.isNotEmpty() && suffix.isEmpty() &&
     word !in manual && !snapshot.editingEarlierWord() && snapshot.canComplete() &&
     currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)!=EditorInfo.IME_ACTION_SEARCH &&
     (preceding.isEmpty() || preceding.last().isWhitespace() || preceding.last() in "«“‘\"([{")
  worker.execute{
   if(ticket!=suggestionTicket||generation!=session)return@execute
   val advice=t9Advice(dict,word,language,preceding,options,tail)
   val spelling=if(checkSpelling)dict.spellingResult(word,language,preceding,manual.keys+options.personal,advice,
    snapshot.after.drop(suffix.length))else SpellingResult.NONE
   val offer=if(canRewrite)manual[word]?.takeIf{it.isNotBlank()}?:advice.automatic?.takeIf{options.enabled}else null
   val automatic=offer?.takeUnless{word !in manual && options.choices.declinedTwice(language,word,it)}
   val words=if(spelling.misspelled)spelling.alternatives else if(predict)
     dict.suggestionsFor(word,language,manual.keys,preceding,advice).map{
      if(it in manual || it==offer)it else WritingRules.completion(it,language,preceding,options.personal)
     }else emptyList()
   val emoji=if(predict&&!spelling.misspelled&&offer==null && CorrectionPolicy.plainToken(context))EmojiKeywordsCache.get(this).suggest(word)?.let{icon->prefs.getString("tone_$icon",icon)}else null
   val saved=if(useSaved && emoji==null)PersonalWords.completion(word,language,options.personal,options.forms)else null
   val alternatives=if(saved==null)(listOfNotNull(offer)+words).filter{it!=word}.distinct()
    else {
     // Preserve the advertised correction and the first spelling alternative.
     // A personal completion is never substituted on Space.
     val first=offer?:words.firstOrNull()?.takeIf{spelling.misspelled}
     (listOfNotNull(first,saved)+words).filter{it!=word}.distinctBy(ContextLanguageModel::normalize)
    }
   val visible=if(predict && offer==null && !spelling.misspelled && emoji==null && suffix.isEmpty() && word !in manual)
    options.choices.rank(language,false,alternatives.take(2)) else alternatives.take(2)
   val result=if(!predict && spelling.alternatives.isEmpty() && !(showCorrection && automatic!=null))emptyList()
    else if(emoji!=null)listOf(word)+alternatives.take(1)+emoji
    else listOf(word)+visible
   handler.post{if(alive&&ticket==suggestionTicket&&generation==session&&snapshot==candidateContext()){
    lastCandidateRender=renderKey
    preparedAdvice=advice
    panel.setCandidates(result,misspelled=spelling.misspelled,snapshot=snapshot,
     automatic=automatic,canSave=acceptsSpaceCorrection && word !in manual && !options.personal.contains(ContextLanguageModel.normalize(word)) &&
       PersonalWords.allowed(word) && (spelling.misspelled || automatic!=null))
    scheduleSpelling(snapshot,spelling)
   }}
  }
 }
 private fun scheduleSpelling(snapshot:CandidateContext,result:SpellingResult){
  spellingRefreshTask?.let{handler.removeCallbacks(it)}
  val task=Runnable{
   spellingRefreshTask=null
   if(alive)SpellingTarget.at(snapshot.before,snapshot.after)?.let{styleWord(snapshot,it,result,snapshot.language)}
  }
  spellingRefreshTask=task
  handler.postDelayed(task,72)
 }
 internal fun applySpelling(snapshot:CandidateContext,alternatives:List<String>){
  val target=SpellingTarget.at(snapshot.before,snapshot.after)?:return
  styleWord(snapshot,target,SpellingResult.fromSuggestions(alternatives),snapshot.language)
 }
 private fun styleWord(snapshot:CandidateContext,target:SpellingTarget,review:SpellingResult,language:String) {
  if(!snapshot.contextKnown || !alive || !acceptsCorrections || spellingEdit || gestureBusy || voiceActive ||
     !snapshot.selected.isNullOrEmpty() || snapshot.session!=session || snapshot.language!=lang)return
  val cursor=snapshot.confirmedCursor()?:return
  if(!snapshot.knowsStart(-target.startFromCursor))return
  val start=cursor+target.startFromCursor
  val end=cursor+target.endFromCursor
  val word=target.word
  if(start<0 || end-start!=word.length || word.length !in 1..32)return
  val result=if(prefs.getBoolean("spellcheck",true))review else SpellingResult.NONE
  val owned=recentMarks[start]
  if(!result.misspelled && owned==null)return
  if(snapshot!=candidateContext())return
  val ic=currentInputConnection?:return
  val left=ic.getTextBeforeCursor(-target.startFromCursor,InputConnection.GET_TEXT_WITH_STYLES)?:return
  val right=if(target.endFromCursor>0)ic.getTextAfterCursor(target.endFromCursor,InputConnection.GET_TEXT_WITH_STYLES)?:return else ""
  val source=android.text.SpannableStringBuilder().append(left).append(right)
  val from=left.length+target.startFromCursor
  val until=left.length+target.endFromCursor
  if(from<0 || until>source.length || source.subSequence(from,until).toString()!=word)return
  val styled=android.text.SpannableString(word)
  var cleanOld=false
  var exact=false
  for(span in source.getSpans(from,until,android.text.style.CharacterStyle::class.java)){
   val flags=source.getSpanFlags(span)
   if(span is android.text.style.ClickableSpan || span is android.text.style.ReplacementSpan ||
      flags and android.text.Spanned.SPAN_COMPOSING!=0)return
   val a=source.getSpanStart(span)-from
   val b=source.getSpanEnd(span)-from
   if(span is android.text.style.SuggestionSpan){
    if(span.localeObject?.language==language && span.flags and android.text.style.SuggestionSpan.FLAG_MISSPELLED!=0){
     if(a==0 && b==word.length && span.suggestions.toList()==result.alternatives)exact=true
     cleanOld=true
    }
    continue
   }
   if(a<0 || b>word.length)return
   if(b>a)styled.setSpan(span,a,b,flags)
  }
  if(!result.misspelled && !cleanOld){recentMarks.remove(start);return}
  if(result.misspelled && exact && owned==(word to result))return
  val signature=SpellingSignature(snapshot,start,result)
  if(signature==lastSpelling)return
  if(result.misspelled){
   val flags=android.text.style.SuggestionSpan.FLAG_MISSPELLED or
       (if(result.alternatives.isEmpty())0 else android.text.style.SuggestionSpan.FLAG_EASY_CORRECT)
   styled.setSpan(android.text.style.SuggestionSpan(this,Locale(language),result.alternatives.toTypedArray(),flags,null),
     0,word.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
  }
  if(snapshot!=candidateContext() || snapshot.confirmedCursor()!=cursor || ic!==currentInputConnection)return
  spellingEdit=true
  try{
   ic.beginBatchEdit()
   // A single replacement adds styling without ever deleting the user's word.
   // An exact existing SuggestionSpan can survive replacing identical text.
   val restored=if(Build.VERSION.SDK_INT>=34 && !cleanOld){
    ic.replaceText(start,end,styled,1,null)
   }else if(ic.setComposingRegion(start,end) || ic.setSelection(start,end)){
    val reset=cleanOld && owned!=null
    val ready=!reset || ic.commitText("",1)
    val sent=ready && ic.commitText(styled,1)
    if(reset && ready && !sent)ic.commitText(word,1)
    ic.finishComposingText()
    sent
   }else false
   ic.setSelection(cursor,cursor)
   if(restored){
    if(result.misspelled){
     recentMarks[start]=word to result
     if(recentMarks.size>12)recentMarks.remove(recentMarks.keys.first())
    }else recentMarks.remove(start)
    lastSpelling=signature
   }
  }finally{ic.endBatchEdit();spellingEdit=false}
 }
 fun swipe(trace:List<Char>,samples:List<GesturePoint>?=null,layout:GestureLayout?=null){
  if(viewRetired)return
  lastShiftTime=-1000L
  val action=InputAction.Swipe(trace.toList(),samples?.toList(),layout,lang,shift,shiftRevision)
  if(shift==1){shift=0;panel.updateKeys()}
  if(gestureBusy||drainScheduled||inputQueue.isNotEmpty())enqueue(action)else startGesture(action)
 }
 private fun discardFailedGestureActions(){
  // A queued Delete was meant to undo the swipe, and a queued Enter may
  // send a draft. Neither is safe until the user sees the failed insertion.
  inputQueue.removeAll{it is InputAction.Tap && (it.value==KeyboardModel.DELETE || it.value==KeyboardModel.ENTER)}
 }
 private fun startGesture(action:InputAction.Swipe){
  if(privateField||!prose||action.trace.size<2){scheduleDrain();return}
  val generation=session;val token=++pipelineToken;val origin=candidateContext();val language=action.language
  // Punctuation ahead of this gesture in the queue may have activated one-shot Shift.
  val sameModifier=action.shiftRevision==shiftRevision
  val caps=if(sameModifier && action.caps==0)shift else action.caps
  if(sameModifier && shift==1){shift=0;panel.updateKeys()}
  gestureBusy=true;gestureCommit=null;forgetCorrections();panel.setCandidates(emptyList())
  worker.execute {
   val values=runCatching{val dictionary=lexicon?:LexiconCache.get(this).also{lexicon=it}
    if(action.samples!=null&&action.layout!=null)dictionary.spatialGesture(action.samples,action.layout,language)else dictionary.gesture(action.trace,language)
   }.getOrDefault(emptyList())
   handler.post {
    if(!alive||generation!=session||token!=pipelineToken)return@post
    gestureBusy=false
    val current=candidateContext()
    // A queued globe key may change the layout while this swipe is decoding.
    if(origin.before!=current.before || origin.after!=current.after || origin.selected!=current.selected ||
       origin.cursor!=current.cursor){inputQueue.clear();panel.showTransientMessage("Курсор перемещён — повторите слово");return@post}
    val ic=currentInputConnection
    if(values.isNotEmpty()&&ic!=null){
     val contextBefore=origin.before
     val gap=contextBefore.lastOrNull()?.isLetterOrDigit()==true
     val preceding=if(gap)contextBefore+" " else contextBefore
     val options=typingSettings()
     val rendered=values.map{
      when{
       caps==2->it.uppercase()
       caps==1->it.replaceFirstChar{c->c.titlecase()}
       options.enabled->WritingRules.completion(it,language,preceding,options.personal)
       else->it
      }
     }
     val separateRight=origin.after.firstOrNull()?.isLetterOrDigit()==true
     val inserted=(if(gap)" "else "")+rendered[0]+(if(separateRight)" "else "")
     val selected=if(origin.selected.isNullOrEmpty())"" else ic.getSelectedText(InputConnection.GET_TEXT_WITH_STYLES)
     if(selected==null || selected.hasProtectedStyle() || !selected.contentEquals(origin.selected.orEmpty())){
       discardFailedGestureActions();refresh();scheduleDrain();return@post
     }
     if(ic.commitText(inserted,1)){
      val snapshot=candidateContext()
      // A filter can reject a swipe even if the draft already ends in that
      // exact word. Require real cursor movement before arming word deletion.
      if(acceptedEdit(ic,current,0,0,inserted,selected,snapshot)){
       gestureCommit=GestureCommit(inserted,snapshot,rendered)
       if(separateRight)snapshot.end()?.let{candidateGap=CandidateGap(it,snapshot.before.takeLast(48),snapshot.after.take(24))}
       panel.updateKeys();panel.setCandidates(rendered,snapshot=snapshot)
       }else{discardFailedGestureActions();refresh()}
      }else{discardFailedGestureActions();refresh()}
     }else{
      discardFailedGestureActions()
      panel.showTransientMessage("Не удалось распознать слово")
     }
    scheduleDrain()
   }
  }
 }

 fun moveCursor(dx:Int,dy:Int,anchor:Int?){
  if(gestureBusy||inputQueue.isNotEmpty())cancelPipeline()
  gestureCommit=null
  val ic=currentInputConnection?:return
  if(selectedEnd<0 || selectedStart<0)return
  forgetCorrections(keepRecent=true)
  if(dy!=0){ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,if(dy<0)KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN));ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP,if(dy<0)KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN));return}
  if(dx==0)return
  // Editors return text *outside* the selection. When going back towards the
  // anchor, walk the selected graphemes first, including entire emoji sequences.
  val left=dx<0
  val towardAnchor=if(left)selectedEnd>selectedStart else selectedEnd<selectedStart
  val selected=if(towardAnchor){
   val value=ic.getSelectedText(0)?.toString()?:return
   if(value.length!=kotlin.math.abs(selectedStart-selectedEnd))return
   value
  }else ""
  val text=if(left)before(2048)+selected else selected+after(2048)
  val iterator=android.icu.text.BreakIterator.getCharacterInstance()
  iterator.setText(text)
  val start=if(left)iterator.last()else iterator.first()
  var at=start
  for(step in 0 until kotlin.math.abs(dx)){
   val next=if(left)iterator.previous()else iterator.next()
   if(next<0)break
   at=next
  }
  val target=selectedEnd+at-start
  if(target<0 || target==selectedEnd || !ic.setSelection(anchor?:target,target))return
  selectedStart=anchor?:target;selectedEnd=target
  if(anchor==null){movedCursor=target;autoShift();panel.updateKeys()}
 }
 fun openSettings(){cancelPipeline();requestHideSelf(0);startActivity(Intent(this,SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
 override fun onFinishInputView(finishingInput:Boolean){
  viewRetired=true
  fieldChoices=FieldChoices.EMPTY
  suggestionTicket++
  candidateRefreshTask?.let{handler.removeCallbacks(it)}
  candidateRefreshTask=null
  cancelContacts()
  cancelPipeline()
  cancelSpelling()
  cancelVoice()
  forgetCorrections()
  clearInlineAutofill()
  if(::panel.isInitialized)panel.forgetCandidates()
  super.onFinishInputView(finishingInput)
 }
 fun voice(){
  if(!alive || viewRetired)return
  if(gestureBusy||drainScheduled){enqueue(InputAction.Tap(KeyboardModel.VOICE,shiftRevision,SystemClock.uptimeMillis(),lang));return}
  gestureCommit=null
  if(privateField){Toast.makeText(this,"Голосовой ввод отключён в защищённом поле",Toast.LENGTH_SHORT).show();return}
  if(voiceActive){stopVoice();return}
  if(!alive||!::panel.isInitialized||currentInputConnection==null||currentInputEditorInfo==null)return
  if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
   startActivity(Intent(this,VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
   return
  }
  try{
   if(!android.speech.SpeechRecognizer.isRecognitionAvailable(this)){
    panel.showTransientMessage("Сервис распознавания речи не установлен")
    return
   }
   val generation=session
   val local=Build.VERSION.SDK_INT>=31&&android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
   val recognizer=if(local)android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                  else android.speech.SpeechRecognizer.createSpeechRecognizer(this)
   val snapshot=candidateContext()
   speech=recognizer
   voiceActive=true
   fun current()=alive&&voiceActive&&!privateField&&generation==session&&speech===recognizer
   panel.showVoiceStatus(if(local)"Слушаю на устройстве · Остановить"else "Голосовой сервис · Остановить")
   recognizer.setRecognitionListener(object:android.speech.RecognitionListener{
    override fun onReadyForSpeech(b:Bundle){}
    override fun onBeginningOfSpeech(){}
    override fun onRmsChanged(r:Float){}
    override fun onBufferReceived(b:ByteArray){}
    override fun onEndOfSpeech(){if(current())panel.showVoiceStatus("Распознаю… · Остановить")}
    override fun onEvent(t:Int,b:Bundle){}
    override fun onPartialResults(b:Bundle){
     if(current())panel.showVoiceStatus(b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?:"Слушаю…")
    }
    override fun onResults(b:Bundle){
     if(!current())return
     val value=b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
     val inserted=commitDictation(snapshot,value)
     cancelVoice()
     if(inserted)refresh() else panel.showTransientMessage(if(value.isNullOrBlank())"Речь не распознана"else "Поле изменилось. Повторите диктовку")
    }
    override fun onError(code:Int){
     if(!current())return
     cancelVoice()
     panel.showTransientMessage("Речь не распознана. Попробуйте ещё раз")
    }
   })
   recognizer.startListening(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,if(lang=="ru")"ru-RU"else "en-US")
    .putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS,true))
  }catch(e:RuntimeException){
   cancelVoice()
   panel.showTransientMessage("Диктовка сейчас недоступна")
  }
 }
 internal fun commitDictation(snapshot:CandidateContext,value:String?):Boolean{
  if(!alive||!voiceActive||privateField||value.isNullOrBlank()||snapshot.session!=session||snapshot!=candidateContext())return false
  forgetCorrections()
  return currentInputConnection?.commitText(value,1)==true
 }
 fun stopVoice(){
  if(!voiceActive){refresh();return}
  try{speech?.stopListening()}catch(e:RuntimeException){cancelVoice();refresh()}
 }
 private fun cancelVoice(){
  voiceActive=false
  val old=speech?:return
  speech=null
  runCatching{old.cancel()}
  runCatching{old.destroy()}
 }
}

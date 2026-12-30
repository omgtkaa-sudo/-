package ru.omgtka.keyboard

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.accessibility.*
import android.widget.*
import java.util.Locale
import kotlin.math.*

internal fun imeBottomPadding(navigation:Int,overlay:Int,alreadyReserved:Int):Int =
 (max(navigation,overlay)-alreadyReserved.coerceAtLeast(0)).coerceAtLeast(0)

class KeyboardPanel(val ime:KeyboardService):LinearLayout(ime) {
 val density=resources.displayMetrics.density
 fun dp(n:Float)=n*density
 private val appearance get()=KeyboardAppearance.of(ime.dark())
 val backgroundColor get()=appearance.bottom
 val keyColor get()=appearance.key
 val ink get()=appearance.ink
 val muted get()=appearance.secondary
 val actionColor get()=appearance.modifier
 val accent get()=appearance.link
 private val symbols=KeySymbols()
 private val addMark=SuggestionMark(false)
 private val undoMark=SuggestionMark(true)
 lateinit var keys:KeysView;private lateinit var candidateRow:LinearLayout;private lateinit var content:LinearLayout
 private val candidateButtons=ArrayList<TextView>()
 private var candidateValues=emptyList<String>()
 private var candidateUndo=false
 private var suggestedChange:String?=null
 private var candidateOriginal=false
 private var completedWord:String?=null
 private var candidateRevision=0
 private var candidateCanSave=false
 private var candidateAddSlot=false
 private val regularCandidateFont=Typeface.create("sans-serif",Typeface.NORMAL)
 private val emphasizedCandidateFont=Typeface.create("sans-serif-medium",Typeface.NORMAL)
 private val candidateDividerColor get()=if(ime.dark())0x4CEDEDF4 else 0x45555767
 private var candidateContext:KeyboardService.CandidateContext?=null
 var candidateLayoutRevision=0;private set
 private var inlineViews=emptyList<View>()
 fun setInlineSuggestions(views:List<View>){
  // An empty provider response must not erase the spelling row while typing.
  if(views.isEmpty() && inlineViews.isEmpty())return
  inlineViews=views.take(3)
  if(::candidateRow.isInitialized&&emojiView==null&&!ime.voiceActive){
   candidateLayoutRevision++;candidateRow.removeAllViews();candidateButtons.clear()
   if(inlineViews.isNotEmpty())renderInlineSuggestions()
  }
 }
 fun forgetCandidates(){
  candidateRevision++
  completedWord=null
  suggestedChange=null
  candidateContext=null
  candidateValues=emptyList()
  candidateButtons.clear()
  candidateRow.removeAllViews()
  candidateLayoutRevision++
 }
 private fun renderInlineSuggestions(){
  if(inlineViews.isEmpty()||candidateRow.childCount>0)return
  val scroll=HorizontalScrollView(context).apply{isHorizontalScrollBarEnabled=false;contentDescription="Автозаполнение"}
  val row=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6f).toInt(),0,dp(6f).toInt(),0)}
  inlineViews.forEach{view->(view.parent as? ViewGroup)?.removeView(view);row.addView(view,LayoutParams(-2,dp(40f).toInt()).apply{marginEnd=dp(6f).toInt()})}
  scroll.addView(row,ViewGroup.LayoutParams(-2,-1));candidateRow.addView(scroll,LayoutParams(-1,-1))
 }
 private var emojiView:LinearLayout?=null
 private var searchKeys:KeysView?=null
 private var tonePicker:PopupWindow?=null
 internal fun closeTones(){tonePicker?.dismiss();tonePicker=null}
 private val dismissTransient=Runnable{
  if(!ime.isDecodingGesture && !ime.voiceActive){candidateLayoutRevision++;ime.refreshCandidates()}
 }
 private fun retireGrids(){
  closeTones()
  ime.handler.removeCallbacks(dismissTransient)
  if(::keys.isInitialized)keys.retire()
  searchKeys?.retire()
 }
 private val previewBounds=Rect()
 override fun dispatchDraw(canvas:Canvas){
  val grid=if(emojiView!=null)searchKeys else keys
  val host=grid?.parent as? ViewGroup
  if(grid==null || host==null || host.parent!==this || grid.visibility!=VISIBLE || host.visibility!=VISIBLE ||
     grid.pressed==null || grid.width==0 || grid.height==0)return super.dispatchDraw(canvas)
  // Use the area above the keys without moving the editor, keyboard or touch targets.
  previewBounds.set(0,0,grid.width,grid.height)
  offsetDescendantRectToMyCoords(grid,previewBounds)
  val box=grid.previewBox(previewBounds)?:return super.dispatchDraw(canvas)
  val left=previewBounds.left+box.left
  val right=previewBounds.left+box.right
  val clip=canvas.save()
  if(emojiView==null && previewBounds.top+box.top<candidateRow.bottom){
   // Skip a covered label as a whole for this frame. Keep the row measured and
   // do not touch button state, accessibility, or the layout of other words.
   for(i in 0 until candidateRow.childCount){
    val child=candidateRow.getChildAt(i)
    val line=(child as? TextView)?.layout
    val half=if(child is EmptyStrip && child.text.isEmpty())dp(18f)
    else if(line!=null && line.lineCount>0 && (child.tag==0 || child is EmptyStrip))
     min(child.width*.5f,line.getLineWidth(0)*.5f+dp(3f)) else child.width*.5f
    val center=candidateRow.left+child.left+child.width*.5f
    if(center+half>left-dp(1f) && center-half<right+dp(1f))
     canvas.clipOutRect(candidateRow.left+child.left,candidateRow.top,candidateRow.left+child.right,candidateRow.bottom)
   }
  }
  super.dispatchDraw(canvas)
  canvas.restoreToCount(clip)
  val save=canvas.save()
  canvas.translate(previewBounds.left.toFloat(),previewBounds.top.toFloat())
  grid.drawKeyPreview(canvas,box)
  canvas.restoreToCount(save)
 }
 private val emojiTypeface by lazy { Typeface.createFromAsset(context.assets,"fonts/NotoColorEmoji.ttf") }
 var trackpadActive=false
 private var dismissEligible=false;private var dismissing=false;private var dismissX=0f;private var dismissY=0f
 fun resetDismissGesture(){animate().cancel();translationY=0f;dismissEligible=false;dismissing=false}
 private fun beginDismiss(event:MotionEvent):Boolean {
  if(!dismissEligible || event.pointerCount!=1)return false
  val dx=event.rawX-dismissX;val dy=event.rawY-dismissY
  if(abs(dx)>dp(20f)||dy< -dp(12f))dismissEligible=false
  else if(dy>dp(40f)&&dy>abs(dx)*1.5f){
   dismissing=true;cancelGesture()
   return true
  }
  return false
 }
 override fun onInterceptTouchEvent(event:MotionEvent):Boolean{
  when(event.actionMasked){
   MotionEvent.ACTION_DOWN->{resetDismissGesture();dismissX=event.rawX;dismissY=event.rawY;dismissEligible=event.y<=dp(42f)&&!trackpadActive}
   MotionEvent.ACTION_POINTER_DOWN->{dismissEligible=false}
   MotionEvent.ACTION_MOVE->if(beginDismiss(event))return true
   MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{dismissEligible=false}
  }
  return super.onInterceptTouchEvent(event)
 }
 override fun onTouchEvent(event:MotionEvent):Boolean{
  // An empty strip has no clickable child. Once we accept its DOWN the
  // following events arrive here, bypassing onInterceptTouchEvent.
  if(!dismissing){
   if(!dismissEligible)return super.onTouchEvent(event)
   when(event.actionMasked){
    MotionEvent.ACTION_MOVE->beginDismiss(event)
    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN->dismissEligible=false
   }
   if(!dismissing)return true
  }
  when(event.actionMasked){
   MotionEvent.ACTION_MOVE->translationY=(event.rawY-dismissY).coerceIn(0f,height.toFloat())
   MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
    val hide=event.actionMasked==MotionEvent.ACTION_UP && event.rawY-dismissY>=dp(64f)
    dismissing=false;dismissEligible=false
    if(hide)ime.dismissFromSwipe()
    else if(!android.animation.ValueAnimator.areAnimatorsEnabled())resetDismissGesture()
    else animate().translationY(0f).setDuration(120).start()
   }
   MotionEvent.ACTION_POINTER_DOWN->{resetDismissGesture()}
  }
  return true
 }
 init{orientation=VERTICAL;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO;isFocusable=false;rebuild()}
 // The system can draw navigation controls in the IME window. Reserve only the
 // part that actually overlaps our panel. Some vendors already inset its parent.
 private val windowPosition=IntArray(2)
 private val syncBar=ViewTreeObserver.OnGlobalLayoutListener { syncNavigationInset() }
 override fun onAttachedToWindow(){
  super.onAttachedToWindow()
  viewTreeObserver.addOnGlobalLayoutListener(syncBar)
  requestApplyInsets()
 }
 override fun onDetachedFromWindow(){
  if(viewTreeObserver.isAlive)viewTreeObserver.removeOnGlobalLayoutListener(syncBar)
  retireGrids()
  super.onDetachedFromWindow()
 }
 override fun onApplyWindowInsets(insets:WindowInsets):WindowInsets {
  val result=super.onApplyWindowInsets(insets)
  post { if(isAttachedToWindow)syncNavigationInset() }
  return result
 }
 @Suppress("DEPRECATION")
 private fun syncNavigationInset(){
  if(!isLaidOut || translationY!=0f || !isShown)return
  val decor=rootView as? ViewGroup ?:return
  val bars=rootWindowInsets ?:return
  val nav=if(Build.VERSION.SDK_INT>=30)bars.getInsets(WindowInsets.Type.navigationBars()).bottom else bars.systemWindowInsetBottom
  // On Android 17 the IME's switcher is sometimes taller than the gesture strip.
  // Inspect the on-screen geometry of the bottom overlay, without private APIs.
  var overlay=0
  for(i in 0 until decor.childCount){
   val child=decor.getChildAt(i)
   if(child.visibility!=VISIBLE || child.width!=decor.width || child.bottom!=decor.height)continue
   val lp=child.layoutParams as? FrameLayout.LayoutParams ?:continue
   if((lp.gravity and Gravity.VERTICAL_GRAVITY_MASK)==Gravity.BOTTOM && child.height in 1..dp(96f).roundToInt()){
    overlay=max(overlay,child.height)
   }
  }
  getLocationInWindow(windowPosition)
  val gap=decor.height-windowPosition[1]-height
  val needed=imeBottomPadding(nav,overlay,gap)
  if(needed!=paddingBottom)setPadding(paddingLeft,paddingTop,paddingRight,needed)
 }
 fun shape(color:Int,r:Float=9f)=GradientDrawable().apply{setColor(color);cornerRadius=dp(r)}
 private fun activeChild(source:View):Boolean{
  if(!ime.ownsPanel(this) || visibility!=VISIBLE || !source.isEnabled)return false
  var v:View=source
  while(v!==this){
   if(v.visibility!=VISIBLE)return false
   v=v.parent as? View?:return false
  }
  return !source.isAttachedToWindow || source.isShown && source.windowVisibility==VISIBLE
 }
 fun button(label:String,fitLabel:Boolean=false,action:()->Unit):TextView=object:TextView(context){
  private var downRevision=-1
  override fun dispatchTouchEvent(event:MotionEvent):Boolean{
   if(fitLabel){
    if(event.actionMasked==MotionEvent.ACTION_DOWN)downRevision=candidateRevision
    else if(downRevision!=candidateRevision){
     val cancel=MotionEvent.obtain(event)
     try{cancel.action=MotionEvent.ACTION_CANCEL;super.dispatchTouchEvent(cancel)}finally{cancel.recycle()}
     return true
    }
   }
   return super.dispatchTouchEvent(event)
  }
  // The prediction strip is measured in a weighted row. Resolve font size in that
  // same pass so the very first frame after a keystroke already shows the word.
   private val fittingPaint=if(fitLabel)android.text.TextPaint() else null
   private fun measuredWidth(p:android.text.TextPaint):Float =
     if(tag==2 || tag==3)android.text.Layout.getDesiredWidth(text,p)
     else p.measureText(text,0,text.length)

   override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
    val p=fittingPaint
    if(p!=null && text.isNotEmpty()){
     val room=MeasureSpec.getSize(widthMeasureSpec)-paddingLeft-paddingRight-dp(2f)
     if(room>0 && MeasureSpec.getMode(widthMeasureSpec)!=MeasureSpec.UNSPECIFIED){
      val target=when(tag){2->14f;3->16f;else->17f}
      fun scaled(sp:Float)=android.util.TypedValue.applyDimension(
         android.util.TypedValue.COMPLEX_UNIT_SP,sp,resources.displayMetrics)
      val maxSize=minOf(dp(24f),scaled(target))
      val minSize=minOf(maxSize,dp(12.5f),scaled(11f))
      // Letter advances are rounded at small sizes. Start from the target
      // (not the previous suggestion) and confirm a tight fit at its real size.
      p.set(paint)
      p.textSize=maxSize
      val natural=measuredWidth(p)
      if(natural>room){
       p.textSize=(maxSize*room/natural).coerceIn(minSize,maxSize)
       if(p.textSize>minSize){
        val width=measuredWidth(p)
        if(width>room)p.textSize=maxOf(minSize,p.textSize*room/width-dp(.4f))
       }
      }
      if(abs(textSize-p.textSize)>.04f)setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,p.textSize)
     }
    }
    super.onMeasure(widthMeasureSpec,heightMeasureSpec)
   }
  private val symbol=when(label){
   "◎"->KeyboardModel.LANGUAGE
   "♩"->KeyboardModel.VOICE
   "⌫"->KeyboardModel.DELETE
   else->null
  }
  override fun onDraw(c:Canvas){
   if(symbol==null){super.onDraw(c);return}
   val size=if(symbol==KeyboardModel.DELETE).95f else 1.13f
   val s=minOf(dp(size),width/26f,height/26f)
   symbols.draw(c,symbol,width*.5f,height*.5f,s,if(isPressed)accent else ink)
 }}.apply{
  text=label;textSize=17f;gravity=Gravity.CENTER;setTextColor(ink)
  setPadding(0,dp(8f).toInt(),0,dp(8f).toInt())
  isClickable=true;isFocusable=true;contentDescription=label
  setOnClickListener{source->
   if(!activeChild(source) || fitLabel && candidateButtons.none{it===source})return@setOnClickListener
   ime.haptic();action()
  }
  background=shape(Color.TRANSPARENT)
  accessibilityDelegate=object:View.AccessibilityDelegate(){
   override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
    super.onInitializeAccessibilityNodeInfo(host,info)
    info.className="android.widget.Button"
   }
  }
 }
 fun updateMaterial(){background=appearance.background(density,ime.glassActive)}
 private inner class EmptyStrip:TextView(context) {
  private val grip=Paint(Paint.ANTI_ALIAS_FLAG)
  init{
   gravity=Gravity.CENTER
   textSize=13f
   setTextColor(muted)
   maxLines=1
   ellipsize=android.text.TextUtils.TruncateAt.END
  }
  override fun onDraw(c:Canvas){
   if(text.isNotEmpty()){super.onDraw(c);return}
   // The parent clips the handle as a whole when a preview covers it.
   grip.color=if(ime.dark())0x59D8DBE5 else 0x52545B6A
   val cx=width*.5f
   val cy=height*.45f
   c.drawRoundRect(cx-dp(18f),cy-dp(2f),cx+dp(18f),cy+dp(2f),dp(2f),dp(2f),grip)
  }
 }
 fun rebuild(){
  // An old grid can still own a pending long press even if it has never
  // attached to the window. Stop callbacks before losing its reference.
  retireGrids()
  emojiView=null;searchKeys=null;candidateLayoutRevision++;candidateButtons.clear();candidateValues=emptyList();removeAllViews();updateMaterial()
  candidateRow=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL};addView(candidateRow,LayoutParams(-1,dp(42f).toInt()))
  content=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER};addView(content,LayoutParams(-1,-2))
  val hand=ime.prefs.getString("hand","center")
  fun expand(arrow:String)=button(arrow){
   ime.prefs.edit().putString("hand","center").apply()
   showKeys()
  }.apply{contentDescription="Развернуть клавиатуру"}
  if(hand=="right")content.addView(expand("›"),LayoutParams(0,-1,0.18f))
  keys=KeysView(this);content.addView(keys,LayoutParams(0,dp(if(resources.configuration.orientation==2)180f else 216f).toInt(),0.82f))
  if(hand=="left")content.addView(expand("‹"),LayoutParams(0,-1,0.18f))
  val footer=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12f).toInt(),0,dp(12f).toInt(),0)}
  val globe=button("◎"){ime.key(KeyboardModel.LANGUAGE)};globe.contentDescription="Переключить русский и английский";globe.setOnLongClickListener{if(activeChild(it)){languageMenu();true}else false};footer.addView(globe,LayoutParams(dp(48f).toInt(),-1))
  if(ime.inputLayout.kind==InputKind.TEXT)footer.addView(View(context),LayoutParams(0,-1,1f))else footer.addView(button(ime.enterLabel().let{if(it=="↵")"Ввод"else it}){ime.key(KeyboardModel.ENTER)}.apply{setTextColor(accent)},LayoutParams(0,-1,1f))
  
  footer.addView(button("♩"){ime.voice()}.apply{contentDescription="Диктовка"},LayoutParams(dp(44f).toInt(),-1));addView(footer,LayoutParams(-1,dp(44f).toInt()))
  setCandidates(emptyList())
 }
 fun updateKeys(){if(::keys.isInitialized)keys.invalidateKeys()}
 fun cancelGesture(){
  if(::keys.isInitialized)keys.cancel()
  searchKeys?.cancel()
 }
 fun showKeys(){resetDismissGesture();rebuild();ime.refreshCandidates()}
 fun showTransientMessage(message:String){
  candidateLayoutRevision++
  candidateButtons.clear();candidateRow.removeAllViews();candidateRow.addView(TextView(context).apply{text=message;textSize=13f;setTextColor(muted);gravity=Gravity.CENTER},LayoutParams(-1,-1))
  ime.handler.removeCallbacks(dismissTransient)
  ime.handler.postDelayed(dismissTransient,1150)
 }
 fun showVoiceStatus(message:String){if(emojiView!=null)showKeys();candidateLayoutRevision++;candidateButtons.clear();candidateRow.removeAllViews();candidateRow.addView(button(message){ime.stopVoice()},LayoutParams(-1,-1))}
 fun setCandidates(
  values:List<String>, original:Boolean=true, misspelled:Boolean=false,
  snapshot:KeyboardService.CandidateContext?=null, automatic:String?=null,
  undoFirst:Boolean=false,canSave:Boolean=false,previousWord:String?=null
 ){
  if(ime.voiceActive||emojiView!=null)return
  if(inlineViews.isNotEmpty()){renderInlineSuggestions();return}
  val displayed=values.take(3)
  if(candidateValues!=displayed || candidateContext!=snapshot || completedWord!=previousWord ||
     candidateOriginal!=original || suggestedChange!=automatic ||
     candidateUndo!=undoFirst || candidateCanSave!=(canSave && original)){
   candidateRevision++
   candidateButtons.forEach{it.cancelLongPress();it.cancelPendingInputEvents()}
  }
  candidateValues=displayed
  candidateContext=if(candidateValues.isEmpty())null else snapshot?:ime.candidateContext()
  candidateUndo=undoFirst
  candidateOriginal=original
  suggestedChange=automatic
  completedWord=previousWord
  candidateCanSave=canSave && original
  candidateAddSlot=candidateCanSave && candidateValues.size==2
  if(candidateValues.isEmpty()){
   candidateButtons.clear()
   val message=if(ime.privateField)"Защищённый ввод"else if(ime.prose && ime.lexicon==null)"Подготовка словаря…"else ""
   val existing=candidateRow.getChildAt(0)as? EmptyStrip
   if(candidateRow.childCount==1&&existing!=null){if(existing.text.toString()!=message)existing.text=message;return}
   candidateRow.removeAllViews()
   candidateRow.addView(EmptyStrip().apply{text=message},LayoutParams(-1,-1))
   return
  }
  val count=candidateValues.size+if(candidateAddSlot)1 else 0
  if(candidateButtons.size!=count){
   candidateRow.removeAllViews();candidateButtons.clear()
   for(i in 0 until count){
    val item=button("",fitLabel=true){
     val snapshot=candidateContext
     val value=candidateValues.getOrNull(i)
     // Do the expensive editor read once, at commit time, never in both
     // the strip and the service. An old undo must match the shown word.
     if(snapshot==null)ime.refreshCandidates()
     else if(i==0 && candidateUndo)ime.restoreVisible(snapshot)
     else if(i==2 && candidateAddSlot){
      if(snapshot==ime.candidateContext())ime.keepPersonalWord(candidateValues.first())
      else ime.refreshCandidates()
     }else if(value!=null){
      val completed=completedWord
      if(completed!=null)ime.pickCompleted(snapshot,completed,value)
      else ime.pickVisible(value,snapshot,candidateValues,suggestedChange,candidateUndo)
     }
    }.apply{
     maxLines=1;includeFontPadding=false
     setPadding(dp(6f).toInt(),0,dp(6f).toInt(),0)
     ellipsize=android.text.TextUtils.TruncateAt.END
     if(i==0)setOnLongClickListener{
      // Consume a retired long press. Falling through asks Android to
      // open a context menu for a button that no longer has a parent.
      if(candidateButtons.getOrNull(i)!==it || !activeChild(it))return@setOnLongClickListener true
      if(candidateCanSave && candidateContext==ime.candidateContext()){
       candidateValues.firstOrNull()?.let{ime.keepPersonalWord(it)}
       true
      }else false
     }
    }
    candidateButtons.add(item)
    candidateRow.addView(item,LayoutParams(0,-1,1f))
    if(i<count-1)candidateRow.addView(View(context).apply{
     setBackgroundColor(candidateDividerColor)
     importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    },LayoutParams(maxOf(1,dp(.5f).roundToInt()),dp(21f).toInt()))
   }
  }
  candidateButtons.forEachIndexed{i,item->
   val add=i==2 && candidateAddSlot
   val value=if(add)"В словарь" else candidateValues[i]
   val isUndo=i==0 && undoFirst
   val highlighted=i==1 && value==automatic
   val typo=i==0 && misspelled
   val label=when{
    add->"+ В словарь"
    isUndo->"↶ $value"
    i==0 && original->"“$value”"
    else->value
   }
   if(item.text.toString()!=label || (isUndo || add)!=(item.tag==2 || item.tag==3)){
    item.text=if(add||isUndo)android.text.SpannableString(label).apply{
     setSpan(if(add)addMark else undoMark,0,2,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }else label
    item.requestLayout()
   }
   item.contentDescription=when{
    add->"Добавить в словарь"
    isUndo->"Вернуть «$value»"
    else->value
   }
   item.isLongClickable=i==0 && candidateCanSave
   item.setTextColor(when{
    typo->if(ime.dark())0xFFFF9B95.toInt() else 0xFFA72420.toInt()
    highlighted || isUndo->appearance.tintedText
    add->accent
    else->ink
   })
   item.paintFlags=if(typo)item.paintFlags or Paint.UNDERLINE_TEXT_FLAG else item.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
   val style=when{highlighted->1;add->2;isUndo->3;else->0}
   if(item.tag!=style){
    item.tag=style
    item.typeface=if(highlighted)emphasizedCandidateFont else regularCandidateFont
    val mask=shape(Color.WHITE,17f)
    val fill=shape(when{
     highlighted->appearance.recommendation
     isUndo->appearance.undo
     else->Color.TRANSPARENT
    },17f)
    val pressed=android.content.res.ColorStateList.valueOf(if(ime.dark())0x22FFFFFF else 0x16000000)
    item.background=android.graphics.drawable.InsetDrawable(android.graphics.drawable.RippleDrawable(pressed,fill,mask),
      dp(4f).toInt(),dp(4f).toInt(),dp(4f).toInt(),dp(4f).toInt())
    item.setPadding(dp(6f).toInt(),0,dp(6f).toInt(),0)
   }
   if(Build.VERSION.SDK_INT>=30)item.stateDescription=when{
    highlighted->"Заменить по пробелу"
    typo && candidateCanSave->"Сохранить написание. Удерживайте, чтобы добавить в словарь"
    typo->"Возможная опечатка"
    i==0 && original->"Оставить как набрано"
    else->null
   }
   if(i<count-1)candidateRow.getChildAt(i*2+1).alpha=when{
    automatic!=null && candidateValues.getOrNull(1)==automatic -> 0f
    isUndo -> 0f
    else -> 1f
   }
  }
 }
 fun languageMenu(){val menu=PopupMenu(ContextThemeWrapper(context,if(ime.dark())android.R.style.Theme_Material else android.R.style.Theme_Material_Light),this);listOf("Русский","English","Эмодзи","Для левой руки","По центру","Для правой руки","Другая клавиатура…","Настройки").forEach{menu.menu.add(it)}
  val menuSession=ime.session
  menu.setOnMenuItemClickListener{
   if(menuSession!=ime.session || !ime.ownsPanel(this@KeyboardPanel))return@setOnMenuItemClickListener false
   when(it.title.toString()){
   "Русский"->{ime.selectLanguage("ru");showKeys()}
   "English"->{ime.selectLanguage("en");showKeys()}
   "Эмодзи"->showEmoji()
   "Для левой руки"->{ime.prefs.edit().putString("hand","left").apply();showKeys()}
   "Для правой руки"->{ime.prefs.edit().putString("hand","right").apply();showKeys()}
   "По центру"->{ime.prefs.edit().putString("hand","center").apply();showKeys()}
   "Другая клавиатура…"->(context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showInputMethodPicker()
   else->ime.openSettings()
  };true};menu.show() }
 fun showEmoji(){
  retireGrids()
  forgetCandidates()
  removeAllViews()
  val catalog=EmojiKeywordsCache.get(context)
  val landscape=resources.configuration.orientation==2
  val compactHeight=if(landscape)42f else 84f
  val fullHeight=if(landscape)140f else 186f
  val showArtwork=ime.prefs.getString("emoji_style","3d")=="3d"
  val box=LinearLayout(context).apply{orientation=VERTICAL}
  emojiView=box
  val ownerSession=ime.session
  fun activeEmoji()=ime.session==ownerSession && ime.ownsPanel(this@KeyboardPanel) &&
      emojiView===box && box.parent===this@KeyboardPanel && box.visibility==VISIBLE
  addView(box,LayoutParams(-1,-2))
  updateMaterial()
  val header=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
  box.addView(header,LayoutParams(-1,dp(46f).toInt()))
  val back=button(if(ime.lang=="ru")"АБВ"else "ABC"){showKeys()}.apply{
   contentDescription="Вернуться к буквам"
  }
  header.addView(back,LayoutParams(dp(54f).toInt(),-1))
  var query=""
  var group=if(ime.privateField || ime.prefs.getString("recent","").isNullOrBlank())"Smileys & Emotion"else "recent"
  var search=false
  val searchKeyboard=KeysView(this)
  searchKeys=searchKeyboard
  val searchLabel=button("Поиск эмодзи"){}.apply{
   textSize=16f
   gravity=Gravity.CENTER_VERTICAL
   maxLines=1
   includeFontPadding=false
   ellipsize=android.text.TextUtils.TruncateAt.START
   setPadding(dp(12f).toInt(),0,dp(9f).toInt(),0)
   val field=shape(if(ime.dark())0xFF46474F.toInt() else 0xFFD4D9E2.toInt(),19f)
   val focused=shape(if(ime.dark())0xFF393D46.toInt() else 0xFFF9FBFF.toInt(),19f).apply{
    setStroke(maxOf(1,dp(1f).roundToInt()),accent)
   }
   background=android.graphics.drawable.StateListDrawable().apply{
    addState(intArrayOf(android.R.attr.state_selected),focused)
    addState(intArrayOf(),field)
   }
   setCompoundDrawablesWithIntrinsicBounds(EmojiSearchIcon(muted,density),null,null,null)
   compoundDrawablePadding=dp(6f).toInt()
  }
  header.addView(searchLabel,LayoutParams(0,dp(36f).toInt(),1f))
  val language=button("RU/EN"){}.apply{
    setOnClickListener{
     if(!activeEmoji())return@setOnClickListener
    ime.haptic()
    ime.selectLanguage(if(ime.lang=="ru")"en"else "ru",resetLayer=false)
    back.text=if(ime.lang=="ru")"АБВ"else "ABC"
    searchKeyboard.keyLayer=0
    searchKeyboard.searchShift=0
    searchKeyboard.invalidateKeys()
    if(Build.VERSION.SDK_INT>=30)stateDescription=if(ime.lang=="ru")"Русский" else "English"
   }
   textSize=12f
   typeface=emphasizedCandidateFont
   setTextColor(accent)
   contentDescription="Переключить язык поиска"
   if(Build.VERSION.SDK_INT>=30)stateDescription=if(ime.lang=="ru")"Русский" else "English"
   maxLines=1
   setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_DIP)
   setPadding(0,0,0,0)
  }
  header.addView(language,LayoutParams(dp(54f).toInt(),-1))
  val erase=button("⌫"){}
  header.addView(erase,LayoutParams(dp(46f).toInt(),-1))
  val grid=object:GridView(context){
   private var columns=0
   override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
    // Choose columns before GridView measures its children. Doing this after
    // layout removes the current cells and can leave the first frame blank.
    val w=MeasureSpec.getSize(widthMeasureSpec)
    val target=if(w>0)((w-dp(10f))/dp(39f)).toInt().coerceIn(5,if(landscape)18 else 12)
       else if(landscape)15 else 9
    if(columns!=target){
     columns=target
     numColumns=columns
    }
    super.onMeasure(widthMeasureSpec,heightMeasureSpec)
   }
  }.apply{
   selector=shape(if(ime.dark())0x34FFFFFF else 0x21000000,13f)
   verticalSpacing=dp(3f).toInt()
   horizontalSpacing=dp(1f).toInt()
   isVerticalScrollBarEnabled=false
   clipToPadding=false
   setPadding(dp(5f).toInt(),0,dp(5f).toInt(),0)
  }
  val sectionLabel=TextView(context).apply{
   textSize=11.5f;letterSpacing=.06f;typeface=emphasizedCandidateFont;setTextColor(muted);maxLines=1
   setPadding(dp(14f).toInt(),dp(4f).toInt(),0,0)
   accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE
  }
  box.addView(sectionLabel,LayoutParams(-1,dp(24f).toInt()))
  box.addView(grid,LayoutParams(-1,dp(fullHeight).toInt()))
  var shown=emptyList<EmojiItem>()
  fun chosen(item:EmojiItem)=if(group=="recent" && query.isBlank())item.emoji
   else ime.prefs.getString("tone_${item.base}",item.emoji)?:item.emoji
  val adapter=object:BaseAdapter(){
   override fun getCount()=shown.size
   override fun getItem(p:Int)=shown[p]
   override fun getItemId(p:Int)=p.toLong()
   override fun getView(p:Int,old:View?,parent:ViewGroup?):View{
    val v=(old as? EmojiCell)?:EmojiCell(context,emojiTypeface,showArtwork)
    val h=dp(if(search)if(landscape)40f else 39f else 43f).toInt()
    if(v.layoutParams?.height!=h)v.layoutParams=AbsListView.LayoutParams(-1,h)
    val item=shown[p]
    val value=chosen(item)
    v.tag=item
    v.bind(value,catalog.byEmoji[value]?.name?:item.name)
    return v
   }
  }
  grid.adapter=adapter
  val categoryTitles=mapOf("recent" to "Недавние","Smileys & Emotion" to "Смайлики и эмоции","People & Body" to "Люди и жесты","Animals & Nature" to "Животные и природа","Food & Drink" to "Еда и напитки","Travel & Places" to "Путешествия","Activities" to "Занятия","Objects" to "Предметы","Symbols" to "Символы","Flags" to "Флаги")
  val categoryButtons=ArrayList<EmojiCategoryView>()
  fun filter(){
   closeTones()
   shown=when{
    query.isNotBlank()->catalog.search(query)
    group=="recent" && ime.privateField->emptyList()
    group=="recent"->ime.prefs.getString("recent","").orEmpty().split(',').mapNotNull{catalog.byEmoji[it]}
    else->catalog.all.filter{it.group==group && it.emoji==it.base}
   }
   adapter.notifyDataSetChanged()
   grid.setSelection(0)
   searchLabel.text=query.ifEmpty{"Поиск эмодзи"}
   if(query.isEmpty()){
    searchLabel.setAutoSizeTextTypeUniformWithConfiguration(11,17,1,android.util.TypedValue.COMPLEX_UNIT_DIP)
   }else if(searchLabel.autoSizeTextType!=TextView.AUTO_SIZE_TEXT_TYPE_NONE){
    searchLabel.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
    searchLabel.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,17f)
   }
   searchLabel.setTextColor(if(query.isEmpty())muted else ink)
   searchLabel.contentDescription=if(query.isEmpty())"Поиск эмодзи" else "Поиск эмодзи, $query"
   searchLabel.isSelected=search
   if(Build.VERSION.SDK_INT>=30)searchLabel.stateDescription=if(search)"Поиск открыт" else null
   sectionLabel.text=when{
    shown.isEmpty() && query.isNotBlank()->"НИЧЕГО НЕ НАЙДЕНО"
    shown.isEmpty() && ime.privateField->"ЗАЩИЩЁННЫЙ ВВОД"
    shown.isEmpty()->"ПОКА НЕТ НЕДАВНИХ"
    query.isNotBlank()->"РЕЗУЛЬТАТЫ ПОИСКА"
    else->categoryTitles[group]?.uppercase(Locale.ROOT)
   }
   erase.contentDescription=if(search || query.isNotEmpty())"Стереть в поиске" else "Удалить последний символ"
   erase.isEnabled=!search || query.isNotEmpty()
   erase.alpha=if(erase.isEnabled)1f else .38f
   categoryButtons.forEach{it.isSelected=query.isBlank() && it.kind==group}
  }
  fun setSearch(open:Boolean){
   if(!open)searchKeyboard.retire()
   search=open
   searchKeyboard.visibility=if(search)VISIBLE else GONE
   grid.layoutParams.height=dp(if(search)compactHeight else fullHeight).toInt()
   grid.requestLayout()
   if(!search){searchKeyboard.keyLayer=0;searchKeyboard.searchShift=0}
   searchKeyboard.invalidateKeys()
   filter()
  }
  fun eraseQuery(){
   if(query.isEmpty())return
   query=query.dropLast(TextUnits.previous(query));filter()
  }
  erase.setOnClickListener{
   if(!activeEmoji())return@setOnClickListener
   ime.haptic()
   if(search || query.isNotEmpty())eraseQuery() else ime.key(KeyboardModel.DELETE)
  }
  erase.setOnLongClickListener{
   if(!activeEmoji() || query.isEmpty())false else {query="";ime.haptic();filter();true}
  }
  grid.setOnItemClickListener{_,cell,p,_->
   if(!activeEmoji())return@setOnItemClickListener
   val item=shown.getOrNull(p)?:return@setOnItemClickListener
   if(cell is EmojiCell && cell.tag!=item)return@setOnItemClickListener
   ime.haptic();ime.insertEmoji(chosen(item))
  }
  grid.setOnItemLongClickListener{_,view,p,_->
   if(!activeEmoji())return@setOnItemLongClickListener false
   val item=shown.getOrNull(p)?:return@setOnItemLongClickListener false
   if(view is EmojiCell && view.tag!=item)return@setOnItemLongClickListener false
   val variants=catalog.all.filter{it.base==item.base}
   if(variants.size<=1)return@setOnItemLongClickListener false
   closeTones()
   val pop=PopupWindow(context)
   tonePicker=pop
   pop.setOnDismissListener{if(tonePicker===pop)tonePicker=null}
   val row=LinearLayout(context).apply{
    setPadding(dp(4f).toInt(),dp(4f).toInt(),dp(4f).toInt(),dp(4f).toInt());background=shape(keyColor)
   }
   variants.take(6).forEach{v->
    row.addView(EmojiCell(context,emojiTypeface,showArtwork).apply{
     bind(v.emoji,v.name);isClickable=true
     setOnClickListener{
      if(!activeEmoji() || tonePicker!==pop || !pop.isShowing)return@setOnClickListener
      ime.insertEmoji(v.emoji)
      if(!ime.privateField)ime.prefs.edit().putString("tone_${item.base}",v.emoji).apply()
      adapter.notifyDataSetChanged()
      pop.dismiss()
     }
    },LayoutParams(dp(48f).toInt(),dp(48f).toInt()))
   }
   pop.contentView=row;pop.width=-2;pop.height=-2;pop.isOutsideTouchable=true;pop.isFocusable=true
   pop.setBackgroundDrawable(shape(keyColor));pop.elevation=dp(8f)
   pop.showAsDropDown(view,0,-dp(96f).toInt())
   true
  }
  val cats=LinearLayout(context).apply{
   background=android.graphics.drawable.InsetDrawable(
     shape(if(ime.dark())0xFF36373F.toInt() else 0xB9F5F7FC.toInt(),19f),
     dp(4f).roundToInt(),dp(2f).roundToInt(),dp(4f).roundToInt(),dp(3f).roundToInt())
   setPadding(dp(5f).toInt(),0,dp(5f).toInt(),0)
  }
  box.addView(cats,LayoutParams(-1,dp(42f).toInt()))
  categoryTitles.forEach{(kind,title)->
   val category=EmojiCategoryView(context,kind,title,ime.dark()).apply{
    setOnClickListener{if(activeEmoji()){ime.haptic();group=kind;query="";setSearch(false)}}
   }
   categoryButtons.add(category)
   cats.addView(category,LayoutParams(0,-1,1f))
  }
  searchKeyboard.customKey={v->
   when(v){
    KeyboardModel.DELETE->eraseQuery()
    KeyboardModel.SPACE->{if(query.isNotEmpty() && !query.endsWith(' ') && query.length<64){query+=" ";filter()}}
    KeyboardModel.LAYER->{searchKeyboard.keyLayer=if(searchKeyboard.keyLayer==0)1 else 0;searchKeyboard.invalidateKeys()}
    KeyboardModel.SYMBOL->{searchKeyboard.keyLayer=if(searchKeyboard.keyLayer==1)2 else 1;searchKeyboard.invalidateKeys()}
    KeyboardModel.SHIFT->{searchKeyboard.searchShift=if(searchKeyboard.searchShift==0)1 else 0;searchKeyboard.invalidateKeys()}
    KeyboardModel.ENTER,KeyboardModel.EMOJI->setSearch(false)
    else->{
     if(query.length+v.length<=64){query+=v;filter()}
     if(searchKeyboard.searchShift==1){searchKeyboard.searchShift=0;searchKeyboard.invalidateKeys()}
    }
   }
  }
  box.addView(searchKeyboard,LayoutParams(-1,dp(if(landscape)150f else 196f).toInt()))
  searchKeyboard.visibility=GONE
  searchLabel.setOnClickListener{if(activeEmoji())setSearch(!search)}
  filter()
 }
}

class KeysView(val panel:KeyboardPanel):View(panel.context){
 val ime=panel.ime;val d=resources.displayMetrics.density;val paint=Paint(3);val scratch=RectF();private val symbols=KeySymbols();val touchHandler=Handler(Looper.getMainLooper());var customKey:((String)->Unit)?=null
 private var searchLayer=0
 var searchShift=0
 var keyLayer:Int
  get()=if(customKey==null)ime.layer else searchLayer
  set(value){if(customKey==null)ime.layer=value else searchLayer=value}
 private val keyShift get()=if(customKey==null)ime.shift else searchShift
 private fun keyEnter()=if(customKey==null)ime.enterLabel()else "Готово"
 private fun switchLayer(value:Int){keyLayer=value;if(customKey==null)ime.refresh()else invalidateKeys()}
 data class Hit(val key:KeyboardModel.Key,val rect:RectF){
  // Hits live for one layout. Width, label, typeface and density stay the
  // same through press/release frames, so measure each caption just once.
  private var size=0f
  private var baseline=0f
  private var centerX=rect.centerX()
  // Keep the full label for accessibility and use a quiet language mark
  // on the key, particularly useful on the shared numbers/symbols layers.
  private val caption=if(key.value!=KeyboardModel.SPACE)key.label else if(key.label=="Пробел")"RU" else "EN"
  internal fun drawLabel(canvas:Canvas,paint:Paint,density:Float){
   if(size==0f){
    val nominal=when{
     key.value.length<=1 -> 24.5f
     key.value==KeyboardModel.SPACE -> 11f
     key.value==KeyboardModel.ENTER -> 16.5f
     else -> 18f
    }
    paint.textSize=nominal*density
    val space=max(1f,rect.width()-4*density)
    val natural=paint.measureText(caption)
    if(natural>space)paint.textSize*=space/natural
    size=paint.textSize
    baseline=rect.centerY()-(paint.ascent()+paint.descent())/2
    if(key.value==KeyboardModel.SPACE){
     centerX=max(centerX,rect.right-8*density-min(space,natural)*.5f)
     baseline=max(baseline,rect.bottom-6*density)
    }
   }else paint.textSize=size
   canvas.drawText(caption,centerX,baseline,paint)
  }
 }
 val hits=ArrayList<Hit>()
 var pressed:Hit?=null
  set(value){if(value!=field){field=value;invalidate();panel.invalidate()}}
 var startX=0f;var startY=0f;var touchX=0f;var touchY=0f;var pointer=-1
 private data class LayoutState(val width:Int,val height:Int,val language:String,val layer:Int,val shift:Int,val input:InputLayout,val enter:String,val custom:Boolean)
 private var layoutState:LayoutState?=null
 private val hitDetector=KeyHitDetector<Hit>()
 private val touchBias=TouchBias()
 private var biasSession=-1
 private var learnFromDown=false
 private fun normalTyping()=customKey==null && keyLayer==0 && ime.prose && !ime.privateField &&
   ime.inputLayout.kind==InputKind.TEXT
 private fun beginContact() {
  if(biasSession!=ime.session || !normalTyping())touchBias.reset()
  biasSession=ime.session
  if(normalTyping())touchBias.begin(touchStarted)
 }
 private fun learnTap(hit:Hit,x:Float,y:Float) {
  if(!normalTyping() || biasSession!=ime.session || hit.key.value.singleOrNull()?.isLetter()!=true)return
  val r=hit.rect
  // A centre key (e.g. И) belongs to neither thumb. Splitting it by
  // contact position would train opposite biases on perfectly even taps.
  val middle=width*.5f
  if(r.left<middle && r.right>middle)return
  touchBias.observe(r.centerX()<middle,x-r.centerX(),y-r.centerY(),r.width(),r.height())
 }
 private fun letterInGap(first:Hit,x:Float,y:Float):Hit {
  if(!normalTyping() || biasSession!=ime.session || x !in 0f..width.toFloat())return first
  val r=first.rect
  val horizontal=y in r.top..r.bottom
  // Neither painted surfaces nor diagonal intersections are ambiguous here.
  if(horizontal==(x in r.left..r.right))return first
  val offset=touchBias.adjustmentAt(x,width.toFloat(),horizontal,d)
  if(offset==0f)return first
  val other=if(horizontal)nearest(x-offset,y) else nearest(x,y-offset)
  if(other==null || other===first || other.key.value.singleOrNull()?.isLetter()!=true)return first
  val a=other.rect
  return if(horizontal && y in a.top..a.bottom || !horizontal && x in a.left..a.right)other else first
 }
 private data class ReleaseFeedback(val rect:RectF,val started:Long)
 private val releaseFeedback=ArrayList<ReleaseFeedback>(8)
 private fun releaseFeedback(hit:Hit?){if(hit==null||!android.animation.ValueAnimator.areAnimatorsEnabled())return;releaseFeedback.removeAll{it.rect==hit.rect};if(releaseFeedback.size>=8)releaseFeedback.removeAt(0);releaseFeedback.add(ReleaseFeedback(hit.rect,SystemClock.uptimeMillis()));postInvalidateOnAnimation()}
 // A tap on a painted key belongs to that key. Only the empty strip between
 // keys is ambiguous. Follow a short settling motion once, without a timer.
 private class Gap(val x:Float,val y:Float)
 private var primaryGap:Gap?=null
 // Give letters a single dp of the otherwise ambiguous split with a command.
 // Never take a pixel from a painted key, from Space, or a diagonal corner.
 private fun initialHit(x:Float,y:Float):Hit? {
  val first=nearest(x,y) ?: return null
  if(keyLayer!=0)return first
  if(first.key.value.singleOrNull()?.isLetter()==true)return letterInGap(first,x,y)
  val r=first.rect
  val adjacent=when(first.key.value) {
   KeyboardModel.SHIFT -> if(y in r.top..r.bottom && x>=r.right+2*d)nearest(r.right+6*d,y) else null
   KeyboardModel.DELETE -> if(y in r.top..r.bottom && x<=r.left-2*d)nearest(r.left-6*d,y) else null
   KeyboardModel.ENTER,KeyboardModel.EMOJI -> if(y<=r.top-4*d)nearest(x,r.top-10*d) else null
   else -> null
  } ?: return first
  if(adjacent.key.value.singleOrNull()?.isLetter()!=true)return first
  val a=adjacent.rect
  return if((x in a.left..a.right && y in a.bottom..a.bottom+6*d) ||
            (y in a.top..a.bottom && x in a.left-4*d..a.right+4*d))adjacent else first
 }
 private fun gapAt(hit:Hit?,x:Float,y:Float):Gap? {
  if(hit==null || keyLayer!=0 || hit.key.value==KeyboardModel.LAYER)return null
  val r=hit.rect
  if(x in r.left..r.right && y in r.top..r.bottom)return null
  if(x<0f || x>width || y<0f || y>height)return null
  return Gap(x,y)
 }
 private fun settledHit(first:Hit,gap:Gap,x:Float,y:Float):Hit? {
  val dx=x-gap.x;val dy=y-gap.y
  // Returning the first hit locks the choice on an excursion beyond the gap.
  if(dx*dx+dy*dy>20f*20f*d*d)return first
  val candidate=nearest(x,y) ?: return null
  val r=candidate.rect
  val inset=min(2*d,min(r.width(),r.height())*.2f)
  if(x !in r.left+inset..r.right-inset || y !in r.top+inset..r.bottom-inset)return null
  // At most the width of one gap, even in narrow and one-handed layouts.
  if(gap.x !in r.left-6*d..r.right+6*d || gap.y !in r.top-10*d..r.bottom+10*d)return null
  val value=candidate.key.value
  if(value.singleOrNull()?.isLetter()==true)return candidate
  if(value==KeyboardModel.SPACE && first.key.value.singleOrNull()?.isLetter()==true &&
     gap.y<r.top && gap.x in r.left..r.right)return candidate
  return null
 }
 private fun settlePrimary(x:Float,y:Float) {
  val gap=primaryGap ?: return
  val first=pressed ?: return
  if(modifierUsed || track || repeated || swiping || alternatives.isNotEmpty() || temporaryLayer!=null)return
  val target=settledHit(first,gap,x,y) ?: return
  primaryGap=null
  if(first.rect==target.rect)return
  learnFromDown=false
  pressed=target;downKey=target.key.value
  startX=x;startY=y
  trace.clear();points.clear()
  if(target.key.value.length==1)addSample(x,y,target)
 }
 private data class ExtraTap(var hit:Hit?,val upper:Boolean,val contactTime:Long,var gap:Gap?)
 private val extraTaps=LinkedHashMap<Int,ExtraTap>()
 private data class PendingTap(val id:Int,var hit:Hit,val contactTime:Long,var gap:Gap?,
                               val learn:Boolean,val x:Float,val y:Float,var outside:Boolean=false)
 private var pendingTap:PendingTap?=null
 private fun settleContacts(e:MotionEvent) {
  fun target(id:Int,first:Hit,gap:Gap):Hit? {
   val i=e.findPointerIndex(id)
   if(i<0)return null
   for(h in 0 until e.historySize) {
    val hit=settledHit(first,gap,e.getHistoricalX(i,h),e.getHistoricalY(i,h))
    if(hit!=null)return hit
   }
   return settledHit(first,gap,e.getX(i),e.getY(i))
  }
  if(primaryGap!=null){
   val i=e.findPointerIndex(pointer)
   if(i>=0){
    // A batched MOVE may already contain the first decisive landing and
    // a later roll towards another key. Honour the first, as on separate MOVEs.
    for(h in 0 until e.historySize){
     settlePrimary(e.getHistoricalX(i,h),e.getHistoricalY(i,h))
     if(primaryGap==null)break
    }
    settlePrimary(e.getX(i),e.getY(i))
   }
  }
  pendingTap?.let{tap->
   // The older thumb may leave the grid before either finger lifts. In
   // particular, never turn a cancelled Send or Delete into a real command.
   val i=e.findPointerIndex(tap.id)
   tap.outside=i<0 || !insideGrid(e.getX(i),e.getY(i))
   tap.gap?.let{gap->target(tap.id,tap.hit,gap)?.let{tap.hit=it;tap.gap=null}}
  }
  if(extraTaps.isNotEmpty())for((id,tap) in extraTaps){
   val gap=tap.gap ?: continue
   target(id,tap.hit ?: continue,gap)?.let{
    if(tap.hit!=it){tap.hit=it;invalidate()}
    tap.gap=null
   }
  }
 }
 private var downKey:String?=null
 private var activeStream=false
 private var sliding=false
 private var touchStarted=0L
 private var modifierUsed=false
 private var shortcutLayer=false
 private var temporaryLayer:Int?=null
 private var trackProgress=0f
 private var trackAnimation:android.animation.ValueAnimator?=null
 private val strokePath=Path()
 private val keyShadow=Paint(Paint.ANTI_ALIAS_FLAG)
 private val popupOutline=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=.7f*d}
 var track=false;var anchor:Int?=null
 var alternatives=emptyList<String>()
  set(value){if(value!=field){field=value;panel.invalidate()}}
 var altIndex=0
  set(value){if(value!=field){field=value;panel.invalidate()}}
 var repeated=false
 var swiping=false
  set(value){if(value!=field){field=value;panel.invalidate()}}
 val trace=ArrayList<Char>();val points=ArrayList<PointF>();var lastMoveX=0f;var lastMoveY=0f
 private fun variantsOf(value:String)=if(customKey!=null)KeyboardModel.alternatives(value)else ime.inputLayout.alternatives(value)
 private val hold=Runnable{resolvePendingTap();primaryGap=null;val h=pressed?:return@Runnable
  if(h.key.value==KeyboardModel.SPACE&&customKey==null){track=true;animateTrack(1f);panel.trackpadActive=true;lastMoveX=touchX;lastMoveY=touchY;ime.currentInputConnection?.finishComposingText();ime.haptic();invalidate()}
  else if(h.key.value==KeyboardModel.DELETE){repeated=true;emit(KeyboardModel.DELETE);touchHandler.postDelayed(repeatDelete,55)}
  else if(h.key.value==KeyboardModel.EMOJI && customKey==null){panel.languageMenu();cancel()}
  else {val a=variantsOf(h.key.value);if(a.size>1){alternatives=a;altIndex=0;ime.haptic();invalidate()}}
 }
 private val repeatDelete=object:Runnable{override fun run(){if(pressed?.key?.value==KeyboardModel.DELETE){emit(KeyboardModel.DELETE);touchHandler.postDelayed(this,55)}}}
 init{paint.typeface=Typeface.create("sans-serif",Typeface.NORMAL);isFocusable=true;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES;setLayerType(LAYER_TYPE_HARDWARE,null)}
 fun emit(v:String){(customKey?:ime::key)(v)}
 // Button ids are local to the visible layout. An id can represent a letter
 // now and a punctuation key after 123. Refresh the virtual children as well
 // as their host so an accessibility service never reads the previous labels.
 override fun onInitializeAccessibilityEvent(event:AccessibilityEvent) {
  super.onInitializeAccessibilityEvent(event)
  if(event.eventType==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED){
   event.contentChangeTypes=event.contentChangeTypes or AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE
  }
 }
 fun invalidateKeys(){
  val previous=layoutState
  val oldBase=virtualBase
  build()
  postInvalidateOnAnimation()
  if(previous!=layoutState || oldBase!=virtualBase){
   sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
  }
 }
 fun build(){
  val old=layoutState
  val resized=old!=null && (old.width!=width || old.height!=height)
  if(old!=null && (resized || old.language!=ime.lang || old.input!=ime.inputLayout || old.custom!=(customKey!=null))){
   // The existing coordinates belong to another layout. A normal Shift
   // update or temporary 123 overlay must keep the active contacts.
   if(resized && old.input==ime.inputLayout && old.custom==(customKey!=null))
    temporaryLayer?.let{keyLayer=it}
   retire()
  }
  if(width==0||height==0){virtualVariants=null;resetVirtualFocus();hits.clear();hitDetector.update(emptyList());layoutState=null;return}
  val state=LayoutState(width,height,ime.lang,keyLayer,keyShift,ime.inputLayout,keyEnter(),customKey!=null)
  if(state==old&&hits.isNotEmpty() && virtualSession==ime.session)return
  virtualVariants=null
  if(old==null || virtualSession!=ime.session || old.language!=state.language || old.layer!=state.layer ||
      old.input!=state.input || old.custom!=state.custom || old.enter!=state.enter){
   resetVirtualFocus()
   // A screen reader may deliver a click after refreshing the whole subtree.
   // The same index may have changed from a letter to Send or Delete.
   virtualBase=if(virtualBase>Int.MAX_VALUE-128)64 else virtualBase+64
   virtualSession=ime.session
  }
  layoutState=state;hits.clear();val rows=if(customKey!=null||ime.inputLayout.kind==InputKind.TEXT)KeyboardModel.rows(ime.lang,keyLayer,keyShift,keyEnter())else ime.inputLayout.rows();val pitch=height/4f;val margin=3*d
  rows.forEachIndexed{row,keys->val pad=if(row==1&&keyLayer==0&&ime.lang=="en"&&(customKey!=null||ime.inputLayout.kind==InputKind.TEXT))width*0.05f else 0f;val total=keys.sumOf{it.weight.toDouble()}.toFloat();val unit=(width-2*pad)/total;var left=pad
   for(k in keys){val w=unit*k.weight;hits.add(Hit(k,RectF(left+margin,row*pitch+5*d,left+w-margin,(row+1)*pitch-5*d)));left+=w}}
  hitDetector.update(hits.map{KeyHitDetector.Target(it,it.rect.centerX(),it.rect.top,it.rect.bottom,it.rect.left,it.rect.right)})
 }
 override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){build()}
 fun nearest(px:Float,py:Float):Hit?=hitDetector.nearest(px,py,width.toFloat(),height.toFloat(),d)
 override fun onDraw(c:Canvas){super.onDraw(c);if(hits.isEmpty())build()
  val now=SystemClock.uptimeMillis();var feedbackIndex=releaseFeedback.lastIndex;while(feedbackIndex>=0){if(now-releaseFeedback[feedbackIndex].started>=90)releaseFeedback.removeAt(feedbackIndex);feedbackIndex--}
  if(!android.animation.ValueAnimator.areAnimatorsEnabled())releaseFeedback.clear()
  val dark=ime.dark()
  val style=KeyboardAppearance.of(dark)
  val ink=style.ink
  val surface=style.key
  val actionSurface=style.modifier
  keyShadow.color=style.shade
  val fadeLayer=if(trackProgress>0f)c.saveLayerAlpha(0f,0f,width.toFloat(),height.toFloat(),((1f-trackProgress)*255).toInt())else -1
  paint.textAlign=Paint.Align.CENTER
  for(index in hits.indices){
   val h=hits[index];val r=h.rect;val action=h.key.value.length>1
   if(h.key.value.isEmpty())continue
   val active=h==pressed || (extraTaps.isNotEmpty() && extraTaps.values.any{it.hit?.rect==r})
   var feedback=if(active)1f else 0f
   if(!active)for(i in releaseFeedback.indices){
    val release=releaseFeedback[i]
    if(release.rect!=r)continue
    val remaining=(1f-(now-release.started)/90f).coerceIn(0f,1f)
    feedback=remaining*remaining;break
   }
   val emphasized=h.key.value==KeyboardModel.ENTER && h.key.label!="↵"
   val shifted=h.key.value==KeyboardModel.SHIFT && keyShift>0
   val base=when{emphasized->style.action;shifted->Color.WHITE;action&&h.key.value!=KeyboardModel.SPACE->actionSurface;else->surface}
   val selected=when{
    emphasized -> 0xFF004DAD.toInt()
    shifted -> 0xFFDBDFE9.toInt()
    else -> style.pressed
   }
   paint.color=if(feedback>0f)Color.rgb((Color.red(base)+(Color.red(selected)-Color.red(base))*feedback).toInt(),(Color.green(base)+(Color.green(selected)-Color.green(base))*feedback).toInt(),(Color.blue(base)+(Color.blue(selected)-Color.blue(base))*feedback).toInt())else base
   val feedbackSave=if(feedback>0f)c.save()else -1
   if(feedbackSave>=0)c.translate(0f,.65f*d*feedback)
   val radius=style.radius(r.width(),r.height(),d)
   c.drawRoundRect(r.left,r.top+d,r.right,r.bottom+(.8f-.6f*feedback)*d,radius,radius,keyShadow)
   c.drawRoundRect(r,radius,radius,paint)
   paint.color=when{shifted->Color.BLACK;emphasized->Color.WHITE;else->ink}
   when(h.key.value){
    KeyboardModel.SHIFT,KeyboardModel.DELETE ->
     symbols.draw(c,h.key.value,r.centerX(),r.centerY(),minOf(.81f*d,r.width()/28f,r.height()/28f),paint.color,keyShift)
    KeyboardModel.EMOJI ->
     symbols.draw(c,h.key.value,r.centerX(),r.centerY(),minOf(.95f*d,r.width()/25f,r.height()/26f),paint.color)
    KeyboardModel.SPACE -> {
     paint.color=if(feedback>0f)ink else style.secondary
     h.drawLabel(c,paint,d)
    }
    KeyboardModel.ENTER ->if(!emphasized)symbols.draw(c,h.key.value,r.centerX(),r.centerY(),d,paint.color)
                           else h.drawLabel(c,paint,d)
    else -> h.drawLabel(c,paint,d)
   }
   if(feedbackSave>=0)c.restoreToCount(feedbackSave)
  }
  if(releaseFeedback.isNotEmpty())postInvalidateOnAnimation()
  if(fadeLayer>=0)c.restoreToCount(fadeLayer)
  if(swiping&&points.size>1){paint.color=panel.accent;paint.alpha=110;paint.strokeWidth=4*d;paint.strokeCap=Paint.Cap.ROUND;paint.style=Paint.Style.STROKE;strokePath.rewind();strokePath.moveTo(points[0].x,points[0].y);for(i in 1 until points.size){val a=points[i-1];val b=points[i];strokePath.quadTo(a.x,a.y,(a.x+b.x)/2,(a.y+b.y)/2)};strokePath.lineTo(points.last().x,points.last().y);c.drawPath(strokePath,paint);paint.alpha=255;paint.style=Paint.Style.FILL}
 }
 private fun alternativeCell()=min(34*d,width.toFloat()/alternatives.size.coerceAtLeast(1))
 private fun alternativeLeft(x:Float,cell:Float)=(x-cell/2).coerceIn(0f,max(0f,width-cell*alternatives.size))
 private fun alternativeAt(slot:Int,anchor:Float,left:Float,cell:Float):Int{
  // Keep the original letter above the finger when a long menu hits the edge.
  val home=((anchor-left)/cell).toInt().coerceIn(0,alternatives.lastIndex)
  return when{slot==home->0;slot<home->slot+1;else->slot}
 }
 private fun selectAlternative(x:Float){
  val anchor=pressed?.rect?.centerX()?:return
  // A stationary hold on a wide number key still means the original glyph.
  if(abs(x-startX)<2*d){altIndex=0;return}
  val cell=alternativeCell()
  val left=alternativeLeft(anchor,cell)
  altIndex=alternativeAt(((x-left)/cell).toInt().coerceIn(0,alternatives.lastIndex),anchor,left,cell)
 }
 private val letterInk=Rect()
 internal fun previewBox(grid:Rect):RectF?{
  val h=pressed?:return null
  if(track || swiping)return null
  val r=h.rect
  val x=r.centerX()
  val bottom=r.top-3*d
  val top=max(2*d-grid.top,bottom-42*d)
  if(top>=bottom)return null
  if(alternatives.isNotEmpty()){
   val cell=alternativeCell()
   val left=alternativeLeft(x,cell)
   scratch.set(left,top,left+cell*alternatives.size,bottom)
  }else{
   if(h.key.value.length!=1 || ime.privateField || !ime.prefs.getBoolean("popup",true))return null
   // Fit the surface to the edge of the panel, not the one-handed grid.
   // The letter stays on the key axis, even at the edge of a narrow screen.
   val margin=1.5f*d
   val room=min(grid.left+x,panel.width-grid.left-x)-margin
   val half=room.coerceIn(16*d,23*d)
   scratch.set(max(margin-grid.left,x-half),top,min(panel.width-grid.left-margin,x+half),bottom)
  }
  return scratch
 }
 internal fun drawKeyPreview(c:Canvas,bubble:RectF){
  val h=pressed?:return
  val dark=ime.dark()
  val ink=panel.ink
  val surface=panel.keyColor
  paint.style=Paint.Style.FILL
  paint.textAlign=Paint.Align.CENTER
  val left=bubble.left
  val top=bubble.top
  val bottom=bubble.bottom
  val x=h.rect.centerX()
  val style=KeyboardAppearance.of(dark)
  keyShadow.color=style.shade
  val radius=min(bubble.width()*.34f,13*d)
  c.drawRoundRect(left,top+1.5f*d,bubble.right,bottom+1.5f*d,radius,radius,keyShadow)
  paint.color=if(dark)0xFF686971.toInt()else surface
  c.drawRoundRect(bubble,radius,radius,paint)
  popupOutline.color=if(dark)0x46FFFFFF else 0x3042495C
  c.drawRoundRect(bubble,radius,radius,popupOutline)
  if(alternatives.isNotEmpty()){
   val cell=alternativeCell()
   paint.textSize=min(22*d,cell*.88f)
   val baseline=(top+bottom-paint.ascent()-paint.descent())/2
   for(i in alternatives.indices){
    val index=alternativeAt(i,x,left,cell)
    if(index==altIndex){
     paint.color=panel.accent
     c.drawRoundRect(left+i*cell+d,top+d,left+(i+1)*cell-d,bottom-d,9*d,9*d,paint)
    }
    paint.color=if(index==altIndex)if(dark)Color.BLACK else Color.WHITE else ink
    c.drawText(alternatives[index],left+(i+.5f)*cell,baseline,paint)
   }
  }else{
   val label=h.key.label
   paint.color=ink;paint.textSize=32*d;paint.textAlign=Paint.Align.LEFT
   paint.getTextBounds(label,0,label.length,letterInk)
   val room=2*(min(x-left,bubble.right-x)-2*d)
   val scale=min(room/letterInk.width().coerceAtLeast(1),(bubble.height()-6*d)/letterInk.height().coerceAtLeast(1))
   if(scale<1f){
    paint.textSize*=scale.coerceAtLeast(.1f)
    paint.getTextBounds(label,0,label.length,letterInk)
   }
   c.drawText(label,x-letterInk.exactCenterX(),bubble.centerY()-letterInk.exactCenterY(),paint)
   paint.textAlign=Paint.Align.CENTER
  }
 }
 fun gestureLayout():GestureLayout {
  val letters=hits.filter{it.key.value.length==1&&it.key.value[0].isLetter()}
  return GestureLayout(letters.associate{it.key.value.lowercase()[0] to GesturePoint(it.rect.centerX(),it.rect.centerY())},if(letters.isEmpty())36*d else letters.map{it.rect.width()+6*d}.average().toFloat())
 }
 private fun animateTrack(target:Float){
  trackAnimation?.cancel()
  if(kotlin.math.abs(trackProgress-target)<.001f){trackProgress=target;return}
  if(!android.animation.ValueAnimator.areAnimatorsEnabled()){trackProgress=target;invalidate();return}
  trackAnimation=android.animation.ValueAnimator.ofFloat(trackProgress,target).apply{duration=110;interpolator=android.view.animation.DecelerateInterpolator();addUpdateListener{trackProgress=it.animatedValue as Float;invalidate()};start()}
 }
 private fun addSample(px:Float,py:Float,known:Hit?=null):Hit? {
  if(points.lastOrNull()?.let{hypot(px-it.x,py-it.y)<d}==true)return null
  points.add(PointF(px,py));val h=known?:nearest(px,py)
  if(h?.key?.value?.let{it.length==1&&it[0].isLetter()}==true){val ch=h.key.value.lowercase()[0];if(trace.lastOrNull()!=ch)trace.add(ch)}
  if(points.size>512){for(i in points.lastIndex-1 downTo 1 step 2)points.removeAt(i)}
  return h
 }
 private fun emitHit(h:Hit,upper:Boolean=false,contactTime:Long=touchStarted) {
  val value=h.key.value
  // A second finger can land before a one-shot Shift has been consumed.
  val actual=when {
   value.length!=1 || !value[0].isLetter() -> value
   upper || keyShift>0 -> value.uppercase()
   else -> value.lowercase()
  }
  val custom=customKey
  if(custom!=null)custom(actual)else ime.keyAt(actual,contactTime)
 }

 private fun sampleSwipe(x:Float,y:Float,time:Long) {
  val current=addSample(x,y) ?: return
  if(swiping || trace.size<2)return
  // A roll off the letter row onto Space cannot start decoding a whole word.
  if(current.key.value.singleOrNull()?.isLetter()!=true || !current.rect.contains(x,y))return
  val start=pressed ?: return
  val pitch=start.rect.width()+6*d
  // Quick rolls to the next key are common. A deliberate slow glide may be a short word.
  val threshold=if(time-touchStarted>=110L) max(24*d,.8f*pitch) else max(36*d,1.25f*pitch)
  if(hypot(x-startX,y-startY)>=threshold){swiping=true;primaryGap=null}
 }
 // Once a slide starts, follow the finger all the way back to its starting
 // point, including an UP delivered without a final MOVE. A slide over Shift
 // cancels the letter; a slide over a command can never activate it.
 private fun updateSlide(x:Float,y:Float){
  val hit=nearest(x,y)
  when{
   temporaryLayer!=null -> pressed=hit
   downKey==KeyboardModel.SHIFT -> pressed=hit?.takeIf{it.key.value.length==1}
   hit?.key?.value?.length==1 -> pressed=hit
  }
 }
 private fun insideGrid(x:Float,y:Float)=x>=0f && x<=width && y>=0f && y<=height
 private fun finishPrimary(px:Float,py:Float,discard:Boolean=false){
  if(sliding && !discard && !modifierUsed)updateSlide(px,py)
  sliding=false
  releaseFeedback(pressed)
  touchHandler.removeCallbacks(hold);touchHandler.removeCallbacks(repeatDelete);touchX=px;touchY=py
  if(!discard&&!modifierUsed&&!track&&!repeated){
   if(temporaryLayer!=null){if(shortcutLayer)nearest(px,py)?.takeIf{it.key.value.length==1}?.let{emitHit(it)}}
   else if(swiping){addSample(px,py);ime.swipe(trace.toList(),points.map{GesturePoint(it.x,it.y)},gestureLayout())}
   else if(alternatives.isNotEmpty()){selectAlternative(px);emit(alternatives[altIndex])}
   else if(insideGrid(px,py))pressed?.let{
    if(learnFromDown)learnTap(it,startX,startY)
    emitHit(it,downKey==KeyboardModel.SHIFT&&it.key.value.length==1)
   }
  }
  if(temporaryLayer!=null&&(shortcutLayer||discard)){switchLayer(temporaryLayer!!)}
  if(track){track=false;panel.trackpadActive=false;animateTrack(0f)}
  temporaryLayer=null;primaryGap=null;pressed=null;pointer=-1;downKey=null;swiping=false;trace.clear();points.clear();alternatives=emptyList();invalidate()
  if(!discard)performClick()
 }
 // The first thumb may still be settling in a gap. On Android 13+ either thumb
 // can also be rejected on POINTER_UP. Wait for a lift, long press or third contact.
 private fun pendingOnOverlap(e:MotionEvent):PendingTap? {
  if(e.pointerCount!=2 || pointer<0 || customKey!=null || swiping ||
     alternatives.isNotEmpty() || repeated)return null
  val first=pressed ?: return null
  val value=first.key.value
  // A second finger is not confirmation of a tap on Send or Backspace.
  // A system gesture can cancel either layout, even before Android 13.
  val command=value==KeyboardModel.ENTER || value==KeyboardModel.DELETE
  if(!command){
   if(keyLayer!=0 || (Build.VERSION.SDK_INT<33 && primaryGap==null))return null
   if(primaryGap==null && value!=KeyboardModel.SPACE && value.singleOrNull()?.isLetter()!=true)return null
   // Read an ordinary character on its original layer. A pending command,
   // however, must remain cancellable even when 123 switches immediately.
   val i=e.actionIndex
   if(nearest(e.getX(i),e.getY(i))?.key?.value==KeyboardModel.LAYER)return null
  }
  if(!insideGrid(touchX,touchY))return null
  return PendingTap(pointer,first,touchStarted,primaryGap,learnFromDown,startX,startY)
 }
 private fun resolvePendingTap(rejected:Int=-1) {
  val tap=pendingTap ?: return
  pendingTap=null
  if(tap.id==rejected || tap.outside)return
  val oldShift=keyShift
  val oldLayer=keyLayer
  if(tap.learn)learnTap(tap.hit,tap.x,tap.y)
  emitHit(tap.hit,contactTime=tap.contactTime)
  // A newline normally returns to letters. Here the user already pressed
  // the next layer key. Keep it on its own layer until its release.
  if(activeStream && downKey==KeyboardModel.LAYER && keyLayer!=oldLayer)switchLayer(oldLayer)
  // A held second letter's alternatives must use the newly committed case.
  if(keyShift!=oldShift && downKey?.singleOrNull()?.isLetter()==true)pressed?.rect?.let{
   pressed=nearest(it.centerX(),it.centerY())
  }
  performClick()
 }
 private fun lift(e:MotionEvent) {
  val i=e.actionIndex
  val id=e.getPointerId(i)
  val rejected=Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0
  resolvePendingTap(if(rejected)id else -1)
  when {
   id==pointer && track -> cancel()
   id==pointer -> finishPrimary(e.getX(i),e.getY(i),discard=rejected)
   rejected -> {extraTaps.remove(id);invalidate()}
   else -> finishExtra(id,e.getX(i),e.getY(i))
  }
 }
 // Alternate thumbs can start the next letter while the previous finger is still down.
 // Resolve that earlier tap before reading the layout and case for the new contact.
 private fun commitOverlappingTap(event:MotionEvent) {
  val entry=extraTaps.entries.firstOrNull() ?: return
  val i=event.findPointerIndex(entry.key)
  if(i>=0)finishExtra(entry.key,event.getX(i),event.getY(i))
 }

 private fun finishExtra(id:Int,px:Float,py:Float) {
  val tap=extraTaps.remove(id) ?: return
  // Painted keys remain locked on overlap, including Space next to Enter.
  if(insideGrid(px,py))tap.hit?.let {
   releaseFeedback(it)
   emitHit(it,tap.upper,tap.contactTime)
  }
  invalidate()
  performClick()
 }
 private fun startPress(e:MotionEvent,index:Int) {
  cancel()
  activeStream=true
  pointer=e.getPointerId(index);touchStarted=e.eventTime
  beginContact()
  startX=e.getX(index);startY=e.getY(index)
  touchX=startX;touchY=startY;lastMoveX=touchX;lastMoveY=touchY
  pressed=initialHit(touchX,touchY);downKey=pressed?.key?.value
  primaryGap=gapAt(pressed,touchX,touchY)
  learnFromDown=primaryGap==null && normalTyping() && downKey?.singleOrNull()?.isLetter()==true
  pressed?.let{h->
   ime.haptic()
   if(ime.prefs.getBoolean("sound",false))playSoundEffect(SoundEffectConstants.CLICK)
   if(h.key.value==KeyboardModel.LAYER&&keyLayer==0){temporaryLayer=0;emit(KeyboardModel.LAYER)}
   else if(h.key.value!=KeyboardModel.LAYER)touchHandler.postDelayed(hold,if(h.key.value==KeyboardModel.DELETE)380 else ViewConfiguration.getLongPressTimeout().toLong())
   if(h.key.value.length==1)addSample(touchX,touchY,h)
  }
  invalidate()
 }
 override fun onTouchEvent(e:MotionEvent):Boolean{
  // After a field or grid change only a fresh DOWN starts a new gesture.
  if(!activeStream && e.actionMasked!=MotionEvent.ACTION_DOWN)return true
  if(e.actionMasked!=MotionEvent.ACTION_DOWN && e.actionMasked!=MotionEvent.ACTION_CANCEL)settleContacts(e)
  when(e.actionMasked){
   MotionEvent.ACTION_DOWN->{startPress(e,0);return true}
   MotionEvent.ACTION_POINTER_DOWN->{
    if(track){anchor=ime.selectedEnd;invalidate();return true}
    resolvePendingTap()
    val i=e.actionIndex;val id=e.getPointerId(i)
    // An unsettled gap next to Shift can still become a lowercase letter.
    val upper=downKey==KeyboardModel.SHIFT && primaryGap==null
    if(!upper&&temporaryLayer==null){
     // Finish the older press once, including its selected variant or Delete repeat.
     // The new thumb owns the long-press timer from contact, regardless of lift order.
     val first=e.findPointerIndex(pointer)
     if(first>=0){touchX=e.getX(first);touchY=e.getY(first)}
     val earlier=pendingOnOverlap(e)
     if(pointer>=0)finishPrimary(touchX,touchY,discard=earlier!=null)
     commitOverlappingTap(e)
     // Committing Emoji can retire this grid synchronously. Do not start
     // a long-press timer on a keyboard which is no longer visible.
     if(!activeStream)return true
     startPress(e,i)
     pendingTap=earlier
     return true
    }
    // A held 123, like Shift, is only a modifier when a second finger types.
    modifierUsed=true
    if(!upper)shortcutLayer=true
    commitOverlappingTap(e)
    if(!activeStream)return true
    val x=e.getX(i);val y=e.getY(i);val hit=initialHit(x,y)
    extraTaps[id]=ExtraTap(hit,upper,e.eventTime,gapAt(hit,x,y));ime.haptic();invalidate();return true
   }
   MotionEvent.ACTION_MOVE->{
    val i=e.findPointerIndex(pointer);if(i<0)return true
    touchX=e.getX(i);touchY=e.getY(i)
    if(track){val dx=((touchX-lastMoveX)/(11*d)).toInt();val dy=if(anchor==null)((touchY-lastMoveY)/(36*d)).toInt()else 0;if(dx!=0||dy!=0){ime.moveCursor(dx.coerceIn(-12,12),dy,anchor);lastMoveX+=dx*11*d;if(dy!=0)lastMoveY=touchY};return true}
    if(modifierUsed)return true
    if(alternatives.isNotEmpty()){selectAlternative(touchX);return true}
    if(sliding){updateSlide(touchX,touchY);return true}
    if(hypot(touchX-startX,touchY-startY)>14*d){
     touchHandler.removeCallbacks(hold)
     when{
      temporaryLayer!=null || downKey==KeyboardModel.SHIFT || (downKey?.length==1 && keyLayer!=0)->{
       sliding=true
       if(temporaryLayer!=null)shortcutLayer=true
       updateSlide(touchX,touchY)
      }
       keyLayer==0&&downKey?.let{it.length==1&&it[0].isLetter()}==true&&customKey==null&&ime.prose&&!ime.privateField&&e.pointerCount==1&&extraTaps.isEmpty()->{
       for(h in 0 until e.historySize)sampleSwipe(e.getHistoricalX(i,h),e.getHistoricalY(i,h),e.getHistoricalEventTime(h))
       sampleSwipe(touchX,touchY,e.eventTime)
       if(swiping)invalidate()
      }
     }
    }
    // No visual state changed for a stationary contact or ordinary finger jitter.
    return true
   }
   MotionEvent.ACTION_POINTER_UP->{lift(e);return true}
   MotionEvent.ACTION_UP->{lift(e);cancel();return true}
   MotionEvent.ACTION_CANCEL->{temporaryLayer?.let{switchLayer(it)};cancel();return true}
  };return true
 }
 fun cancel(){activeStream=false;touchHandler.removeCallbacks(hold);touchHandler.removeCallbacks(repeatDelete);pendingTap=null;primaryGap=null;pressed=null;repeated=false;track=false;panel.trackpadActive=false;animateTrack(0f);anchor=null;alternatives=emptyList();trace.clear();points.clear();swiping=false;pointer=-1;extraTaps.clear();downKey=null;modifierUsed=false;shortcutLayer=false;temporaryLayer=null;sliding=false;invalidate()}
 override fun performClick():Boolean{super.performClick();return true}
 internal fun retire(){
  touchBias.reset()
  virtualVariants=null
  resetVirtualFocus()
  releaseFeedback.clear()
  trackAnimation?.cancel()
  trackAnimation=null
  trackProgress=0f
  cancel()
 }
 override fun onDetachedFromWindow(){
  retire()
  super.onDetachedFromWindow()
 }
 private var virtualSession=-1
 private var virtualBase=0
 internal fun virtualIdFor(index:Int)=if(index in hits.indices)virtualBase+index else View.NO_ID
 private var hover=View.NO_ID
 private var accessibilityFocus=View.NO_ID
 // Android may reuse the same virtual child id for a different key. Cache
 // actions only for the lifetime of the visible layout, including its case.
 private data class VirtualVariant(val action:AccessibilityNodeInfo.AccessibilityAction,val value:String)
 private var virtualVariants:android.util.SparseArray<List<VirtualVariant>>?=null
 private var variantsSession=-1
 override fun onVisibilityChanged(changedView:View,visibility:Int){
  super.onVisibilityChanged(changedView,visibility)
  if(visibility!=VISIBLE){virtualVariants=null;resetVirtualFocus()}
 }
 override fun onWindowVisibilityChanged(visibility:Int){
  super.onWindowVisibilityChanged(visibility)
  if(visibility!=VISIBLE){virtualVariants=null;resetVirtualFocus()}
 }
 // A cached accessibility action can arrive after a new input view,
 // an emoji panel or a different editor has replaced this key grid.
 private fun currentGrid():Boolean{
  val state=layoutState?:return false
  val host=parent as? ViewGroup?:return false
  return virtualSession==ime.session && ime.ownsPanel(panel) && host.parent===panel && host.visibility==VISIBLE &&
   panel.visibility==VISIBLE && isEnabled && visibility==VISIBLE &&
   (!isAttachedToWindow || isShown && windowVisibility==VISIBLE) &&
   state.language==ime.lang && state.enter==keyEnter() && state.shift==keyShift &&
   state.layer==keyLayer && state.input==ime.inputLayout && state.custom==(customKey!=null)
 }
 private fun variantsAvailable()=currentGrid() && isShown && windowVisibility==VISIBLE
 private fun variantsFor(id:Int,key:KeyboardModel.Key):List<VirtualVariant>{
  if(key.value.length!=1 || !variantsAvailable())return emptyList()
  if(variantsSession!=ime.session){
   virtualVariants=null
   variantsSession=ime.session
  }
  val byKey=virtualVariants?:android.util.SparseArray<List<VirtualVariant>>().also{virtualVariants=it}
  byKey[id]?.let{return it}
  val actions=variantsOf(key.value).drop(1).map{value->
   val label=when(value){
    "ъ"->"Ввести твёрдый знак «ъ»"
    "Ъ"->"Ввести заглавный твёрдый знак «Ъ»"
    else->if(value.firstOrNull()?.isUpperCase()==true)"Ввести заглавную «$value»"else "Ввести «$value»"
   }
   // Custom accessibility actions use a nonzero high byte. A fresh id
   // prevents a late action targeting another layout or editor.
   VirtualVariant(AccessibilityNodeInfo.AccessibilityAction(0x7e000000 or View.generateViewId(),label),value)
  }
  byKey.put(id,actions)
  return actions
 }
 private fun shiftState()=when(keyShift){2->"Постоянные заглавные";1->"Заглавная буква";else->"Строчные буквы"}
 private fun description(key:KeyboardModel.Key)=when(key.value){
  KeyboardModel.DELETE->"Удалить"
  KeyboardModel.ENTER->when(key.label){"↵"->"Новая строка";"Отпр."->"Отправить";else->key.label}
  KeyboardModel.SHIFT->if(Build.VERSION.SDK_INT>=30)"Регистр" else "Регистр, "+shiftState()
  KeyboardModel.SPACE->"Пробел"
  KeyboardModel.EMOJI->"Эмодзи"
  else->key.label
 }
 private fun virtualEvent(id:Int,type:Int,variant:String?=null) {
  val hit=hits.getOrNull(id)?:return
  val owner=parent?:return
  if(!context.getSystemService(AccessibilityManager::class.java).isEnabled)return
  val event=AccessibilityEvent.obtain(type)
  event.packageName=context.packageName
  event.className="android.widget.Button"
  val protect=ime.privateField && type==AccessibilityEvent.TYPE_VIEW_CLICKED && hit.key.value.length==1
  event.isPassword=protect
  if(!protect)event.contentDescription=variant?:description(hit.key)
  event.isEnabled=isEnabled
  event.setSource(this,virtualIdFor(id))
  owner.requestSendAccessibilityEvent(this,event)
 }
 private fun updateHover(id:Int){
  if(hover==id)return
  val previous=hover
  hover=id
  virtualEvent(id,AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
  virtualEvent(previous,AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
 }
 private fun updateVirtualFocus(id:Int):Boolean{
  if(accessibilityFocus==id)return false
  val old=accessibilityFocus
  accessibilityFocus=id
  virtualEvent(old,AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
  virtualEvent(id,AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
  invalidate()
  return true
 }
 private fun resetVirtualFocus(){
  updateHover(View.NO_ID)
  updateVirtualFocus(View.NO_ID)
 }
 override fun dispatchHoverEvent(event:MotionEvent):Boolean {
  val manager=context.getSystemService(AccessibilityManager::class.java)
  if(!manager.isEnabled || !manager.isTouchExplorationEnabled)return super.dispatchHoverEvent(event)
  return when(event.actionMasked){
   MotionEvent.ACTION_HOVER_EXIT->{updateHover(View.NO_ID);true}
   MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE->{
    val hit=nearest(event.x,event.y)?.takeIf{it.key.value.isNotEmpty()}
    updateHover(if(hit==null)View.NO_ID else hits.indexOf(hit))
    hit!=null
   }
   else->super.dispatchHoverEvent(event)
  }
 }
 private val virtualKeys=object:AccessibilityNodeProvider(){
  override fun createAccessibilityNodeInfo(id:Int):AccessibilityNodeInfo? {
   if(id==View.NO_ID){
    val info=AccessibilityNodeInfo.obtain(this@KeysView)
    onInitializeAccessibilityNodeInfo(info)
    if(currentGrid())for(i in hits.indices)if(hits[i].key.value.isNotEmpty())info.addChild(this@KeysView,virtualIdFor(i))
    return info
   }
   val index=id-virtualBase
   val h=hits.getOrNull(index)?.takeIf{it.key.value.isNotEmpty()}?:return null
   val info=AccessibilityNodeInfo.obtain()
   info.packageName=context.packageName
   info.className="android.widget.Button"
   info.text=h.key.label
   info.contentDescription=description(h.key)
   if(Build.VERSION.SDK_INT>=30 && h.key.value==KeyboardModel.SHIFT)info.stateDescription=shiftState()
   info.setSource(this@KeysView,id)
   info.setParent(this@KeysView)
   val rect=Rect()
   h.rect.roundOut(rect)
   info.setBoundsInParent(rect)
   val loc=IntArray(2)
   getLocationOnScreen(loc)
   rect.offset(loc[0],loc[1])
   info.setBoundsInScreen(rect)
   if(!currentGrid()){
    info.isVisibleToUser=false;info.isEnabled=false
    return info
   }
   info.isVisibleToUser=this@KeysView.isShown
   info.isEnabled=true
   info.isClickable=true
   info.isFocusable=true
   if(Build.VERSION.SDK_INT>=29)info.isTextEntryKey=h.key.value.length==1 || h.key.value==KeyboardModel.SPACE
   info.isAccessibilityFocused=accessibilityFocus==index
   info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
   for(variant in variantsFor(index,h.key))info.addAction(variant.action)
   info.addAction(if(info.isAccessibilityFocused)
    AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
    else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
   return info
  }
  override fun findFocus(focus:Int):AccessibilityNodeInfo? =
   if(focus==AccessibilityNodeInfo.FOCUS_ACCESSIBILITY && accessibilityFocus in hits.indices && currentGrid())
    createAccessibilityNodeInfo(virtualIdFor(accessibilityFocus)) else null
  override fun performAction(id:Int,action:Int,args:Bundle?):Boolean {
   if(!currentGrid())return false
   val index=id-virtualBase
   val hit=hits.getOrNull(index)?.takeIf{it.key.value.isNotEmpty()}?:return false
   return when(action){
    AccessibilityNodeInfo.ACTION_CLICK->{
     virtualEvent(index,AccessibilityEvent.TYPE_VIEW_CLICKED)
     emit(hit.key.value)
     true
    }
    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS->updateVirtualFocus(index)
    AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS->index==accessibilityFocus && updateVirtualFocus(View.NO_ID)
    else->{
     if(variantsSession!=ime.session || !variantsAvailable())return false
     val variant=virtualVariants?.get(index)?.firstOrNull{it.action.id==action}?:return false
     virtualEvent(index,AccessibilityEvent.TYPE_VIEW_CLICKED,variant.value)
     emit(variant.value)
     true
    }
   }
  }
 }
 override fun getAccessibilityNodeProvider():AccessibilityNodeProvider=virtualKeys
}


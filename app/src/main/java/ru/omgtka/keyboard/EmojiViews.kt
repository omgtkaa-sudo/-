package ru.omgtka.keyboard

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray

object EmojiArtwork {
 private val cache=object:LruCache<String,Bitmap>(8*1024*1024){override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount}
 private var known:Set<String>?=null
 fun key(value:String)=value.codePoints().toArray().filter{it!=0xfe0f}.joinToString("-"){val hex=Integer.toHexString(it);if(BuildConfig.STORE_EDITION)hex.padStart(4,'0')else hex}
 @Synchronized fun available(context:Context):Set<String>{
  if(known==null)known=runCatching{val data=JSONArray(context.assets.open("${BuildConfig.ART_DIRECTORY}-index.json").bufferedReader().use{it.readText()});(0 until data.length()).map{data.getString(it)}.toSet()}.getOrDefault(emptySet())
  return known!!
 }
 fun bitmap(context:Context,emoji:String):Bitmap?{
  val key=key(emoji);cache.get(key)?.let{return it}
  if(key !in available(context))return null
  return runCatching{context.assets.open("${BuildConfig.ART_DIRECTORY}/$key.webp").use{BitmapFactory.decodeStream(it)}}.getOrNull()?.also{cache.put(key,it)}
 }
}

class EmojiCell @JvmOverloads constructor(context:Context,val font:Typeface=Typeface.DEFAULT,val useArtwork:Boolean=true):View(context){
 private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
 private val bounds=RectF()
 private var artwork:Bitmap?=null
 var emoji="";private set
 // GridView owns item taps/focus; a focusable child prevents its item-click callback.
 init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES;isFocusable=false}
 fun bind(value:String,name:String){if(emoji!=value){emoji=value;artwork=if(useArtwork)EmojiArtwork.bitmap(context,value)else null};contentDescription=name;invalidate()}
 override fun onDraw(canvas:Canvas){
  val bitmap=artwork
  if(bitmap!=null){val side=minOf(28f*resources.displayMetrics.density,minOf(width.toFloat(),height.toFloat())*.78f);bounds.set((width-side)/2,(height-side)/2,(width+side)/2,(height+side)/2);canvas.drawBitmap(bitmap,null,bounds,paint)}
  else{paint.typeface=font;paint.textAlign=Paint.Align.CENTER;paint.textSize=27*resources.displayMetrics.density;paint.color=Color.WHITE;canvas.drawText(emoji,width/2f,height/2f-(paint.ascent()+paint.descent())/2,paint)}
 }
 override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button"}
 override fun performClick():Boolean{super.performClick();return true}
}

class EmojiCategoryView @JvmOverloads constructor(context:Context,val kind:String="recent",val title:String="Недавние",val dark:Boolean=false):View(context){
 private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 private val palette=KeyboardAppearance.of(dark)
 private val outline=Path()
 init{isClickable=true;isFocusable=true;contentDescription=title}
 override fun onDraw(canvas:Canvas){
  val saved=canvas.save()
  val size=minOf(width,height).toFloat()
  canvas.translate((width-size)/2,(height-size)/2)
  canvas.scale(size/40,size/40)
  val active=isSelected || isPressed
  paint.style=Paint.Style.FILL
  paint.color=if(dark)0xFF50545F.toInt()else Color.WHITE
  if(active)canvas.drawCircle(20f,20f,16.5f,paint)
  paint.style=Paint.Style.STROKE
  paint.strokeWidth=if(active)1.9f else 1.65f
  paint.strokeCap=Paint.Cap.ROUND
  paint.strokeJoin=Paint.Join.ROUND
  paint.color=if(active)palette.link else palette.secondary
  when(kind){
   "recent"->{canvas.drawCircle(20f,20f,9f,paint);canvas.drawLine(20f,14f,20f,20f,paint);canvas.drawLine(20f,20f,25f,23f,paint)}
   "Smileys & Emotion"->{canvas.drawCircle(20f,20f,10f,paint);canvas.drawPoint(16f,17f,paint);canvas.drawPoint(24f,17f,paint);canvas.drawArc(15f,17f,25f,26f,15f,150f,false,paint)}
   "People & Body"->{canvas.drawCircle(20f,14f,4f,paint);canvas.drawArc(12f,20f,28f,34f,180f,180f,false,paint);canvas.drawLine(12f,27f,28f,27f,paint)}
   "Animals & Nature"->{val path=outline;path.rewind();path.moveTo(11f,25f);path.lineTo(10f,10f);path.lineTo(17f,15f);path.lineTo(23f,15f);path.lineTo(30f,10f);path.lineTo(29f,25f);path.quadTo(20f,33f,11f,25f);canvas.drawPath(path,paint);canvas.drawPoint(16f,21f,paint);canvas.drawPoint(24f,21f,paint)}
   "Food & Drink"->{canvas.drawOval(11f,15f,29f,30f,paint);canvas.drawLine(20f,16f,21f,10f,paint);canvas.drawOval(22f,9f,29f,13f,paint)}
   "Travel & Places"->{val path=outline;path.rewind();path.moveTo(20f,10f);path.lineTo(22f,18f);path.lineTo(30f,23f);path.lineTo(22f,22f);path.lineTo(22f,28f);path.lineTo(18f,28f);path.lineTo(18f,22f);path.lineTo(10f,23f);path.lineTo(18f,18f);path.close();canvas.drawPath(path,paint)}
   "Activities"->{canvas.drawCircle(20f,20f,10f,paint);canvas.drawLine(12f,14f,28f,26f,paint);canvas.drawLine(14f,28f,26f,12f,paint);canvas.drawArc(13f,10f,27f,30f,90f,180f,false,paint)}
   "Objects"->{canvas.drawCircle(20f,17f,7f,paint);canvas.drawLine(16f,22f,17f,27f,paint);canvas.drawLine(24f,22f,23f,27f,paint);canvas.drawLine(17f,27f,23f,27f,paint);canvas.drawLine(18f,30f,22f,30f,paint)}
   "Symbols"->{val path=outline;path.rewind();path.moveTo(20f,29f);path.cubicTo(1f,17f,13f,7f,20f,16f);path.cubicTo(27f,7f,39f,17f,20f,29f);canvas.drawPath(path,paint)}
   else->{canvas.drawLine(13f,30f,13f,10f,paint);canvas.drawRect(13f,10f,29f,21f,paint)}
  };canvas.restoreToCount(saved)
 }
 override fun setSelected(selected:Boolean){
  if(isSelected==selected)return
  super.setSelected(selected)
  invalidate()
 }
 override fun drawableStateChanged(){super.drawableStateChanged();invalidate()}
 override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button";info.isSelected=isSelected}
 override fun performClick():Boolean{super.performClick();return true}
}

class EmojiSearchIcon(val tint:Int,val density:Float):Drawable(){
 private val paint=Paint(3)
 override fun draw(canvas:Canvas){val save=canvas.save();canvas.translate(bounds.left.toFloat(),bounds.top.toFloat());canvas.scale(bounds.width()/20f,bounds.height()/20f);paint.color=tint;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.7f;paint.strokeCap=Paint.Cap.ROUND;canvas.drawCircle(8f,8f,5.5f,paint);canvas.drawLine(12f,12f,18f,18f,paint);canvas.restoreToCount(save)}
 override fun setAlpha(alpha:Int){paint.alpha=alpha}
 override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
 @Deprecated("Deprecated in Java")override fun getOpacity()=PixelFormat.TRANSLUCENT
 override fun getIntrinsicWidth()=(20*density).toInt()
 override fun getIntrinsicHeight()=(20*density).toInt()
}

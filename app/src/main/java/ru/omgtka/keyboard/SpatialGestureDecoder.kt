package ru.omgtka.keyboard

import kotlin.math.*

/** Geometry uses the same view coordinates as the captured MotionEvents. */
data class GesturePoint(val x:Float,val y:Float)
data class GestureLayout(val centers:Map<Char,GesturePoint>,val unit:Float){
 val signature:String by lazy { centers.entries.sortedBy{it.key}.joinToString(";"){"${it.key}:${it.value.x.toBits()},${it.value.y.toBits()}"}+":${unit.toBits()}" }
}
data class GestureMatch(val word:String,val cost:Double)

class SpatialGestureDecoder {
 private class Positions {
  var indices=IntArray(8)
  var size=0
  fun add(order:Int){
   if(size==indices.size)indices=indices.copyOf(size*2)
   indices[size++]=order
  }
 }
 private data class WordIndex(val source:List<Lexicon.Word>,val endpoints:Map<Int,Positions>)
 private fun key(first:Char,last:Char)=(first.code shl 16) or last.code
 private val wordIndices=ArrayList<WordIndex>(2)
 // Dictionaries are immutable for the lifetime of a Lexicon; retain at most two languages.
 private fun index(words:List<Lexicon.Word>):WordIndex {
  wordIndices.firstOrNull{it.source===words}?.let{return it}
  val pairs=HashMap<Int,Positions>()
  words.forEachIndexed{order,word->
   val text=word.text
   if(text.length in 2..24)pairs.getOrPut(key(text.first(),text.last())){Positions()}.add(order)
  }
  return WordIndex(words,pairs).also{if(wordIndices.size>=2)wordIndices.removeAt(0);wordIndices.add(it)}
 }
 private fun eligible(words:List<Lexicon.Word>,layout:GestureLayout,first:GesturePoint,last:GesturePoint):IntArray{
  val threshold=layout.unit*layout.unit*1.35f
  val starts=layout.centers.filterValues{squared(first,it)<=threshold}.keys
  val ends=layout.centers.filterValues{squared(last,it)<=threshold}.keys
  if(starts.isEmpty() || ends.isEmpty())return IntArray(0)
  val pairs=index(words).endpoints
  val groups=ArrayList<Positions>()
  var size=0
  for(a in starts)for(b in ends){
   val group=pairs[key(a,b)]?:continue
   groups.add(group)
   size+=group.size
  }
  val result=IntArray(size)
  var at=0
  for(group in groups){group.indices.copyInto(result,at,0,group.size);at+=group.size}
  // Keep the dictionary's original tie order, sorting only the matching pairs.
  if(groups.size>1)result.sort()
  return result
 }
 private data class Shape(val samples:List<GesturePoint>,val length:Float)
 private val layouts=object:LinkedHashMap<String,MutableMap<String,Shape>>(3,0.75f,true){override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,MutableMap<String,Shape>>?)=size>3}
 @Synchronized fun decode(points:List<GesturePoint>,layout:GestureLayout,words:List<Lexicon.Word>):List<GestureMatch>{
  if(points.size<2||layout.unit<=0||!layout.unit.isFinite())return emptyList()
  val path=points.filter{it.x.isFinite()&&it.y.isFinite()}
  val distance=length(path)
  if(path.size<2||!distance.isFinite()||distance<layout.unit*.6f)return emptyList()
  val observed=resample(path,24);val first=observed.first();val last=observed.last();val unit=layout.unit
  val shortlist=java.util.PriorityQueue<Pair<Lexicon.Word,Double>>(compareByDescending<Pair<Lexicon.Word,Double>>{it.second}.thenByDescending{it.first.text})
  for(order in eligible(words,layout,first,last)){
   val word=words[order]
   val start=layout.centers[word.text.first()]?:continue;val end=layout.centers[word.text.last()]?:continue
   val endpoints=(squared(first,start)+squared(last,end))/(unit*unit)
   val shape=shape(word.text,layout)?:continue
   val aligned=observed.indices.sumOf{squared(observed[it],shape.samples[it]).toDouble()}/(observed.size*unit*unit)
   val lengthCost=abs(ln((distance+unit)/(shape.length+unit)).toDouble())
   val score=aligned+endpoints*.8+lengthCost*.18-ln(word.frequency.toDouble()+1)*.025
   if(shortlist.size<80||score<shortlist.element().second){shortlist.add(word to score);if(shortlist.size>80)shortlist.poll()}
  }
  // Reuse two rows for all shortlisted paths. Every shape has the same sample count.
  val firstRow=DoubleArray(observed.size+1)
  val secondRow=DoubleArray(observed.size+1)
  return shortlist.map{(word,_)->
   val shape=shape(word.text,layout)!!
   val aligned=observed.indices.sumOf{squared(observed[it],shape.samples[it]).toDouble()}/(observed.size*unit*unit)
   val dtw=dtw(observed,shape.samples,firstRow,secondRow)/(unit*unit)
   val endpoints=(squared(first,shape.samples.first())+squared(last,shape.samples.last()))/(unit*unit)
   val lengthCost=abs(ln((distance+unit)/(shape.length+unit)).toDouble())
   GestureMatch(word.text,aligned*.5+dtw*.5+endpoints*.8+lengthCost*.18-ln(word.frequency.toDouble()+1)*.025)
  }.filter{it.cost<2.0}.sortedBy{it.cost}.take(3)
 }
 private fun shape(word:String,layout:GestureLayout):Shape?{
  val cache=layouts.getOrPut(layout.signature){object:LinkedHashMap<String,Shape>(512,0.75f,true){override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Shape>?)=size>4096}}
  cache[word]?.let{return it}
  val path=ArrayList<GesturePoint>();for(ch in word){val p=layout.centers[ch]?:return null;if(path.lastOrNull()!=p)path.add(p)}
  if(path.isEmpty())return null
  return Shape(resample(path,24),length(path)).also{cache[word]=it}
 }
 companion object {
  fun squared(a:GesturePoint,b:GesturePoint):Float {val dx=a.x-b.x;val dy=a.y-b.y;return dx*dx+dy*dy}
  fun length(points:List<GesturePoint>):Float{var total=0f;for(i in 1 until points.size)total+=sqrt(squared(points[i-1],points[i]));return total}
  fun resample(points:List<GesturePoint>,n:Int):List<GesturePoint>{
   require(n>1);if(points.isEmpty())return emptyList();if(points.size==1)return List(n){points[0]}
   val distances=FloatArray(points.size);for(i in 1 until points.size)distances[i]=distances[i-1]+sqrt(squared(points[i-1],points[i]))
   val total=distances.last();if(total<.001f)return List(n){points[0]}
   var segment=1
   return (0 until n).map{i->val position=total*i/(n-1);while(segment<points.lastIndex&&distances[segment]<position)segment++;val span=distances[segment]-distances[segment-1];val t=if(span<.001f)0f else (position-distances[segment-1])/span;val a=points[segment-1];val b=points[segment];GesturePoint(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t)}
  }
  private fun dtw(a:List<GesturePoint>,b:List<GesturePoint>,first:DoubleArray,second:DoubleArray):Double{
   var previous=first;var row=second;previous.fill(Double.POSITIVE_INFINITY);previous[0]=0.0
   for(i in a.indices){row.fill(Double.POSITIVE_INFINITY);for(j in max(0,i-6)..min(b.lastIndex,i+6)){row[j+1]=squared(a[i],b[j])+minOf(previous[j],previous[j+1],row[j])};val swap=previous;previous=row;row=swap}
   return previous.last()/(a.size+b.size)
  }
 }
}

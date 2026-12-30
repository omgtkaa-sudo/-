package ru.omgtka.keyboard

import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class EngineRegressionTest {
 private fun referenceDistance(a:String,b:String):Int {
  val d=Array(a.length+1){IntArray(b.length+1)}
  for(i in 0..a.length)d[i][0]=i;for(j in 0..b.length)d[0][j]=j
  for(i in 1..a.length)for(j in 1..b.length){d[i][j]=minOf(d[i-1][j]+1,d[i][j-1]+1,d[i-1][j-1]+if(a[i-1]==b[j-1])0 else 1);if(i>1&&j>1&&a[i-1]==b[j-2]&&a[i-2]==b[j-1])d[i][j]=min(d[i][j],d[i-2][j-2]+1)}
  return d[a.length][b.length]
 }
 @Test fun rollingDistanceMatchesPreviousAlgorithm(){
  val random=java.util.Random(1301);val alphabet="абвеёжзийabcde’'"
  fun randomWord()=(0 until random.nextInt(25)).map{alphabet[random.nextInt(alphabet.length)]}.joinToString("")
  val pairs=listOf("" to "hello","првиет" to "привет","thsi" to "this","CA" to "ABC","ё" to "е")+(0 until 4000).map{randomWord() to randomWord()}
  for((a,b)in pairs)assertEquals("$a / $b",referenceDistance(a,b),WordDistance.between(a,b))
 }
 @Test fun hitTestingKeepsRowsMarginsTiesAndRejectsInvalidCoordinates(){
  val detector=KeyHitDetector<String>();detector.update(listOf(KeyHitDetector.Target("q",20f,5f,45f),KeyHitDetector.Target("w",60f,5f,45f),KeyHitDetector.Target("a",30f,55f,95f)))
  assertEquals("q",detector.nearest(40f,20f,80f,100f,1f));assertEquals("w",detector.nearest(61f,20f,80f,100f,1f));assertEquals("a",detector.nearest(20f,70f,80f,100f,1f));assertEquals("q",detector.nearest(-10f,20f,80f,100f,1f))
  assertNull(detector.nearest(-11f,20f,80f,100f,1f));assertNull(detector.nearest(20f,-1f,80f,100f,1f));assertNull(detector.nearest(Float.NaN,20f,80f,100f,1f));assertNull(detector.nearest(20f,Float.POSITIVE_INFINITY,80f,100f,1f))
  detector.update(emptyList());assertNull(detector.nearest(20f,20f,80f,100f,1f))
 }
 private fun layout(language:String,scale:Float=1f):GestureLayout {
  val rows=if(language=="ru")listOf("йцукенгшщзх","фывапролджэ","ячсмитьбю")else listOf("qwertyuiop","asdfghjkl","zxcvbnm")
  return GestureLayout(rows.flatMapIndexed{row,keys->keys.mapIndexed{column,char->char to GesturePoint((column*40f+20f+row*9f)*scale,(row*52f+26f)*scale)}}.toMap(),40f*scale)
 }
 private fun route(word:String,layout:GestureLayout,noise:Float):List<GesturePoint>{
  val points=word.map{layout.centers.getValue(it)}.fold(ArrayList<GesturePoint>()){acc,p->if(acc.lastOrNull()!=p)acc.add(p);acc}
  return SpatialGestureDecoder.resample(points,48).mapIndexed{i,p->GesturePoint(p.x+sin(i*1.7).toFloat()*noise*layout.unit,p.y+cos(i*.9).toFloat()*noise*layout.unit)}
 }
 @Test fun fractionalResizeMatchesFreshDecoderAfterCacheWasWarmed(){
  val first=layout("en");val resized=first.copy(centers=first.centers.mapValues{(_,p)->GesturePoint(p.x+.25f,p.y+.25f)})
  val words=listOf(Lexicon.Word("hello",1000),Lexicon.Word("help",500));val cached=SpatialGestureDecoder()
  cached.decode(route("hello",first,0f),first,words)
  val path=route("hello",resized,0f)
  assertEquals(SpatialGestureDecoder().decode(path,resized,words),cached.decode(path,resized,words))
 }
 @Test fun pairedEndpointIndexPreservesScoresTiesAndOverlappingNeighbors(){
  val random=java.util.Random(2406)
  val decoder=SpatialGestureDecoder()
  val original=ReferenceSpatialGestureDecoder()
  for(language in listOf("en","ru")){
   val base=layout(language)
   val keys=base.centers.keys.toList()
   val words=List(850){
    val raw=buildString{
     append(keys[random.nextInt(3)])
     repeat(2+random.nextInt(4)){append(keys[random.nextInt(keys.size)])}
     append(keys[5+random.nextInt(3)])
    }
    Lexicon.Word(raw,(it%6+1).toLong())
   }+listOf(Lexicon.Word("",1),Lexicon.Word("!",1),Lexicon.Word("x".repeat(25),1))
   for(i in 0 until 18){
    val g=if(i%2==0)base else layout(language,.75f)
    val trace=route(words[i].text,g,(i%7)*.09f)
    assertEquals(original.decode(trace,g,words),decoder.decode(trace,g,words))
   }
   val path=route(words.first().text,base,0f)
   assertTrue(decoder.decode(path,base.copy(unit=Float.NaN),words).isEmpty())
   assertTrue(decoder.decode(path,base.copy(centers=emptyMap()),words).isEmpty())
   val ties=List(100){Lexicon.Word(words.first().text,1)}
   assertEquals(original.decode(path,base,ties),decoder.decode(path,base,ties))
  }
 }
 @Test fun indexedGesturesMatchPreviousCandidatesAndMeasureDesktopTime(){
  val context=RuntimeEnvironment.getApplication();val updated=SpatialGestureDecoder();val reference=ReferenceSpatialGestureDecoder();val rows=JSONArray();var comparisons=0
  for((language,examples)in listOf("en" to listOf("hello","keyboard","world","test","please","tomorrow","people","thanks"),"ru" to listOf("привет","клавиатура","спасибо","сегодня","завтра","пожалуйста","хорошо","работа"))){
   val dictionary=context.assets.open("$language.txt").bufferedReader().useLines{lines->lines.mapNotNull{line->val split=line.lastIndexOf(' ');if(split<0)null else Lexicon.Word(line.substring(0,split),line.substring(split+1).toLongOrNull()?:1)}.toList()}
   val geometry=layout(language);val paths=examples.flatMap{word->listOf(0f,.08f,.22f).map{route(word,geometry,it)}}
   for(path in paths){assertEquals(reference.decode(path,geometry,dictionary),updated.decode(path,geometry,dictionary));comparisons++}
   val oldTimes=ArrayList<Double>();val newTimes=ArrayList<Double>()
   repeat(3){round->for(path in paths){fun measure(block:()->Unit):Double{val start=System.nanoTime();block();return (System.nanoTime()-start)/1e6};if(round%2==0){oldTimes.add(measure{reference.decode(path,geometry,dictionary)});newTimes.add(measure{updated.decode(path,geometry,dictionary)})}else{newTimes.add(measure{updated.decode(path,geometry,dictionary)});oldTimes.add(measure{reference.decode(path,geometry,dictionary)})}}}
   fun percentile(values:List<Double>,q:Double)=values.sorted()[((values.size-1)*q).toInt()]
   rows.put(JSONObject().put("language",language).put("dictionaryWords",dictionary.size).put("paths",paths.size).put("measuredRuns",oldTimes.size).put("referenceP50Ms",percentile(oldTimes,.5)).put("indexedP50Ms",percentile(newTimes,.5)).put("referenceP95Ms",percentile(oldTimes,.95)).put("indexedP95Ms",percentile(newTimes,.95)))
   // Different list, same language: index must not be carried over from an earlier dictionary.
   val smaller=listOf(Lexicon.Word(examples.first(),100));assertEquals(reference.decode(paths.first(),geometry,smaller),updated.decode(paths.first(),geometry,smaller))
  }
  assertEquals(48,comparisons)
  val folder=File(System.getProperty("keyboard.previewDir")!!).parentFile!!.resolve("verification").apply{mkdirs()}
  File(folder,"engine-comparison.json").writeText(JSONObject().put("environment","Desktop JVM/Robolectric; synthetic paths, not device latency").put("equivalentCandidateComparisons",comparisons).put("results",rows).toString(2))
 }
}

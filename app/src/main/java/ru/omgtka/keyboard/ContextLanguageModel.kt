package ru.omgtka.keyboard

import android.content.Context
import java.util.Locale

/** Small immutable offline backoff model trained on public CC0 sentences. */
class ContextLanguageModel(context:Context){
 data class Prediction(val word:String,val score:Double)
 private data class Entry(val total:Int,val words:List<Pair<String,Int>>)
 private val models=HashMap<String,Map<String,Entry>>()
 init {for(lang in listOf("ru","en")){
  models[lang]=context.assets.open("context-$lang.tsv").bufferedReader().useLines{lines->lines.associate{line->
   val columns=line.split('\t');check(columns.size==3)
   columns[0] to Entry(columns[1].toInt(),columns[2].split(',').map{val split=it.lastIndexOf(':');it.substring(0,split) to it.substring(split+1).toInt()})
  }}
 }}
 fun ranked(before:String,lang:String):List<Prediction> = ranked(recentWords(before,2),lang)
 internal fun ranked(words:List<String>,lang:String):List<Prediction>{
  val model=models[lang].orEmpty();val scores=HashMap<String,Double>()
  fun add(key:String,strength:Double){val entry=model[key]?:return;for((word,count)in entry.words)scores[word]=(scores[word]?:0.0)+strength*count/entry.total}
  if(words.isEmpty())add("<s>",.28)else{
   add(words.last(),.28)
   val pair=if(words.size>1)words[0]+" "+words[1] else null
   if(pair!=null)add(pair,.72)
   // Gentle authored prior preserves useful greetings without overriding strong two-word context.
   val prior=if(pair!=null&&model.containsKey(pair)).006 else .025
   NextWords.prior(words.last(),lang).forEachIndexed{i,word->val normalized=normalize(word);scores[normalized]=(scores[normalized]?:0.0)+prior/(i+1)}
  }
  return scores.map{Prediction(it.key,it.value)}.sortedWith(compareByDescending<Prediction>{it.score}.thenBy{it.word})
 }
 // Only voluntary next-word suggestions see the longer phrase context.
 // Autocorrection and partial-word ranking retain their calibrated scores.
 fun predict(before:String,lang:String):List<String> = PhrasePrediction.predict(before,lang,this)
 // In an open phrase keep room for a well-attested alternative. A lone
 // word's frequency cannot justify a continuation for a different pair.
 internal fun commonContinuation(pair:String,lang:String):String?{
  val entry=models[lang]?.get(pair)?:return null
  val (candidate,count)=entry.words.firstOrNull()?:return null
  return candidate.takeIf{count>=4 && count*12>=entry.total}
 }
 companion object{
  fun normalize(word:String)=word.lowercase(Locale.ROOT).replace('’','\'')
  // The prediction model uses at most two words. Do not copy or tokenize a
  // whole 512-character window for each new letter when the suffix suffices.
  internal fun recentWords(before:String,count:Int):List<String>{
   val words=ArrayList<String>(2)
   val limit=maxOf(0,before.length-512)
   var end=before.length
   while(end>limit && words.size<count){
    if(before[end-1] in ".!?;\n")break
    val start=TextUnits.wordStart(before,end,limit)
    if(start==end){end-=Character.charCount(Character.codePointBefore(before,end));continue}
    words.add(normalize(before.substring(start,end)))
    end=start
   }
   words.reverse()
   return words
  }
  fun contextWords(before:String):List<String> = recentWords(before,Int.MAX_VALUE)
  fun render(word:String,before:String,lang:String):String = if(lang=="en"&&word=="i")"I"else if(TextUnits.sentenceStart(before))word.replaceFirstChar{it.titlecase()}else word
 }
}

object CorrectionPolicy{
 /** Do not rewrite identifiers, names, deliberate capitalization, or URL-like tokens. */
 fun permits(raw:String,before:String):Boolean{
  if(raw.length !in 3..24||raw.any{it.isUpperCase()})return false
  if(!raw.all{it.isLetter()||it=='\''||it=='’'})return false
  val script=raw.filter{it.isLetter()}.map{Character.UnicodeScript.of(it.code)}.toSet()
  if(script.size!=1)return false
  return plainToken(before)
 }
 fun plainToken(before:String):Boolean{
  val token=before.takeLastWhile{!it.isWhitespace()}.trimStart('(','[','{','"','“','«')
  return token.none{it in "@#./\\:_=+-&%~|$"||it.isDigit()||it=='\u0301'}
 }
}

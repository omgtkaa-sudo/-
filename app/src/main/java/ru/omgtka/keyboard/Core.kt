package ru.omgtka.keyboard

import android.content.Context
import android.icu.text.BreakIterator
import java.util.Locale
import kotlin.math.*

object TextUnits {
 fun previous(text: String): Int { if(text.isEmpty()) return 0; val it=BreakIterator.getCharacterInstance(Locale.ROOT); it.setText(text); it.last(); val p=it.previous(); return if(p<0) text.length else text.length-p }
 private val followingWord=Regex("^[\\p{L}]+(?:['’][\\p{L}]+)*")
 // Scanning backwards avoids retrying an end-anchored regex at every position
 // in a draft. Apostrophes belong to the word only when surrounded by letters.
 internal fun wordStart(text:String,end:Int,limit:Int=0):Int {
  var at=end
  while(at>limit){
   val cp=Character.codePointBefore(text,at)
   val start=at-Character.charCount(cp)
   if(start<limit)break
   if(Character.isLetter(cp)){
    at=start
   }else if(at<end && start>limit && (text[start]=='\'' || text[start]=='’')){
    val left=Character.codePointBefore(text,start)
    if(!Character.isLetter(left) || start-Character.charCount(left)<limit)break
    at=start-Character.charCount(left)
   }else break
  }
  return at
 }
 fun wordBefore(text:String):String=text.substring(wordStart(text,text.length))
 // A phrase rule needs the entire previous token on this line. Never use
 // the end of a handle or URL, or reach across a newline to find a particle.
 internal fun previousPlainWord(text:String)=plainWordsBefore(text,1).lastOrNull().orEmpty()
 internal fun plainWordsBefore(text:String,count:Int=2):List<String>{
  val words=ArrayList<String>(2)
  var at=text.length
  while(at>0 && words.size<count){
   var end=at
   while(end>0 && (text[end-1]==' ' || text[end-1]=='\u00a0'))end--
   if(end==at || end==0)break
   var start=end
   while(start>0 && text[start-1].isLetter())start--
   if(start==end || start>0 && !text[start-1].isWhitespace())break
   words.add(text.substring(start,end).lowercase(Locale.ROOT))
   at=start
  }
  words.reverse()
  return words
 }
 fun wordAfter(text:String):String=followingWord.find(text)?.value.orEmpty()
 internal fun wordSuffix(prefix:String,following:String):String {
  if(following.isEmpty())return ""
  if(following.first() !in "'’")return wordAfter(following)
  // Keep the apostrophe only when a word actually continues across the caret.
  return if(prefix.isEmpty())"" else wordAfter(prefix+following).drop(prefix.length)
 }
 fun completionNeedsGap(text:String):Boolean{
  val last=text.lastOrNull()?:return false
  if(last.isWhitespace()||last in "([{“«")return false
  if(last=='\''||last=='"'||last=='’')return text.dropLast(1).lastOrNull()?.let{it.isLetterOrDigit()||it in ")]}"}==true
  return true
 }
 fun sentenceStart(text:String):Boolean {
  // Quotes and brackets can close one sentence or open the next one.
  var i=text.lastIndex
  while(i>=0) {
   val c=text[i]
   when {
    c in "\n\r\u2028\u2029" -> return true
    c.isWhitespace() || c in "«»“”„‘’\"'()[]{}" -> i--
    c in "!?…！？。" -> return true
    c=='.' -> {
     // Keep the address being entered in its original case.
     if(i==text.lastIndex) {
      val token=text.takeLastWhile { !it.isWhitespace() }
      if('@' in token || "://" in token || token.equals("www.",true))return false
      if(text.getOrNull(i-1)?.isDigit()==true)return false
     }
     return true
    }
    else -> return false
   }
  }
  return true
 }
}
class Lexicon(context: Context) {
 data class Word(val text:String,val frequency:Long)
 private val dictionaries=HashMap<String,List<Word>>()
 private val indices=HashMap<String,Map<String,Long>>()
 private val fullPrefixes=HashMap<String,Map<String,List<Word>>>()
 private val prefixes=HashMap<String,Map<String,List<String>>>()
 init { for(lang in listOf("ru","en")) {
  val corpus=context.assets.open("$lang.txt").bufferedReader().useLines { lines -> lines.mapNotNull { val p=it.lastIndexOf(' '); if(p<0) null else Word(it.substring(0,p),it.substring(p+1).toLongOrNull()?:1) }.toList() }
  // Authored additions use a ranking weight, never an asserted corpus frequency.
  val existing=corpus.mapTo(HashSet()){it.text}
  val additions=context.assets.open("supplement-$lang.txt").bufferedReader().useLines{lines->lines.map{it.trim()}.filter{it.isNotEmpty()&&!it.startsWith("#")&&it !in existing}.map{Word(it,300)}.toList()}
  val words=(corpus+additions).sortedByDescending{it.frequency}
  dictionaries[lang]=words;indices[lang]=words.associate { it.text to it.frequency }
  val prefix=HashMap<String,MutableList<String>>()
  // Longer completions use fullPrefixes below, including words beyond the top eight.
  for(w in words) for(n in 1..min(2,w.text.length)) { val list=prefix.getOrPut(w.text.take(n)){ArrayList()}; if(list.size<8)list.add(w.text) }
  prefixes[lang]=prefix;fullPrefixes[lang]=words.groupBy{it.text.take(3)}
 } }
 private val unknownSpelling=UnknownSpelling(dictionaries)
 private val contextModel=ContextLanguageModel(context)
 fun nextWords(before:String,lang:String)=contextModel.predict(before,lang).filter{SuggestedWords.allow(ContextLanguageModel.normalize(it))}
 private val spatialDecoder=SpatialGestureDecoder()
 fun spatialGesture(points:List<GesturePoint>,layout:GestureLayout,lang:String)=spatialDecoder.decode(points,layout,dictionaries[lang].orEmpty()).map{it.word}.filter{SuggestedWords.allow(it)}
 fun count(lang:String)=dictionaries[lang]?.size?:0
 private val typing=TypingAssistant(context.assets,contextModel,indices,fullPrefixes["ru"].orEmpty())
 fun known(word:String,lang:String)=typing.recognized(ContextLanguageModel.normalize(word),lang)

 internal fun advice(raw:String,lang:String,before:String="",level:T9Level=T9Level.BALANCED,layout:Boolean=true)=
  typing.analyze(raw,lang,before,level,layout).let { result ->
   if(result.changedLayout && completions(ContextLanguageModel.normalize(raw),lang).isNotEmpty())TypingAdvice() else result
  }

 private fun completions(text:String,lang:String):List<String> =
  if(text.length<3) prefixes[lang]?.get(text).orEmpty()
  else fullPrefixes[lang]?.get(text.take(3)).orEmpty().asSequence().map{it.text}.filter{it.startsWith(text)}.take(9).toList()

 // A common adjacent-key slip also starts «налог» and «наложить». The
 // dictionary must independently rank the correction first. Keep a completion
 // available until the user finishes the word. Never authorize a rewrite here.
 private fun adjacentSlip(raw:String,lang:String,advice:TypingAdvice) =
  lang=="ru" && raw=="нало" && !advice.recognized && advice.alternatives.firstOrNull()=="надо"

 /** An unfinished prefix can be a valid completion even when the completed word needs a correction. */
 internal fun spellingFor(raw:String,lang:String,before:String,manual:Set<String>,advice:TypingAdvice):List<String> =
  spellingResult(raw,lang,before,manual,advice).alternatives
 internal fun spellingResult(raw:String,lang:String,before:String,manual:Set<String>,advice:TypingAdvice,after:String=""):SpellingResult {
  if(!SpellingPolicy.permits(raw,before) || !SpellingPolicy.endsToken(after))return SpellingResult.NONE
  val text=ContextLanguageModel.normalize(raw)
  if(text in manual || raw in manual)return SpellingResult.NONE
  if(typing.exception(text,lang)==null){
   val candidates=completions(text,lang)
   if(candidates.isNotEmpty()){
    if(!adjacentSlip(raw,lang,advice))return SpellingResult.NONE
    // A real word boundary removes ambiguity. While still typing, require
    // the preceding particle, not just a prefix or the tail of another word.
    if(after.isEmpty() && TextUnits.previousPlainWord(before)!="не")
     return SpellingResult.NONE
    return SpellingResult(true,if(after.isEmpty())advice.alternatives.take(1)+candidates.take(1)
      else advice.alternatives.take(2))
   }
  }
  if(!advice.recognized && advice.alternatives.isNotEmpty())
   return SpellingResult(true,advice.alternatives.take(2))
  if(raw.length<5 || raw.length<10 && lang!="ru" || typing.protectedSpelling(text,lang))return SpellingResult.NONE
  return if(unknownSpelling.matches(raw,lang,before,manual,advice,after)) SpellingResult(true) else SpellingResult.NONE
 }
 fun spellingSuggestions(raw:String,lang:String,before:String="",manual:Set<String> = emptySet()):List<String> =
  spellingFor(raw,lang,before,manual,advice(raw,lang,before))

 internal fun suggestionsFor(raw:String,lang:String,manual:Set<String>,before:String,advice:TypingAdvice):List<String>{
  if(raw.isBlank()||raw.length>32)return emptyList()
  val text=ContextLanguageModel.normalize(raw)
  val scores=contextModel.ranked(before,lang).associate{it.word to it.score}
  val map=indices[lang].orEmpty()
  val prefixes=(manual.filter{it.startsWith(text)}+completions(text,lang)+scores.keys.filter{it.startsWith(text)})
   .distinct().filter{it!=text && typing.exception(it,lang)==null && (it in manual || SuggestedWords.allow(it))}
   .sortedByDescending{ln((map[it]?:300).toDouble()+1)-(it.length-text.length)*.15+ln(1+60*(scores[it]?:0.0))}
   .map{caseLike(it,raw)}
  val results=if(advice.automatic!=null||advice.changedLayout||
    text !in manual && advice.recognized && advice.alternatives.isNotEmpty()||
    text !in manual && adjacentSlip(raw,lang,advice))listOfNotNull(advice.alternatives.firstOrNull())+prefixes+advice.alternatives
   else {
    val chat=if(lang=="ru" && text !in manual && raw !in manual && SpellingPolicy.permits(raw,before))
      RussianChatCompletions.suggest(text,before).filter{it in map}.map{caseLike(it,raw)}
     else emptyList()
    chat+prefixes+advice.alternatives
   }
  return results.filter{it!=raw}.distinct().take(2)
 }
 fun suggestions(raw:String,lang:String,manual:Set<String> = emptySet(),before:String=""):List<String> =
  suggestionsFor(raw,lang,manual,before,advice(raw,lang,before))

 fun correction(raw:String,lang:String,before:String="",level:T9Level=T9Level.BALANCED,layout:Boolean=true):String? =
  advice(raw,lang,before,level,layout).automatic
 fun gesture(trace:List<Char>,lang:String):List<String> {
  val typed=trace.joinToString("");if(typed.length<2)return emptyList()
  return dictionaries[lang].orEmpty().asSequence().filter{it.text.first()==typed.first() && it.text.last()==typed.last() && it.text.length in 2..min(24,typed.length+5) && SuggestedWords.allow(it.text)}.map { w ->
   val shape=w.text.fold(""){a,c->if(a.lastOrNull()==c)a else a+c}; val d=distance(typed,shape)
   w.text to (ln(w.frequency.toDouble()+1)-d*2.6-abs(shape.length-typed.length)*0.3)
  }.sortedByDescending{it.second}.take(3).map{it.first}.toList()
 }
 companion object {
  fun caseLike(s:String,raw:String):String {val word=if(raw.contains('’'))s.replace('\'','’')else s;return if(raw.length>1 && raw.all{!it.isLetter()||it.isUpperCase()})word.uppercase() else if(raw.firstOrNull()?.isUpperCase()==true)word.replaceFirstChar{it.titlecase()} else word }
  fun distance(a:String,b:String):Int=WordDistance.between(a,b)
 }
}
object KeyboardModel {
 const val SHIFT="shift";const val DELETE="delete";const val SPACE="space";const val ENTER="enter";const val LAYER="layer";const val SYMBOL="symbol";const val EMOJI="emoji";const val LANGUAGE="language";const val VOICE="voice";const val SETTINGS="settings"
 data class Key(val value:String,val label:String=value,val weight:Float=1f)
 fun rows(lang:String,layer:Int,shift:Int,enter:String):List<List<Key>> {
  fun chars(s:String)=s.map{Key(if(shift>0&&layer==0)it.uppercase() else it.toString())}
  val lines=if(layer==0) { if(lang=="ru") listOf("йцукенгшщзх","фывапролджэ","ячсмитьбю") else listOf("qwertyuiop","asdfghjkl","zxcvbnm") } else if(layer==1)listOf("1234567890","-/:;()₽&@\"",".,?!'") else listOf("[]{}#%^*+=","_\\|~<>€£$•",".,?!'")
  // RU has nine letters between the two controls. Keep the same eleven
  // columns on all three alphabet rows, including in emoji search.
  val edge=if(layer==0 && lang=="ru")1f else 1.5f
  val modifier=Key(if(layer==0)SHIFT else SYMBOL,if(layer==0)"⇧" else if(layer==1)"#+=" else "123",edge)
  return listOf(chars(lines[0]),chars(lines[1]), listOf(modifier)+chars(lines[2])+Key(DELETE,"⌫",edge),
    listOf(Key(LAYER,if(layer==0)"123" else if(lang=="ru")"АБВ" else "ABC",1.2f),
      Key(EMOJI,"☺",1f),Key(SPACE,if(lang=="ru")"Пробел" else "space",4.8f),Key(ENTER,enter,1.9f)))
 }
 fun alternatives(s:String):List<String> {val upper=s.firstOrNull()?.isUpperCase()==true; val raw=when(s.lowercase()){"е"->"е ё";"ь"->"ь ъ";"a"->"a à á â ä æ ã å ā";"e"->"e è é ê ë ē ė ę";"i"->"i ì í î ï ī";"o"->"o ò ó ô ö œ ø ō";"u"->"u ù ú û ü ū";"c"->"c ç ć č";"n"->"n ñ ń";"s"->"s ß ś š";"y"->"y ÿ";"z"->"z ž ź ż";"0"->"0 °";"-"->"- – — •";"\""->"\" « » “ ”";"'"->"' ‘ ’";"?"->"? ¿";"!"->"! ¡";"₽"->"₽ $ € £ ¥ ₴";"."->". …";else->s};return raw.split(' ').map{if(upper)it.uppercase()else it} }
}

object LexiconCache { @Volatile private var instance:Lexicon?=null; fun get(context:Context):Lexicon=instance?:synchronized(this){instance?:Lexicon(context.applicationContext).also{instance=it}} }

package ru.omgtka.keyboard

data class SpellingTarget(val word:String,val preceding:String,val startFromCursor:Int,val endFromCursor:Int) {
 companion object {
  fun at(before:String,after:String):SpellingTarget? {
   val prefix=TextUnits.wordBefore(before)
   if(prefix.isNotEmpty()){
    val suffix=TextUnits.wordAfter(after)
    return SpellingTarget(prefix+suffix,before.dropLast(prefix.length),-prefix.length,suffix.length)
   }
   val tail=before.takeLastWhile{it.isWhitespace()||it in ".,!?;:…)]}’\"”»"}
   if(tail.isEmpty()||tail.length>8)return null
   val stem=before.dropLast(tail.length);val word=TextUnits.wordBefore(stem)
   if(word.isEmpty())return null
   return SpellingTarget(word,stem.dropLast(word.length),-tail.length-word.length,-tail.length)
  }
 }
}

/** Excludes names, handles, domains and code-like tokens from live spelling. */
object SpellingPolicy {
 fun permits(word:String,before:String):Boolean {
  if(word.length !in 3..32||word.any{!it.isLetter()&&it!='\''&&it!='’'})return false
  val lower=word.lowercase(java.util.Locale.ROOT)
  if(word!=lower&&!(TextUnits.sentenceStart(before)&&word==lower.replaceFirstChar{it.titlecase()}))return false
  val token=before.takeLastWhile{!it.isWhitespace()}
  if(token.any{it.isLetterOrDigit()||it in "@#._:/\\-=+"})return false
  val letters=word.filter{it.isLetter()}
  return letters.all{it.lowercaseChar() in 'a'..'z'}||letters.all{it.lowercaseChar() in 'а'..'я'||it.lowercaseChar()=='ё'}
 }
}

package ru.omgtka.keyboard

/** A word can be clearly misspelled even when no replacement is safe to offer. */
internal data class SpellingResult(val misspelled:Boolean, val alternatives:List<String> = emptyList()) {
 companion object {
  val NONE=SpellingResult(false)
  fun fromSuggestions(values:List<String>)=if(values.isEmpty()) NONE else SpellingResult(true,values)
 }
}

data class SpellingTarget(val word:String,val preceding:String,val startFromCursor:Int,val endFromCursor:Int) {
 companion object {
  fun at(before:String,after:String):SpellingTarget? {
   val prefix=TextUnits.wordBefore(before)
   if(prefix.isNotEmpty()){
    val suffix=TextUnits.wordSuffix(prefix,after)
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
 fun endsToken(after:String):Boolean {
  val next=after.firstOrNull()?:return true
  if(next.isLetterOrDigit() || next in "@#_/\\-=+%&" || Character.getType(next)==Character.NON_SPACING_MARK.toInt())return false
  return next !in ".'’:" || after.getOrNull(1)?.isLetterOrDigit()!=true
 }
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

/**
 * A closed word can go unexamined if the next letter beats the live spelling debounce.
 * Keep a few anchors only for words finished here, and validate them against fresh editor
 * contents. Never search the rest of the draft or follow a word to a different position.
 */
internal data class CompletedWord(
 val word:String, val language:String, val end:Int, val left:String
) {
 fun target(before:String,cursor:Int):SpellingTarget? {
  val until=before.length-(cursor-end)
  val from=until-word.length
  if(from<left.length || until !in 0 until before.length)return null
  if(!before.regionMatches(from-left.length,left,0,left.length) ||
     !before.regionMatches(from,word,0,word.length))return null
  val boundary=before[until]
  if(!boundary.isWhitespace() && boundary !in ".,!?;:…")return null
  if(!SpellingPolicy.endsToken(before.substring(until)))return null
  return SpellingTarget(word,before.substring(0,from),from-before.length,until-before.length)
 }
}

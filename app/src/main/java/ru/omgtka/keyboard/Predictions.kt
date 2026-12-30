package ru.omgtka.keyboard

import android.content.Context
import org.json.JSONArray
import java.util.Locale

object NextWords {
 private val ru=mapOf("я" to listOf("не","хочу","могу"),"ты" to listOf("не","можешь","знаешь"),"мы" to listOf("не","можем","будем"),"он" to listOf("не","сказал","будет"),"она" to listOf("не","сказала","будет"),"спасибо" to listOf("за","большое","тебе"),"доброе" to listOf("утро"),"добрый" to listOf("день","вечер"),"спокойной" to listOf("ночи"),"как" to listOf("дела","ты","это"),"до" to listOf("завтра","встречи","свидания"),"с" to listOf("тобой","вами","удовольствием"),"не" to listOf("знаю","могу","хочу"),"может" to listOf("быть"),"потому" to listOf("что"),"давай" to listOf("завтра","встретимся","обсудим"),"буду" to listOf("дома","ждать","рад"),"хочу" to listOf("сказать","узнать","спросить"),"всё" to listOf("хорошо","будет","понятно"),"все" to listOf("хорошо","будет","понятно"),"очень" to listOf("хорошо","рад","нужно"),"сейчас" to listOf("буду","не","приеду"),"уже" to listOf("дома","готово","всё"),"на" to listOf("работе","месте","завтра"),"во" to listOf("сколько","время"),"что" to listOf("ты","это","будет"),"в" to listOf("этом","пятницу","понедельник"))
 private val en=mapOf("i" to listOf("am","will","have"),"you" to listOf("are","can","have"),"we" to listOf("can","will","are"),"thank" to listOf("you"),"thanks" to listOf("for","a","again"),"good" to listOf("morning","night","luck"),"how" to listOf("are","is","much"),"see" to listOf("you"),"looking" to listOf("forward"),"forward" to listOf("to"),"let" to listOf("me","us"),"please" to listOf("let","send","check"),"have" to listOf("a","you","been"),"will" to listOf("be","do","have"),"can" to listOf("you","we","do"),"it" to listOf("is","was","will"),"is" to listOf("the","a","it"),"on" to listOf("the","my","Monday"),"at" to listOf("the","home","work"),"to" to listOf("the","be","you"),"for" to listOf("the","your","you"))
 internal fun prior(word:String,lang:String)=(if(lang=="ru")ru else en)[word].orEmpty()
 fun predict(context:String,lang:String):List<String> = PhrasePrediction.predict(context,lang,null)
}
internal data class EmojiItem(
 val emoji:String,val group:String,val name:String,val keywords:String,val base:String
)

/** One shared catalogue for both the keyboard strip and the emoji search panel. */
class EmojiKeywords(context:Context){
 private val keywords=HashMap<String,String>()
 internal val all:List<EmojiItem>
 internal val byEmoji:Map<String,EmojiItem>
 private val baseItems:List<EmojiItem>
 private val separators=Regex("[^\\p{L}\\p{N}]+")
 private fun normalize(value:String)=value.lowercase(Locale.ROOT).replace('ё','е')
 init {
  val a=JSONArray(context.assets.open("emoji.json").bufferedReader().use{it.readText()})
  all=(0 until a.length()).map{i->
   val o=a.getJSONObject(i)
   val emoji=o.getString("emoji")
   val base=o.getString("base")
   val words=if(base==emoji)separators.replace(normalize(o.getString("keywords"))," ").trim()else ""
   if(base==emoji)for(word in words.split(' '))if(word.length>2)keywords.putIfAbsent(word,emoji)
   EmojiItem(emoji,o.getString("group"),o.getString("name")," $words ",base)
  }
  byEmoji=all.associateBy{it.emoji}
  baseItems=all.filter{it.emoji==it.base}
  for((phrase,icon)in favorites)if(icon in byEmoji)keywords[phrase]=icon
 }
 fun suggest(word:String):String?=keywords[normalize(word)]
 internal fun search(query:String):List<EmojiItem>{
  val text=normalize(query).trim()
  if(text.isEmpty())return emptyList()
  val words=separators.split(text).filter{it.isNotEmpty()}.distinct()
  if(words.isEmpty())return listOfNotNull(byEmoji[text])
  val favorite=favorites[text]?.let{byEmoji[it]}
  val matches=ArrayList<EmojiItem>()
  val partial=ArrayList<EmojiItem>()
  if(favorite!=null)matches.add(favorite)
  val prefixes=words.map{" $it"}
  val complete=prefixes.map{"$it "}
  for(item in baseItems){
   if(item==favorite || !prefixes.all{it in item.keywords})continue
   if(complete.all{it in item.keywords})matches.add(item) else if(partial.size<200)partial.add(item)
   if(matches.size>=200)break
  }
  return (matches+partial).take(200)
 }
 companion object{
  // Prefer the plain concept over variants such as broken heart or crying cat.
  private val favorites=mapOf(
   "сердце" to "❤️","сердечко" to "❤️","люблю" to "❤️","любовь" to "❤️","heart" to "❤️","love" to "❤️",
   "кот" to "🐱","кошка" to "🐈","котик" to "🐱","cat" to "🐱","kitty" to "🐱",
   "собака" to "🐶","пес" to "🐶","dog" to "🐶","огонь" to "🔥","fire" to "🔥",
   "смех" to "😂","смешно" to "😂","laugh" to "😂","лол" to "😂","lol" to "😂",
   "улыбка" to "😊","smile" to "😊","ок" to "👌","ok" to "👌","привет" to "👋","hello" to "👋",
   "лайк" to "👍","класс" to "👍","like" to "👍","thumbs up" to "👍","палец вверх" to "👍",
   "спасибо" to "🙏","thanks" to "🙏","поцелуй" to "😘","kiss" to "😘","грусть" to "😔",
   "ура" to "🎉","праздник" to "🎉","день рождения" to "🎂","birthday" to "🎂"
  )
 }
}
object EmojiKeywordsCache{@Volatile private var instance:EmojiKeywords?=null;fun get(context:Context)=instance?:synchronized(this){instance?:EmojiKeywords(context.applicationContext).also{instance=it}}}

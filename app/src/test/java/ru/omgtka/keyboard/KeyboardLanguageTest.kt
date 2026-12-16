package ru.omgtka.keyboard

import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.json.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class KeyboardLanguageTest{
 val lexicon get()=LexiconCache.get(RuntimeEnvironment.getApplication())
 @Test fun continuationUsesTwoPreviousWords(){assertEquals("for",lexicon.nextWords("thank you ","en").first());assertTrue("you" in lexicon.nextWords("how are ","en"));assertTrue("за" in lexicon.nextWords("спасибо ","ru"))}
 @Test fun contextStopsAtSentenceAndNewline(){assertEquals(listOf("thank","you"),ContextLanguageModel.contextWords("old text.\nthank you "));assertEquals(emptyList<String>(),ContextLanguageModel.contextWords("спасибо! "))}
 @Test fun sentenceStartsAndEnglishPronounAreCapitalized(){assertEquals("I",ContextLanguageModel.render("i","you and ","en"));assertEquals("Спасибо",ContextLanguageModel.render("спасибо","Готово. ","ru"))}
 @Test fun greetingPriorRemainsUseful(){assertTrue("morning" in lexicon.nextWords("good ","en"));assertTrue("утро" in lexicon.nextWords("доброе ","ru"))}
 @Test fun curlyApostropheIsPartOfWord(){assertEquals("don’t",TextUnits.wordBefore("please don’t"));assertTrue(lexicon.known("don’t","en"));assertEquals("don’t",Lexicon.caseLike("don't","don’t"))}
 @Test fun closingQuotesAreNotPartOfEditableWord(){assertEquals("hello",TextUnits.wordBefore("'hello"));assertEquals("",TextUnits.wordBefore("'hello'"));assertEquals("hello",TextUnits.wordAfter("hello’"))}
 @Test fun namesAndIdentifiersAreNotAutoRewritten(){for(word in listOf("Danil","GitHub","OpenAI","API","WiFi","Samsung","S25","eMail","Маша","Ксюша","СПБ","omg_tka","i18n","русEnglish"))assertNull(word,lexicon.correction(word,if(word.any{it in 'а'..'я'})"ru"else "en"))}
 @Test fun linksHandlesAndPathsAreNotAutoRewritten(){for(prefix in listOf("https://","www.","test@","@","#","/tmp/","foo.","123","user_"))assertNull(prefix,lexicon.correction("thsi","en",prefix))}
 @Test fun knownWordsArePreserved(){for((language,word)in listOf("en" to "hello","en" to "keyboard","en" to "world","ru" to "привет","ru" to "сегодня","ru" to "спасибо"))assertNull(word,lexicon.correction(word,language))}
 @Test fun ambiguousCorrectionIsOfferedWithoutAutomaticRewrite(){assertNull(lexicon.correction("hellp","en"));assertTrue(lexicon.suggestions("hellp","en").isNotEmpty())}
 @Test fun obviousTranspositionCanBeCorrected(){assertEquals("the",lexicon.correction("teh","en"));assertEquals("this",lexicon.correction("thsi","en"))}
 @Test fun runtimeMatchesTrainingEvaluatorOnHeldOutContexts(){
  val model=ContextLanguageModel(RuntimeEnvironment.getApplication())
  for(lang in listOf("ru","en")){
   val data=javaClass.classLoader!!.getResourceAsStream("holdout-$lang.json")!!.bufferedReader().use{JSONArray(it.readText())}
   for(i in 0 until data.length()){
    val row=data.getJSONObject(i);val expected=row.getJSONArray("expected").let{a->(0 until a.length()).map{a.getString(it)}}
    assertEquals("$lang sentence ${row.getString("id")}",expected,model.ranked(row.getString("context"),lang).take(3).map{it.word})
   }
  }
 }
 @Test fun authoredTypoEvaluation(){
  val cases=mapOf("en" to listOf("teh" to "the","adn" to "and","thsi" to "this","woudl" to "would","coudl" to "could","shoudl" to "should","becuase" to "because","pleaes" to "please","peopel" to "people","somethign" to "something","realy" to "really","definately" to "definitely","tomorow" to "tomorrow","recieve" to "receive"),"ru" to listOf("спосибо" to "спасибо","пажалуйста" to "пожалуйста","пожалуста" to "пожалуйста","првиет" to "привет","завтрв" to "завтра","севодня" to "сегодня","хоршо" to "хорошо","потмоу" to "потому","сейчяс" to "сейчас","потомучто" to "потому что"))
  val rows=ArrayList<String>();var applied=0;var wrong=0
  for((lang,items)in cases)for((raw,expected)in items){val actual=lexicon.correction(raw,lang);if(actual!=null){applied++;if(actual!=expected)wrong++};rows.add("$lang,$raw,$expected,${actual.orEmpty()},${lexicon.suggestions(raw,lang).joinToString("|")}")}
  val folder=File(System.getProperty("keyboard.previewDir")!!).parentFile!!.resolve("verification");folder.mkdirs();File(folder,"authored-typos.csv").writeText("language,input,intended,automatic,suggestions\n"+rows.joinToString("\n"));assertTrue("No automatic typo corrected",applied>0);assertEquals("Wrong automatic rewrites on authored fixture",0,wrong)
 }
}

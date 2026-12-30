package ru.omgtka.keyboard

import java.util.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TypingSafetyAndContextTest {
    private val dictionary get() = LexiconCache.get(RuntimeEnvironment.getApplication())

    @Test fun smallStartupTableAgreesWithTheFullModelForFastFirstPhrases() {
        val assets=RuntimeEnvironment.getApplication().assets
        for((particle,raw) in listOf("не" to "нало","не" to "бцду","уже" to "ствло","даже" to "ствло")){
            for(level in T9Level.entries){
                for(prefix in listOf("$particle ", "Нет, $particle\u00a0")){
                    val cold=CommonCorrections.lookup(assets,raw,"ru",prefix,level)
                    val warm=dictionary.advice(raw,"ru",prefix,level)
                    assertEquals("$level $prefix$raw",warm.automatic,cold.automatic)
                    assertEquals("$level $prefix$raw",warm.alternatives.first(),cold.alternatives.firstOrNull())
                }
                for(prefix in listOf("", "@$particle ", "$particle\n", "мне ", "https://$particle ")){
                    assertNull(CommonCorrections.lookup(assets,raw,"ru",prefix,level).automatic)
                }
            }
        }
    }

    @Test fun anIdentifierCannotBoostEitherPartOfATwoWordContext(){
        assertEquals(listOf("меня"),TextUnits.plainWordsBefore("@у меня "))
        assertEquals(listOf("у","меня"),TextUnits.plainWordsBefore("было У  Меня\u00a0"))
        assertEquals(listOf("the"),TextUnits.plainWordsBefore("https://of the "))
        assertEquals(listOf("the"),TextUnits.plainWordsBefore("of\nthe "))
        for((prefix,raw,lang) in listOf(Triple("@он ","будкт","ru"),Triple("@ты ","можешт","ru"),
            Triple("@у меня ","ечть","ru"),Triple("@they ","eere","en"),Triple("@of the ","woeld","en"))){
            assertNull(prefix,dictionary.correction(raw,lang,prefix))
        }
    }

    @Test fun correctionsRequireAnIndependentPrecedingWordOnTheSameLine() {
        for ((word, raw, expected) in listOf(
            Triple("не","нало","надо"), Triple("уже","ствло","стало"),
            Triple("на","энтущиащме","энтузиазме")
        )) {
            for (prefix in listOf("$word ", "Нет, $word  ", word.uppercase()+"\u00a0", "🙂\n$word ")) {
                assertEquals(prefix,word,TextUnits.previousPlainWord(prefix))
                assertEquals(prefix,expected,dictionary.correction(raw,"ru",prefix))
            }
            for (prefix in listOf("$word\n", "$word\r\n  ", "$word\t", "@$word ", "#$word ",
                "https://$word ", "test_$word ", "1$word ", "$word. ", "$word, ")) {
                assertEquals(prefix,"",TextUnits.previousPlainWord(prefix))
                assertNull(prefix,dictionary.correction(raw,"ru",prefix))
            }
        }
    }

    @Test fun missingCasesHaveToAgreeWithTheNameIndexOrAnAdjacentPreposition() {
        val examples = listOf(
            "семья " to "якушевы", "нет " to "дубровиных", "с " to "дубровиными",
            "с " to "сабриной", "с " to "фридой",
            "иду к " to "рейгану", "К\u00a0" to "рейгану", "С  " to "гарольдом"
        )
        for ((prefix, raw) in examples) {
            for (level in T9Level.entries) {
                val advice = dictionary.advice(raw, "ru", prefix, level)
                assertTrue(prefix + raw, advice.recognized)
                assertNull(prefix + raw, advice.automatic)
                val spelling = dictionary.spellingResult(raw, "ru", prefix, emptySet(), advice, " ")
                assertFalse(prefix + raw, spelling.misspelled)
            }
        }
        for (prefix in listOf("", "с ", "@к ", "к\n", "к. ", "урок ")) {
            assertFalse(prefix, dictionary.advice("рейгану", "ru", prefix).recognized)
        }
        assertEquals("надо", dictionary.correction("нало", "ru", "не "))
        assertEquals("ещё", dictionary.correction("ещк", "ru"))
        assertEquals("никто", dictionary.correction("нитко", "ru"))
    }

    @Test fun scanningFromTheCursorPreservesTokenAndContextBoundaries() {
        val word = Regex("[\\p{L}]+(?:['’][\\p{L}]+)*")
        fun verify(text: String) {
            val last = word.findAll(text).lastOrNull()
            val expected = last?.takeIf { it.range.last == text.lastIndex }?.value.orEmpty()
            assertEquals(expected, TextUnits.wordBefore(text))
            val window = text.takeLast(512).takeLastWhile { it !in ".!?;\n" }
            val words = word.findAll(window).map { ContextLanguageModel.normalize(it.value) }.toList()
            assertEquals(words, ContextLanguageModel.contextWords(text))
            assertEquals(words.takeLast(2), ContextLanguageModel.recentWords(text, 2))
        }
        verify("слово. Уже don't O’Neil")
        verify("ab''c’𐐀")
        verify("𐐀" + "а".repeat(511))
        verify("и ".repeat(600) + "слово; ")
        val fragments = arrayOf("а", "Ё", "is", "𐐀", "’", "'", "🙂", "\u0301", " ", "2", "\n", ".", "!", ";", "?", "_")
        val random = Random(2026)
        repeat(400) {
            verify(buildString {
                repeat(random.nextInt(90)) { append(fragments[random.nextInt(fragments.size)]) }
            })
        }
    }
}

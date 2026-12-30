package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RobustTypingTest {
    private val dictionary get() = LexiconCache.get(RuntimeEnvironment.getApplication())

    @Test fun sentenceCapitalDoesNotBlockAttestedReflexiveEndings() {
        for ((typed, expected) in listOf(
            "Найдуться" to "Найдутся", "Соберуться" to "Соберутся",
            "Поднимуться" to "Поднимутся", "окажуться" to "окажутся"
        )) {
            assertEquals(typed, expected, dictionary.correction(typed, "ru", "Хорошо! "))
            val careful = dictionary.advice(typed, "ru", level = T9Level.CAREFUL)
            assertNull(typed, careful.automatic)
            assertEquals(typed, expected, careful.alternatives.first())
        }
        for (word in listOf("Останутся", "встречаться", "вернуться", "надеяться", "общаться")) {
            assertNull(word, dictionary.correction(word, "ru"))
        }
    }

    @Test fun twoIndependentInternalTyposRequireAnUnambiguousWinner() {
        for ((lang, samples) in listOf(
            "ru" to listOf(
                "клавипиура" to "клавиатура", "сооьщпние" to "сообщение",
                "пергеовроы" to "переговоры", "инфромцаия" to "информация",
                "сооглаашение" to "соглашение", "прриглашениее" to "приглашение",
                "приглшние" to "приглашение"
            ),
            "en" to listOf(
                "keyblsrd" to "keyboard", "devrlopmrnt" to "development",
                "apopintemnt" to "appointment", "commnuicaiton" to "communication",
                "commuuniccation" to "communication", "intrestng" to "interesting"
            )
        )) for ((typed, expected) in samples) {
            assertEquals(typed, 2, WordDistance.between(typed, expected))
            assertEquals(typed, expected, dictionary.correction(typed, lang))
            assertNull(expected, dictionary.correction(expected, lang))
            val careful = dictionary.advice(typed, lang, level = T9Level.CAREFUL)
            assertNull(typed, careful.automatic)
            assertTrue(typed, expected in careful.alternatives)
        }
    }

    @Test fun ambiguousPairsRemainAvailableForExplicitChoice() {
        for ((lang, typed, expected) in listOf(
            Triple("ru", "собщнеие", "сообщение"),
            Triple("en", "keybpatd", "keyboard"),
            Triple("en", "mesdagee", "message")
        )) {
            assertNull(typed, dictionary.correction(typed, lang))
            assertTrue(typed, expected in dictionary.suggestions(typed, lang))
        }
    }

    @Test fun linksNamesAndMixedCaseRemainLiteral() {
        for ((lang, raw) in listOf("ru" to "клавипиура", "en" to "keyblsrd")) {
            for (prefix in listOf("https://", "@", "file_", "#")) {
                assertNull(prefix + raw, dictionary.correction(raw, lang, prefix))
            }
            assertNull(dictionary.correction(raw.uppercase(), lang))
            assertNull(dictionary.correction(raw.replaceFirstChar { it.uppercase() }, lang))
            assertNull(dictionary.correction(raw.replaceFirstChar { it.uppercase() }, lang, "for "))
        }
        for (word in listOf("Александра", "Сабрина", "Николай", "Андрей", "Елизавета")) {
            assertNull(word, dictionary.correction(word, "ru"))
        }
    }

    @Test fun exactTailsRetainBothEndsAndSwapsAcrossTheSearchBoundary() {
        val assets = RuntimeEnvironment.getApplication().assets
        for ((language, word) in listOf("ru" to "клавиатура", "en" to "development")) {
            val index = CompactDictionary(assets, "targets-$language", language == "ru")
            val weight = index[word]
            assertTrue(weight > 0)
            for (i in 0 until word.lastIndex) {
                for (j in i+1 until word.length) {
                    val missing = word.removeRange(j, j+1).removeRange(i, i+1)
                    val extra = word.substring(0, i) + word[i] + word.substring(i, j) + word.substring(j-1)
                    val samples = mutableListOf(missing, extra)
                    if (j < word.lastIndex) {
                        samples += word.substring(0, i) + word.substring(i+1, j) +
                            word[j+1] + word[j] + word.substring(j+2)
                    }
                    for (typed in samples) {
                        if (WordDistance.between(typed, word) != 2) continue
                        val hits = index.twoEdits(typed)
                        assertEquals(typed, weight, hits[word])
                        for (candidate in hits.keys) {
                            assertEquals("$typed / $candidate", 2, WordDistance.between(typed, candidate))
                        }
                    }
                }
            }
        }
    }

    @Test fun preserveRecognizedNamesInLatinScriptWithoutChoosingAnotherSpelling() {
        for (name in listOf("Daniil", "Aleksander", "Anastasiya", "Nataliya", "Valeriya", "Mariya")) {
            for (level in T9Level.entries) {
                assertNull(name, dictionary.correction(name, "en", level = level))
                assertNull(name, dictionary.correction(name.lowercase(), "en", "hey ", level))
            }
        }
        for (name in listOf("Daniel", "Alexander", "Anastasia", "Natalia", "Maria")) {
            assertNull(name, dictionary.correction(name, "en"))
        }
    }

    @Test fun distinguishChatNounsAndCasesFromMoreCommonNeighbors() {
        for ((prefix, raw) in listOf(
            "слушать " to "каверы", "доволен " to "каверами", "тёплый " to "бадлон",
            "в " to "постике", "к " to "постику", "из " to "чатиков", "к " to "мессенджеру",
            "по " to "свайпу", "на " to "скрине", "к " to "скриншоту", "вижу " to "заброшку",
            "на экран " to "виджет", "к " to "виджету", "список " to "виджетов"
        )) for (level in T9Level.entries) {
            assertTrue(raw, dictionary.known(raw, "ru"))
            assertNull(raw, dictionary.correction(raw, "ru", prefix, level))
            assertTrue(raw, dictionary.spellingSuggestions(raw, "ru", prefix).isEmpty())
        }
        for (word in listOf("камеры", "мостик", "свайпы", "мессенджер", "баллон", "скину")) {
            assertNull(word, dictionary.correction(word, "ru"))
        }
    }
}

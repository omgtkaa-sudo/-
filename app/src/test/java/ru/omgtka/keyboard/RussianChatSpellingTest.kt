package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RussianChatSpellingTest {
    private val dictionary get() = LexiconCache.get(RuntimeEnvironment.getApplication())

    private fun spelling(word: String, before: String = "", after: String = "", saved: Set<String> = emptySet()) =
        dictionary.spellingResult(word, "ru", before, saved, dictionary.advice(word, "ru", before), after)

    @Test fun everydayVocabularyNeedsNoCorrection() {
        for (word in listOf("лайк", "лайки", "лайка", "лайков", "лайкнуть", "стикеры",
                "скриншот", "комменты", "рилсы", "голосовым", "мессенджеры", "созвониться")) {
            assertTrue(word, dictionary.known(word, "ru"))
            assertFalse(word, spelling(word).misspelled)
            for (level in T9Level.entries) assertNull(word, dictionary.correction(word, "ru", level = level))
        }
    }

    @Test fun contextualInflectionIsOnlyAnOffer() {
        assertEquals("лайк", dictionary.suggestions("лай", "ru").first())
        assertEquals("Лайки", dictionary.suggestions("Лайк", "ru").first())
        assertEquals("лайки", dictionary.suggestions("лайка", "ru", before = "ставил ").first())
        assertEquals("лайков", dictionary.suggestions("лайк", "ru", before = "Много ").first())
        assertNull(dictionary.correction("лайка", "ru", before = "ставил "))
        assertFalse(spelling("лайка", "Рядом ").misspelled)
        assertFalse(dictionary.suggestions("лайка", "ru", before = "Рядом ").contains("лайки"))
    }

    @Test fun malformedWordsGetAnUnderlineEvenWithoutCandidates() {
        for (word in listOf("чтвло", "оьнаденнку")) {
            assertTrue(word, spelling(word, "Пример ", " ").misspelled)
            assertTrue(word, dictionary.spellingResult(word, "ru", "", emptySet(), TypingAdvice()).misspelled)
            assertNull(word, dictionary.correction(word, "ru"))
            assertFalse(word, spelling(word, before = "@").misspelled)
            assertFalse(word, spelling(word, after = ".ru").misspelled)
            assertFalse(word, spelling(word, saved = setOf(word)).misspelled)
        }
    }

    @Test fun normalConsonantClustersAndSignsAreProtected() {
        for (word in listOf("встреча", "всплеск", "взгляд", "взброс", "подъезд", "письмо", "съёмка")) {
            assertFalse(word, dictionary.spellingResult(word, "ru", "", emptySet(), TypingAdvice()).misspelled)
        }
    }
}

package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RussianContextTypingTest {
    private val dictionary get() = LexiconCache.get(RuntimeEnvironment.getApplication())

    @Test fun unfinishedMultiSlipCompletionNeverReplacesTheOriginal() {
        val result = dictionary.advice("Согоаче", "ru")
        assertNull(result.automatic)
        assertEquals("Согласен", result.alternatives.firstOrNull())
        assertEquals("Согласен", dictionary.suggestions("Согоаче", "ru").firstOrNull())
        assertNull(dictionary.correction("богаче", "ru"))
    }

    @Test fun equivalentAdverbVariantsHaveOnePreferredSpelling() {
        assertEquals("ещё", dictionary.correction("ещк", "ru"))
        assertEquals("Ещё", dictionary.correction("Ещк", "ru"))
        assertNull(dictionary.correction("ещк", "ru", level = T9Level.CAREFUL))
        for (literal in listOf("еще", "ещё", "все", "всё", "ЕЩК")) {
            assertNull(literal, dictionary.correction(literal, "ru"))
        }
    }

    @Test fun contextCanResolveAnInternalSlipButNeverRewritesAnExistingWord() {
        for ((prefix, raw, expected) in listOf(
            Triple("не ", "бцду", "буду"),
            Triple("не ", "нало", "надо"),
            Triple("даже ", "ствло", "стало"),
            Triple("уже ", "ствло", "стало"),
            Triple("на ", "энтущиащме", "энтузиазме")
        )) {
            assertEquals(raw, expected, dictionary.correction(raw, "ru", prefix))
            assertNull(raw, dictionary.correction(raw, "ru"))
            assertNull(raw, dictionary.correction(raw, "ru", prefix, T9Level.CAREFUL))
            assertNull(expected, dictionary.correction(expected, "ru", prefix))
        }
        assertNull(dictionary.correction("ствол", "ru", "даже "))
        assertNull(dictionary.correction("беду", "ru", "не "))
    }

    @Test fun likelySlipSharesAPrefixWithValidLongerWords() {
        val raw = "нало"
        for (prefix in listOf("не ", "Не ", "не  ")) {
            for (level in T9Level.entries) {
                val advice = dictionary.advice(raw, "ru", prefix, level)
                val live = dictionary.spellingResult(raw, "ru", prefix, emptySet(), advice)
                assertTrue(live.misspelled)
                assertEquals("надо", live.alternatives.first())
                assertTrue(live.alternatives.last().startsWith(raw))
                assertEquals("надо", dictionary.suggestionsFor(raw, "ru", emptySet(), prefix, advice).first())
                val finished = dictionary.spellingResult(raw, "ru", prefix, emptySet(), advice, " ")
                assertTrue(finished.misspelled)
                assertEquals("надо", finished.alternatives.first())
                assertFalse(dictionary.spellingResult(raw, "ru", prefix, setOf(raw), advice).misspelled)
                for (suffix in listOf("г", ".ru", "_key")) {
                    assertFalse(dictionary.spellingResult(raw, "ru", prefix, emptySet(), advice, suffix).misspelled)
                }
            }
        }
        for (prefix in listOf("", "мне ", "не\n", "@не ")) {
            assertTrue(dictionary.spellingSuggestions(raw, "ru", prefix).isEmpty())
        }
        assertEquals("надо", dictionary.suggestions(raw, "ru").first())
        for (word in listOf("налог", "налоги", "наложить", "надо", "мало", "НАЛО")) {
            assertNull(word, dictionary.correction(word, "ru", "не "))
            assertTrue(word, dictionary.spellingSuggestions(word, "ru", "не ").isEmpty())
        }
    }

    @Test fun handlesAndLinksAreExcludedFromContextRules() {
        for (prefix in listOf("@", "https://", "не #", "уже /")) {
            for (raw in listOf("бцду", "ствло", "ещк", "энтущиащме", "нало")) {
                assertNull(prefix + raw, dictionary.correction(raw, "ru", prefix))
            }
        }
    }
}

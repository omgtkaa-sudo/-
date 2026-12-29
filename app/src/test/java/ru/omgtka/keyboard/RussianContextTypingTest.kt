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

    @Test fun handlesAndLinksAreExcludedFromContextRules() {
        for (prefix in listOf("@", "https://", "не #", "уже /")) {
            for (raw in listOf("бцду", "ствло", "ещк", "энтущиащме")) {
                assertNull(prefix + raw, dictionary.correction(raw, "ru", prefix))
            }
        }
    }
}

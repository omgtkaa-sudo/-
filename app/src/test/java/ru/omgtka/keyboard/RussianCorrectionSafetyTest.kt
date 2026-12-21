package ru.omgtka.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RussianCorrectionSafetyTest {
    private val dictionary get() = LexiconCache.get(RuntimeEnvironment.getApplication())

    @Test fun surnameCollisionRespectsCaseAndCarefulMode() {
        assertEquals("никто", dictionary.correction("нитко", "ru"))
        assertNull(dictionary.correction("Нитко", "ru"))
        assertNull(dictionary.correction("нитко", "ru", level = T9Level.CAREFUL))
        assertNull(dictionary.correction("Полсе", "ru"))
    }

    @Test fun rarePrefixesAndEndingsNeverForceAnUnrelatedWord() {
        for (word in listOf("подрыхнуть", "выхолостится", "постинги", "постинга", "мониторингу")) {
            assertNull(word, dictionary.correction(word, "ru"))
        }
        val uncertain = dictionary.advice("мелодрамми", "ru")
        assertNull(uncertain.automatic)
        assertTrue(uncertain.alternatives.isNotEmpty())
    }

    @Test fun caseFormsAreAcceptedWithoutRedUnderline() {
        for (word in listOf("приглушению", "приглушениями", "встречкою", "встречкой")) {
            assertTrue(word, dictionary.known(word, "ru"))
            assertNull(word, dictionary.correction(word, "ru"))
            assertTrue(word, dictionary.spellingSuggestions(word, "ru").isEmpty())
        }
    }

    @Test fun rareWordWithOneTranspositionBeatsCommonTwoEditGuess() {
        val typo = "персетановками"
        assertEquals("перестановками", dictionary.correction(typo, "ru"))
        val careful = dictionary.advice(typo, "ru", level = T9Level.CAREFUL)
        assertNull(careful.automatic)
        assertTrue("перестановками" in careful.alternatives)
    }
}

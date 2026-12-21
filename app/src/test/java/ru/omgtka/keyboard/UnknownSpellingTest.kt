package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnknownSpellingTest {
    companion object {
        private const val RU = "кщхыбвтеамьр"
        private const val EN = "qwrdxvnklxmd"
        private val detector by lazy {
            val assets = RuntimeEnvironment.getApplication().assets
            UnknownSpelling(listOf("ru", "en").associateWith { language ->
                val words = assets.open("$language.txt").bufferedReader().useLines { lines ->
                    lines.map { Lexicon.Word(it.substringBefore(' '), 1L) }.toList()
                }
                val extra = assets.open("supplement-$language.txt").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() && !it.startsWith('#') }
                        .map { Lexicon.Word(it.trim(), 1L) }.toList()
                }
                words + extra
            })
        }
    }

    private fun flagged(
        word: String, lang: String = "ru", before: String = "", after: String = "",
        advice: TypingAdvice = TypingAdvice(), manual: Set<String> = emptySet()
    ) = detector.matches(word, lang, before, manual, advice, after)

    @Test fun multipleUnrelatedBrokenGroupsAreNeeded() {
        for ((language, sample) in listOf("ru" to RU, "en" to EN)) {
            assertTrue(flagged(sample, language))
            assertTrue(flagged(sample.replaceFirstChar { it.titlecase() }, language))
            assertTrue(flagged(sample, language, after = ". "))
            assertTrue(flagged(sample, language, after = ": "))
            assertFalse(flagged(sample, language, after = ":8080"))
            assertFalse(flagged(sample, language, after = "\u0301"))
            assertTrue(flagged(sample.repeat(3).take(32), language))
            assertFalse(flagged(sample.repeat(3).take(33), language))
            assertFalse(flagged(sample.take(9), language))
            val withRun = sample.take(4) + sample[3] + sample[3] + sample.drop(4)
            assertTrue(flagged(withRun, language, advice = TypingAdvice(recognized = true)))
        }
        assertFalse(flagged("переоснащщщщение"))
        assertFalse(flagged("переоснасчение"))
        assertFalse(flagged("intercontinxtal", "en"))
        assertFalse(UnknownSpelling(emptyMap()).matches(EN, "en", "", emptySet(), TypingAdvice()))
    }

    @Test fun naturalWordsNamesAndExpressiveSpeechArePreservedWithoutAdvice() {
        for (word in listOf("здравствуйте", "сверхъестественнейший", "непревзойдённое",
            "инфраструктуризация", "переавторизоваться", "интернетовский", "телеграмчик",
            "Шостакович", "ооочень", "крууууто", "спасиииииииибоооо", "ахахахахахахахаха")) {
            assertFalse(word, flagged(word))
        }
        for (word in listOf("Schwarzenegger", "whatchamacallit", "reindexation",
            "disestablishmentarianism", "conscientiousness", "unbelieeeevable", "sooooooocooooool")) {
            assertFalse(word, flagged(word, "en"))
        }
    }

    @Test fun namesHandlesMixedScriptsAndAddressesAreExcludedOnBothSides() {
        for (prefix in listOf("@", "#", "https://", "id_", "mail.", "host/", "x:", "123")) {
            assertFalse(prefix, flagged(EN, "en", before = prefix))
        }
        for (suffix in listOf(".com", ".рф", "@example.org", "/a", "_id", "42", "-api", ":443", "x")) {
            assertFalse(suffix, flagged(EN, "en", after = suffix))
        }
        assertFalse(flagged(RU.replaceFirstChar { it.titlecase() }, before = "Встретил "))
        assertFalse(flagged(EN.uppercase(), "en"))
        assertFalse(flagged(EN + "ы", "en"))
        assertFalse(flagged(EN + "2", "en"))
        assertFalse(flagged(RU, "en"))
        assertFalse(flagged(EN, "ru"))
        assertFalse(flagged(EN, "fr"))
    }

    @Test fun adviceAndManualExceptionsHavePriority() {
        assertFalse(flagged(RU, manual = setOf(RU)))
        assertFalse(flagged(RU.replaceFirstChar { it.titlecase() }, manual = setOf(RU)))
        assertFalse(flagged(RU, advice = TypingAdvice(recognized = true)))
        assertFalse(flagged(RU, advice = TypingAdvice(automatic = "слово")))
        assertFalse(flagged(RU, advice = TypingAdvice(alternatives = listOf("слово"))))
        assertFalse(flagged(RU, advice = TypingAdvice(changedLayout = true)))
    }

    private val dictionary get() = LexiconCache.get(RuntimeEnvironment.getApplication())

    private fun spelling(
        word: String, language: String, before: String = "", after: String = "",
        manual: Set<String> = emptySet()
    ): SpellingResult {
        val advice = dictionary.advice(word, language, before)
        return dictionary.spellingResult(word, language, before, manual, advice, after)
    }

    @Test fun lexiconCanUnderlineWithoutOfferingOrCommittingAnInventedReplacement() {
        for ((language, sample) in listOf("ru" to RU, "en" to EN)) {
            val stretched = sample.take(4) + sample[3] + sample[3] + sample.drop(4)
            for (word in listOf(sample, stretched, sample.repeat(3).take(32))) {
                val result = spelling(word, language)
                assertTrue(word, result.misspelled)
                assertTrue(word, result.alternatives.isEmpty())
                assertNull(word, dictionary.correction(word, language))
            }
        }
    }

    @Test fun lexiconRespectsSentenceBoundariesManualWordsAndRightHandAddresses() {
        val title = RU.replaceFirstChar { it.titlecase() }
        assertTrue(spelling(title, "ru", before = "Готово. ", after = ": далее").misspelled)
        assertTrue(spelling(RU, "ru", before = "Пример: ", after = ".").misspelled)
        assertFalse(spelling(title, "ru", before = "Пример: ").misspelled)
        assertFalse(spelling(title, "ru", before = "Готово. ", manual = setOf(RU)).misspelled)
        assertFalse(spelling(EN, "en", manual = setOf(EN)).misspelled)
        for (suffix in listOf(":8443", ".com", "@example.org", "_user", "123")) {
            assertFalse(suffix, spelling(EN, "en", after = suffix).misspelled)
        }
    }

    @Test fun completeDictionaryProtectsRareFormsEvenWithoutAnAdviceCacheHit() {
        val word = "конъюнктурщицею"
        assertTrue(dictionary.known(word, "ru"))
        assertFalse(dictionary.spellingResult(word, "ru", "", emptySet(), TypingAdvice()).misspelled)
        assertFalse(spelling(word, "ru").misspelled)
        assertTrue(spelling("превет", "ru").alternatives.contains("привет"))
    }
}

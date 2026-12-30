package ru.omgtka.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContextPredictionTest {
    private val model by lazy { ContextLanguageModel(RuntimeEnvironment.getApplication()) }

    @Test fun changingTheQuestionChangesTheVerbEvenWithTheSameLastTwoWords() {
        val examples = mapOf(
            "How are you " to "doing", "When are you " to "coming",
            "Where are you " to "now", "What are you " to "doing",
            "What do you " to "think", "How do you " to "know",
            "When can I " to "see", "Where can I " to "find"
        )
        for ((prompt, expected) in examples) {
            assertEquals(expected, model.predict(prompt, "en").first())
            assertEquals(expected, NextWords.predict(prompt, "en").first())
        }
        assertEquals("дела", model.predict("Как у них ", "ru").first())
        assertEquals("нового", model.predict("Что у них ", "ru").first())
        assertEquals("работу", model.predict("Мы едем на ", "ru").first())
        assertEquals("работе", model.predict("Мы сейчас на ", "ru").first())
    }

    @Test fun agreementNegationAndCaseSurviveChangesInTheSubject() {
        for ((who, expected) in mapOf("я" to "могу", "ты" to "можешь", "она" to "может",
            "мы" to "можем", "вы" to "можете", "они" to "могут")) {
            assertTrue(expected in model.predict("Извини, $who сейчас не ", "ru"))
        }
        assertEquals("времени", model.predict("У них нет ", "ru").first())
        assertEquals("время", model.predict("У них есть ", "ru").first())
        assertEquals("спишь", model.predict("Ты еще не ", "ru").first())
        assertEquals("спите", model.predict("Вы ещё не ", "ru").first())
        assertEquals("годом", model.predict("С наступающим новым ", "ru").first())
        assertEquals("адрес", model.predict("Пришли, пожалуйста, ", "ru").first())
        assertEquals("Monday", model.predict("See you on ", "en").first())
        assertEquals("way", model.predict("I’m on my ", "en").first())
        assertEquals("able", model.predict("We will not be ", "en").first())
        assertEquals("know", model.predict("They don’t ", "en").first())
        assertEquals("know", model.predict("They do not ", "en").first())
        assertEquals("to", model.predict("I’d like ", "en").first())
        assertEquals("home", model.predict("I’m at ", "en").first())
        assertEquals("for", model.predict("Thank you ", "en").first())
    }

    @Test fun predictionsNeverCompleteTheTailOfAnIdentifierOrCrossSentenceBoundaries() {
        for (prefix in listOf("https://example.test/", "foo@", "@", "#", "foo.", "foo_", "file/", "+", "123", "key=")) {
            assertTrue(model.predict(prefix + "thanks ", "en").isEmpty())
            assertTrue(model.predict(prefix + "спасибо ", "ru").isEmpty())
        }
        for (separator in listOf("\n", "\r", ". ", "! ", "? ", "; ", ", ", "\t")) {
            assertEquals(model.predict("are you ", "en"), model.predict("Where" + separator + "are you ", "en"))
            assertEquals(model.predict("у тебя ", "ru"), model.predict("Как" + separator + "у тебя ", "ru"))
        }
        assertEquals(model.predict("как у тебя ", "ru"), model.predict("вчера ".repeat(200) + "как у тебя ", "ru"))
        assertTrue(model.predict("русenglish ", "en").isEmpty())
        assertTrue(model.predict("489335 ", "en").isEmpty())
        assertTrue(model.predict("abc ", "unsupported").isEmpty())
        assertTrue(model.predict("one. ", "en").all { it.first().isUpperCase() })
    }

    @Test fun onlySafeUnsolicitedChoicesAreReturned() {
        assertFalse(SuggestedWords.allowUnsolicited("porn"))
        assertFalse(SuggestedWords.allowUnsolicited("порно"))
        assertTrue(SuggestedWords.allowUnsolicited("встреча"))
        val alphabet = mapOf("ru" to Regex("[а-яё]+"), "en" to Regex("[a-z]+(?:'[a-z]+)*"))
        for (lang in listOf("ru", "en")) {
            val context = RuntimeEnvironment.getApplication().assets
            context.open("context-$lang.tsv").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val token = line.substringBefore('\t')
                    val fresh = model.predict("$token ", lang).map { ContextLanguageModel.normalize(it) }
                    assertEquals(fresh.distinct().size, fresh.size)
                    assertTrue(fresh.size <= 3)
                    assertTrue(fresh.all { SuggestedWords.allowUnsolicited(it) && alphabet.getValue(lang).matches(it) })
                }
            }
        }
    }

    @Test fun aRareWordUsesItsShapeAndTheWordBeforeIt() {
        assertEquals("by", PhrasePredictionBackoff.forWords(listOf("was", "reprinted"), "en").first())
        assertEquals("to", PhrasePredictionBackoff.forWords(listOf("he", "reprinted"), "en").first())
        assertEquals("и", PhrasePredictionBackoff.forWords(listOf("в", "гараже"), "ru").first())
        assertEquals("с", PhrasePredictionBackoff.forWords(listOf("встретиться"), "ru").first())
        assertTrue(PhrasePredictionBackoff.forWords(listOf("ллллллло"), "ru").isEmpty())
        assertTrue(PhrasePredictionBackoff.forWords(listOf("https://url"), "en").isEmpty())
    }

    @Test fun interveningParticlesDoNotChangeThePersonOfTheVerb() {
        val forms = mapOf("я" to "могу", "ты" to "можешь", "она" to "может", "мы" to "можем",
            "вы" to "можете", "они" to "могут")
        for ((subject, matching) in forms) {
            for (particle in listOf("ведь", "тоже", "больше", "вообще", "всё равно", "точно уже", "всё-таки", "все‑таки", "почему-то")) {
                val context = "Видимо, $subject $particle не "
                val picks = model.predict(context, "ru")
                assertTrue(matching in picks)
                assertTrue(picks.none { it in forms.values && it != matching })
                assertTrue(matching in NextWords.predict(context, "ru"))
            }
        }
        assertEquals("смогли", model.predict("Они так и не ", "ru").first())
        assertEquals(model.predict("тоже не ", "ru"), model.predict("Вы. Тоже не ", "ru"))
        assertEquals(model.predict("тоже не ", "ru"), model.predict("Они, тоже не ", "ru"))
    }

    @Test fun movementAndLocationKeepTheRightCase() {
        for (verb in listOf("пойдём", "поедешь", "поехали", "идет", "пошли", "заедем", "приеду")) {
            val prompt = "Потом $verb на "
            assertEquals("работу", model.predict(prompt, "ru").first())
            assertFalse("работе" in model.predict(prompt, "ru"))
        }
        assertEquals("работе", model.predict("Они сейчас на ", "ru").first())
        assertEquals("работу", model.predict("Я поеду сейчас на ", "ru").first())
        assertEquals("офисе", model.predict("Мы работаем в ", "ru")[1])
        assertEquals("завтра", model.predict("Встреча запланирована на ", "ru").first())
        assertEquals("работы", model.predict("Позвоню после ", "ru").first())
        assertFalse("сожалению" in model.predict("Зайду к ", "ru"))
    }

    @Test fun ordinaryAdjectivesAndCodeSwitchesDoNotTriggerGreetingsOrEmptyFallbacks() {
        for (prompt in listOf("I feel good ", "It looks good ", "This is good ")) {
            assertFalse("morning" in model.predict(prompt, "en"))
            assertFalse("morning" in NextWords.predict(prompt, "en"))
        }
        assertFalse("хорошего" in model.predict("На складе всего ", "ru"))
        assertFalse("день" in model.predict("Он очень добрый ", "ru"))
        assertTrue("день" in model.predict("Всем добрый ", "ru"))
        assertTrue("дня" in model.predict("Желаю хорошего ", "ru"))
        assertTrue("morning" in model.predict("Hey, good ", "en"))
        assertTrue(model.predict("Напиши в Telegram ", "en").isEmpty())
        assertTrue(model.predict("Новый iPhone ", "en").isEmpty())
        assertEquals("for", model.predict("Got it! Спасибо. Thank you ", "en").first())
        assertTrue(model.predict("В большой уютной ", "ru").isEmpty())
        assertTrue(model.predict("На пятничной ", "ru").isEmpty())
    }

    @Test fun negativeModalsPreserveQuestionInversion() {
        for (prompt in listOf("I did not ", "She should not ", "They will not ", "We couldn't ")) {
            val choices = model.predict(prompt, "en")
            assertTrue(choices.isNotEmpty())
            assertTrue(choices.none { it in setOf("a", "an", "the", "of", "by", "to") })
        }
        assertEquals("come", model.predict("Why don't you ", "en").first())
        assertEquals("meet", model.predict("Why don’t we ", "en").first())
    }

    private class Stats {
        var top1 = 0
        var top3 = 0
        var covered = 0
        var reciprocal = 0.0
        fun add(words: List<String>, target: String) {
            if (words.isNotEmpty()) covered++
            val rank = words.indexOf(target) + 1
            if (rank == 1) top1++
            if (rank in 1..3) {
                top3++
                reciprocal += 1.0 / rank
            }
        }
        fun json(size: Int) = JSONObject().put("top1", top1).put("top3", top3)
            .put("covered", covered).put("mrrAt3", reciprocal / size)
    }

    // Keep authored coverage separate from the independently held-out sentences.
    // Only aggregate counts go into the report, never a user's writing.
    @Test fun compareAuthoredAndHeldOutQualitySeparately() {
        val reports = JSONArray()
        fun checkSet(split: String, lang: String, rows: List<Pair<String, String>>) {
            val old = Stats()
            val current = Stats()
            var changed = 0
            for ((input, expected) in rows) {
                val oldPicks = model.ranked(input, lang).take(3).map { it.word }
                val currentPicks = model.predict(input, lang).map { ContextLanguageModel.normalize(it) }
                old.add(oldPicks, expected)
                current.add(currentPicks, expected)
                if (oldPicks != currentPicks) changed++
            }
            reports.put(JSONObject().put("lang", lang).put("split", split).put("size", rows.size)
                .put("changed", changed).put("baseline", old.json(rows.size)).put("new", current.json(rows.size)))
            if (split == "authored") {
                assertTrue(current.top3 >= rows.size * 9 / 10)
                assertTrue(current.top1 > old.top1)
            } else {
                assertTrue(current.top3 >= old.top3 - 3)
                assertTrue(current.reciprocal >= old.reciprocal - 3.0)
            }
        }
        for (lang in listOf("ru", "en")) {
            checkSet("authored", lang, PhrasePredictionCases.forLanguage(lang))
            val input = javaClass.classLoader!!.getResourceAsStream("holdout-$lang.json")!!
            val rows = input.bufferedReader().use { JSONArray(it.readText()) }
            checkSet("heldOut", lang, (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                val tokens = row.getJSONArray("words")
                row.getString("context") to tokens.getString(tokens.length() - 1)
            })
        }
        System.getProperty("keyboard.previewDir")?.let { preview ->
            val folder = File(preview).parentFile!!.resolve("verification")
            folder.mkdirs()
            folder.resolve("phrase-predictions.json").writeText(reports.toString(2))
        }
    }
}

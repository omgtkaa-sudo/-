package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test

class WritingRulesTest {
    private fun corrected(raw: String, expected: String, language: String = "ru") {
        val edit = requireNotNull(WritingRules.edit(raw, language)) { raw }
        assertTrue(raw, edit.automatic)
        assertTrue(raw, raw.endsWith(edit.original))
        assertEquals(raw, expected, raw.dropLast(edit.original.length) + edit.replacement)
    }

    @Test fun exactCaseAndWholePlaceNames() {
        corrected("привет, иван", "привет, Иван")
        corrected("напиши сергею", "напиши Сергею")
        corrected("с машей", "с Машей")
        corrected("здесь алёна", "здесь Алёна")
        corrected("родом из москвы", "родом из Москвы")
        corrected("я в нижнем новгороде", "я в Нижнем Новгороде")
        corrected("я в Нижнем новгороде", "я в Нижнем Новгороде")
        corrected("из санкт-петербурга", "из Санкт-Петербурга")
        corrected("в санкт петербурге", "в Санкт-Петербурге")
        corrected("город ростов на дону", "город Ростов-на-Дону")
        corrected("здесь Ростов-на-дону", "здесь Ростов-на-Дону")
        corrected("здесь анна-мария", "здесь Анна-Мария")
        corrected("«москва", "«Москва")
        corrected("hi john", "hi John", "en")
        corrected("in new york city", "in New York City", "en")
        corrected("in New york", "in New York", "en")
        corrected("from rio de janeiro", "from Rio de Janeiro", "en")
    }

    @Test fun pronounAndContractionsKeepApostrophesAndRespectTokenBoundaries() {
        corrected("you and i", "you and I", "en")
        corrected("today i'm", "today I'm", "en")
        corrected("tomorrow i’ll", "tomorrow I’ll", "en")
        corrected("and i've", "and I've", "en")
        corrected("then i’d", "then I’d", "en")
        for (t in listOf("@i", "key_i", "a.i", "we’ll", "ai", "im", "I", "iOS", "my-i", "id-i'll", "a(i", "i'mi"))
            assertNull(t, WritingRules.edit(t, "en"))
        assertNull(WritingRules.edit("and i'm", "en", setOf("i'm")))
        assertNull(WritingRules.edit("from i", "en", shortcuts = setOf("i")))
    }

    @Test fun explicitExclusionsAndHomonyms() {
        for (text in listOf("нет света", "вера в себя", "у нас есть надежда", "прочитал роман",
            "начало романа", "много света", "вижу льва", "пропал свет", "в мире", "погода в мае",
            "сколько лет", "окно не мыто", "едем по полю", "новый дом", "минеральные воды",
            "вижу орла", "это находка", "я машу", "перейти к теме", "кто-то", "всё-таки")) {
            assertNull(text, WritingRules.edit(text, "ru"))
        }
        for (text in listOf("@иван", "#москва", "www.москва", "привет_саша", "https://москва",
            "id42анна", "123иван", "слово-иван", "/иван", "а+иван", "(мОсква", "МОсКВа",
            "ИВАН", "Иван", "Нижний Новгород", "Санкт-Петербург", "в москве1", "Москвa", ""))
            assertNull(text, WritingRules.edit(text, "ru"))
        for (text in listOf("a new plan", "please mark", "long may", "the rose", "do you will", "at #paris"))
            assertNull(text, WritingRules.edit(text, "en"))
        assertNull(WritingRules.edit("я иван", "ru", setOf("иван")))
        assertNull(WritingRules.edit("я иван", "ru", shortcuts = setOf("иван")))
        assertNull(WritingRules.edit("из санкт-петербурга", "ru", setOf("петербурга")))
        assertNull(WritingRules.edit("в москве", "en"))
        assertNull(WritingRules.edit("hi john", "ru"))
        for (prefix in listOf("https://test.org/(", "id12[", "@person«", "test@", "123[", "name{")) {
            assertNull(prefix, WritingRules.edit(prefix+"иван", "ru"))
            assertEquals("иван", WritingRules.completion("иван", "ru", prefix, emptySet()))
        }
        corrected("привет («саша", "привет («Саша")
    }

    @Test fun twoSpacesOrLineBreakNeverConsumed() {
        for (sep in listOf("  ", "\n", "\t", "\u00a0", ", ")) {
            val text = "нижний" + sep + "новгород"
            assertFalse(text, WritingRules.edit(text, "ru")?.original?.contains(sep) == true)
            assertNull(WritingRules.edit("как" + sep + "то", "ru"))
        }
    }

    @Test fun ambiguousParticleOrAdjectiveNeedsATap() {
        for ((raw, value) in listOf("как то" to "как-то", "Что то" to "Что-то", "кто либо" to "кто-либо",
            "по новому" to "по-новому", "по моему" to "по-моему", "кое что" to "кое-что")) {
            assertEquals(raw, WritingRules.Edit(raw, value, false), WritingRules.edit("вот $raw", "ru"))
        }
        corrected("делай как нибудь", "делай как-нибудь")
        corrected("Из за", "Из-за")
        corrected("я пишу по русски", "я пишу по-русски")
        assertNull(WritingRules.edit("а как то", "ru", setOf("как")))
        assertNull(WritingRules.edit("@кто нибудь", "ru"))
    }

    @Test fun completionsAndSwipeSuggestionsRespectProperCaseAndExceptions() {
        assertEquals("Москву", WritingRules.completion("москву", "ru", "еду в ", emptySet()))
        assertEquals("Сергей", WritingRules.completion("сергей", "ru", "тут ", emptySet()))
        assertEquals("Машу", WritingRules.completion("машу", "ru", "видел ", emptySet()))
        assertEquals("машу", WritingRules.completion("машу", "ru", "я ", emptySet()))
        assertEquals("London", WritingRules.completion("london", "en", "in ", emptySet()))
        assertEquals("москва", WritingRules.completion("москва", "ru", "#", emptySet()))
        assertEquals("москва", WritingRules.completion("москва", "ru", "я в ", setOf("москва")))
        assertEquals("по адресу", WritingRules.completion("по адресу", "ru", "живу ", emptySet()))
    }

    @Test fun commonSpacingAndHyphensDoNotFightOrSplitRealWords() {
        for ((key, value) in RussianSpacing.joined) {
            assertEquals(key, key, value.replace(" ", ""))
            assertFalse(key, key in RussianHyphens.joined)
        }
        for (phrase in listOf("не было","не знали","не пришло","не стоит","не нужно","то есть",
            "это же","кто бы","в итоге","по поводу","на удивление")) {
            assertEquals(phrase, phrase, RussianSpacing.joined[phrase.replace(" ", "")])
        }
        for (word in listOf("небо","небыль","неплохо","неделя","никто","некто","неясно","сегодня",
            "почему","чтобы","зато","итак","тоже","также","такси","повод","надо","просто")) {
            assertFalse(word, word in RussianSpacing.joined || word in RussianHyphens.joined)
        }
    }
}

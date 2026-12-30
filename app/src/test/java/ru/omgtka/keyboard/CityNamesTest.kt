package ru.omgtka.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CityNamesTest {
    private fun expect(before: String, vararg names: String) {
        for (expected in names) {
            val raw = expected.lowercase()
            val actual = CityNames.replacement(raw, before)
            assertEquals(before + raw, expected, actual)
            assertEquals(raw, actual?.lowercase())
        }
    }

    @Test fun ordinaryFormsAndCityNicknamesWorkMidSentence() {
        expect("люблю ", "Москву", "Питер", "Сочи", "Казань", "Уфу", "Тулу", "Новосибирск")
        expect("сейчас в ", "Москве", "Питере", "Екатеринбурге", "Перми", "Тюмени", "Челябинске",
            "Воронеже", "Краснодаре", "Калининграде", "Иркутске", "Красноярске", "Хабаровске", "Калуге")
        expect("из ", "Москвы", "Петербурга", "Твери", "Ростова", "Казани", "Астрахани", "Самары")
        expect("между ", "Москвой", "Петербургом", "Пермью", "Ярославлем", "Казанью", "Воронежем")
    }

    @Test fun internationalNamesPreserveTheUsersChoiceOfEOrYo() {
        expect("лечу в ", "Лондон", "Париж", "Берлин", "Дубай", "Токио", "Баку", "Тбилиси", "Алматы", "Прагу")
        expect("вернулись из ", "Кишинёва", "Кишинева", "Могилёва", "Могилева", "Дубая", "Риги", "Астаны")
        expect("остались в ", "Шанхае", "Барселоне", "Анталии", "Стамбуле", "Брюсселе", "Минске", "Ташкенте")
    }

    @Test fun connectorsStayLowercaseAndNoNewSeparatorIsIntroduced() {
        expect("до ", "Санкт-Петербурга", "Ростова-на-Дону", "Комсомольска-на-Амуре", "Нью-Йорка")
        expect("еду в ", "Санкт-Петербург", "Ростов-на-Дону", "Йошкар-Олу", "Рио-де-Жанейро", "Лос-Анджелес")
        expect("живу в ", "Ростове на Дону", "Санкт Петербурге", "Нью Йорке", "Нью-Йорке",
            "Комсомольске-на-Амуре", "Петропавловске-Камчатском", "Ханты-Мансийске")
    }

    @Test fun onlyWholePhrasesAreProperNames() {
        expect("еду в ", "Нижний Новгород", "Великий Новгород", "Новый Уренгой", "Минеральные Воды", "Нью Йорк")
        expect("из ", "Нижнего Новгорода", "Нового Уренгоя", "Набережных Челнов", "Сергиева Посада")
        expect("живу в ", "Нижнем Новгороде", "Нижнем Тагиле", "Великом Устюге", "Великом Новгороде",
            "Старом Осколе", "Новом Уренгое", "Минеральных Водах")
        for (token in listOf("нижний", "великом", "новый", "новом", "минеральные", "воды", "набережная",
            "старого", "нижнем новгород", "новый год", "великом городе", "москвич", "москв", "сочинение")) {
            assertNull(token, CityNames.replacement(token, "в "))
        }
    }

    @Test fun ambiguousWordsRequireLocationOrAnExplicitCityLabel() {
        expect("я еду в ", "Орёл", "Орел", "Пушкин", "Шахты", "Братск", "Грозный", "Вену", "Курган")
        expect("мы из ", "Братска", "Орла", "Королёва", "Королева", "Пушкина")
        expect("В ", "Орле", "Братске", "Королёве")
        expect("город ", "Шахты", "Орёл", "Клин", "Пушкин", "Находка")
        expect("г. ", "Шахты", "Орёл")
        expect("Живу\u00a0в ", "Шахтах")
        for (token in listOf("орёл", "орел", "мира", "пушкин", "шахты", "братск", "грозный", "вена", "находка")) {
            assertNull(token, CityNames.replacement(token, ""))
        }
    }

    @Test fun ordinaryWordsAndFragmentsStayUntouched() {
        for ((before, word) in listOf(
            "в " to "мире", "снова парит " to "орёл", "вижу " to "орла", "угольные " to "шахты",
            "работает в " to "шахте", "вход в " to "шахты", "укол в " to "вену", "большая " to "находка",
            "забей " to "клин", "у него " to "грозный", "стая " to "львов", "пью " to "минеральные воды",
            "выбери " to "орёл", "из\n" to "орла", "сайт.в " to "братск", "@город " to "орёл",
            "летим в " to "санкт-", "в " to "москва-сити-1", "в " to "нью  йорк", "в " to "московский"
        )) assertNull(before + word, CityNames.replacement(word, before))
    }

    @Test fun pluralsAfterGenitivePrepositionsAreNotCityNames() {
        for (prefix in listOf("одного из ", "кто-то из ", "сделано из ", "около ", "возле ")) {
            for (word in listOf("львов", "королев")) {
                assertNull(prefix + word, CityNames.replacement(word, prefix))
            }
        }
        assertNull(CityNames.replacement("орла", "изображение состоит из "))
        expect("вернулся из ", "Львова", "Королёва", "Королева")
        expect("еду в ", "Львов", "Королёв", "Королев")
        expect("через ", "Львов", "Королёв")
        expect("живу во ", "Львове")
        expect("по ", "Львову", "Королёву")
        expect("под ", "Львовом", "Королёвом")
        expect("из города ", "Львов", "Королёв")
    }

    @Test fun mineralWaterNeedsAPlaceOrTravelCue() {
        for ((prefix, word) in listOf(
            "пью " to "минеральные воды", "добавки в " to "минеральные воды",
            "содержание в " to "минеральных водах", "сделано из " to "минеральных вод",
            "статья по " to "минеральным водам"
        )) assertNull(prefix + word, CityNames.replacement(word, prefix))
        expect("еду в ", "Минеральные Воды")
        expect("вернулись из ", "Минеральных Вод")
        expect("экскурсия по ", "Минеральным Водам")
        expect("пересадка в ", "Минеральных Водах")
        expect("в городе ", "Минеральные Воды")
    }

    @Test fun travelPlansInPresentAndFutureKeepLocationAndProductSeparate() {
        for (prefix in listOf("сегодня прилетаем в ", "приеду в ", "прилетим в ", "прибываем в ")) {
            expect(prefix, "Минеральные Воды")
            assertNull(prefix, CityNames.replacement("воды", prefix))
        }
        for (prefix in listOf("пробуем ", "растворить в ", "самолёт везёт ", "прилетим\nв ")) {
            assertNull(prefix, CityNames.replacement("минеральные воды", prefix))
        }
    }
}

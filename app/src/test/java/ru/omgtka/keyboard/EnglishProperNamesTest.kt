package ru.omgtka.keyboard

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnglishProperNamesTest {
    private fun checkName(expected: String, before: String = "") {
        val lower = expected.lowercase(Locale.ROOT)
        val result = EnglishProperNames.replacement(lower, before)
        assertEquals(expected, result)
        assertEquals(lower.length, result!!.length)
        assertEquals(lower, result.lowercase(Locale.ROOT))
    }

    @Test fun exactNamesAndCitiesWorkInsideASentence() {
        for (person in listOf("John", "Michael", "Anna", "Alexander", "Alice", "Ivan", "Pavel"))
            checkName(person, "I met ")
        for (city in listOf("Moscow", "London", "New York", "New York City", "San Francisco",
            "Los Angeles", "Saint Petersburg", "Rio de Janeiro", "New Delhi"))
            checkName(city, "we live in ")
    }

    @Test fun hyphensAndLinkingWordsArePreserved() {
        for (value in listOf("Anne-Marie", "Jean-Luc", "Rostov-on-Don", "Aix-en-Provence",
            "Stratford-upon-Avon")) checkName(value)
    }

    @Test fun ordinaryWordsAndAmbiguousNamesStayLiteralByDefault() {
        for (word in listOf("will", "will you", "rose", "nice", "reading", "mark", "may",
            "austin", "bill", "grace", "april", "jack", "bob", "max", "peter", "new", "city",
            "san", "los", "town", "on", "don", "de", "well", "were", "their", "cant",
            "enter", "delete", "space", "shift", "language", "emoji", "layer", "symbol"))
            assertNull(word, EnglishProperNames.replacement(word, ""))
        for ((before, word) in listOf("a " to "rose", "an " to "austin", "please " to "mark",
            "in " to "may", "he " to "will", "is " to "reading", "flight to " to "nice",
            "flight to " to "reading", "my name is " to "nice"))
            assertNull(before + word, EnglishProperNames.replacement(word, before))
    }

    @Test fun explicitIntroductionsAndTravelSupportOnlyTheMatchingNames() {
        checkName("Mark", "My name is ")
        checkName("Rose", "Hello, my first name is ")
        checkName("Will", "HIS NAME IS ")
        checkName("May", "her name is ")
        checkName("Austin", "you can call me ")
        checkName("Austin", "book a flight to ")
        checkName("Austin", "a trip to ")
        for (prefix in listOf("notmy name is ", "@my name is ", "my name is", "my name\nis ",
            "my name is\n", "my name is a ", "my name is  "))
            assertNull(prefix, EnglishProperNames.replacement("mark", prefix))
    }

    @Test fun noPartialMatchesFormattingChangesOrSpellingEdits() {
        for (word in listOf("", "joh", "jhon", "johns", "john1", "@john", "John", "JOHN",
            "john@example.com", "new  york", "new\nyork", " new york", "new york ",
            "york city", "francisco", "new york city hall", "aix en provence", "san-francisco"))
            assertNull(word, EnglishProperNames.replacement(word, "my name is "))
    }
}

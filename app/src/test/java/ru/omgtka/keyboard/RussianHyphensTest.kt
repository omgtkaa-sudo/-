package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test

class RussianHyphensTest {
    @Test fun completeWordsAndInflectionsOnly() {
        for (word in listOf("как-то","кого-то","какими-то","чем-нибудь","кому-либо","чьей-либо",
            "чьём-то","чего-нибудь","который-нибудь","скольким-то","где-либо","откуда-нибудь",
            "кое-что","кое-кого","кое-как","по-русски","по-английски","по-настоящему",
            "по-новому","во-первых","в-третьих","по-прежнему","из-за","из-под","чуть-чуть",
            "более-менее","точь-в-точь","давным-давно","наконец-то","всё-таки","вообще-то")) {
            assertEquals(word, word, RussianHyphens.joined[word.replace("-", "")])
        }
        assertEquals("всё-таки", RussianHyphens.joined["всетаки"])
        for (word in listOf("мыто","что","авто","зато","пальто","потому","поэтому","будто","некто","нечто",
            "ничто","тесто","можно","кто-то","как то","также","всёравно","тому","негде","когда",
            "либо","кого","когдажето","ктоктото","изо","долго","иногда","просто","пятое")) {
            assertNull(word, RussianHyphens.joined[word])
        }
        for ((key, value) in RussianHyphens.joined) {
            assertTrue(key, key.length in 3..24 && key.all { it in 'а'..'я' || it=='ё' })
            assertTrue(value, '-' in value && value.split('-').none { it.isBlank() })
            assertEquals(key, key.replace('ё','е'), value.replace("-","").replace('ё','е'))
        }
    }
}

package ru.omgtka.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class GestureLanguageSpacingTest {
    private val typing = KeyboardV02Test()
    private val ime get() = typing.ime

    @Before fun init() = typing.setup()
    @After fun close() = typing.teardown()

    @Test fun changingLanguageAfterDecodingKeepsTheNextWordSeparate() {
        ime.swipe("helo".toList())
        typing.pump { typing.text.toString() == "hello" }
        ime.key("language")
        ime.key("д")
        assertEquals("hello д", typing.text.toString())
    }

    @Test fun changingLanguageDuringDecodingGetsTheSameGap() {
        ime.swipe("helo".toList())
        ime.key("language")
        ime.key("д")
        typing.pump { typing.text.toString().endsWith("д") }
        assertEquals("hello д", typing.text.toString())
    }

    @Test fun aChangedDraftCannotAcquireAnOldGesturesGap() {
        ime.swipe("helo".toList())
        typing.pump { typing.text.toString() == "hello" }
        ime.key("language")
        typing.set("тесто")
        ime.key("в")
        assertEquals("тестов", typing.text.toString())
    }
}

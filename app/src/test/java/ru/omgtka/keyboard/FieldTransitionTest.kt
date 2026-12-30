package ru.omgtka.keyboard

import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
class FieldTransitionTest {
    private val typing=KeyboardV02Test()
    private val ime get()=typing.ime
    @Before fun init()=typing.setup()
    @After fun close()=typing.teardown()

    private fun send(key:String,action:Int){
        val (x,y)=typing.point(key)
        val event=typing.single(action,x,y)
        try{ime.panel.keys.onTouchEvent(event)}finally{event.recycle()}
    }

    @Test fun changingFieldsDiscardsHeldKeysAndOldSuggestions(){
        typing.set("before")
        ime.panel.setCandidates(listOf("before","beforehand"))
        send("delete",MotionEvent.ACTION_DOWN)
        typing.set("private")
        ime.editor.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        ime.onStartInput(ime.editor,false)
        assertNull(ime.panel.keys.pressed)
        val header=ime.panel.getChildAt(0) as android.view.ViewGroup
        assertEquals(0,header.childCount)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        send("delete",MotionEvent.ACTION_UP)
        assertEquals("private",typing.text.toString())
        assertTrue(ime.privateField)
    }

    @Test fun hidingWhileDeleteRepeatsStopsItImmediately(){
        typing.set("abcde")
        send("delete",MotionEvent.ACTION_DOWN)
        val loop=shadowOf(Looper.getMainLooper())
        loop.idleFor(Duration.ofMillis(390))
        assertEquals("abcd",typing.text.toString())
        ime.onFinishInputView(false)
        loop.idleFor(Duration.ofMillis(700))
        assertEquals("abcd",typing.text.toString())
        assertNull(ime.panel.keys.pressed)
    }

    @Test fun changedAndInvalidShortcutListsDoNotReuseOldValues(){
        val prefs=ime.prefs
        fun update(value:String){prefs.edit().putString("replacements",value).commit()}
        update("""{"omw":"on my way"}""")
        val old=ime.replacements()
        assertSame(old,ime.replacements())
        typing.set("omw");ime.key("space")
        assertEquals("on my way ",typing.text.toString())
        update("""{"omw":"another value"}""")
        assertEquals("on my way",old["omw"])
        typing.set("omw");ime.key("space")
        assertEquals("another value ",typing.text.toString())
        update("{")
        assertTrue(ime.replacements().isEmpty())
        update("{}")
        assertTrue(ime.replacements().isEmpty())
    }

    @Test fun previousActionAndMultilineReturnAreUnambiguous(){
        ime.editor.imeOptions=EditorInfo.IME_ACTION_PREVIOUS
        assertEquals("Назад",ime.enterLabel())
        ime.editor.imeOptions=EditorInfo.IME_ACTION_PREVIOUS or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        assertEquals("↵",ime.enterLabel())
    }
}

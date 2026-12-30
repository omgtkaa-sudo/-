package ru.omgtka.keyboard

import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h720dp-mdpi")
class SettingsSheetAccessibilityTest {
    private lateinit var controller: ActivityController<SetupActivity>
    private val activity get() = controller.get()
    private var initialScale = 1f

    @Before fun init() {
        val app = RuntimeEnvironment.getApplication()
        initialScale = app.resources.configuration.fontScale
        RuntimeEnvironment.setFontScale(1.7f)
        app.getSharedPreferences("keyboard", 0).edit().clear()
            .putString("theme", "dark").putString("hand", "right")
            .putString("emoji_style", "noto").putString("t9Level", "active").commit()
        controller = Robolectric.buildActivity(SetupActivity::class.java).setup()
    }

    @After fun close() {
        try {
            ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.dismiss()
            controller.pause().stop().destroy()
        } finally {
            RuntimeEnvironment.setFontScale(initialScale)
        }
    }

    private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()

    private fun open(prefix: String): Dialog {
        tree(activity.box).first { it.contentDescription?.startsWith(prefix) == true }.performClick()
        return checkNotNull(ShadowDialog.getLatestDialog())
    }

    @Test fun invalidDictionaryLineStaysSelectedAndItsErrorIsAnnouncedOnTheField() {
        val saved = setOf("слово")
        activity.prefs.edit().putStringSet("personalWords", saved).commit()
        activity.editPersonalWords()
        val dialog = checkNotNull(ShadowDialog.getLatestDialog())
        val views = tree(dialog.window!!.decorView)
        val input = views.filterIsInstance<EditText>().single()
        val bad = "два слова"
        input.setText("слово\n\n$bad\nтекст")
        views.filterIsInstance<TextView>().single { it.text == "Сохранить" }.performClick()
        assertTrue(dialog.isShowing)
        assertEquals(saved, activity.prefs.getStringSet("personalWords", emptySet()))
        assertEquals(bad, input.text.substring(input.selectionStart, input.selectionEnd))
        assertTrue(input.error.toString().startsWith("Строка 3"))
        val node = input.createAccessibilityNodeInfo()
        assertTrue(node.isContentInvalid)
        assertEquals(input.error.toString(), node.error.toString())
    }

    @Test fun eachSingleChoiceSheetHasOneProgrammaticallyCheckedOption() {
        for ((prefix, selected, count) in listOf(
            Triple("Тема,", "Тёмная", 3),
            Triple("Режим Т9,", "Активный", 3),
            Triple("Одной рукой,", "Для правой руки", 3),
            Triple("Оформление,", "Классические", 2)
        )) {
            val dialog = open(prefix)
            val options = tree(dialog.window!!.decorView)
                .filter { it.isClickable }
                .map { it.createAccessibilityNodeInfo() }
                .filter { it.className.toString() == "android.widget.RadioButton" && it.isCheckable }
            assertEquals(prefix, count, options.size)
            val chosen = options.single { it.isChecked }
            val label = chosen.contentDescription ?: chosen.text
            assertTrue(prefix, label.toString().startsWith(selected))
            dialog.dismiss()
        }
    }
}

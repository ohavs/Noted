package com.ohav.noted.ui.editor

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.ohav.noted.data.Block
import com.ohav.noted.data.BlockType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** The magnifying glass that comes up while marking draws on a surface Robolectric doesn't have. */
@Implements(android.widget.Magnifier::class)
class NoMagnifier {
    @Implementation fun show(x: Float, y: Float) = Unit
    @Implementation fun show(x: Float, y: Float, mx: Float, my: Float) = Unit
    @Implementation fun update() = Unit
    @Implementation fun dismiss() = Unit
}

/** Real touches on a real text field, laid out with the real fonts. Run by touch-probe.yml. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [NoMagnifier::class], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DoubleTapWordTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }).around(compose)

    private val text = "לקנות חלב ולחם מהמכולת"
    // the editor's own state, as a line of a note has it
    private val state = EditorState("n", "", listOf(Block("b", BlockType.P, text)))
    private val line get() = state.blocks.first()
    private val value get() = line.value
    private lateinit var layout: TextLayoutResult
    private val menu = object : TextToolbar {
        override var status = TextToolbarStatus.Hidden
        override fun hide() { status = TextToolbarStatus.Hidden }
        override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
            status = TextToolbarStatus.Shown
        }
    }

    private fun show(on: Boolean = true) {
        compose.setContent {
            CompositionLocalProvider(LocalTextToolbar provides menu) {
                val field = @androidx.compose.runtime.Composable { m: Modifier ->
                    BasicTextField(
                        line.value, { state.onValue(line, it) }, m.fillMaxWidth().testTag("f"), onTextLayout = { layout = it },
                        textStyle = TextStyle(fontSize = 17.sp, textDirection = TextDirection.Content),
                    )
                }
                if (on) DoubleTapWord(field) else field(Modifier)
            }
        }
        compose.waitForIdle()
    }

    /** The middle of [word] on screen. */
    private fun at(word: String): Offset {
        val i = value.text.indexOf(word) + word.length / 2
        return layout.getBoundingBox(i).center
    }

    private fun touch(f: TouchInjectionScope.() -> Unit) { compose.onNodeWithTag("f").performTouchInput(f); compose.waitForIdle() }
    private fun TouchInjectionScope.tap(p: Offset, hold: Long = 60) { down(p); advanceEventTime(hold); up() }
    private val marked get() = value.text.substring(value.selection.min, value.selection.max)

    @Test fun marksTheWord() {
        show()
        touch { tap(at("חלב")); advanceEventTime(120); tap(at("חלב")) }
        assertEquals("חלב", marked)
        assertEquals(TextToolbarStatus.Shown, menu.status)
    }

    @Test fun aSloppySecondTapStillCounts() {
        show()
        touch { tap(at("ולחם")); advanceEventTime(200); tap(at("ולחם") + Offset(20f, 14f)) }
        assertEquals("ולחם", marked)
    }

    /** What it replaces: the field alone does nothing with a double tap. If this fails, Compose learned it and DoubleTapWord can go. */
    @Test fun theFieldAloneDoesNot() {
        show(on = false)
        touch { tap(at("חלב")); advanceEventTime(120); tap(at("חלב")) }
        assertEquals("", marked)
    }

    @Test fun oneTapOrTwoSlowOnesOnlyPlaceTheCaret() {
        show()
        touch { tap(at("חלב")) }
        assertTrue(value.selection.collapsed)
        touch { advanceEventTime(700); tap(at("חלב")) }
        assertTrue(value.selection.collapsed)
    }

    @Test fun twoTapsOnFarWordsDoNotMark() {
        show()
        touch { tap(at("לקנות")); advanceEventTime(120); tap(at("מהמכולת")) }
        assertTrue(value.selection.collapsed)
    }

    @Test fun holdingTheSecondTapAndDraggingMarksMore() {
        show()
        touch {
            tap(at("חלב")); advanceEventTime(120)
            down(at("חלב")); advanceEventTime(60)
            val to = at("מהמכולת"); val from = at("חלב")
            for (k in 1..10) { moveTo(from + (to - from) * (k / 10f)); advanceEventTime(16) }
            up()
        }
        assertEquals("חלב ולחם מהמכולת", marked)
    }

    @Test fun longPressStillMarks() {
        show()
        touch { tap(at("ולחם"), hold = 900) }
        assertEquals("ולחם", marked)
    }

    @Test fun anotherTapLetsGo() {
        show()
        touch { tap(at("חלב")); advanceEventTime(120); tap(at("חלב")) }
        touch { advanceEventTime(600); tap(at("לקנות")) }
        assertTrue(value.selection.collapsed)
        // and marking works again
        touch { advanceEventTime(600); tap(at("לקנות")); advanceEventTime(120); tap(at("לקנות")) }
        assertEquals("לקנות", marked)
    }
}

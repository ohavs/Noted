package com.ohav.noted.ui.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.dp

/**
 * Double tap marks the word under the finger, as everywhere else on the phone. `BasicTextField` only marks
 * a word on a long press (its double click is for a mouse), so the second tap is handed to it as a long press
 * that is over at once: the marking, its handles, the bubble and dragging on to mark more are all its own.
 *
 * [field] must put the given modifier on the text field.
 */
@Composable
internal fun DoubleTapWord(field: @Composable (Modifier) -> Unit) {
    val real = LocalViewConfiguration.current
    val taps = remember(real) { TapTwice(real) }
    CompositionLocalProvider(LocalViewConfiguration provides taps) {
        field(
            Modifier
                .onGloballyPositioned { taps.at = it }
                .pointerInput(taps) {
                    awaitEachGesture {
                        // before the field itself sees the touch
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val touch = down.type == PointerType.Touch || down.type == PointerType.Stylus
                        taps.down(down.uptimeMillis, down.position, REACH.toPx(), touch)
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val c = e.changes.firstOrNull { it.id == down.id }
                            if (c == null || e.changes.size > 1) { taps.notATap(); break }
                            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) taps.notATap()
                            if (!c.pressed) { taps.up(c.uptimeMillis); break }
                        }
                    }
                },
        )
    }
}

/** How far apart the two taps may land: a finger, not a pixel. */
private val REACH = 28.dp

/** The phone's own touch timings, except that a long press takes no time while the second of two taps is down. */
private class TapTwice(private val real: ViewConfiguration) : ViewConfiguration by real {
    var at: LayoutCoordinates? = null
    private var second = false
    private var downAt = 0L
    private var tapped = false
    private var place = Offset.Zero
    private var lastUp = Long.MIN_VALUE / 2
    private var lastPlace = Offset.Zero

    override val longPressTimeoutMillis: Long get() = if (second) 1L else real.longPressTimeoutMillis

    fun down(time: Long, pos: Offset, reach: Float, touch: Boolean) {
        // on the window, not the field: the page may move between the taps as the keyboard comes up
        val p = at?.takeIf { it.isAttached }?.localToWindow(pos) ?: pos
        second = touch && time - lastUp in 0..real.doubleTapTimeoutMillis && (p - lastPlace).getDistance() <= reach
        downAt = time
        place = p
        // a third tap is a first one again
        tapped = touch && !second
        lastUp = Long.MIN_VALUE / 2
    }

    fun notATap() { tapped = false }

    fun up(time: Long) {
        if (tapped && time - downAt < real.longPressTimeoutMillis) { lastUp = time; lastPlace = place }
        second = false
    }
}

package com.ohav.noted.ui.editor

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ohav.noted.data.Shop
import com.ohav.noted.design.Btn
import com.ohav.noted.design.BtnKind
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Overlays
import com.ohav.noted.design.Ph
import com.ohav.noted.design.Shapes
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.press
import kotlinx.coroutines.launch

/*
 * The shopping departments, arranged by the user: one arrangement for every shopping list (and
 * every device on the account). Drag by the handle to match the walk through your store, rename,
 * change the emoji, add your own, remove what you never buy. "Other" always stays — it is where
 * everything without a department lands.
 */

private class DeptRow(val key: String, emoji: String, name: String) {
    var emoji by mutableStateOf(emoji)
    var name by mutableStateOf(name)
    fun cat() = Shop.Cat(key, emoji.ifBlank { "🏷️" }, name.trim())
}

private val ROW_H = 60.dp

/** The last character the user typed (an emoji may be several code points). */
private fun lastGrapheme(s: String): String {
    if (s.isEmpty()) return ""
    val it = java.text.BreakIterator.getCharacterInstance()
    it.setText(s)
    val end = it.last()
    val start = it.previous()
    return if (start == java.text.BreakIterator.DONE) s else s.substring(start, end)
}

/** Opens the departments sheet; closing it (any way) keeps what was arranged. */
internal fun deptsSheet(overlays: Overlays, state: EditorState, toasts: ToastState) {
    if (state.readOnly) return
    val rows = mutableStateListOf<DeptRow>().apply { addAll(Shop.cats.map { DeptRow(it.key, it.emoji, it.name) }) }
    var focusNew by mutableStateOf<String?>(null)
    fun save() {
        val before = Shop.cats
        Shop.setDepts(rows.map { it.cat() }.filter { it.name.isNotEmpty() })
        if (Shop.cats != before) {
            state.relayoutShop()
            toasts.show("המחלקות עודכנו בכל רשימות הקניות", Ph.ShoppingCart, millis = 2200)
        }
    }
    overlays.sheet.show(
        "מחלקות",
        guard = { save(); true },
        footer = {
            val haptics = Noted.haptics
            Btn("סיום", Modifier.fillMaxWidth().padding(top = 10.dp), kind = BtnKind.Accent) { haptics.confirm(); save(); overlays.sheet.close() }
        },
    ) {
        val c = Noted.colors
        val t = Noted.type
        val haptics = Noted.haptics
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val focusManager = LocalFocusManager.current
        val rowPx = with(density) { ROW_H.toPx() }
        var dragKey by remember { mutableStateOf<String?>(null) }
        val dy = remember { mutableFloatStateOf(0f) }

        Text(
            "הסדר כאן הוא סדר ההליכה בסופר — כך מסודרת כל רשימת קניות. גוררים מהידית, נוגעים בשם או באימוג׳י כדי לשנות.",
            style = t.sub, color = c.ink2, modifier = Modifier.padding(bottom = 12.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().height(ROW_H * rows.size), userScrollEnabled = false) {
            items(rows, key = { it.key }) { r ->
                val dragging = dragKey == r.key
                val lift by animateFloatAsState(if (dragging) 1f else 0f, Motion.glide(), label = "deptLift")
                val focus = remember { FocusRequester() }
                LaunchedEffect(focusNew) { if (focusNew == r.key) { focus.requestFocus(); focusNew = null } }
                Row(
                    Modifier
                        .then(if (dragging) Modifier else Modifier.animateItem(fadeInSpec = Motion.glide(), placementSpec = Motion.glide(androidx.compose.ui.unit.IntOffset(1, 1)), fadeOutSpec = Motion.glide()))
                        .zIndex(if (dragging || lift > .01f) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (dragging) dy.floatValue else 0f
                            val k = 1f + .03f * lift
                            scaleX = k; scaleY = k
                        }
                        .fillMaxWidth()
                        .height(ROW_H)
                        .padding(vertical = 4.dp)
                        .clip(Shapes.md)
                        .background(c.bg2.copy(alpha = lift.coerceIn(0f, 1f))),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // the handle: drag to reorder
                    Box(
                        Modifier.size(44.dp, ROW_H).pointerInput(r.key) {
                            detectDragGestures(
                                onDragStart = { focusManager.clearFocus(); dragKey = r.key; dy.floatValue = 0f; haptics.medium() },
                                onDragEnd = {
                                    scope.launch {
                                        animate(dy.floatValue, 0f, animationSpec = Motion.glide()) { v, _ -> dy.floatValue = v }
                                        dragKey = null
                                    }
                                },
                                onDragCancel = { dragKey = null; dy.floatValue = 0f },
                            ) { ch, d ->
                                ch.consume()
                                dy.floatValue += d.y
                                val i = rows.indexOfFirst { it.key == r.key }
                                if (dy.floatValue > rowPx * .55f && i in 0 until rows.lastIndex) {
                                    rows.add(i + 1, rows.removeAt(i)); dy.floatValue -= rowPx; haptics.tick()
                                } else if (dy.floatValue < -rowPx * .55f && i > 0) {
                                    rows.add(i - 1, rows.removeAt(i)); dy.floatValue += rowPx; haptics.tick()
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Ph.DotsSixVertical, "גרירה", Modifier.size(20.dp), tint = c.ink3) }
                    // emoji: type one to replace it
                    Box(
                        Modifier.size(44.dp).clip(Squircle(14.dp)).background(c.bg2),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicTextField(
                            value = r.emoji,
                            onValueChange = { v -> lastGrapheme(v.replaceFirst(r.emoji, "")).let { g -> if (g.isNotBlank()) { r.emoji = g; haptics.tick() } } },
                            singleLine = true,
                            textStyle = t.bodyStrong.copy(textAlign = TextAlign.Center),
                            cursorBrush = SolidColor(androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (r.name.isEmpty()) Text("שם המחלקה", style = t.field, color = c.ink3)
                        BasicTextField(
                            value = r.name, onValueChange = { r.name = it.replace("\n", "").take(32) }, singleLine = true,
                            textStyle = t.field.copy(color = c.ink, textDirection = TextDirection.Content),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    if (r.key != Shop.OTHER) Box(
                        Modifier.size(44.dp).press(scale = .86f) {
                            val i = rows.indexOf(r)
                            if (i < 0) return@press
                            haptics.medium()
                            rows.removeAt(i)
                            toasts.show("״${r.name.trim().ifEmpty { "מחלקה" }}״ הוסרה — המוצרים שלה יעברו לשונות", Ph.Trash, action = "ביטול", millis = 4000) {
                                if (rows.none { it.key == r.key }) rows.add(i.coerceAtMost(rows.size), r)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Ph.X, "הסרה", Modifier.size(16.dp), tint = c.ink3) }
                    else Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        Icon(Ph.LockFill, "תמיד נשארת", Modifier.size(14.dp), tint = c.ink3.copy(alpha = .6f))
                    }
                }
            }
        }
        Row(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(52.dp)
                .press(scale = .97f) {
                    haptics.light()
                    // new ones go just before "other", which stays last by habit
                    val r = DeptRow(Shop.newKey(), "🏷️", "")
                    val at = rows.indexOfFirst { it.key == Shop.OTHER }.takeIf { it == rows.lastIndex } ?: rows.size
                    rows.add(at, r)
                    focusNew = r.key
                }
                .clip(Shapes.md)
                .background(c.accentSoft)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ph.Plus, null, Modifier.size(18.dp), tint = c.accent)
            Spacer(Modifier.width(10.dp))
            Text("מחלקה חדשה", style = t.label, color = c.accent)
        }
        if (rows.map { it.cat() } != Shop.defaults) Text(
            "חזרה למחלקות המקוריות", style = t.label, color = c.ink2,
            modifier = Modifier.padding(top = 10.dp).press(scale = .94f) {
                haptics.medium()
                val was = rows.toList()
                rows.clear()
                rows.addAll(Shop.defaults.map { DeptRow(it.key, it.emoji, it.name) })
                toasts.show("חזרו המחלקות המקוריות", Ph.ArrowCounterClockwise, action = "ביטול", millis = 4000) { rows.clear(); rows.addAll(was) }
            }.padding(vertical = 8.dp, horizontal = 4.dp),
        )
    }
}

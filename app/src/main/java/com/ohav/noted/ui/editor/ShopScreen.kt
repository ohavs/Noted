package com.ohav.noted.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ohav.noted.data.Block
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.MediaExtra
import com.ohav.noted.data.Shop
import com.ohav.noted.design.Btn
import com.ohav.noted.design.BtnKind
import com.ohav.noted.design.LocalOverlays
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Overlays
import com.ohav.noted.design.Ph
import com.ohav.noted.design.SheetRow
import com.ohav.noted.design.Shapes
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.press
import com.ohav.noted.ui.home.TickBox
import com.ohav.noted.ui.media.MediaImage
import com.ohav.noted.ui.media.PicStack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The shopping list: a screen of its own over the same note (the same blocks, so the site, the
 * card, the widget and the watch show it as it is). Items sit under their department in store
 * order; a tick lands the item in the folded cart. Each item has its quantity and its own photo.
 */

/** How long a tick shows in place before the item glides to the cart. */
private const val SETTLE_MS = 450L

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShopList(
    state: EditorState, media: MediaHost, toasts: ToastState, dismiss: PullToDismiss,
    modifier: Modifier, head: @Composable () -> Unit,
) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val overlays = LocalOverlays.current
    val list = rememberLazyListState()
    // ticked a moment ago: its tick draws right away, but it stays where it was (id → its state
    // before the tick) until the pause is over — then every row waiting glides to its place together
    val settling = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(state.sinking) {
        if (state.sinking == null) return@LaunchedEffect
        delay(SETTLE_MS)
        settling.clear()
        state.sink()
    }

    val items = state.blocks.filter { it.type == BlockType.Check && it.shopKey.isEmpty() && it.text.isNotBlank() }
    /** Where the row is shown (its place before a tick that's still settling). */
    fun placed(b: EdBlock) = settling[b.id] ?: b.done
    val open = items.filter { !placed(it) }
    val cart = items.filter { placed(it) }
    val groups = open.groupBy { Shop.categoryOf(it.text, it.extra) }
    val loose = state.blocks.filter { Shop.isLoose(it.type, it.text, it.extra) }

    fun toggle(b: EdBlock) {
        if (state.readOnly) return
        if (b.id !in settling) settling[b.id] = b.done
        if (b.done) haptics.light() else haptics.confirm()
        state.toggleCheck(b)
    }

    LazyColumn(
        modifier
            .pointerInput(list) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    dismiss.armed = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
                }
            }
            .nestedScroll(dismiss),
        state = list,
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 40.dp),
    ) {
        item("head") {
            Column {
                head()
                Progress(items.count { it.done }, items.size, onDepts = if (state.readOnly) null else ({ haptics.light(); deptsSheet(overlays, state, toasts) }))
            }
        }
        if (items.isEmpty()) item("empty") { Empty(state.readOnly) }
        for (k in Shop.cats) {
            val rows = groups[k.key] ?: continue
            item("d:${k.key}") {
                Dept(k, rows.size, Modifier.animateItem()) { if (!state.readOnly) { haptics.medium(); deptsSheet(overlays, state, toasts) } }
            }
            items(rows, key = { it.id }) { b ->
                ItemRow(state, media, b, b.done, Modifier.animateItem(), onToggle = { toggle(b) }) { itemSheet(overlays, state, media, toasts, b.id) }
            }
        }
        if (cart.isNotEmpty()) {
            item("d:cart") { CartHeader(state, toasts, cart.size, Modifier.animateItem()) }
            if (state.cartOpen) items(cart, key = { it.id }) { b ->
                ItemRow(state, media, b, b.done, Modifier.animateItem(), onToggle = { toggle(b) }) { itemSheet(overlays, state, media, toasts, b.id) }
            }
        }
        if (loose.isNotEmpty()) {
            item("loose") {
                Column(Modifier.animateItem().padding(top = 26.dp, bottom = 4.dp)) {
                    Text("עוד בפתק", style = t.section, color = c.noteInk2)
                    Text("לא שייך לאף מוצר, ולא מופיע בכרטיס בבית", style = t.caption, color = c.noteInk2, modifier = Modifier.padding(top = 2.dp))
                }
            }
            items(loose, key = { it.id }) { b -> LooseRow(state, media, toasts, b, Modifier.animateItem()) }
        }
    }
}

/** "4 מתוך 11 בעגלה" over a thin bar that fills as the cart does; at its end, the departments. */
@Composable
private fun Progress(inCart: Int, total: Int, onDepts: (() -> Unit)?) {
    val c = Noted.colors
    val t = Noted.type
    val depts: @Composable () -> Unit = {
        if (onDepts != null) Row(
            Modifier.press(scale = .92f, onClick = onDepts).padding(vertical = 6.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ph.ListBullets, null, Modifier.size(15.dp), tint = c.noteInk2)
            Spacer(Modifier.width(5.dp))
            Text("מחלקות", style = t.meta, color = c.noteInk2)
        }
    }
    if (total == 0) { Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) { depts() }; return }
    val f by animateFloatAsState(inCart.toFloat() / total, Motion.glide(), label = "cartFill")
    Column(Modifier.padding(top = 10.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (inCart == total) "הכל בעגלה 🎉" else if (inCart == 0) "$total מוצרים ברשימה" else "$inCart מתוך $total בעגלה",
                style = t.meta, color = c.noteInk2, modifier = Modifier.weight(1f),
            )
            depts()
        }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.noteInk.copy(alpha = .1f))) {
            Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.noteInk.copy(alpha = .7f)))
        }
    }
}

@Composable
private fun Empty(readOnly: Boolean) {
    val c = Noted.colors
    val t = Noted.type
    Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🛒", style = t.title)
        Text("הרשימה ריקה", style = t.bodyStrong, color = c.noteInk, modifier = Modifier.padding(top = 10.dp))
        if (!readOnly) Text(
            "כותבים למטה מה צריך — כל מוצר נכנס לבד למחלקה שלו. אפשר גם ״2 חלב״ או ״עגבניות 1 ק״ג״.",
            style = t.sub, color = c.noteInk2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp),
        )
    }
}

/** A department's heading; a long press arranges the departments. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Dept(k: Shop.Cat, count: Int, modifier: Modifier, onLong: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    Row(
        modifier.fillMaxWidth().padding(top = 20.dp, bottom = 2.dp)
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = onLong) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(k.emoji, style = t.bodyStrong)
        Spacer(Modifier.width(8.dp))
        Text(k.name, style = t.section, color = c.noteInk2)
        Spacer(Modifier.width(6.dp))
        Text("$count", style = t.caption, color = c.noteInk2.copy(alpha = .6f))
    }
}

@Composable
private fun CartHeader(state: EditorState, toasts: ToastState, count: Int, modifier: Modifier) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val turn by animateFloatAsState(if (state.cartOpen) 1f else 0f, Motion.glide(), label = "cartTurn")
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 26.dp, bottom = 4.dp)
            .clip(Shapes.md)
            .background(c.noteInk.copy(alpha = .06f))
            .press(scale = .98f) { haptics.tick(); state.cartOpen = !state.cartOpen }
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(Shop.cart.emoji, style = t.bodyStrong)
        Spacer(Modifier.width(8.dp))
        Text("בעגלה · $count", style = t.label, color = c.noteInk)
        Icon(Ph.CaretDown, null, Modifier.padding(start = 6.dp).size(14.dp).graphicsLayer { rotationZ = turn * 180f }, tint = c.noteInk2)
        Spacer(Modifier.weight(1f))
        if (!state.readOnly) Text(
            "ניקוי", style = t.label, color = c.noteInk2,
            modifier = Modifier.press(scale = .9f) {
                val n = state.clearCart()
                if (n > 0) {
                    haptics.medium()
                    toasts.show(if (n == 1) "מוצר אחד ירד מהרשימה" else "$n מוצרים ירדו מהרשימה", Ph.ShoppingCart, action = "ביטול", millis = 4000) { state.undo() }
                }
            }.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/** An item: tick, name, quantity, and its photo (or a camera to add one). Tap the name to edit. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemRow(
    state: EditorState, media: MediaHost, b: EdBlock, done: Boolean, modifier: Modifier,
    onToggle: () -> Unit, onEdit: () -> Unit,
) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val overlays = LocalOverlays.current
    val p by animateFloatAsState(if (done) 1f else 0f, Motion.glide(), label = "tick")
    val breathe = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val q = Shop.qty(b.extra)
    val pics = MediaExtra.pics(b.extra)
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).press(scale = .9f) {
                scope.launch { breathe.animateTo(1f, Motion.touch(), initialVelocity = -9f) }
                onToggle()
            },
            contentAlignment = Alignment.Center,
        ) {
            TickBox(p, LocalPaper.current.takeOrElse { c.surface }, Modifier.size(26.dp).graphicsLayer { scaleX = breathe.value; scaleY = breathe.value })
        }
        Row(
            Modifier
                .weight(1f)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    enabled = !state.readOnly,
                    onLongClick = { haptics.medium(); onEdit() },
                ) { haptics.light(); onEdit() }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                b.text, style = t.note.copy(textDirection = TextDirection.Content),
                color = lerp(c.noteInk, c.noteInk2, p), maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).graphicsLayer { alpha = 1f - .35f * p },
            )
            if (q.isNotEmpty()) Text(
                q, style = t.caption, color = c.noteInk, maxLines = 1,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).background(c.noteInk.copy(alpha = .08f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        when {
            pics.isNotEmpty() -> PicStack(
                pics, 42.dp, LocalPaper.current.takeOrElse { c.surface },
                Modifier.padding(start = 8.dp).graphicsLayer { alpha = 1f - .4f * p },
            ) { haptics.light(); media.viewer = b.id to 0 }
            !state.readOnly && !done -> Box(
                Modifier.size(42.dp).press(scale = .88f) { haptics.light(); photoSheet(overlays, media, b) },
                contentAlignment = Alignment.Center,
            ) { Icon(Ph.Camera, "תמונה למוצר", Modifier.size(20.dp), tint = c.noteInk2.copy(alpha = .55f)) }
        }
    }
}

/** Something in the note that's no item (a leftover picture, a link, a line of text): what it is, and a × to take it out. */
@Composable
private fun LooseRow(state: EditorState, media: MediaHost, toasts: ToastState, b: EdBlock, modifier: Modifier) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val (icon, label) = lineOf(Block(b.id, b.type, b.text, extra = b.extra))
    val pics = if (b.type == BlockType.Images) MediaExtra.pics(b.extra) else emptyList()
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pics.isNotEmpty()) PicStack(pics, 42.dp, LocalPaper.current.takeOrElse { c.surface }) { haptics.light(); media.viewer = b.id to 0 }
        else Box(
            Modifier.size(42.dp).clip(Squircle(12.dp)).background(c.noteInk.copy(alpha = .07f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon ?: Ph.TextT, null, Modifier.size(18.dp), tint = c.noteInk2) }
        Text(
            label, style = t.note.copy(textDirection = TextDirection.Content), color = c.noteInk, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        if (!state.readOnly) Box(
            Modifier.size(44.dp).press(scale = .85f) {
                haptics.medium()
                state.delete(b.id, focusNear = false)
                toasts.show("הוסר מהפתק", Ph.Trash, action = "ביטול", millis = 4000) { state.undo() }
            },
            contentAlignment = Alignment.Center,
        ) { Icon(Ph.X, "הסרה מהפתק", Modifier.size(16.dp), tint = c.noteInk2) }
    }
}

/** Camera or gallery for item [b]'s photos (added to the ones it has). */
private fun photoSheet(overlays: Overlays, media: MediaHost, b: EdBlock) {
    overlays.sheet.show("תמונה ל״${b.text.trim().take(24)}״") {
        Text(
            "התמונות נשמרות קטנות ליד המוצר. נגיעה בהן מגדילה אותן, ומחליקים ביניהן.",
            style = Noted.type.sub, color = Noted.colors.ink2, modifier = Modifier.padding(bottom = 10.dp),
        )
        SheetRow(Ph.Camera, "צילום") { overlays.sheet.close(); media.linePic(b.id, camera = true) }
        SheetRow(Ph.Images, "מהגלריה", last = true) { overlays.sheet.close(); media.linePic(b.id, camera = false) }
    }
}

/** Everything about one item: name, quantity, department, photo, removal. */
private fun itemSheet(overlays: Overlays, state: EditorState, media: MediaHost, toasts: ToastState, id: String) {
    if (state.readOnly) return
    overlays.sheet.show("מוצר") {
        val c = Noted.colors
        val t = Noted.type
        val haptics = Noted.haptics
        val scope = rememberCoroutineScope()
        val b = state.blocks.firstOrNull { it.id == id } ?: return@show
        var name by remember { mutableStateOf(b.text) }
        var qty by remember { mutableStateOf(Shop.qty(b.extra)) }
        val cat = Shop.categoryOf(b.text, b.extra)
        fun save() {
            if (name.isNotBlank()) state.renameItem(id, name)
            if (qty != Shop.qty(b.extra)) state.setQty(id, qty)
        }

        // name
        Box(
            Modifier.fillMaxWidth().height(56.dp).clip(Shapes.md).background(c.bg2).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            DoubleTapWord { taps ->
                BasicTextField(
                    value = name, onValueChange = { if (it.length <= 80) name = it.replace("\n", "") }, singleLine = true,
                    textStyle = t.field.copy(color = c.ink, textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save(); overlays.sheet.close() }),
                    modifier = taps.fillMaxWidth(),
                )
            }
        }
        // quantity
        Text("כמות", style = t.section, color = c.ink3, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
        QtyPicker(qty) { qty = it }
        // department
        Text("מחלקה", style = t.section, color = c.ink3, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Shop.cats.forEach { k ->
                val on = k.key == cat
                Row(
                    Modifier.height(40.dp).press(scale = .92f) {
                        haptics.tick()
                        if (!on) {
                            save()
                            state.setItemCat(id, k.key)
                            overlays.sheet.close()
                            toasts.show("${b.text.trim()} → ${k.name}. בפעם הבאה זה יקרה לבד", Ph.Tag)
                        }
                    }.clip(Shapes.sm).background(if (on) c.accentSoft else c.bg2).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(k.emoji, style = t.label)
                    Spacer(Modifier.width(6.dp))
                    Text(k.name, style = t.label, color = if (on) c.accent else c.ink2, maxLines = 1)
                }
            }
            // the departments themselves: arranged once for every shopping list
            Row(
                Modifier.height(40.dp).press(scale = .92f) {
                    haptics.light(); save(); overlays.sheet.close()
                    scope.launch { delay(180); deptsSheet(overlays, state, toasts) }
                }.clip(Shapes.sm).border(1.dp, c.ink3.copy(alpha = .35f), Shapes.sm).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ph.PencilSimple, null, Modifier.size(15.dp), tint = c.ink2)
                Spacer(Modifier.width(6.dp))
                Text("עריכת מחלקות", style = t.label, color = c.ink2, maxLines = 1)
            }
        }
        // photos: each one to open or take off, and a tile for more
        val pics = MediaExtra.pics(state.blocks.firstOrNull { it.id == id }?.extra.orEmpty())
        Text(if (pics.size > 1) "תמונות · ${pics.size}" else "תמונה", style = t.section, color = c.ink3, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
        if (pics.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pics.forEachIndexed { i, pic ->
                    Box(Modifier.size(72.dp)) {
                        MediaImage(
                            pic.f, Modifier.size(64.dp).align(Alignment.BottomStart)
                                .press(scale = .92f) { save(); overlays.sheet.close(); media.viewer = id to i }.clip(Squircle(16.dp)),
                            maxPx = 256,
                        )
                        Box(
                            Modifier.align(Alignment.TopEnd).size(24.dp).press(scale = .85f) {
                                haptics.light()
                                state.removePic(id, i)
                                toasts.show("התמונה הוסרה", Ph.Trash, action = "ביטול", millis = 4000) { state.undo() }
                            }.clip(androidx.compose.foundation.shape.CircleShape).background(c.inverse),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Ph.X, "הסרת התמונה", Modifier.size(11.dp), tint = c.inverseInk) }
                    }
                }
                if (pics.size < MAX_LINE_PICS) Box(
                    Modifier.padding(top = 8.dp).size(64.dp).press(scale = .9f) {
                        haptics.light(); save(); overlays.sheet.close()
                        scope.launch { delay(180); photoSheet(overlays, media, b) }
                    }.clip(Squircle(16.dp)).border(1.5.dp, c.ink3.copy(alpha = .4f), Squircle(16.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ph.Plus, "עוד תמונה", Modifier.size(20.dp), tint = c.ink2) }
            }
        } else {
            SheetRow(Ph.Camera, "צילום") { save(); overlays.sheet.close(); media.linePic(id, camera = true) }
            SheetRow(Ph.Images, "מהגלריה", last = true) { save(); overlays.sheet.close(); media.linePic(id, camera = false) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("מחיקה", Modifier.weight(1f), icon = Ph.Trash, kind = BtnKind.Quiet) {
                overlays.sheet.close()
                val text = b.text
                state.delete(id, focusNear = false)
                haptics.medium()
                toasts.show("״${text.trim()}״ ירד מהרשימה", Ph.Trash, action = "ביטול", millis = 4000) { state.undo() }
            }
            Btn("שמירה", Modifier.weight(1f), kind = BtnKind.Accent) { haptics.confirm(); save(); overlays.sheet.close() }
        }
    }
}

/** − n + with a unit; [q] like "2", "1.5 ק״ג", "" (= one). */
@Composable
private fun QtyPicker(q: String, onChange: (String) -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val units = listOf("", "ק״ג", "גרם", "ליטר", "אריזות")
    val n = q.substringBefore(' ').toDoubleOrNull() ?: 1.0
    val unit = q.substringAfter(' ', "")
    val step = when (unit) { "גרם" -> 100.0; "ק״ג", "ליטר" -> .5; else -> 1.0 }
    fun fmt(v: Double, u: String): String {
        val num = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
        return if (u.isEmpty() && v == 1.0) "" else if (u.isEmpty()) num else "$num $u"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // RTL: plus at the start (right), minus at the end (left)
        Box(
            Modifier.size(52.dp).press(scale = .9f) { haptics.tick(); onChange(fmt(n + step, unit)) }.clip(Shapes.md).background(c.bg2),
            contentAlignment = Alignment.Center,
        ) { Icon(Ph.Plus, "יותר", Modifier.size(20.dp), tint = c.ink) }
        Text(
            (if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()) + if (unit.isNotEmpty()) " $unit" else "",
            style = t.bodyStrong, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(52.dp).press(scale = .9f) { if (n - step >= step - 1e-9) { haptics.tick(); onChange(fmt(n - step, unit)) } else haptics.reject() }
                .clip(Shapes.md).background(c.bg2),
            contentAlignment = Alignment.Center,
        ) { Icon(Ph.Minus, "פחות", Modifier.size(20.dp), tint = c.ink) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        units.forEach { u ->
            val on = u == unit
            Box(
                Modifier.weight(1f).height(38.dp).press(scale = .92f) {
                    haptics.tick()
                    if (!on) onChange(when (u) { "גרם" -> "500 גרם"; "ק״ג" -> "1 ק״ג"; "ליטר" -> "1 ליטר"; "אריזות" -> fmt(maxOf(1.0, kotlin.math.round(n)), u); else -> fmt(maxOf(1.0, kotlin.math.round(n)), "") })
                }.clip(Shapes.sm).background(if (on) c.accentSoft else c.bg2),
                contentAlignment = Alignment.Center,
            ) { Text(u.ifEmpty { "יח׳" }, style = t.caption, color = if (on) c.accent else c.ink2) }
        }
    }
}

/**
 * The bar at the bottom: type what you need, Enter adds it (and keeps the keyboard up for the
 * next one). Over it, what you usually buy — filtered by what's being typed — one tap adds it.
 */
@Composable
internal fun ShopAddBar(state: EditorState, toasts: ToastState) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    var text by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val have = state.blocks.filter { it.type == BlockType.Check && !it.done }.mapTo(HashSet()) { Shop.norm(it.text) }
    val sugg = remember(text, have) { Shop.suggest(text, have) }
    val guess = remember(text) { Shop.parse(text).first.takeIf { it.isNotBlank() }?.let { Shop.cat(Shop.categoryOf(it, "")) } }
    val ready by animateFloatAsState(if (text.isNotBlank()) 1f else 0f, Motion.glide(), label = "addReady")

    fun add(s: String = text) {
        val b = state.addItem(s)
        if (b == null) { haptics.reject(); return }
        haptics.confirm()
        text = ""
        val k = Shop.cat(Shop.categoryOf(b.text, b.extra))
        toasts.show("${b.text} → ${k.emoji} ${k.name}", Ph.ShoppingCart, millis = 1600)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(
            focused && sugg.isNotEmpty(),
            enter = fadeIn(Motion.glide()) + expandVertically(Motion.glide()),
            exit = fadeOut(Motion.glide()) + shrinkVertically(Motion.glide()),
        ) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sugg.forEach { s ->
                    val k = Shop.cat(Shop.categoryOf(s, ""))
                    Row(
                        Modifier.height(40.dp).press(scale = .92f) { add(s) }
                            .clip(RoundedCornerShape(12.dp)).background(c.inverse).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(k.emoji, style = t.label)
                        Spacer(Modifier.width(6.dp))
                        Text(s, style = t.label, color = c.inverseInk, maxLines = 1)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(20.dp)).background(c.inverse).padding(start = 18.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ph.ShoppingCart, null, Modifier.size(20.dp), tint = c.inverseInk2)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text("מה צריך לקנות?", style = t.field, color = c.inverseInk2)
                DoubleTapWord { taps ->
                    BasicTextField(
                        value = text, onValueChange = { text = it.replace("\n", "").take(80) }, singleLine = true,
                        textStyle = t.field.copy(color = c.inverseInk, textDirection = TextDirection.Content),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (text.isBlank()) focusManager.clearFocus() else add() }),
                        modifier = taps.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused },
                    )
                }
            }
            // where it will go, live while typing
            if (guess != null) Text(
                guess.emoji, style = t.bodyStrong,
                modifier = Modifier.padding(horizontal = 6.dp).graphicsLayer { alpha = ready },
            )
            Box(
                Modifier.size(44.dp).graphicsLayer { alpha = .35f + .65f * ready; scaleX = .85f + .15f * ready; scaleY = .85f + .15f * ready }
                    .press(scale = .88f) { if (text.isBlank()) { haptics.light(); focus.requestFocus() } else add() }
                    .clip(Squircle(14.dp)).background(c.accent),
                contentAlignment = Alignment.Center,
            ) { Icon(Ph.Plus, "הוספה", Modifier.size(22.dp), tint = c.accentInk) }
        }
    }
}

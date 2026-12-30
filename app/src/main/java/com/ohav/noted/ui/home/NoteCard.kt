package com.ohav.noted.ui.home

import com.ohav.noted.ui.lock.veil
import androidx.compose.animation.animateColorAsState
import com.ohav.noted.ui.media.CardMedia
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import com.ohav.noted.data.Ticked
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlin.math.abs
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.composed
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ohav.noted.data.Block
import com.ohav.noted.data.ReminderEntity
import com.ohav.noted.ui.reminders.LocalReminders
import com.ohav.noted.ui.reminders.LocalPlaceChips
import com.ohav.noted.ui.reminders.PlaceChip
import com.ohav.noted.ui.reminders.chip
import com.ohav.noted.ui.editor.Rich
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.NoteEntity
import com.ohav.noted.data.Search
import com.ohav.noted.data.shareInfo
import com.ohav.noted.design.Motion
import com.ohav.noted.design.NoteColor
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Ph
import com.ohav.noted.design.press
import com.ohav.noted.design.Shadows
import com.ohav.noted.design.Shapes
import com.ohav.noted.design.softShadow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.hypot
import kotlin.math.min

/** Long-press-then-drag hooks (reordering a lifted card). */
class LiftGestures(val onStart: (Offset) -> Unit, val onDrag: (Offset) -> Unit, val onEnd: () -> Unit)

/**
 * Pulling the open card up into the editor, under the finger: [start] hands the card to the
 * editor (false = not now), [move] sets the progress 0..1, [end] lets go (open?, velocity in p/s).
 */
class CardPull(
    val start: () -> Boolean,
    val move: (Float) -> Unit,
    val end: (Boolean, Float) -> Unit,
)

private val TEXTY = setOf(BlockType.P, BlockType.H1, BlockType.H2, BlockType.H3, BlockType.Quote, BlockType.Bullet, BlockType.Num, BlockType.Check)

fun snippetOf(blocks: List<Block>): String =
    blocks.firstOrNull { it.type in TEXTY && it.text.isNotBlank() && !(it.type == BlockType.Check && it.done) }?.text.orEmpty()

fun progressOf(blocks: List<Block>): Pair<Int, Int>? {
    val c = blocks.filter { it.type == BlockType.Check }
    return if (c.isEmpty()) null else c.count { it.done } to c.size
}

private val DAYS = listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳")

/** Relative, local-time reminder label — same wording as the prototype. */
fun fmtRel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(millis).atZone(zone)
    val hm = "%02d:%02d".format(d.hour, d.minute)
    val dd = ChronoUnit.DAYS.between(LocalDate.now(zone), d.toLocalDate())
    val day = DAYS[d.dayOfWeek.value % 7]
    return when {
        dd == 0L -> "היום $hm"
        dd == 1L -> "מחר $hm"
        dd in 2..6 -> "יום $day $hm"
        else -> "$day ${d.dayOfMonth}/${d.monthValue} $hm"
    }
}

/**
 * One note in the stack. The surface fills whatever height the stack gives it; the content is
 * laid out at its natural height (reported through [onFullHeight]) and clipped by the surface,
 * so a collapsed card shows its head and the expanded card grows to fit everything.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(
    n: NoteEntity,
    blocks: List<Block>,
    expanded: Boolean,
    onFullHeight: (Int) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleCheck: (String) -> Unit,
    onDeleteLine: (String) -> Unit = {},
    onClearDone: () -> Unit = {},
    onOpenEditor: () -> Unit,
    selecting: Boolean = false,
    selected: Boolean = false,
    lift: LiftGestures? = null,
    clipped: Boolean = false,
    pull: CardPull? = null,
    /** The stack's view: a pin made in a category shows only there ([NoteEntity.pinnedIn]). */
    pinView: String? = null,
    /** While searching: what matched in this note — lit up, and its line shown in place of the snippet. */
    hit: Search.Hit? = null,
) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val note by animateColorAsState(c.note(NoteColor.of(n.color)), Motion.glide(), label = "note")
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .975f else 1f, Motion.touch(), label = "press")
    // Animated values are read in layout/draw only; composition sees just the derived on/off
    // switches, so a card never recomposes per frame while it opens, closes or gets selected.
    val open = animateFloatAsState(if (expanded) 1f else 0f, Motion.glide(), label = "open")
    val showSummary by remember { derivedStateOf { open.value < .99f } }
    val showFull by remember { derivedStateOf { open.value > .01f } }
    val progress = remember(blocks) { progressOf(blocks) }
    // a shopping list shows what its own screen shows as the list: no leftover pictures or lines
    val rows = remember(blocks) { com.ohav.noted.data.Shop.onCard(blocks) }
    val liftNow by androidx.compose.runtime.rememberUpdatedState(lift)
    val sel by animateFloatAsState(if (selecting) 1f else 0f, Motion.touch(), label = "selecting")
    val selFade = animateFloatAsState(if (selecting) 1f else 0f, Motion.glide(), label = "selFade")
    val selShown by remember { derivedStateOf { selFade.value > .005f } }
    val picked by animateFloatAsState(if (selected) 1f else 0f, Motion.touch(), label = "selected")
    val pv = com.ohav.noted.ui.lock.LocalPrivacy.current
    val locked = pv.locked(n.id)
    val blurTitle = pv.blurTitle(n.id)
    val blurBody = pv.blurBody(n.id)

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { val k = s * (1f - .04f * picked); scaleX = k; scaleY = k }
            .then(
                if (lift == null) Modifier else Modifier.pointerInput(n.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { liftNow?.onStart?.invoke(it) },
                        onDragEnd = { liftNow?.onEnd?.invoke() },
                        onDragCancel = { liftNow?.onEnd?.invoke() },
                    ) { ch, d -> ch.consume(); liftNow?.onDrag?.invoke(d) }
                },
            )
            .softShadow(Shadows.card(c.isDark), 30.dp, note)
            .clip(Shapes.card)
            .background(note)
            .combinedClickable(
                interactionSource = source, indication = null,
                onClick = { haptics.light(); onClick() },
                onLongClick = { haptics.medium(); onLongClick() },
            ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .onSizeChanged { onFullHeight(it.height) }
                .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    AnnotatedString(n.title.ifBlank { "ללא כותרת" }).lit(hit?.q, c.noteInk), style = t.cardTitle, color = c.noteInk,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    // blurred title: clears as the card unfolds (a locked card never does)
                    modifier = Modifier.weight(1f).then(
                        if (blurTitle) Modifier.veil(note, 12.dp) { if (locked) 1f else 1f - open.value } else Modifier,
                    ),
                )
                if (locked) Icon(Ph.LockFill, "נעול", Modifier.padding(top = 6.dp).size(16.dp).graphicsLayer { alpha = 1f - sel }, tint = c.noteInk2)
                if (n.pinnedIn(pinView)) {
                    Icon(Ph.PushPinFill, "נעוץ", Modifier.padding(top = 6.dp).size(16.dp).graphicsLayer { alpha = 1f - sel }, tint = c.noteInk2)
                }
                if (progress != null && !locked) ProgressRing(progress.first, progress.second, Modifier.offset(y = (-4).dp).graphicsLayer { alpha = 1f - sel })
            }
            // open (the preview): a hairline parts the title from the body. Above it a drag scrolls the
            // stack as ever; below it an upward drag pulls the note open (taps still tick and open)
            val lineInk = c.noteInk
            Box(
                Modifier
                    .drawBehind {
                        val a = open.value
                        if (a > .01f && !locked) {
                            val y = (6.dp.toPx() + Divide.toPx()) / 2f
                            drawLine(lineInk.copy(alpha = .13f * a), Offset(0f, y), Offset(size.width, y), strokeWidth = .75.dp.toPx())
                        }
                    }
                    .padding(top = if (expanded && !locked) 6.dp + Divide else 6.dp)
                    .then(if (expanded && !locked) Modifier.pullUp(pull, onOpenEditor) else Modifier)
                    .then(
                        if (blurBody && !locked) Modifier.veil(note, 9.dp) { 1f - open.value } else Modifier,
                    ),
            ) {
                if (locked) LockedLine()
                else if (showSummary) Summary(n, rows, hit, Modifier.graphicsLayer { alpha = 1f - open.value })
                if (!locked && (expanded || showFull)) {
                    FullContent(n, rows, hit?.q, onToggleCheck, onDeleteLine, onClearDone, onOpenEditor, pull, Modifier.graphicsLayer { alpha = open.value })
                }
            }
        }
        // a long note is cut at the viewport: fade the cut and keep the way into the editor in reach
        val cut = animateFloatAsState(if (clipped && expanded) 1f else 0f, Motion.glide(), label = "cut")
        val cutShown by remember { derivedStateOf { cut.value > .01f } }
        if (cutShown) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .graphicsLayer { alpha = cut.value }
                    .background(Brush.verticalGradient(0f to note.copy(alpha = 0f), .45f to note, 1f to note))
                    .padding(start = 24.dp, end = 24.dp, top = 44.dp, bottom = 16.dp),
            ) { ExpandHint(onOpenEditor, pull, more = true) }
        }
        if (selecting || selShown) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 20.dp, end = 20.dp)
                    .size(28.dp)
                    .graphicsLayer { val k = (.4f + .6f * sel).coerceAtLeast(0f); scaleX = k; scaleY = k; alpha = selFade.value.coerceIn(0f, 1f) }
                    .clip(CircleShape)
                    .drawBehind {
                        drawCircle(c.noteInk.copy(alpha = picked.coerceIn(0f, 1f)))
                        drawCircle(c.noteInk, size.minDimension / 2 - 1.25.dp.toPx(), style = Stroke(2.5.dp.toPx()))
                    },
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(Ph.Check, null, Modifier.size(15.dp), tint = note) }
        }
    }
}

/** Extra room above the body of an open card, where the hairline under the title runs. */
private val Divide = 14.dp

/** A locked note on the stack: nothing of its content, only how to get in. */
@Composable
private fun LockedLine() {
    val c = Noted.colors
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { i ->
                Box(Modifier.size(width = (54 - i * 12).dp, height = 9.dp).clip(RoundedCornerShape(5.dp)).background(c.noteInk.copy(alpha = .13f)))
            }
        }
        Text("נעול · נגיעה לפתיחה", style = Noted.type.meta, color = c.noteInk2, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun Summary(n: NoteEntity, blocks: List<Block>, hit: Search.Hit?, modifier: Modifier) {
    val c = Noted.colors
    val t = Noted.type
    Column(modifier.fillMaxWidth()) {
        val line = hit?.line
        if (hit == null || line == null) Text(snippetOf(blocks).ifBlank { " " }, style = t.snippet, color = c.noteInk2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            when (line.type) {
                BlockType.Voice -> Icon(Ph.Waveform, "מתוך הקלטה", Modifier.size(17.dp), tint = c.noteInk2)
                BlockType.Link -> Icon(Ph.Link, "מתוך קישור", Modifier.size(17.dp), tint = c.noteInk2)
                BlockType.Place -> Icon(Ph.MapPin, "מתוך מקום", Modifier.size(17.dp), tint = c.noteInk2)
                BlockType.Pdf -> Icon(Ph.FilePdf, "מתוך PDF", Modifier.size(17.dp), tint = c.noteInk2)
                BlockType.Images -> Icon(Ph.Image, "מתוך תמונה", Modifier.size(17.dp), tint = c.noteInk2)
                else -> Unit
            }
            Text(AnnotatedString(Search.excerpt(line.text, hit.q)).lit(hit.q, c.noteInk), style = t.snippet, color = c.noteInk2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier.padding(top = 8.dp).heightIn(min = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (n.archived) MetaItem(Ph.Archive, "בארכיון")
            LocalReminders.current[n.id]?.let { MetaItem(if (it.repeat.repeats) Ph.Repeat else Ph.Bell, it.chip()) }
            LocalPlaceChips.current[n.id]?.let { MetaItem(if (it.leave) Ph.SignOut else Ph.MapPin, it.text) }
        }
    }
}

@Composable
private fun MetaItem(icon: ImageVector, text: String?) {
    val c = Noted.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(icon, null, Modifier.size(16.dp), tint = c.noteInk2)
        if (text != null) Text(text, style = Noted.type.meta, color = c.noteInk2)
    }
}

@Composable
private fun FullContent(n: NoteEntity, blocks: List<Block>, q: String?, onToggleCheck: (String) -> Unit, onDeleteLine: (String) -> Unit, onClearDone: () -> Unit, onOpenEditor: () -> Unit, pull: CardPull?, modifier: Modifier) {
    val c = Noted.colors
    val t = Noted.type
    // rich text is built once per block content, not on every pass
    val rich = remember(blocks, c.isDark, q) { blocks.associate { it.id to Rich.annotate(it.text, it.spans, c.isDark, links = true).lit(q, c.noteInk) } }
    val reminders = LocalReminders.current
    val placeChips = LocalPlaceChips.current
    // a ticked row sinks to the bottom of its list (rows glide to their new places), stays struck
    // through for a moment, then folds away; the editor still has it
    Ticked.version.collectAsState().value
    val ticked = blocks.count { it.type == BlockType.Check && it.done }
    val scope = rememberCoroutineScope()
    val tops = remember { HashMap<String, Float>() }
    val glides = remember { HashMap<String, Animatable<Float, AnimationVector1D>>() }
    // numbers worked out up front: a row's content may recompose on its own
    val nums = remember(blocks) {
        var k = 0
        blocks.associate { b -> b.id to (if (b.type == BlockType.Num) ++k else { k = 0; 0 }) }
    }
    Column(modifier.fillMaxWidth()) {
        blocks.forEach { b ->
            val ann = rich[b.id] ?: androidx.compose.ui.text.AnnotatedString(b.text)
            val glide = glides.getOrPut(b.id) { Animatable(0f) }
            AnimatedVisibility(
                Ticked.shows(b),
                Modifier
                    .onPlaced { lc ->
                        val y = lc.positionInParent().y
                        val was = tops.put(b.id, y)
                        if (was != null && was != y) scope.launch { glide.snapTo(glide.value + was - y); glide.animateTo(0f, Motion.glide()) }
                    }
                    .graphicsLayer { translationY = glide.value },
                enter = fadeIn(Motion.glide()) + expandVertically(Motion.glide()),
                exit = fadeOut(Motion.glide()) + shrinkVertically(Motion.glide()),
            ) { Column {
            when (b.type) {
                BlockType.P -> if (b.text.isNotBlank()) Text(ann, style = t.note, color = c.noteInk, modifier = Modifier.padding(bottom = 12.dp))
                BlockType.H1, BlockType.H2, BlockType.H3 ->
                    Text(ann, style = t.note.copy(fontWeight = FontWeight.ExtraBold, fontSize = 16.sp), color = c.noteInk, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                BlockType.Quote -> Row(Modifier.padding(top = 8.dp, bottom = 12.dp).height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(c.noteInk, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(12.dp))
                    Text(ann, style = t.note.copy(fontStyle = FontStyle.Italic), color = c.noteInk)
                }
                BlockType.Bullet -> ListRow(null, ann, b.indent)
                BlockType.Num -> ListRow("${nums[b.id]}.", ann, b.indent)
                BlockType.Check -> CheckRow(
                    b.text, b.done, c.note(NoteColor.of(n.color)),
                    lit = if (q == null) null else AnnotatedString(b.text).lit(q, c.noteInk),
                    remind = reminders[ReminderEntity.idFor(n.id, b.id)]?.let { fmtRel(it.occAt) },
                    place = placeChips[ReminderEntity.idFor(n.id, b.id)],
                    pics = if (b.extra.isEmpty()) emptyList() else com.ohav.noted.data.MediaExtra.pics(b.extra),
                    qty = com.ohav.noted.data.Shop.qty(b.extra),
                    onLongPress = { onDeleteLine(b.id) },
                    onDelete = { onDeleteLine(b.id) },
                ) { onToggleCheck(b.id) }
                BlockType.Divider -> Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.5.dp).background(c.noteInk.copy(alpha = .14f)))
                else -> CardMedia(b, Modifier.padding(top = 4.dp, bottom = 12.dp))
            }
            } }
        }
        AnimatedVisibility(ticked > 0, enter = fadeIn(Motion.glide()) + expandVertically(Motion.glide()), exit = fadeOut(Motion.glide()) + shrinkVertically(Motion.glide())) {
            // the count stays put while it folds away with its last row
            val last = remember { intArrayOf(1) }
            if (ticked > 0) last[0] = ticked
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpenEditor() }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Ph.Checks, null, Modifier.size(16.dp), tint = c.noteInk2)
                    Text(if (last[0] == 1) "פריט אחד בוצע" else "${last[0]} פריטים בוצעו", style = Noted.type.meta, color = c.noteInk2)
                }
                if (!n.shareInfo.readOnly) ClearDone(onClear = onClearDone)
            }
        }
        val paper = c.note(NoteColor.of(n.color))
        LocalReminders.current[n.id]?.let { r -> CardChip(if (r.repeat.repeats) Ph.Repeat else Ph.BellRinging, r.chip(), paper) }
        placeChips[n.id]?.let { pc -> CardChip(if (pc.leave) Ph.SignOut else Ph.MapPin, pc.text + if (pc.always) " · בכל פעם" else "", paper) }
        ExpandHint(onOpenEditor, pull)
    }
}

/** "Clear" for a list's done rows: quiet ink on a soft patch of the note, with a full-size touch area. */
@Composable
fun ClearDone(patch: Boolean = true, onClear: () -> Unit) {
    val c = Noted.colors
    Row(
        Modifier
            .press(scale = .92f, haptic = false) { onClear() }
            .semantics { contentDescription = "ניקוי השורות שבוצעו" }
            .padding(vertical = 5.dp)
            .clip(com.ohav.noted.design.Squircle(10.dp))
            .background(c.noteInk.copy(alpha = if (patch) .08f else 0f))
            .padding(start = 9.dp, end = 11.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Ph.Broom, null, Modifier.size(15.dp), tint = c.noteInk)
        Text("ניקוי", style = Noted.type.meta, color = c.noteInk)
    }
}

/** The searched words on a soft patch of the note's ink. */
private fun AnnotatedString.lit(q: String?, ink: Color): AnnotatedString {
    val at = if (q.isNullOrEmpty()) emptyList() else Search.ranges(text, q)
    if (at.isEmpty()) return this
    val base = this
    return buildAnnotatedString {
        append(base)
        at.forEach { (a, b) -> addStyle(SpanStyle(color = ink, background = ink.copy(alpha = .18f)), a, b) }
    }
}

/** The dark reminder tag at the foot of an open card. */
@Composable
private fun CardChip(icon: ImageVector, text: String, paper: Color) {
    val c = Noted.colors
    Row(
        Modifier
            .padding(top = 8.dp)
            .clip(AbsoluteRoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp))
            .background(c.noteInk)
            .padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = paper)
        Text(text, style = Noted.type.label, color = paper)
    }
}

@Composable
private fun ListRow(marker: String?, text: androidx.compose.ui.text.AnnotatedString, indent: Int = 0) {
    val c = Noted.colors
    val t = Noted.type
    Row(Modifier.padding(start = (indent * 18).dp, top = 3.dp, bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (marker == null) Box(Modifier.padding(top = 10.dp).size(6.dp).clip(CircleShape).background(c.noteInk))
        else Text(marker, style = t.note.copy(fontWeight = FontWeight.Bold), color = c.noteInk)
        Text(text, style = t.note, color = c.noteInk)
    }
}

/**
 * Grab handle under the open card: tap → editor; pull up → the editor grows out of the card
 * under the finger and settles open or back depending on how far and how fast it was thrown.
 *
 * The pull zone is the whole strip from just above the bar down to the card's edge, full width:
 * any upward drag that starts there is a pull, never a scroll. Above it the card scrolls as usual.
 */
@Composable
private fun ExpandHint(onOpenEditor: () -> Unit, pull: CardPull?, more: Boolean = false) {
    val c = Noted.colors
    val openNow by androidx.compose.runtime.rememberUpdatedState(onOpenEditor)
    var held by remember { mutableStateOf(false) }
    val grip by animateFloatAsState(if (held) 1f else 0f, Motion.touch(), label = "grip")
    val gripInk by animateFloatAsState(if (held) 1f else 0f, Motion.glide(), label = "gripInk")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            // the bar sits 12dp lower than its slot; the zone runs on through the card's bottom padding
            // (24dp) to its edge without making the card taller — the overhang is the card's to clip
            .layout { m, k ->
                val p = m.measure(k)
                val over = 12.dp.roundToPx()
                layout(p.width, p.height - over) { p.place(0, over) }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { openNow() }
            .pullUp(pull, onOpenEditor) { held = it }
            .padding(top = 12.dp, bottom = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .size(38.dp, 5.dp)
                // under the finger the bar widens and darkens: this strip is the pull
                .graphicsLayer { scaleX = 1f + .4f * grip }
                .drawBehind { drawRoundRect(c.noteInk.copy(alpha = .25f + .25f * gripInk.coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height / 2)) },
        )
        Text(if (more) "יש עוד — משיכה למעלה לפתק המלא" else "משיכה למעלה לעריכה", style = Noted.type.caption, color = c.noteInk2)
    }
}

/**
 * Pull up into the editor. Claimed in the Initial pass once the finger heads up past the slop,
 * so the stack's scroll, the category swipe and the card's tap never see the gesture.
 *
 * - Up is anything within ~70° of straight up (a thumb sweeps in an arc, rarely straight);
 *   only a plainly sideways drag (the category swipe) or a downward one goes to the stack.
 * - Opens if the throw would carry it past a quarter of the way: distance plus where the
 *   velocity is heading, so a short flick counts as much as a long slow drag.
 * - A tick when the release would open, and again if it drops back under.
 * - [onHold]: the finger is down in the zone (true) / gone (false).
 */
private fun Modifier.pullUp(pull: CardPull?, onOpen: () -> Unit, onHold: (Boolean) -> Unit = {}): Modifier = composed {
    val haptics = Noted.haptics
    val pullNow by androidx.compose.runtime.rememberUpdatedState(pull)
    val openNow by androidx.compose.runtime.rememberUpdatedState(onOpen)
    val holdNow by androidx.compose.runtime.rememberUpdatedState(onHold)
    pointerInput(Unit) {
        val dist = 440.dp.toPx()
        val slop = viewConfiguration.touchSlop
        val flick = 900.dp.toPx() // px/s that alone opens it
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var dx = 0f
            var dy = 0f
            var dragging = false
            var held: CardPull? = null
            var lifted = false
            var armed = false
            fun fraction() = ((-dy - slop) / dist).coerceIn(0f, 1f)
            fun opens(v: Float) = v < -flick || (fraction() + (-v / dist) * .18f > .25f && v < 400.dp.toPx())
            holdNow(true)
            try {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { lifted = true; if (dragging) ch.consume(); break }
                    if (ch.isConsumed && !dragging) return@awaitEachGesture
                    val d = ch.position - ch.previousPosition
                    dx += d.x; dy += d.y
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    if (!dragging) {
                        // held still long enough to lift the card: that drag is the reorder's
                        if (ch.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                        val up = -dy
                        // down, or plainly sideways: the stack's
                        if (dy > slop || abs(dx) > slop * 1.5f && abs(dx) > up * 2.75f) return@awaitEachGesture
                        if (up <= slop || up < abs(dx) * .36f) continue
                        dragging = true
                        // start from here: no jump by the slop already travelled
                        dy = -slop
                    }
                    ch.consume()
                    val p = pullNow
                    if (held == null && p != null && p.start()) held = p
                    held?.move(fraction())
                    val now = opens(tracker.calculateVelocity().y)
                    if (now != armed) { armed = now; haptics.tick() }
                }
            } finally {
                holdNow(false)
                val h = held
                if (dragging) {
                    val v = tracker.calculateVelocity().y
                    val open = lifted && opens(v)
                    if (h != null) h.end(open, -v / dist)
                    else if (open) openNow()
                }
            }
        }
    }
}

/**
 * The slot at the end of a checklist line: empty while the line is open (copying lives in the line's ⠿
 * menu), a "×" once ticked — one tap removes the line (undo in the toast).
 */
@Composable
fun DoneDelete(shown: Boolean, modifier: Modifier = Modifier, onDelete: () -> Unit) {
    val c = Noted.colors
    val haptics = Noted.haptics
    AnimatedVisibility(
        shown, modifier,
        enter = fadeIn(Motion.glide()) + expandHorizontally(Motion.glide(), expandFrom = Alignment.Start) + scaleIn(Motion.glide(), initialScale = .6f),
        exit = fadeOut(Motion.glide()) + shrinkHorizontally(Motion.glide(), shrinkTowards = Alignment.Start) + scaleOut(Motion.glide(), targetScale = .6f),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .press(scale = .8f, haptic = false) { haptics.medium(); onDelete() }
                .semantics { contentDescription = "מחיקת השורה" },
            contentAlignment = Alignment.Center,
        ) {
            // a soft disc, dark enough to read on any paper
            Box(Modifier.size(24.dp).clip(CircleShape).background(c.noteInk.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                Icon(Ph.X, null, Modifier.size(12.dp), tint = c.noteInk)
            }
        }
    }
}

/** Checklist row: squircle box fills and draws its tick, text greys out under a growing strike. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun CheckRow(text: String, done: Boolean, tick: Color, lit: AnnotatedString? = null, remind: String? = null, place: PlaceChip? = null, pics: List<com.ohav.noted.data.Pic> = emptyList(), qty: String = "", onLongPress: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, onToggle: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val p by animateFloatAsState(if (done) 1f else 0f, Motion.glide(), label = "check")
    val breathe = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val noteInk = c.noteInk
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onLongClick = onLongPress?.let { f -> { haptics.medium(); f() } },
            ) {
                if (done) haptics.light() else haptics.confirm()
                scope.launch { breathe.animateTo(1f, Motion.touch(), initialVelocity = -9f) }
                onToggle()
            }
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TickBox(p, tick, Modifier.padding(top = 1.dp).size(26.dp).graphicsLayer { scaleX = breathe.value; scaleY = breathe.value })
        Text(
            lit ?: AnnotatedString(text), style = t.note, color = lerp(c.noteInk, c.noteInk2, p),
            onTextLayout = { layout = it },
            modifier = Modifier.weight(1f).drawWithContent {
                drawContent()
                val l = layout ?: return@drawWithContent
                if (p <= 0f) return@drawWithContent
                val rtl = layoutDirection == LayoutDirection.Rtl
                for (i in 0 until l.lineCount) {
                    val y = l.getLineTop(i) + (l.getLineBottom(i) - l.getLineTop(i)) * .52f
                    val left = l.getLineLeft(i)
                    val right = l.getLineRight(i)
                    val w = (right - left) * p
                    val (x0, x1) = if (rtl) right to right - w else left to left + w
                    drawLine(noteInk.copy(alpha = .55f), Offset(x0, y), Offset(x1, y), 2.dp.toPx(), StrokeCap.Round)
                }
            },
        )
        if (remind != null || place != null) {
            Row(
                Modifier.padding(top = 3.dp).graphicsLayer { alpha = 1f - .5f * p },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (remind != null) {
                    Icon(Ph.Bell, null, Modifier.size(14.dp), tint = c.noteInk2)
                    Text(remind, style = t.meta, color = c.noteInk2, maxLines = 1)
                }
                if (place != null) {
                    if (remind != null) Spacer(Modifier.width(6.dp))
                    Icon(if (place.leave) Ph.SignOut else Ph.MapPin, null, Modifier.size(14.dp), tint = c.noteInk2)
                    Text(place.text, style = t.meta, color = c.noteInk2, maxLines = 1)
                }
            }
        }
        if (qty.isNotEmpty()) Text("×$qty", style = t.meta, color = c.noteInk2, maxLines = 1, modifier = Modifier.padding(start = 6.dp, top = 3.dp))
        if (pics.isNotEmpty()) com.ohav.noted.ui.media.LineThumb(pics, tick, Modifier.padding(start = 6.dp).graphicsLayer { alpha = 1f - .4f * p })
        // always in the row (zero-wide when hidden) so the row's spacing never jumps as the × slides in
        if (onDelete != null) Box { DoneDelete(done, onDelete = onDelete) }
    }
}

@Composable
fun ProgressRing(done: Int, total: Int, modifier: Modifier = Modifier) {
    val c = Noted.colors
    val frac by animateFloatAsState(if (total == 0) 0f else done / total.toFloat(), Motion.touch(), label = "ring")
    val pop = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    val full = done == total
    LaunchedEffect(full) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        if (full) pop.animateTo(1f, Motion.touch(), initialVelocity = 7f)
    }
    val ink = c.noteInk
    Box(
        modifier
            .size(46.dp)
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .drawBehind {
                val sw = 4.5.dp.toPx()
                val r = size.width * 18f / 46f
                drawCircle(ink.copy(alpha = .12f), r, style = Stroke(sw))
                drawArc(
                    ink, startAngle = -90f, sweepAngle = -360f * frac, useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r),
                    style = Stroke(sw, cap = StrokeCap.Round),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$done/$total", color = ink,
            style = Noted.type.caption.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
        )
    }
}

/** The checklist box: fills with ink at [p] = 1 and draws its tick in [tick] (the card colour). */
@Composable
fun TickBox(p: Float, tick: Color, modifier: Modifier) {
    val noteInk = Noted.colors.noteInk
    Box(
        modifier.drawBehind {
            val r = CornerRadius(9.dp.toPx())
            val bw = 2.2.dp.toPx()
            drawRoundRect(noteInk.copy(alpha = p), cornerRadius = r)
            drawRoundRect(
                lerp(noteInk.copy(alpha = .45f), noteInk, p),
                topLeft = Offset(bw / 2, bw / 2), size = Size(size.width - bw, size.height - bw),
                cornerRadius = CornerRadius(r.x - bw / 2), style = Stroke(bw),
            )
            // tick "M3.5 8.5l3 3 6-7" on a 16-unit box, centred, drawn in the card colour
            if (p > 0f) {
                val u = 1.dp.toPx()
                val o = (size.width - 16 * u) / 2
                val a = Offset(o + 3.5f * u, o + 8.5f * u)
                val b = Offset(o + 6.5f * u, o + 11.5f * u)
                val e = Offset(o + 12.5f * u, o + 4.5f * u)
                val l1 = hypot(3f, 3f)
                val l2 = hypot(6f, 7f)
                val drawn = (l1 + l2) * p
                val sw = 3 * u
                if (drawn <= l1) drawLine(tick, a, a + (b - a) * (drawn / l1), sw, StrokeCap.Round)
                else {
                    drawLine(tick, a, b, sw, StrokeCap.Round)
                    drawLine(tick, b, b + (e - b) * min(1f, (drawn - l1) / l2), sw, StrokeCap.Round)
                }
            }
        },
    )
}

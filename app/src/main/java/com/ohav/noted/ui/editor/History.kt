package com.ohav.noted.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ohav.noted.NotedApp
import com.ohav.noted.data.Block
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.Blocks
import com.ohav.noted.data.MediaExtra
import com.ohav.noted.data.NoteVersionEntity
import com.ohav.noted.data.VersionRules
import com.ohav.noted.data.Why
import com.ohav.noted.design.Btn
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Overlays
import com.ohav.noted.design.Ph
import com.ohav.noted.design.Shapes
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.press
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A row of an earlier version against the note now. */
private enum class Diff { SAME, CHANGED, GONE }

private fun Block.blankish() = text.isBlank() && type !in setOf(BlockType.Images, BlockType.Voice, BlockType.Draw, BlockType.Link, BlockType.Place, BlockType.Pdf)

private fun diff(v: Block, now: Map<String, Block>): Diff {
    val h = now[v.id] ?: return if (v.blankish()) Diff.SAME else Diff.GONE
    return if (h.text.trim() == v.text.trim() && h.extra == v.extra && h.type == v.type) Diff.SAME else Diff.CHANGED
}

private val DAY_NAMES = listOf("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת")
private val MONTHS = listOf("בינואר", "בפברואר", "במרץ", "באפריל", "במאי", "ביוני", "ביולי", "באוגוסט", "בספטמבר", "באוקטובר", "בנובמבר", "בדצמבר")

/** "היום · 14:20", "אתמול · 09:05", "יום שלישי · 12:40", "3 בדצמבר · 18:10" (local time). */
private fun whenLabel(at: Long): String {
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(at).atZone(zone)
    val hm = "%02d:%02d".format(d.hour, d.minute)
    val ago = ChronoUnit.DAYS.between(d.toLocalDate(), LocalDate.now(zone))
    val day = when {
        ago == 0L -> "היום"
        ago == 1L -> "אתמול"
        ago in 2..6 -> "יום " + DAY_NAMES[d.dayOfWeek.value % 7]
        else -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
    }
    return "$day · $hm"
}

private fun whyLabel(why: String) = when (why) {
    Why.DELETE -> "לפני מחיקה"
    Why.SYNC -> "לפני שינוי ממכשיר אחר"
    Why.RESTORE -> "לפני שחזור"
    else -> "לפני עריכה"
}

/**
 * ⋮ → "גרסאות קודמות": what the note held before each round of editing, big deletion and outside
 * change (60 days). A version unfolds into its rows against the note now — gone and changed rows
 * stand out, each a tap away from coming back; or the whole version comes back. Every restore is
 * one undo step, and the note as it was is kept as a version first.
 */
internal fun openHistory(app: NotedApp, overlays: Overlays, toasts: ToastState, scope: CoroutineScope, state: EditorState) {
    val sheet = overlays.sheet
    val noteId = state.noteId
    // versions this note got on my other devices
    scope.launch { app.sync.fetchVersions(noteId) }
    var open by mutableStateOf<String?>(null)
    var shown: List<NoteVersionEntity> = emptyList()

    fun restoreAll(v: NoteVersionEntity) {
        val (t, b) = state.content()
        app.scope.launch { app.notes.versions.keepNow(noteId, t, b, Why.RESTORE) }
        state.restoreVersion(v.title, Blocks.parse(v.blocks))
        sheet.close()
        toasts.show("הפתק חזר לגרסה של ${whenLabel(v.at)}", Ph.ClockCounterClockwise, action = "ביטול", millis = 5000) { state.undo() }
    }

    sheet.show(
        "גרסאות קודמות",
        footer = {
            val v = open?.let { id -> shown.firstOrNull { it.id == id } }
            AnimatedVisibility(
                v != null && !state.readOnly,
                enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
                exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
            ) {
                val last = remember { mutableStateOf(v) }
                if (v != null) last.value = v
                Btn(
                    "החזרת כל הגרסה הזו", Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    icon = Ph.ClockCounterClockwise,
                ) { last.value?.let { restoreAll(it) } }
            }
        },
    ) {
        val c = Noted.colors
        val t = Noted.type
        val list by app.notes.versions.observe(noteId).collectAsState(initial = null)
        val vs = remember(list) { list?.let { VersionRules.tidy(it) } } ?: return@show
        shown = vs
        if (vs.isEmpty()) {
            HistoryEmpty()
            return@show
        }
        Text(
            if (state.readOnly) "רק לצפייה — הפתק משותף איתך לקריאה" else "נגיעה בגרסה פותחת אותה מול הפתק עכשיו",
            style = t.caption, color = c.ink3, modifier = Modifier.padding(bottom = 10.dp),
        )
        val (nowTitle, nowBlocks) = state.content()
        val byId = nowBlocks.associateBy { it.id }
        vs.forEachIndexed { i, v -> key(v.id) {
            val blocks = remember(v.id) { Blocks.parse(v.blocks) }
            VersionRow(
                v, blocks, byId, titleChanged = v.title.trim() != nowTitle.trim() && v.title.isNotBlank(),
                open = open == v.id, last = i == vs.lastIndex, readOnly = state.readOnly,
                onToggle = { open = if (open == v.id) null else v.id },
                onRow = { b ->
                    state.restoreRow(b, blocks)
                    toasts.show(if (byId.containsKey(b.id)) "השורה חזרה לנוסח הקודם" else "השורה חזרה לפתק", Ph.ArrowUUpLeft, action = "ביטול") { state.undo() }
                },
            )
        } }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HistoryEmpty() {
    val c = Noted.colors
    val t = Noted.type
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(74.dp).clip(Squircle(24.dp)).background(c.bg), contentAlignment = Alignment.Center) {
            Icon(Ph.ClockCounterClockwise, null, Modifier.size(34.dp), tint = c.accent)
        }
        Spacer(Modifier.height(14.dp))
        Text("עוד אין גרסאות קודמות", style = t.emptyTitle, color = c.ink)
        Spacer(Modifier.height(6.dp))
        Text(
            "noted שומר את הפתק לפני כל סבב עריכה, לפני מחיקה גדולה ולפני שינוי ממכשיר אחר — ל־60 יום.",
            style = t.body, color = c.ink2, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun VersionRow(
    v: NoteVersionEntity, blocks: List<Block>, now: Map<String, Block>, titleChanged: Boolean,
    open: Boolean, last: Boolean, readOnly: Boolean, onToggle: () -> Unit, onRow: (Block) -> Unit,
) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val diffs = remember(blocks, now) { blocks.map { it to diff(it, now) } }
    val gone = diffs.count { it.second == Diff.GONE }
    val changed = diffs.count { it.second == Diff.CHANGED }
    val summary = buildList {
        add(whyLabel(v.why))
        if (gone > 0) add(if (gone == 1) "שורה שנמחקה מאז" else "$gone שורות שנמחקו מאז")
        if (changed > 0) add(if (changed == 1) "שורה ששונתה" else "$changed שורות ששונו")
        if (gone == 0 && changed == 0) add(if (titleChanged) "כותרת אחרת" else "זהה לפתק עכשיו")
    }.joinToString(" · ")
    val dot by animateColorAsState(if (open) c.accent else c.ink3.copy(alpha = .55f), Motion.glide(), label = "verDot")
    // the timeline: a dot per version on a hairline rail (drawn at the start side, RTL or not)
    val rail = c.line
    Row(
        Modifier.fillMaxWidth().drawBehind {
            if (last) return@drawBehind
            val x = 7.dp.toPx().let { if (layoutDirection == LayoutDirection.Rtl) size.width - it else it }
            drawLine(rail, Offset(x, 30.dp.toPx()), Offset(x, size.height + 4.dp.toPx()), 1.5.dp.toPx())
        },
    ) {
        Column(Modifier.width(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(19.dp))
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(bottom = 6.dp)) {
            Column(
                Modifier.fillMaxWidth().clip(Shapes.sm).press(scale = .98f, haptic = false) { haptics.light(); onToggle() }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            ) {
                Text(whenLabel(v.at), style = t.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
                Text(summary, style = t.caption, color = if (gone > 0 || changed > 0) c.ink2 else c.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            AnimatedVisibility(
                open,
                enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
                exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp).clip(Shapes.md).background(c.bg)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (v.title.isNotBlank()) {
                        Text(v.title, style = t.noteTitle, color = if (titleChanged) c.ink else c.ink2, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    // unchanged runs fold into one quiet line; what's gone or changed stands out
                    var same = 0
                    fun flush(): Int { val n = same; same = 0; return n }
                    val rows = ArrayList<Pair<Block?, Int>>() // (row, folded count before it)
                    diffs.forEach { (b, d) ->
                        if (d == Diff.SAME && diffs.size > 6) same++
                        else rows += b to flush()
                    }
                    rows += null to flush()
                    rows.forEach { (b, folded) ->
                        if (folded > 0) Text(
                            if (folded == 1) "⋯ שורה אחת ללא שינוי" else "⋯ $folded שורות ללא שינוי",
                            style = t.caption, color = c.ink3, modifier = Modifier.padding(vertical = 4.dp),
                        )
                        if (b != null) {
                            val d = diffs.first { it.first === b }.second
                            VersionLine(b, d, readOnly) { haptics.confirm(); onRow(b) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionLine(b: Block, d: Diff, readOnly: Boolean, onRestore: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val (icon, label) = lineOf(b)
    val lit = d != Diff.SAME
    Row(
        Modifier.fillMaxWidth().clip(Shapes.sm).background(if (lit) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .padding(start = if (lit) 10.dp else 0.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .padding(start = (b.indent * 14).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = if (lit) c.ink else c.ink3)
        Column(Modifier.weight(1f)) {
            if (d == Diff.CHANGED) Text("בנוסח הקודם", style = t.caption, color = c.accent)
            Text(
                label,
                style = (if (b.type in setOf(BlockType.H1, BlockType.H2, BlockType.H3)) t.bodyStrong else t.body).copy(
                    textDecoration = if (b.type == BlockType.Check && b.done) TextDecoration.LineThrough else null,
                ),
                color = if (lit) c.ink else c.ink3, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (lit && !readOnly) {
            Row(
                Modifier.clip(Shapes.sm).press(scale = .92f, haptic = false, onClick = onRestore).background(c.surface)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Ph.ArrowUUpLeft, null, Modifier.size(16.dp), tint = c.accent)
                Text("החזרה", style = t.caption, color = c.accent)
            }
        }
    }
}

/** How a row reads in the history: a glyph for its kind and its text (media by what it is). */
internal fun lineOf(b: Block): Pair<ImageVector?, String> = when (b.type) {
    BlockType.Check -> (if (b.done) Ph.CheckSquare else null) to (if (b.done) b.text else "☐  " + b.text)
    BlockType.Bullet -> null to "•  " + b.text
    BlockType.Num -> null to "–  " + b.text
    BlockType.Quote -> null to "״" + b.text + "״"
    BlockType.Divider -> null to "———"
    BlockType.Images -> Ph.Image to MediaExtra.pics(b.extra).size.let { if (it > 1) "$it תמונות" else "תמונה" }
    BlockType.Voice -> Ph.Waveform to (b.text.ifBlank { "הקלטה" })
    BlockType.Draw -> Ph.PencilSimple to "ציור"
    BlockType.Link -> Ph.Link to (MediaExtra.link(b.extra)?.let { it.title.ifBlank { it.url } } ?: b.text.ifBlank { "קישור" })
    BlockType.Place -> Ph.MapPin to (MediaExtra.place(b.extra)?.name ?: "מקום")
    BlockType.Pdf -> Ph.FilePdf to (MediaExtra.pdf(b.extra)?.label ?: "PDF")
    else -> null to b.text
}

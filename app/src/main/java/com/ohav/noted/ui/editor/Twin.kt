package com.ohav.noted.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ohav.noted.data.NoteEntity
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Ph
import com.ohav.noted.design.press
import java.text.Normalizer

/** A new note whose title is already taken: the note that has it, to go to instead. */
object Twins {
    private val marks = Regex("[\\u0591-\\u05C7\\p{M}]")
    private val gaps = Regex("[^\\p{L}\\p{N}]+")

    fun norm(t: String): String =
        Normalizer.normalize(t, Normalizer.Form.NFKD).replace(marks, "").lowercase().replace(gaps, " ").trim()

    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1).also { it[0] = i }
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    /** The same title, or close enough (a typo or two for the length); the closest wins. */
    fun of(title: String, selfId: String, notes: List<NoteEntity>, hidden: (String) -> Boolean): NoteEntity? {
        val a = norm(title)
        if (a.length < 2) return null
        var best: NoteEntity? = null
        var bestD = Int.MAX_VALUE
        for (n in notes) {
            if (n.id == selfId || n.trashedAt != null || hidden(n.id)) continue
            val b = norm(n.title)
            if (b.isEmpty()) continue
            val d = when {
                a == b -> 0
                a.length >= 4 && b.length >= 4 -> lev(a, b).takeIf { it <= maxOf(1, maxOf(a.length, b.length) / 5) } ?: continue
                else -> continue
            }
            if (d < bestD) { best = n; bestD = d }
        }
        return best
    }
}

/** Under the title of a new note: "כבר יש פתק כזה" → there (this one goes), × keeps writing here. */
@Composable
internal fun TwinCard(twin: NoteEntity?, onGo: (NoteEntity) -> Unit, onDismiss: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    // the last one shown stays drawn while it folds away
    var shown by remember { mutableStateOf(twin) }
    LaunchedEffect(twin) { if (twin != null) { if (twin.id != shown?.id) haptics.tick(); shown = twin } }
    AnimatedVisibility(
        visible = twin != null,
        enter = expandVertically(Motion.glide(), expandFrom = Alignment.Top) + fadeIn(Motion.glide()),
        exit = shrinkVertically(Motion.glide(), shrinkTowards = Alignment.Top) + fadeOut(Motion.glide()),
    ) {
        val n = twin ?: shown ?: return@AnimatedVisibility
        Row(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.noteInk.copy(alpha = .07f))
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .press(scale = .97f, haptic = false) { haptics.confirm(); onGo(n) }
                    .padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(c.noteInk.copy(alpha = .1f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ph.CopySimple, null, Modifier.size(18.dp), tint = c.noteInk) }
                Column(Modifier.weight(1f)) {
                    Text("כבר יש פתק כזה · מעבר אליו", style = t.caption, color = c.noteInk2, maxLines = 1)
                    Text(n.title.trim(), style = t.label, color = c.noteInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Ph.CaretEnd, null, Modifier.size(16.dp), tint = c.noteInk2)
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).press(scale = .85f, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Ph.X, "להמשיך בפתק חדש", Modifier.size(16.dp), tint = c.noteInk2) }
        }
    }
}

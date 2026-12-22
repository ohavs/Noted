package com.ohav.noted.ui.media

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ohav.noted.data.Media
import com.ohav.noted.data.PdfFile
import com.ohav.noted.data.PdfIn
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Ph
import com.ohav.noted.design.SoftShadow
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.press
import com.ohav.noted.design.softShadow

/** Opens the file in the phone's PDF reader, under its own name; false when there is none. */
fun openPdf(ctx: Context, p: PdfFile): Boolean = runCatching {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", Media.file(ctx, p.f), p.name.ifBlank { "${p.label}.pdf" })
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}.isSuccess

/**
 * An attached PDF: its first page as a sheet of paper (a second one behind it when there are more),
 * its name, and its length and size. Tap opens it. What stands in the way (still downloading, no
 * reader on the phone) shows in the small line, so it reads the same in the editor and on a home card.
 */
@Composable
fun PdfCard(p: PdfFile, compact: Boolean = false, modifier: Modifier = Modifier) {
    val c = Noted.colors
    val t = Noted.type
    val ctx = LocalContext.current
    val haptics = Noted.haptics
    val here by produceState(Media.file(ctx, p.f).exists(), p.f) {
        if (!value) { Media.awaitFile(ctx.applicationContext, p.f); value = true }
    }
    var noReader by remember(p.f) { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(Squircle(18.dp))
            .background(c.noteInk.copy(alpha = .07f))
            .press(scale = .98f) {
                if (!here) haptics.reject()
                else { noReader = !openPdf(ctx, p); if (noReader) haptics.reject() }
            }
            .padding(if (compact) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PdfPage(p.img, p.r, if (compact) 36.dp else 58.dp, stacked = p.pages > 1)
        Spacer(Modifier.width(if (compact) 14.dp else 18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                own(p.label),
                style = t.note.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp, textDirection = TextDirection.Rtl),
                color = c.noteInk, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
            )
            val line = when {
                !here -> "הקובץ עוד בדרך מהענן"
                noReader -> "אין בטלפון אפליקציה שפותחת PDF"
                else -> p.meta
            }
            AnimatedContent(line, transitionSpec = { fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide()) }, label = "pdf-line") {
                Text(it, style = t.meta, color = c.noteInk2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A PDF in the share sheet: a blank page until it's copied in, then its cover — or why it can't be kept. */
@Composable
fun PdfInRow(name: String, got: PdfIn?) {
    val c = Noted.colors
    val t = Noted.type
    val pdf = (got as? PdfIn.Ok)?.pdf
    Row(verticalAlignment = Alignment.CenterVertically) {
        PdfPage(pdf?.img.orEmpty(), pdf?.r ?: .707f, 40.dp, stacked = (pdf?.pages ?: 0) > 1)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                own(pdf?.label ?: PdfFile("", name, 0).label),
                style = t.label.copy(textDirection = TextDirection.Rtl), color = c.noteInk, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                when (got) {
                    null -> "רגע, מעתיקים…"
                    is PdfIn.Ok -> got.pdf.meta
                    PdfIn.TooBig -> "גדול מדי — אפשר לשמור עד 40MB"
                    PdfIn.Bad -> "לא הצלחנו לקרוא את הקובץ"
                },
                style = t.caption, color = c.noteInk2,
            )
        }
    }
}

/** The first page, [w] wide at (about) its own shape; without a picture, a sheet with the PDF mark. */
@Composable
private fun PdfPage(img: String, r: Float, w: Dp, stacked: Boolean) {
    val c = Noted.colors
    val shape = Squircle(6.dp)
    val shadow = SoftShadow(Color(0x40000000), 9.dp, 3.dp, (-2).dp)
    Box(Modifier.size(w, w / r.coerceIn(.6f, 1.5f)), contentAlignment = Alignment.Center) {
        if (stacked) {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = 6f }.softShadow(shadow, 6.dp, PAPER_BACK).clip(shape).background(PAPER_BACK))
        }
        Box(Modifier.fillMaxSize().softShadow(shadow, 6.dp, Color.White).clip(shape).background(Color.White), contentAlignment = Alignment.Center) {
            if (img.isNotEmpty()) MediaImage(img, Modifier.fillMaxSize(), maxPx = 512)
            else Icon(Ph.FilePdf, null, Modifier.size(w * .5f), tint = c.accent)
        }
    }
}

/** A file name keeps its own direction inside, while the line still starts next to the page. */
private fun own(name: String) = "\u2068$name\u2069"

private val PAPER_BACK = Color(0xFFEDEAE4)

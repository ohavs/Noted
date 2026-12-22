package com.ohav.noted.inbox

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.ohav.noted.NotedApp
import com.ohav.noted.data.Block
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.Blocks
import com.ohav.noted.data.LinkInfo
import com.ohav.noted.data.LinkPreview
import com.ohav.noted.data.Media
import com.ohav.noted.data.MediaExtra
import com.ohav.noted.data.PdfFile
import com.ohav.noted.data.PdfIn
import com.ohav.noted.data.Pic
import kotlinx.coroutines.launch
import java.util.UUID

/** A PDF on its way in: where it is and what it's called there. */
class PdfRef(val uri: Uri, val name: String)

/** The files of a share, copied into the app; [pdfs] stand in the order they came. */
class Landed(val pics: List<Pic> = emptyList(), val pdfs: List<PdfIn> = emptyList()) {
    val ok: List<PdfFile> get() = pdfs.mapNotNull { (it as? PdfIn.Ok)?.pdf }
}

/** What another app handed us through its share sheet. */
class Incoming(val subject: String, val lines: List<String>, val urls: List<String>, val images: List<Uri>, val pdfs: List<PdfRef> = emptyList()) {
    val empty: Boolean get() = lines.isEmpty() && urls.isEmpty() && images.isEmpty() && pdfs.isEmpty()

    /** A title for a new note: the subject, unless it only repeats the text or is a link; a lone PDF gives its name. */
    val title: String
        get() = subject.takeIf { s -> s.isNotBlank() && LinkPreview.normalize(s) == null && lines.none { it == s } && pdfs.none { it.name == s } }
            ?: pdfs.singleOrNull()?.takeIf { lines.isEmpty() && urls.isEmpty() && images.isEmpty() }?.let { PdfFile("", it.name, 0).label }
            ?: ""

    /** Whether there is anything to keep once the files were copied in. */
    fun worth(l: Landed) = lines.isNotEmpty() || urls.isNotEmpty() || l.pics.isNotEmpty() || l.ok.isNotEmpty()

    /** Short label of what came in, for the sheet. */
    val kind: String
        get() = when {
            pdfs.isNotEmpty() && images.isNotEmpty() -> "תמונות וקובצי PDF"
            pdfs.size > 1 -> "${pdfs.size} קובצי PDF"
            pdfs.isNotEmpty() -> "קובץ PDF"
            images.size > 1 -> "${images.size} תמונות"
            images.isNotEmpty() -> "תמונה"
            urls.isNotEmpty() && lines.isEmpty() -> "קישור"
            else -> "טקסט"
        }

    companion object {
        private val URL = Regex("""(?i)\bhttps?://[^\s<>"]+""")
        private const val MAX_IMAGES = 12
        private const val MAX_LINKS = 3
        private const val MAX_PDFS = 5

        fun of(ctx: Context, intent: Intent?): Incoming {
            if (intent == null) return Incoming("", emptyList(), emptyList(), emptyList())
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
            val files = when (intent.action) {
                Intent.ACTION_SEND_MULTIPLE -> streams(intent)
                else -> listOfNotNull(stream(intent))
            }.map { uri -> uri to (runCatching { ctx.contentResolver.getType(uri) }.getOrNull() ?: intent.type).orEmpty() }
            val images = files.filter { it.second.startsWith("image/") }.map { it.first }.take(MAX_IMAGES)
            // some apps hand a PDF over as a plain file: its name tells
            val pdfs = files.filter { !it.second.startsWith("image/") }.map { (uri, t) -> t to PdfRef(uri, nameOf(ctx, uri)) }
                .filter { (t, p) -> t == "application/pdf" || p.name.endsWith(".pdf", true) }.map { it.second }.take(MAX_PDFS)
            // links become link cards; whatever text is left stays as lines
            val urls = URL.findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '!', '?', ';', ':', '״', '"', '\'') }.distinct().take(MAX_LINKS).toList()
            val rest = urls.fold(text) { acc, u -> acc.replace(u, "") }
            val lines = rest.lines().map { it.trim() }.filter { it.isNotEmpty() && it.any(Char::isLetterOrDigit) && pdfs.none { p -> p.name == it } }
            return Incoming(subject, lines, urls, images, pdfs)
        }

        private fun nameOf(ctx: Context, uri: Uri): String = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.trim().orEmpty().ifEmpty { uri.lastPathSegment.orEmpty().substringAfterLast('/').takeIf { it.endsWith(".pdf", true) } ?: "מסמך.pdf" }

        @Suppress("DEPRECATION")
        private fun stream(i: Intent): Uri? =
            if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

        @Suppress("DEPRECATION")
        private fun streams(i: Intent): List<Uri> =
            (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
    }
}

/** Turning [Incoming] into blocks and putting them in a note. */
object Inbox {
    /** Text lines, then link cards (filled in afterwards), then one Images block, then the PDFs. */
    fun blocks(inc: Incoming, files: Landed): List<Block> = buildList {
        fun id() = UUID.randomUUID().toString()
        inc.lines.forEach { add(Block(id(), BlockType.P, it)) }
        inc.urls.forEach { add(Block(id(), BlockType.Link, extra = MediaExtra.ofLink(LinkInfo(it)))) }
        if (files.pics.isNotEmpty()) add(Block(id(), BlockType.Images, extra = MediaExtra.ofPics(files.pics)))
        files.ok.forEach { add(Block(id(), BlockType.Pdf, extra = MediaExtra.ofPdf(it))) }
    }

    suspend fun import(ctx: Context, inc: Incoming) = Landed(
        inc.images.mapNotNull { Media.importImage(ctx, it) },
        inc.pdfs.map { Media.importPdf(ctx, it.uri, it.name) },
    )

    /** Drops files that were imported but never used (the share was cancelled). */
    fun forget(ctx: Context, files: Landed) = (files.pics.map { it.f } + files.ok.flatMap { listOf(it.f, it.img) })
        .filter { it.isNotEmpty() }.forEach { runCatching { Media.file(ctx, it).delete() } }

    /** A new note in my default category; returns its id. */
    suspend fun intoNew(app: NotedApp, inc: Incoming, files: Landed): String? {
        val cat = app.notes.categoriesDefault() ?: return null
        val color = com.ohav.noted.design.NoteColor.entries[((System.currentTimeMillis() / 1000) % 8).toInt()]
        val n = app.notes.create(cat, color, title = inc.title, blocks = blocks(inc, files))
        fillLinks(app, n.id)
        return n.id
    }

    /** At the end of an existing note (an empty last line is reused). */
    suspend fun intoExisting(app: NotedApp, id: String, inc: Incoming, files: Landed): Boolean {
        val n = app.notes.get(id)?.takeIf { it.trashedAt == null } ?: return false
        val stored = Blocks.parse(n.blocks).dropLastWhile { it.type == BlockType.P && it.text.replace("\u200B", "").isBlank() }
        app.notes.save(id, n.title, stored + blocks(inc, files))
        fillLinks(app, id)
        return true
    }

    /**
     * Link cards are saved bare and filled in the background (the share sheet doesn't wait for
     * the network). A note with no title takes the page's.
     */
    private fun fillLinks(app: NotedApp, id: String) {
        app.scope.launch {
            runCatching { fill(app, id) }
        }
    }

    private suspend fun fill(app: NotedApp, id: String) {
        val n = app.notes.get(id) ?: return
        val bare = Blocks.parse(n.blocks).filter { it.type == BlockType.Link && MediaExtra.link(it.extra)?.loaded == false }
        val filled = bare.associate { b -> b.id to LinkPreview.fetch(app, MediaExtra.link(b.extra)!!.url) }
        if (filled.isEmpty()) return
        val now = app.notes.get(id) ?: return
        val blocks = Blocks.parse(now.blocks).map { b -> filled[b.id]?.let { b.copy(extra = MediaExtra.ofLink(it)) } ?: b }
        val title = now.title.ifBlank { filled.values.firstOrNull { it.title.isNotBlank() }?.title.orEmpty().take(80) }
        app.notes.save(id, title, blocks)
    }
}

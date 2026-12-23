package com.ohav.noted.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.Build
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** One picture of an Images block: file name in the media folder, width / height, scanned page? */
data class Pic(val f: String, val r: Float, val doc: Boolean = false)

/** Recording: file, length, waveform (0..100 per bar) and the transcript made while recording. */
data class Voice(val f: String, val ms: Long, val wave: List<Int>, val text: String = "")

/** Link card: the address and whatever its page told us about itself. */
data class LinkInfo(val url: String, val title: String = "", val desc: String = "", val site: String = "", val img: String = "", val loaded: Boolean = false)

/**
 * Drawing: a strokes file (vector, drawn live so it follows the theme), the shown crop's
 * width / height and its top edge (in pad widths).
 */
data class Drawing(val strokes: String, val r: Float, val y0: Float)

/** A place card's spot: carried whole in the note, so it reads the same for everyone it's shared with. */
data class PlaceInfo(val name: String, val address: String, val lat: Double, val lng: Double, val kind: String = "other")

/**
 * An attached PDF: the file as it came, its own name and size, how many pages (0 = couldn't look inside,
 * e.g. a password) and a picture of the first one with its width / height.
 */
data class PdfFile(val f: String, val name: String, val size: Long, val pages: Int = 0, val img: String = "", val r: Float = .707f) {
    /** The name without its extension. */
    val label: String get() = name.trim().replace(Regex("(?i)\\.pdf$"), "").trim().ifEmpty { "מסמך" }

    /** "PDF · 3 עמודים · 1.2MB" */
    val meta: String
        get() = listOfNotNull(
            // the mark keeps "PDF · 12" from reading as one left-to-right run
            "PDF\u200F",
            when { pages <= 0 -> null; pages == 1 -> "עמוד אחד"; else -> "$pages עמודים" },
            if (size > 0) Media.fmtSize(size) else null,
        ).joinToString(" · ")
}

/** How bringing a PDF in went. */
sealed interface PdfIn {
    data class Ok(val pdf: PdfFile) : PdfIn
    data object TooBig : PdfIn
    data object Bad : PdfIn
}

/** Reads and writes the JSON payload ([Block.extra]) of media blocks. */
object MediaExtra {
    private fun obj(s: String) = runCatching { JSONObject(s) }.getOrDefault(JSONObject())

    fun pics(s: String): List<Pic> {
        val a = obj(s).optJSONArray("pics") ?: return emptyList()
        return List(a.length()) { i -> a.getJSONObject(i).let { Pic(it.optString("f"), it.optDouble("r", 1.0).toFloat(), it.optBoolean("doc")) } }
    }

    fun ofPics(p: List<Pic>): String = JSONObject().put(
        "pics",
        JSONArray().apply { p.forEach { put(JSONObject().put("f", it.f).put("r", it.r.toDouble()).put("doc", it.doc)) } },
    ).toString()

    fun voice(s: String): Voice? {
        val o = obj(s)
        val f = o.optString("f").ifEmpty { return null }
        val w = o.optJSONArray("wave")
        return Voice(f, o.optLong("ms"), if (w == null) emptyList() else List(w.length()) { w.optInt(it) }, o.optString("text"))
    }

    fun ofVoice(v: Voice): String = JSONObject()
        .put("f", v.f).put("ms", v.ms).put("wave", JSONArray(v.wave)).put("text", v.text).toString()

    fun link(s: String): LinkInfo? {
        val o = obj(s)
        val u = o.optString("url").ifEmpty { return null }
        return LinkInfo(u, o.optString("title"), o.optString("desc"), o.optString("site"), o.optString("img"), o.optBoolean("loaded"))
    }

    fun ofLink(l: LinkInfo): String = JSONObject()
        .put("url", l.url).put("title", l.title).put("desc", l.desc).put("site", l.site).put("img", l.img).put("loaded", l.loaded).toString()

    fun drawing(s: String): Drawing? {
        val o = obj(s)
        val f = o.optString("strokes").ifEmpty { return null }
        return Drawing(f, o.optDouble("r", 1.0).toFloat(), o.optDouble("y0", 0.0).toFloat())
    }

    fun ofDrawing(d: Drawing): String = JSONObject().put("strokes", d.strokes).put("r", d.r.toDouble()).put("y0", d.y0.toDouble()).toString()

    fun place(s: String): PlaceInfo? {
        val o = obj(s)
        if (!o.has("lat") || !o.has("lng")) return null
        return PlaceInfo(o.optString("name"), o.optString("address"), o.optDouble("lat"), o.optDouble("lng"), o.optString("kind", "other"))
    }

    fun ofPlace(p: PlaceInfo): String = JSONObject()
        .put("name", p.name).put("address", p.address).put("lat", p.lat).put("lng", p.lng).put("kind", p.kind).toString()

    fun pdf(s: String): PdfFile? {
        val o = obj(s)
        val f = o.optString("f").ifEmpty { return null }
        return PdfFile(f, o.optString("name"), o.optLong("size"), o.optInt("pages"), o.optString("img"), o.optDouble("r", .707).toFloat())
    }

    fun ofPdf(p: PdfFile): String = JSONObject()
        .put("f", p.f).put("name", p.name).put("size", p.size).put("pages", p.pages).put("img", p.img).put("r", p.r.toDouble()).toString()

    /** Files with text to be read out of them (see [Ocr]): pictures, scans, a line's own pictures, a PDF. */
    fun readable(b: Block): List<String> = when (b.type) {
        BlockType.Pdf -> listOfNotNull(pdf(b.extra)?.f)
        BlockType.Voice, BlockType.Link, BlockType.Draw, BlockType.Place, BlockType.Divider -> emptyList()
        else -> if (b.extra.isEmpty()) emptyList() else pics(b.extra).map { it.f }
    }

    /** Every media file a block points at (for cleanup / sync later). */
    fun files(b: Block): List<String> = when (b.type) {
        BlockType.Images -> pics(b.extra).map { it.f }
        BlockType.Voice -> listOfNotNull(voice(b.extra)?.f)
        BlockType.Link -> listOfNotNull(link(b.extra)?.img?.ifEmpty { null })
        BlockType.Draw -> listOfNotNull(drawing(b.extra)?.strokes)
        BlockType.Pdf -> pdf(b.extra)?.let { p -> listOf(p.f, p.img).filter { it.isNotEmpty() } }.orEmpty()
        // a text line's own picture
        else -> if (b.extra.isEmpty()) emptyList() else pics(b.extra).map { it.f }
    }
}

/** Files of media blocks live in `filesDir/media`, named by a fresh id. */
object Media {
    /** Names of files that just landed from the cloud, so views waiting on them can show them. */
    val arrived = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Names of files a screen is trying to show and that aren't here: sync goes for them now, before anything else. */
    val wanted = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Is the file here, whole? (an empty one is a write that was cut off) */
    fun has(ctx: Context, name: String): Boolean = file(ctx, name).length() > 0L

    /** Returns once [name] is in the media folder (now, or when sync brings it, which this asks for). */
    suspend fun awaitFile(ctx: Context, name: String) {
        if (has(ctx, name)) return
        arrived.onSubscription { if (has(ctx, name)) emit(name) else wanted.tryEmit(name) }.first { it == name }
    }

    fun dir(ctx: Context): File = File(ctx.filesDir, "media").apply { mkdirs() }
    fun file(ctx: Context, name: String) = File(dir(ctx), name)
    fun newName(ext: String) = UUID.randomUUID().toString().replace("-", "").take(20) + "." + ext

    /** A media file name inside any text (a note's JSON, a sync shadow): 20 hex chars + extension. */
    private val NAME = Regex("[0-9a-f]{20}\\.[a-z][a-z0-9]*(?:\\.[a-z]+)?")
    fun namesIn(text: String): Sequence<String> = NAME.findAll(text).map { it.value }

    /**
     * Deletes files no note points at any more: blocks keep their files while the editor is
     * open (undo, "discard all changes"), so this runs only at launch, and spares anything
     * touched in the last [graceMs] (a recording / import still on its way into a note).
     * Half-downloaded `.part` files older than that go too. Returns the names deleted.
     */
    suspend fun sweep(ctx: Context, keep: Set<String>, graceMs: Long = 2 * 24 * 60 * 60 * 1000L, now: Long = System.currentTimeMillis()): List<String> =
        withContext(Dispatchers.IO) {
            val old = now - graceMs
            dir(ctx).listFiles().orEmpty()
                .filter { it.isFile && it.lastModified() < old && (it.name.endsWith(".part") || it.name !in keep) }
                .filter { it.delete() }
                .map { it.name }
        }

    /**
     * Copies an image into the app as lossy WebP: upright, at most [maxPx] on its long side
     * (photos 1920, scanned pages 2048 so small print stays sharp). Decoding already lands
     * near the target size (power-of-two sample + exact density scale), so a 50MP shot never
     * sits in memory at full size.
     */
    suspend fun importImage(ctx: Context, uri: Uri, doc: Boolean = false, maxPx: Int = if (doc) 2048 else 1920): Pic? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val src = cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, scaledOptions(bounds.outWidth, bounds.outHeight, maxPx))
            } ?: return@runCatching null
            val rot = runCatching {
                cr.openInputStream(uri)?.use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                }
            }.getOrNull() ?: 0f
            val k = (maxPx.toFloat() / max(src.width, src.height)).coerceAtMost(1f)
            val m = Matrix().apply { if (k < 1f) postScale(k, k); if (rot != 0f) postRotate(rot) }
            val out = if (m.isIdentity) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            if (out !== src) src.recycle()
            val name = newName("webp")
            FileOutputStream(file(ctx, name)).use { out.compress(webp, if (doc) 82 else 78, it) }
            Pic(name, out.width.toFloat() / out.height, doc).also { out.recycle() }
        }.getOrNull()
    }

    /** The cloud takes files under 40 MB (storage.rules). */
    const val MAX_PDF = 40L * 1024 * 1024 - 1

    /** Copies a PDF into the app as it is, with a picture of its first page. Nothing is left behind when it fails. */
    suspend fun importPdf(ctx: Context, uri: Uri, name: String): PdfIn = withContext(Dispatchers.IO) {
        val f = file(ctx, newName("pdf"))
        val res = runCatching {
            val size = ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> copyUpTo(i, o, MAX_PDF) } } ?: return@runCatching PdfIn.Bad
            if (size > MAX_PDF) return@runCatching PdfIn.TooBig
            if (!isPdf(f)) return@runCatching PdfIn.Bad
            var pdf = PdfFile(f.name, name, size)
            // no cover for a file with a password (or one this phone can't draw): it is still kept and opens elsewhere
            runCatching { pdf = withCover(ctx, f, pdf) }
            PdfIn.Ok(pdf)
        }.getOrDefault(PdfIn.Bad)
        if (res !is PdfIn.Ok) f.delete()
        res
    }

    /** Copies at most a little over [max] bytes; more than [max] back = there was more. */
    internal fun copyUpTo(i: java.io.InputStream, o: java.io.OutputStream, max: Long): Long {
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (n <= max) {
            val k = i.read(buf)
            if (k < 0) break
            o.write(buf, 0, k)
            n += k
        }
        return n
    }

    /** The "%PDF" mark, which may come a little after the start. */
    internal fun isPdf(f: File): Boolean {
        val head = ByteArray(1024)
        val n = f.inputStream().use { it.read(head) }
        return n > 0 && String(head, 0, n, Charsets.ISO_8859_1).contains("%PDF")
    }

    private fun withCover(ctx: Context, f: File, pdf: PdfFile): PdfFile =
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { doc ->
                val base = pdf.copy(pages = doc.pageCount)
                if (doc.pageCount == 0) return@use base
                doc.openPage(0).use { page ->
                    val k = 1000f / max(page.width, page.height)
                    val bm = Bitmap.createBitmap((page.width * k).roundToInt().coerceAtLeast(1), (page.height * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    // pages have no background of their own
                    bm.eraseColor(android.graphics.Color.WHITE)
                    page.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val name = newName("webp")
                    FileOutputStream(file(ctx, name)).use { bm.compress(webp, 80, it) }
                    base.copy(img = name, r = bm.width.toFloat() / bm.height).also { bm.recycle() }
                }
            }
        }

    fun fmtSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024)
        return when {
            mb >= 10 -> "${mb.roundToInt()}MB"
            mb >= 1 -> String.format(java.util.Locale.US, "%.1fMB", mb)
            else -> "${(bytes / 1024).coerceAtLeast(1)}KB"
        }
    }

    /** Lossy WebP (API 30 split the format; before it, WEBP below quality 100 is lossy). */
    @Suppress("DEPRECATION")
    private val webp: Bitmap.CompressFormat by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    }

    /**
     * Decode options that land a [w]×[h] image at (or just under) [maxPx] on its long side:
     * the largest power-of-two sample that stays above it, then an exact density scale.
     */
    fun scaledOptions(w: Int, h: Int, maxPx: Int): BitmapFactory.Options {
        val long = max(w, h)
        var sample = 1
        while (long / (sample * 2) >= maxPx) sample *= 2
        return BitmapFactory.Options().apply {
            inSampleSize = sample
            val sampled = long / sample
            if (sampled > maxPx) { inScaled = true; inDensity = sampled; inTargetDensity = maxPx }
        }
    }

    fun fmtMs(ms: Long): String {
        val s = (ms / 1000.0).roundToInt()
        return "%d:%02d".format(s / 60, s % 60)
    }
}

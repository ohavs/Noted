package com.ohav.noted.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What a picture (or a PDF) in the media folder says, for search. Kept beside the notes, not in them:
 * reading a picture isn't an edit. [done] = read to the end ([text] may still be empty);
 * [tries] counts starts, so a file that takes the app down with it is given up on.
 * [synced] = my copy of the text is in the cloud, where the site and Windows search it.
 */
@Entity(tableName = "ocr")
data class OcrEntity(@PrimaryKey val name: String, val text: String = "", val done: Boolean = false, val tries: Int = 0, val synced: Boolean = false)

@Dao
interface OcrDao {
    @Query("SELECT * FROM ocr WHERE done = 1 AND text != ''")
    fun observeFound(): Flow<List<OcrEntity>>

    @Query("SELECT * FROM ocr WHERE done = 1 AND text != '' AND synced = 0")
    fun observeUnsynced(): Flow<List<OcrEntity>>

    @Query("SELECT * FROM ocr")
    suspend fun all(): List<OcrEntity>

    @Upsert
    suspend fun put(row: OcrEntity)

    @Query("UPDATE ocr SET synced = 1 WHERE name IN (:names)")
    suspend fun markSynced(names: List<String>)

    @Query("UPDATE ocr SET synced = 0")
    suspend fun unsyncAll()

    @Query("DELETE FROM ocr WHERE name IN (:names)")
    suspend fun drop(names: List<String>)
}

/** Keeps the words a reader was sure of, and drops what it "saw" in textures. */
object OcrText {
    /** [newLine] = the first word of its line; [sure] 0..100. */
    data class Word(val text: String, val sure: Float, val newLine: Boolean)

    const val MAX = 20_000

    fun clean(words: List<Word>): String {
        val lines = ArrayList<MutableList<Word>>()
        words.forEach { w -> if (w.newLine || lines.isEmpty()) lines += mutableListOf(w) else lines.last() += w }
        return lines.mapNotNull { line ->
            val real = line.map { it.copy(text = tidy(it.text)) }.filter { it.text.isNotEmpty() }
            val solid = real.filter { it.sure >= 60 && wordy(it.text) }
            // in a line that is clearly text, a doubtful word is still worth having
            val kept = if (solid.size * 2 > real.size && solid.size > 1) real else solid
            kept.joinToString(" ") { it.text }.ifBlank { null }
        }.joinToString("\n").take(MAX)
    }

    /** Two letters or digits in a row: a lone mark or letter is what noise looks like. */
    private fun wordy(s: String): Boolean = s.zipWithNext().any { (a, b) -> a.isLetterOrDigit() && b.isLetterOrDigit() }

    /** No direction marks; Hebrew quote marks as they are typed. */
    private fun tidy(s: String): String = s.filterNot { it in "\u200B\u200E\u200F\uFEFF" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
        .replace('\u05F4', '"').replace('\u05F3', '\'').trim()
}

/**
 * Reads the text in pictures, scans and PDFs, on the phone and in the background (Tesseract, Hebrew + English;
 * Google's own on-device reader has no Hebrew). One file at a time, newest notes first, each once.
 */
class Ocr(private val ctx: Context, private val db: NotedDatabase, private val scope: CoroutineScope) {
    private val dao = db.ocr()

    /** File name → what it says. */
    val found: Flow<Map<String, String>> = dao.observeFound().map { l -> l.associate { it.name to it.text } }

    /** This phone can't run it (not a 64-bit ARM): search goes on without. */
    private var off = false

    private val thread by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "ocr")
        }.asCoroutineDispatcher()
    }
    private val watch by lazy { Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ocr-watch").apply { isDaemon = true } } }

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch(thread) {
            merge(db.notes().observeAll().map { }, Media.arrived.map { })
                .debounce(3_000).conflate().collect { if (!off) runCatching { pass() }.onFailure { rethrowCancel(it); Log.w(TAG, "pass", it) } }
        }
    }

    private suspend fun pass() {
        val rows = dao.all().associateBy { it.name }
        // a start with no end means the app went away in the middle. Once or twice is Android closing it;
        // files piling up like that means reading crashes this phone: stop for good
        if (rows.values.sumOf { if (it.done) 0 else it.tries } >= CRASHES) { off = true; return }
        val todo = db.notes().all().filter { it.trashedAt == null && "\"x\"" in it.blocks }.sortedByDescending { it.updatedAt }
            .flatMap { n -> Blocks.parse(n.blocks).flatMap { MediaExtra.readable(it) } }.distinct()
            .filter { f -> rows[f].let { it == null || (!it.done && it.tries < TRIES) } && Media.file(ctx, f).exists() }
        if (todo.isEmpty()) return
        val tess = open() ?: return
        try {
            for (name in todo) {
                val tries = (rows[name]?.tries ?: 0) + 1
                // written before the work: if this file crashes the app, the next launch knows
                dao.put(OcrEntity(name, tries = tries))
                val f = Media.file(ctx, name)
                val text = runCatching { if (name.endsWith(".pdf")) readPdf(tess, f) else readImage(tess, f) }
                    .onFailure { rethrowCancel(it); Log.w(TAG, name, it) }.getOrDefault("")
                Log.i(TAG, "$name: ${text.length} chars")
                dao.put(OcrEntity(name, text, done = true, tries = tries))
            }
        } finally {
            tess.recycle()
        }
    }

    /** The reader with its language files in place; null (and [off]) when it can't run here. */
    private fun open(): TessBaseAPI? = try {
        val root = File(ctx.noBackupFilesDir, "ocr1")
        val dir = File(root, "tessdata").apply { mkdirs() }
        LANGS.forEach { l ->
            val to = File(dir, "$l.traineddata")
            if (!to.exists()) {
                val tmp = File(dir, "$l.part")
                ctx.assets.open("tessdata/$l.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
                check(tmp.renameTo(to))
            }
        }
        val t = TessBaseAPI()
        if (t.init(root.path, LANGS.joinToString("+"))) t.apply { setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO) }
        else { t.recycle(); off = true; null }
    } catch (e: Throwable) {
        // no native library for this processor, or no room for the files
        Log.w(TAG, "open", e)
        off = true
        null
    }

    private fun readImage(t: TessBaseAPI, f: File): String {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, b)
        if (b.outWidth <= 0 || b.outHeight <= 0) return ""
        val bm = BitmapFactory.decodeFile(f.path, Media.scaledOptions(b.outWidth, b.outHeight, PX)) ?: return ""
        return try { read(t, bm) } finally { bm.recycle() }
    }

    /** The first [PAGES] pages. One with a password has nothing to give. */
    private fun readPdf(t: TessBaseAPI, f: File): String = try {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { doc ->
                (0 until minOf(doc.pageCount, PAGES)).joinToString("\n") { i ->
                    doc.openPage(i).use { p ->
                        val k = PX.toFloat() / max(p.width, p.height)
                        val bm = Bitmap.createBitmap((p.width * k).roundToInt().coerceAtLeast(1), (p.height * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        try {
                            bm.eraseColor(Color.WHITE)
                            p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            read(t, bm)
                        } finally { bm.recycle() }
                    }
                }.trim().take(OcrText.MAX)
            }
        }
    } catch (e: SecurityException) { "" }

    private fun read(t: TessBaseAPI, bm: Bitmap): String {
        t.setImage(bm)
        // a busy picture can keep it going for minutes
        val stop = watch.schedule({ runCatching { t.stop() } }, LIMIT_S, TimeUnit.SECONDS)
        // the one call that can be stopped; the words are taken below. Null = stopped midway: its words
        // are half made then, and asking for them would take the app down
        val whole = try { t.getHOCRText(0) != null } finally { stop.cancel(false) }
        if (!whole) { t.clear(); return "" }
        val words = ArrayList<OcrText.Word>()
        t.resultIterator?.let { r ->
            try {
                r.begin()
                do {
                    val w = r.getUTF8Text(PageIteratorLevel.RIL_WORD) ?: continue
                    words += OcrText.Word(w, r.confidence(PageIteratorLevel.RIL_WORD), r.isAtBeginningOf(PageIteratorLevel.RIL_TEXTLINE))
                } while (r.next(PageIteratorLevel.RIL_WORD))
            } finally { r.delete() }
        }
        t.clear()
        return OcrText.clean(words)
    }

    private fun rethrowCancel(e: Throwable) { if (e is kotlinx.coroutines.CancellationException) throw e }

    private companion object {
        const val TAG = "Ocr"
        val LANGS = listOf("heb", "eng")
        const val PX = 2048
        const val PAGES = 10
        const val TRIES = 2
        const val CRASHES = 4
        const val LIMIT_S = 25L
    }
}

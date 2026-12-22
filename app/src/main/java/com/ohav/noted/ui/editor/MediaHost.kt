package com.ohav.noted.ui.editor

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import com.ohav.noted.ui.media.Recorder
import com.ohav.noted.ui.media.VoicePlayer
import com.ohav.noted.ui.media.VoiceTile
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.ohav.noted.design.Shapes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.Media
import com.ohav.noted.data.MediaExtra
import com.ohav.noted.design.Haptics
import com.ohav.noted.design.LocalOverlays
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Ph
import com.ohav.noted.design.SheetRow
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastState
import com.ohav.noted.ui.media.ImageViewer
import com.ohav.noted.ui.media.DrawPad
import com.ohav.noted.ui.media.DrawingView
import com.ohav.noted.ui.media.PenStroke
import com.ohav.noted.ui.media.StrokeFile
import com.ohav.noted.data.Drawing
import com.ohav.noted.design.press
import androidx.compose.ui.graphics.takeOrElse
import com.ohav.noted.ui.media.LinkCard
import com.ohav.noted.ui.media.LinkField
import com.ohav.noted.data.LinkInfo
import com.ohav.noted.data.LinkPreview
import androidx.compose.runtime.LaunchedEffect
import com.ohav.noted.ui.media.PicGrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * What the editor's media buttons do: pickers and the camera, the document scanner, and the
 * full-screen pieces (picture viewer, recorder, drawing pad). Every request remembers the line
 * that had focus ([anchor]) so the result lands there even though focus moved meanwhile.
 */
@Stable
class MediaHost(
    val state: EditorState,
    val toasts: ToastState,
    val haptics: Haptics,
    private val scope: CoroutineScope,
    private val ctx: Context,
) {
    var anchor: String? = null
    var viewer by mutableStateOf<Pair<String, Int>?>(null)

    /** Open drawing pad: the Draw block being edited (null = a new one under [anchor]). */
    class DrawReq(val blockId: String?, val anchor: String?)
    var drawing by mutableStateOf<DrawReq?>(null)

    fun draw() { mark(); drawing = DrawReq(null, anchor) }
    fun editDrawing(id: String) { drawing = DrawReq(id, null) }

    internal fun saveDrawing(req: DrawReq, strokes: List<PenStroke>) {
        drawing = null
        if (strokes.isEmpty()) return
        scope.launch {
            val name = StrokeFile.save(ctx, strokes)
            val (top, bottom) = StrokeFile.crop(strokes)
            val extra = MediaExtra.ofDrawing(Drawing(name, 1f / (bottom - top), top))
            if (req.blockId != null && state.blocks.any { it.id == req.blockId }) state.setExtra(req.blockId, extra)
            else state.insertMedia(BlockType.Draw, extra, req.anchor)
        }
    }

    internal var launchGallery: () -> Unit = {}
    internal var launchCamera: () -> Unit = {}
    internal var launchScan: () -> Unit = {}
    internal var askMic: () -> Unit = {}

    val recorder = Recorder(ctx)
    var recording by mutableStateOf(false)
        private set

    private fun mark() { anchor = state.focused; lineTarget = null }

    /** The picker's result goes onto this line as its own small picture (instead of a block). */
    var lineTarget: String? = null

    /** Camera or gallery for line [id]'s picture. */
    fun linePic(id: String, camera: Boolean) { lineTarget = id; if (camera) launchCamera() else launchGallery() }

    /** Something image-like is on the clipboard (only its description is read: no "pasted" notice yet). */
    fun clipHasImage(): Boolean {
        val d = ctx.getSystemService(android.content.ClipboardManager::class.java)?.primaryClipDescription ?: return false
        return (0 until d.mimeTypeCount).any { d.getMimeType(it).startsWith("image/") }
    }

    /** The clipboard's picture onto line [id]. */
    fun linePaste(id: String) {
        val clip = runCatching { ctx.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip }.getOrNull()
        val uri = clip?.let { c -> (0 until c.itemCount).firstNotNullOfOrNull { c.getItemAt(it).uri } }
        if (uri == null) { toasts.show("אין תמונה בלוח", Ph.Image); return }
        lineTarget = id
        addUris(listOf(uri), doc = false)
    }

    fun gallery() { mark(); launchGallery() }
    fun camera() { mark(); launchCamera() }
    fun scan() { mark(); launchScan() }

    /** Start recording under the focused line (asks for the microphone the first time). */
    fun record() {
        mark()
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin() else askMic()
    }

    internal fun begin() {
        VoicePlayer.stop()
        if (recorder.start()) { recording = true; haptics.medium() }
        else toasts.show("המיקרופון לא זמין כרגע", Ph.WarningCircle)
    }

    fun finishRecording() {
        if (!recording) return
        val at = anchor
        scope.launch {
            val v = recorder.stop()
            recording = false
            if (v == null) toasts.show("ההקלטה קצרה מדי", Ph.Waveform)
            else { state.insertMedia(BlockType.Voice, MediaExtra.ofVoice(v), at); haptics.confirm() }
        }
    }

    fun cancelRecording() {
        if (!recording) return
        recorder.cancel()
        recording = false
        haptics.light()
    }

    internal fun addUris(uris: List<Uri>, doc: Boolean) {
        if (uris.isEmpty()) return
        val at = anchor
        val line = lineTarget
        lineTarget = null
        scope.launch {
            val room = line?.let { l -> MAX_LINE_PICS - (state.blocks.firstOrNull { it.id == l }?.let { MediaExtra.pics(it.extra).size } ?: 0) } ?: 0
            if (line != null && room <= 0) { toasts.show("לשורה יש כבר $MAX_LINE_PICS תמונות", Ph.Images); return@launch }
            val pics = if (line != null) uris.take(room).mapNotNull { Media.importImage(ctx, it, doc, maxPx = 1280) } else uris.mapNotNull { Media.importImage(ctx, it, doc) }
            if (pics.isEmpty()) toasts.show("לא הצלחנו לטעון את התמונה", Ph.WarningCircle)
            else if (line != null) { state.addLinePics(line, pics); haptics.confirm() }
            else { state.addPics(at, pics); haptics.confirm() }
        }
    }
}

val LocalMedia = staticCompositionLocalOf<MediaHost?> { null }

/** The note's paper colour (the drawing pad takes it). */
val LocalPaper = androidx.compose.runtime.compositionLocalOf { androidx.compose.ui.graphics.Color.Unspecified }

@Composable
fun rememberMediaHost(state: EditorState, toasts: ToastState): MediaHost {
    val ctx = LocalContext.current
    val haptics = Noted.haptics
    val scope = rememberCoroutineScope()
    val host = remember(state) { MediaHost(state, toasts, haptics, scope, ctx.applicationContext) }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { host.addUris(it, doc = false) }
    var shot by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = shot
        if (ok && u != null) host.addUris(listOf(u), doc = false)
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) host.begin() else toasts.show("בלי הרשאת מיקרופון אי אפשר להקליט", Ph.Microphone)
    }
    host.askMic = { mic.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(host) { onDispose { host.recorder.release(); VoicePlayer.stop() } }
    BackHandler(enabled = host.recording) { host.finishRecording() }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val pages = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pages?.map { it.imageUri }.orEmpty()
            host.addUris(pages, doc = true)
        }
    }

    host.launchGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    host.launchCamera = {
        runCatching {
            // earlier full-size shots were already copied in as WebP — don't keep them in cache
            val dir = File(ctx.cacheDir, "camera").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val f = File(dir, "shot-${System.currentTimeMillis()}.jpg")
            val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            shot = u
            camera.launch(u)
        }.onFailure { toasts.show("המצלמה לא זמינה", Ph.WarningCircle) }
    }
    host.launchScan = {
        val act = ctx.findActivity()
        if (act == null) toasts.show("הסורק לא זמין", Ph.WarningCircle)
        else {
            val opts = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(20)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
            GmsDocumentScanning.getClient(opts).getStartScanIntent(act)
                .addOnSuccessListener { scanner.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { toasts.show("הסורק לא זמין במכשיר הזה", Ph.WarningCircle) }
        }
    }
    return host
}

/** The picture sheet: camera, gallery, document scan. */
fun MediaHost.imageSheet(overlays: com.ohav.noted.design.Overlays) {
    anchor = state.focused
    lineTarget = null
    // a written line (a shopping item, a task): its own small picture, or a picture block in the note
    val line = state.current?.takeIf { it.type in TEXT_TYPES && it.text.isNotBlank() }
    overlays.sheet.show("תמונה") {
        if (line != null) {
            LinePicRows(this@imageSheet, overlays, line)
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            Text("בפתק", style = Noted.type.section, color = Noted.colors.ink3, modifier = Modifier.padding(bottom = 6.dp))
        }
        SheetRow(Ph.Camera, "צילום") { overlays.sheet.close(); launchCamera() }
        SheetRow(Ph.Images, "מהגלריה") { overlays.sheet.close(); launchGallery() }
        SheetRow(Ph.Scan, "סריקת מסמך", last = true) { overlays.sheet.close(); launchScan() }
    }
}

/** "To this line": camera / gallery / clipboard for [line]'s own small picture. */
@Composable
fun LinePicRows(host: MediaHost, overlays: com.ohav.noted.design.Overlays, line: EdBlock) {
    val name = line.text.trim().replace('\n', ' ').let { if (it.length > 22) it.take(21) + "…" else it }
    Text("לשורה ״$name״ — תמונה קטנה בסוף השורה", style = Noted.type.section, color = Noted.colors.ink3, modifier = Modifier.padding(bottom = 10.dp))
    LinePicTiles(host, overlays, line.id, Modifier.padding(bottom = 6.dp))
}

/**
 * Three tiles for a line's picture: camera, gallery and — when the clipboard holds an image —
 * paste. The clipboard one leads, in the accent, since it's the one just asked for.
 */
@Composable
fun LinePicTiles(host: MediaHost, overlays: com.ohav.noted.design.Overlays, id: String, modifier: Modifier = Modifier) {
    val clip = remember { host.clipHasImage() }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (clip) PicTile(Ph.ClipboardText, "הדבקה", lead = true) { overlays.sheet.close(); host.linePaste(id) }
        PicTile(Ph.Camera, "צילום", lead = false) { overlays.sheet.close(); host.linePic(id, camera = true) }
        PicTile(Ph.Images, "גלריה", lead = false) { overlays.sheet.close(); host.linePic(id, camera = false) }
    }
}

@Composable
private fun RowScope.PicTile(icon: ImageVector, label: String, lead: Boolean, onClick: () -> Unit) {
    val c = Noted.colors
    Column(
        Modifier
            .weight(1f)
            .press(scale = .94f, onClick = onClick)
            .background(if (lead) c.accentSoft else c.bg2, Shapes.md)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (lead) c.accent else c.ink)
        Text(label, style = Noted.type.label.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
    }
}

/** Sheet asking for an address: a new link card under the focused line. */
fun MediaHost.linkSheet(overlays: com.ohav.noted.design.Overlays, clip: String?) {
    val at = state.focused
    overlays.sheet.show("קישור") {
        LinkField(clip.orEmpty(), "הוספת קישור") { url ->
            overlays.sheet.close()
            state.insertMedia(BlockType.Link, MediaExtra.ofLink(LinkInfo(url, site = LinkPreview.host(url))), at)
            haptics.confirm()
        }
    }
}

/** Sheet asking for an address for the selected text. */
fun EditorState.inlineLinkSheet(overlays: com.ohav.noted.design.Overlays) {
    val b = current ?: return
    val sel = b.value.selection
    overlays.sheet.show("קישור לטקסט") {
        LinkField(linkAt().orEmpty(), "קישור") { url ->
            overlays.sheet.close()
            b.value = b.value.copy(selection = sel)
            focused = b.id
            setLink(url)
        }
    }
}

/** A media block inside the editor. [armed] = marked by a backspace, the next one removes it. */
@Composable
fun MediaBlock(state: EditorState, b: EdBlock, armed: Boolean) {
    val c = Noted.colors
    val host = LocalMedia.current
    val ring = Modifier.drawBehind {
        if (armed) {
            val o = Squircle(18.dp).createOutline(size, layoutDirection, this)
            drawOutline(o, c.accent, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
        }
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).then(ring).padding(if (armed) 4.dp else 0.dp)) {
        when (b.type) {
            BlockType.Images -> PicGrid(MediaExtra.pics(b.extra), onClick = { i -> host?.viewer = b.id to i })
            BlockType.Voice -> MediaExtra.voice(b.extra)?.let { VoiceTile(it) }
            BlockType.Link -> MediaExtra.link(b.extra)?.let { l ->
                val ctx = LocalContext.current
                LaunchedEffect(l.url, l.loaded) {
                    if (!l.loaded) state.patchExtra(b.id, MediaExtra.ofLink(LinkPreview.fetch(ctx.applicationContext, l.url)))
                }
                LinkCard(l)
            }
            BlockType.Draw -> MediaExtra.drawing(b.extra)?.let { d ->
                DrawingView(d, Modifier.press(scale = .98f) { host?.editDrawing(b.id) })
            }
            BlockType.Place -> MediaExtra.place(b.extra)?.let { p ->
                val ctx = LocalContext.current
                val overlays = com.ohav.noted.design.LocalOverlays.current
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                com.ohav.noted.ui.places.PlaceBlockCard(p) {
                    val app = ctx.applicationContext as com.ohav.noted.NotedApp
                    host?.let { h -> com.ohav.noted.ui.places.placeBlockSheet(app, overlays, h.toasts, scope, state, b.id, p) }
                        ?: com.ohav.noted.ui.places.navigate(ctx, p)
                }
            }
            BlockType.Pdf -> MediaExtra.pdf(b.extra)?.let { com.ohav.noted.ui.media.PdfCard(it) }
            else -> Unit
        }
    }
}

/** Full-screen media layers over the editor. */
@Composable
fun MediaOverlays(host: MediaHost) {
    host.drawing?.let { req ->
        val ctx = LocalContext.current.applicationContext
        val file = req.blockId?.let { id -> host.state.blocks.firstOrNull { it.id == id } }?.let { MediaExtra.drawing(it.extra)?.strokes }
        val initial by androidx.compose.runtime.produceState<List<PenStroke>?>(if (file == null) emptyList() else StrokeFile.cached(file), req) {
            if (value == null && file != null) value = StrokeFile.load(ctx, file)
        }
        initial?.let { init ->
            DrawPad(init, LocalPaper.current.takeOrElse { Noted.colors.surface }, onClose = { host.drawing = null }, onDone = { host.saveDrawing(req, it) })
        }
    }
    val v = host.viewer ?: return
    val b = host.state.blocks.firstOrNull { it.id == v.first }
    if (b == null) { androidx.compose.runtime.LaunchedEffect(v) { host.viewer = null }; return }
    ImageViewer(
        pics = MediaExtra.pics(b.extra),
        start = v.second,
        onClose = { host.viewer = null },
        onRemove = { i ->
            host.state.removePic(b.id, i)
            host.toasts.show("התמונה הוסרה", Ph.Trash, action = "ביטול", millis = 4000) { host.state.undo() }
        },
    )
}

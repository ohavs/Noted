package com.ohav.noted.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.ohav.noted.NotedApp
import com.ohav.noted.design.BtnKind
import com.ohav.noted.design.Btn
import com.ohav.noted.design.IconButton
import com.ohav.noted.design.LocalOverlays
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Overlays
import com.ohav.noted.design.Ph
import com.ohav.noted.design.Shapes
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.VSpace
import com.ohav.noted.design.press
import com.ohav.noted.sync.Linked
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/*
 * Settings → account → "Linked devices" (like WhatsApp's): the computers signed in to this account
 * through a QR code (the Windows app or the site). Scan to link one, name each so they're told
 * apart, disconnect any of them — it is signed out on the spot and wipes its copy.
 */

/** The row in the account card; opens the sheet. */
@Composable
fun LinkedRow(app: NotedApp, toasts: ToastState) {
    val c = Noted.colors
    val t = Noted.type
    val overlays = LocalOverlays.current
    val uid = app.account.user.collectAsState().value?.uid ?: return
    val list by remember(uid) { Linked.devices(uid) }.collectAsState(initial = emptyList())
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md)
            .press(scale = .98f) { openLinked(overlays, toasts, uid) }
            .padding(vertical = 14.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ph.Desktop, null, Modifier.size(20.dp), tint = c.ink2)
        Spacer(Modifier.width(12.dp))
        Text("מכשירים מקושרים", style = t.body, color = c.ink, modifier = Modifier.weight(1f))
        Text(if (list.isEmpty()) "קישור מחשב" else "${list.size}", style = t.label, color = c.ink3)
    }
}

fun openLinked(overlays: Overlays, toasts: ToastState, uid: String, start: String? = null) {
    overlays.sheet.show("מכשירים מקושרים") { LinkedSheet(uid, toasts, start) }
}

private sealed interface Pane {
    data object List : Pane
    data class Approve(val w: Linked.Waiting) : Pane
}

@Composable
private fun LinkedSheet(uid: String, toasts: ToastState, start: String?) {
    val haptics = Noted.haptics
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var pane by remember { mutableStateOf<Pane>(Pane.List) }
    var checking by remember { mutableStateOf(false) }

    suspend fun open(id: String) {
        checking = true
        val w = Linked.pair(id)
        checking = false
        if (w == null) { haptics.reject(); toasts.show("הקוד כבר לא בתוקף — מרעננים אותו במחשב וסורקים שוב", Ph.WarningCircle, millis = 4200) }
        else { haptics.confirm(); pane = Pane.Approve(w) }
    }
    LaunchedEffect(start) { if (start != null) open(start) }

    fun scan() {
        scope.launch {
            val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            val raw = try { GmsBarcodeScanning.getClient(ctx, opts).startScan().await().rawValue } catch (e: Exception) { null } ?: return@launch
            val id = Linked.idOf(raw)
            if (id == null) { haptics.reject(); toasts.show("זה לא קוד של noted", Ph.WarningCircle); return@launch }
            open(id)
        }
    }

    AnimatedContent(
        targetState = pane,
        transitionSpec = { (fadeIn(Motion.glide()) + scaleIn(Motion.glide(), initialScale = .97f)) togetherWith fadeOut(Motion.glide()) },
        label = "linkedPane",
    ) { p ->
        when (p) {
            Pane.List -> ListPane(uid, toasts, checking) { scan() }
            is Pane.Approve -> ApprovePane(p.w, toasts, onDone = { pane = Pane.List })
        }
    }
}

// ------------------------------------------------------------------ the list

@Composable
private fun ListPane(uid: String, toasts: ToastState, checking: Boolean, onScan: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val list by remember(uid) { Linked.devices(uid) }.collectAsState(initial = null)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    var editing by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().animateContentSize(Motion.glide())) {
        Text(
            "מחברים את noted במחשב — באפליקציה ל-Windows או באתר — בסריקת הקוד שמופיע שם. בלי להקליד אימייל או סיסמה במחשב, ומנתקים מכאן מתי שרוצים.",
            style = t.body, color = c.ink2,
        )
        VSpace(16.dp)
        Btn(if (checking) "בודק את הקוד…" else "קישור מכשיר", Modifier.fillMaxWidth(), icon = Ph.QrCode, kind = BtnKind.Dark) { if (!checking) onScan() }
        VSpace(22.dp)
        val l = list
        when {
            l == null -> Unit
            l.isEmpty() -> Empty()
            else -> {
                Text("מחוברים לחשבון", style = t.section, color = c.ink2, modifier = Modifier.padding(bottom = 6.dp))
                l.forEachIndexed { i, d ->
                    DeviceRow(d, now, editing == d.id, last = i == l.lastIndex, toasts, onEdit = { editing = if (editing == d.id) null else d.id }, onSaved = { editing = null })
                }
            }
        }
        VSpace(8.dp)
    }
}

@Composable
private fun Empty() {
    val c = Noted.colors
    val t = Noted.type
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(Shapes.md).background(c.bg2), contentAlignment = Alignment.Center) {
            Icon(Ph.Desktop, null, Modifier.size(30.dp), tint = c.ink3)
        }
        VSpace(12.dp)
        Text("אין מכשירים מקושרים", style = t.bodyStrong, color = c.ink)
        VSpace(4.dp)
        Text("מחשב שתחברו יופיע כאן, עם השם שתבחרו לו.", style = t.caption, color = c.ink2)
    }
}

private fun iconOf(d: Linked.Device): ImageVector = if (d.platform == "windows") Ph.Desktop else Ph.Globe

private fun seen(at: Long, now: Long): String {
    val m = ((now - at) / 60_000).toInt()
    return when {
        at == 0L -> ""
        m < 25 -> "פעיל עכשיו" // a linked computer stamps itself every 20 minutes
        m < 60 -> "לפני $m דק׳"
        m < 24 * 60 -> "לפני ${m / 60} שע׳"
        m < 2 * 24 * 60 -> "אתמול"
        else -> "לפני ${m / (24 * 60)} ימים"
    }
}

@Composable
private fun DeviceRow(d: Linked.Device, now: Long, editing: Boolean, last: Boolean, toasts: ToastState, onEdit: () -> Unit, onSaved: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val overlays = LocalOverlays.current
    val scope = rememberCoroutineScope()
    val active = now - d.lastSeen < 25 * 60_000
    Column(Modifier.fillMaxWidth().animateContentSize(Motion.glide())) {
        Row(
            Modifier.fillMaxWidth().clip(Shapes.md).press(scale = .98f, onClick = onEdit).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(48.dp).clip(Shapes.md).background(if (active) c.accentSoft else c.bg2), contentAlignment = Alignment.Center) {
                Icon(iconOf(d), null, Modifier.size(24.dp), tint = if (active) c.accent else c.ink2)
            }
            Column(Modifier.weight(1f)) {
                Text(d.name.ifBlank { "מחשב" }, style = t.bodyStrong, color = c.ink, maxLines = 1)
                val what = if (d.platform == "windows") "noted ל-Windows" else d.agent.ifBlank { "דפדפן" }
                Text(listOf(seen(d.lastSeen, now), what).filter { it.isNotBlank() }.joinToString(" · "), style = t.caption, color = if (active) c.accent else c.ink2, maxLines = 1)
            }
            IconButton(Ph.LinkBreak, "ניתוק", tint = c.danger) {
                scope.launch {
                    val ok = overlays.dialog.confirm(
                        title = "לנתק את \"${d.name.ifBlank { "המחשב" }}\"?",
                        text = "המחשב יתנתק מהחשבון מיד, והעותק של הפתקים שנשמר בו יימחק. אפשר לחבר אותו שוב בסריקת קוד.",
                        icon = Ph.LinkBreak, danger = true, confirm = "ניתוק", cancel = "ביטול",
                    )
                    if (!ok) return@launch
                    try {
                        Linked.remove(d.id)
                        haptics.confirm()
                        toasts.show("\"${d.name.ifBlank { "המחשב" }}\" נותק", Ph.LinkBreak)
                    } catch (e: Exception) {
                        haptics.reject()
                        toasts.show("הניתוק לא הצליח — בדקו את החיבור", Ph.WarningCircle)
                    }
                }
            }
        }
        if (editing) {
            NameField(d.name, "שמירה") { name ->
                scope.launch {
                    try { Linked.rename(d.id, name); haptics.confirm(); toasts.show("השם עודכן", Ph.CheckCircleFill); onSaved() }
                    catch (e: Exception) { haptics.reject(); toasts.show("לא נשמר — בדקו את החיבור", Ph.WarningCircle) }
                }
            }
            VSpace(10.dp)
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    }
}

/** A name for the device, and its button. */
@Composable
private fun NameField(initial: String, action: String, autoFocus: Boolean = true, onSave: (String) -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (autoFocus) runCatching { focus.requestFocus() } }
    val ok = text.isNotBlank()
    val save = { if (ok) onSave(text.trim()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.weight(1f).height(56.dp).clip(Shapes.md).background(c.bg2).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (text.isEmpty()) Text("שם המכשיר", style = t.field.copy(fontWeight = FontWeight.SemiBold), color = c.ink3)
            BasicTextField(
                value = text, onValueChange = { if (it.length <= 40) text = it }, singleLine = true,
                textStyle = t.field.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        val a by animateFloatAsState(if (ok) 1f else .4f, Motion.glide(), label = "nameOk")
        Btn(action, Modifier.graphicsLayer { alpha = a }, kind = BtnKind.Accent) { save() }
    }
}

// ------------------------------------------------------------------ approving a scanned code

@Composable
private fun ApprovePane(w: Linked.Waiting, toasts: ToastState, onDone: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(w.suggested) }
    var busy by remember { mutableStateOf(false) }

    fun approve() {
        if (busy || name.isBlank()) return
        busy = true
        scope.launch {
            val err = Linked.approve(w.id, name)
            busy = false
            if (err == null) { haptics.confirm(); toasts.show("\"${name.trim()}\" מחובר", Ph.CheckCircleFill); onDone() }
            else { haptics.reject(); toasts.show(err, Ph.WarningCircle, millis = 4200) }
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(Shapes.md).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(if (w.platform == "windows") Ph.Desktop else Ph.Globe, null, Modifier.size(36.dp), tint = c.accent)
        }
        VSpace(14.dp)
        Text("לחבר את המחשב לחשבון?", style = t.title, color = c.ink)
        VSpace(4.dp)
        Text(
            if (w.platform == "windows") "noted ל-Windows${if (w.host.isNotBlank()) " · ${w.host}" else ""}" else w.agent.ifBlank { "דפדפן" },
            style = t.caption, color = c.ink2,
        )
        VSpace(20.dp)
        Text("איך לקרוא לו?", style = t.section, color = c.ink2, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
        Box(
            Modifier.fillMaxWidth().height(56.dp).clip(Shapes.md).background(c.bg2).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (name.isEmpty()) Text("למשל: המחשב בעבודה", style = t.field.copy(fontWeight = FontWeight.SemiBold), color = c.ink3)
            BasicTextField(
                value = name, onValueChange = { if (it.length <= 40) name = it }, singleLine = true,
                textStyle = t.field.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { approve() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VSpace(12.dp)
        Row(Modifier.fillMaxWidth().clip(Shapes.md).background(c.bg2).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
            Icon(Ph.ShieldCheck, null, Modifier.padding(top = 1.dp).size(18.dp), tint = c.ink2)
            Spacer(Modifier.width(10.dp))
            Text("המחשב יראה ויערוך את הפתקים שלך עד שתנתקו אותו מכאן. אם לא אתם סרקתם את הקוד — לא לאשר.", style = t.caption, color = c.ink2)
        }
        VSpace(18.dp)
        val a by animateFloatAsState(if (name.isNotBlank() && !busy) 1f else .45f, Motion.glide(), label = "approveOk")
        Btn(if (busy) "מחבר…" else "חיבור המחשב", Modifier.fillMaxWidth().graphicsLayer { alpha = a }, icon = Ph.Check, kind = BtnKind.Accent) { approve() }
        VSpace(4.dp)
        Btn("ביטול", Modifier.fillMaxWidth(), kind = BtnKind.Quiet) { if (!busy) onDone() }
        VSpace(6.dp)
    }
}

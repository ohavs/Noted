package com.ohav.noted.ui.editor

import com.ohav.noted.data.shareInfo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ohav.noted.NotedApp
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.Blocks
import com.ohav.noted.sync.Merge
import com.ohav.noted.data.NoteEntity
import com.ohav.noted.design.LocalOverlays
import com.ohav.noted.design.Shapes
import com.ohav.noted.ui.places.placeSheet
import com.ohav.noted.design.Motion
import com.ohav.noted.design.NoteColor
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Ph
import com.ohav.noted.design.SheetRow
import com.ohav.noted.design.Shadows
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.press
import com.ohav.noted.design.pressLong
import com.ohav.noted.design.softShadow
import com.ohav.noted.design.ShadowFrame
import com.ohav.noted.design.lerpShadow
import com.ohav.noted.design.fade
import com.ohav.noted.data.ReminderEntity
import com.ohav.noted.data.Repeat
import com.ohav.noted.ui.home.fmtRel
import com.ohav.noted.ui.reminders.Detect
import com.ohav.noted.ui.reminders.LocalRemind
import com.ohav.noted.ui.reminders.LocalReminders
import com.ohav.noted.ui.reminders.chip
import com.ohav.noted.ui.reminders.openReminderPicker
import com.ohav.noted.ui.reminders.LocalPlaceChips
import com.ohav.noted.ui.reminders.LocalRemindPlace
import kotlinx.coroutines.delay
import androidx.compose.ui.text.input.getSelectedText
import com.ohav.noted.data.foreign
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import com.ohav.noted.ui.home.NoteCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.math.min

/**
 * Which note the editor shows and where it grew from. The editor is a container transform:
 * it opens out of the card's bounds and folds back into wherever that card is now. The
 * transform can also be held by a finger — pulling an open card up, or the page down from its
 * top — and is released with the finger's velocity.
 */
@Stable
/** Quick-create modes: how a new note from the widget opens (MainActivity.EXTRA_NEW_MODE). */
object Start {
    const val TEXT = "text"
    const val LIST = "list"
    const val VOICE = "voice"
    const val CAMERA = "camera"
    const val REMIND = "remind"
    /** A note from a template: the cursor waits in its first empty row. */
    const val TEMPLATE = "template"
}

class EditorNav {
    var note by mutableStateOf<NoteEntity?>(null)
        private set
    var from by mutableStateOf(Rect.Zero)
    var fresh = false
        private set

    /** The new note came from a template: left as it came, it goes away like an empty one. */
    var template = false
        private set

    /** Written from "all notes": it landed in the first category by itself, so the page says where (and lets it move). */
    var askCat = false
        private set
    var closing by mutableStateOf(false)
    val p = Animatable(0f)

    /** The finger drives [p] right now. */
    var held by mutableStateOf(false)
        private set

    /** A finger let go: settle open or shut, with its velocity (p/s). Identity-keyed on purpose. */
    internal class Release(val open: Boolean, val velocity: Float)

    internal var release by mutableStateOf<Release?>(null)

    /** False once the note is gone (trashed from the editor): nothing to fold back into. */
    internal var toCard = true

    /** The card's rect as of the last frame, for the card face drawn inside the transform. */
    internal var rectNow = Rect.Zero

    /** Where the note's card is on screen right now (home provides it), tracked every frame. */
    var cardRect: ((String) -> Rect?)? = null

    val openId: String? get() = note?.id

    /** What to start once the page is up (the quick-create widget): see [Start]. Consumed by the page. */
    internal var start: String? = null

    /**
     * Asked before a note opens. False = not now: it calls [retry] once it may (a locked note,
     * after the code or a fingerprint).
     */
    var gate: ((NoteEntity, retry: () -> Unit) -> Boolean)? = null

    fun open(n: NoteEntity, rect: Rect?, fresh: Boolean = false, held: Boolean = false, start: String? = null, askCat: Boolean = false): Boolean {
        if (note != null) return false
        val g = gate
        if (g != null && !g(n) { open(n, rect, fresh, false, start, askCat) }) return false
        this.askCat = askCat
        note = n
        this.start = start
        from = rect ?: Rect.Zero
        rectNow = from
        this.fresh = fresh
        template = fresh && start == Start.TEMPLATE
        this.held = held
        closing = false
        toCard = true
        release = null
        return true
    }

    /** Finger-driven progress: 0 = the card, 1 = the full page. Applied synchronously. */
    fun drag(scope: CoroutineScope, f: Float) {
        held = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) { p.snapTo(f.coerceIn(0f, 1f)) }
    }

    fun letGo(open: Boolean, velocity: Float) {
        if (!held) return
        held = false
        release = Release(open, velocity)
    }

    internal fun target(): Rect? = if (toCard) note?.id?.let { cardRect?.invoke(it) } else null

    internal fun finish() {
        note = null
        closing = false
        held = false
        release = null
    }
}

@Composable
fun EditorHost(app: NotedApp, nav: EditorNav, toasts: ToastState) {
    val n = nav.note ?: return
    val c = Noted.colors
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val overlays = LocalOverlays.current
    val haptics = Noted.haptics
    val state = remember(n.id) { EditorState(n.id, n.title, Blocks.parse(n.blocks)) }
    // only this note's row: other notes saving never recompose the editor
    val live by remember(n.id) {
        app.notes.one(n.id).distinctUntilChanged()
    }.collectAsState(initial = n)
    val color = NoteColor.of(live?.color ?: n.color)
    val bg = animateColorAsState(c.note(color), Motion.glide(), label = "edBg")
    val cats by app.notes.categories.collectAsState(initial = emptyList())
    val tree = remember(cats) { com.ohav.noted.data.CatTree(cats) }
    fun moveTo(k: com.ohav.noted.data.CategoryEntity) {
        app.scope.launch { app.notes.move(listOf(n.id), k.id) }
    }
    val me = app.account.user.collectAsState().value?.uid
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(n.id) {
        com.ohav.noted.sync.Push.viewing = n.id
        if (app.account.available) com.ohav.noted.sync.Push.clear(ctx, n.id)
        com.ohav.noted.sync.News.seen(n.id)
        onDispose { com.ohav.noted.sync.News.seen(n.id); if (com.ohav.noted.sync.Push.viewing == n.id) com.ohav.noted.sync.Push.viewing = null }
    }
    // a locked note stays out of the recents thumbnail and screenshots while it's open
    androidx.compose.runtime.DisposableEffect(n.id) {
        val w = (ctx as? android.app.Activity)?.window
        val secure = app.privacy.locked(n.id)
        if (secure) w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (secure) w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(live?.share, me) {
        state.share = live?.shareInfo ?: com.ohav.noted.data.Share.None
        state.me = me
    }

    LaunchedEffect(n.id) {
        if (nav.held) return@LaunchedEffect
        nav.p.animateTo(1f, Motion.glide())
    }
    LaunchedEffect(n.id) {
        val start = nav.start
        snapshotFlow { nav.held }.first { !it }
        delay(260)
        if (nav.closing) return@LaunchedEffect
        when (start) {
            // a new list: straight into its first row
            Start.LIST -> state.blocks.firstOrNull()?.let { state.pendingFocus = it.id to 0 }
            Start.TEMPLATE -> state.blocks.firstOrNull { it.type in LIST_TYPES + BlockType.P && it.text.isBlank() }
                ?.let { state.pendingFocus = it.id to 0 } ?: runCatching { state.titleFocus.requestFocus() }
            // recording / camera / reminder take the screen: no keyboard under them
            Start.VOICE, Start.CAMERA, Start.REMIND -> Unit
            else -> if (nav.fresh || state.isEmpty) runCatching { state.titleFocus.requestFocus() }
        }
    }
    // the caret went on to another line: a list row left there empty goes
    LaunchedEffect(state) {
        var last: String? = null
        snapshotFlow { state.focused }.collect { now ->
            if (now == null) return@collect
            val prev = last
            last = now
            if (prev != null && prev != now) state.dropIfEmpty(prev)
        }
    }
    // a new note getting a title that's already taken: offer the note that has it
    var twinOff by remember(n.id) { mutableStateOf<String?>(null) }
    val twin by produceState<NoteEntity?>(null, n.id) {
        if (!nav.fresh || state.readOnly) return@produceState
        combine(
            snapshotFlow { Triple(state.title.text, state.blocks.all { it.type in TEXT_TYPES && it.text.isBlank() }, twinOff) },
            app.notes.notes,
        ) { (t, blank, off), list ->
            if (!blank || state.shop || Twins.norm(t) == off) null else Twins.of(t, n.id, list) { app.privacy.locked(it) }
        }.distinctUntilChanged { a, b -> a?.id == b?.id && a?.title == b?.title }.collect { value = it }
    }
    /** Go to the note that already has this title; the new one was only its copy and goes. */
    fun jumpTo(t: NoteEntity) {
        if (nav.closing) return
        nav.closing = true
        keyboard?.hide()
        focus.clearFocus(force = true)
        nav.toCard = false
        state.discarded = true
        app.scope.launch {
            if (app.reminders.get(n.id) != null || app.places.reminder(n.id) != null) {
                val (title, blocks) = state.content()
                app.notes.saveMerged(n.id, state.base, title, blocks)
            } else app.sync.discard(n.id)
        }
        scope.launch {
            nav.p.animateTo(0f, Motion.glide(0.002f))
            nav.finish()
            nav.open(t, nav.cardRect?.invoke(t.id))
        }
    }
    fun remindAt(blockId: String, line: String?, place: Boolean) {
        keyboard?.hide()
        // the line must exist in the stored note before its reminder can ring
        if (state.version > 0) {
            val (title, blocks) = state.content()
            val base = state.base
            app.scope.launch { app.notes.saveMerged(n.id, base, title, blocks) }
        }
        openReminderPicker(app, overlays, toasts, scope, n.id, blockId, line, startPlace = place)
    }
    val remind: (String, String?) -> Unit = { blockId, line -> remindAt(blockId, line, false) }
    val remindPlace: (String, String?) -> Unit = { blockId, line -> remindAt(blockId, line, true) }
    // "מחר ב-5" typed into the note → offer a reminder, once per phrase
    LaunchedEffect(state) {
        val offered = state.blocks.mapNotNull { Detect.find(it.text)?.phrase }.toMutableSet()
        snapshotFlow { state.current?.text }.drop(1).collectLatest { text ->
            delay(1200)
            val hit = text?.let { Detect.find(it) } ?: return@collectLatest
            if (!offered.add(hit.phrase)) return@collectLatest
            if (app.reminders.get(n.id) != null) return@collectLatest
            val at = hit.at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            toasts.show("להזכיר ${fmtRel(at)}?", Ph.Sparkle, action = "כן", millis = 5000) {
                app.scope.launch { app.reminders.set(n.id, "", hit.at, Repeat.None) }
                toasts.show("תזכורת נקבעה · ${fmtRel(at)}", Ph.BellRinging)
            }
        }
    }
    // autosave on every pause in typing; merged onto whatever the note became meanwhile
    LaunchedEffect(state) {
        snapshotFlow { state.version }.drop(1).collectLatest {
            delay(400)
            val mine = state.content()
            val stored = app.notes.saveMerged(n.id, state.base, mine.first, mine.second)
            state.base = stored
            if (stored != mine) state.absorb(stored.first, stored.second)
        }
    }
    // the note changed under the editor (another device, a notification action): show it in place
    LaunchedEffect(state) {
        snapshotFlow { live }.collect { l ->
            if (l == null) return@collect
            val stored = l.title to Blocks.parse(l.blocks)
            if (stored == state.base) return@collect
            val mine = state.content()
            val merged = Merge.pick(state.base.first, mine.first, stored.first) to Merge.blocks(state.base.second, mine.second, stored.second)
            state.base = stored
            if (merged != mine) state.absorb(merged.first, merged.second)
        }
    }
    // gone from this device while open (left, removed, or the owner trashed it)
    LaunchedEffect(state) {
        snapshotFlow { live == null }.drop(1).collect { missing ->
            if (!missing || nav.closing) return@collect
            delay(300)
            if (app.notes.get(n.id) == null && !nav.closing) {
                nav.toCard = false
                nav.closing = true
                keyboard?.hide()
                nav.p.animateTo(0f, Motion.glide(0.002f))
                nav.finish()
                toasts.show("הפתק כבר לא משותף איתך", Ph.UsersThree)
            }
        }
    }
    DisposableEffect(state) {
        onDispose {
            if (!state.discarded && !nav.closing) state.prune()
            if (!state.discarded) state.flushSink()
            if (state.version > 0 && !state.discarded) {
                val (title, blocks) = state.content()
                val base = state.base
                app.scope.launch { app.notes.saveMerged(n.id, base, title, blocks) }
            }
        }
    }

    fun close(velocity: Float = 0f) {
        if (nav.closing) return
        nav.closing = true
        keyboard?.hide()
        focus.clearFocus(force = true)
        // rows added and left empty don't outlive the editor
        state.prune()
        // a new note left empty isn't kept: it shrinks away instead of landing on a card
        val sh = live?.shareInfo
        val discard = nav.fresh && (state.isEmpty || nav.template && !state.changedSinceOpen) && (sh == null || sh.isOwner && (!sh.shared || sh.folder.isNotEmpty()))
        val changed = state.changedSinceOpen && !discard
        if (discard) {
            nav.toCard = false
            state.discarded = true
            app.scope.launch {
                if (app.reminders.get(n.id) != null || app.places.reminder(n.id) != null) {
                    val (title, blocks) = state.content()
                    app.notes.saveMerged(n.id, state.base, title, blocks)
                } else app.sync.discard(n.id)
            }
        } else {
            state.flushSink()
        }
        if (!discard && state.version > 0) {
            val (title, blocks) = state.content()
            val base = state.base
            app.scope.launch { app.notes.saveMerged(n.id, base, title, blocks) }
        }
        val t = if (discard) null else nav.target()
        if (t != null) nav.from = t else if (nav.fresh) nav.toCard = false
        scope.launch {
            nav.p.animateTo(0f, Motion.glide(0.002f), initialVelocity = velocity)
            nav.finish()
            if (changed) toasts.show("נשמר", Ph.CheckCircleFill, millis = 1400)
        }
    }

    // a finger let go: settle the way it was heading
    LaunchedEffect(nav.release) {
        val r = nav.release ?: return@LaunchedEffect
        val v = r.velocity
        if (r.open) nav.p.animateTo(1f, Motion.glide(), initialVelocity = v) else close(v)
    }

    fun share() {
        keyboard?.hide()
        focus.clearFocus()
        com.ohav.noted.ui.share.openShareSheet(app, overlays, toasts, scope, n.id, onLeft = { nav.toCard = false; close() })
    }

    /** ⋮ → category: the same list as "move to…" at home; the page stays open. */
    fun pickCategory() {
        overlays.sheet.show("להעביר ל…") {
            val now = (live ?: n).categoryId
            tree.flat.filterNot { it.foreign && it.shareInfo.readOnly }.forEach { k ->
                SheetRow(com.ohav.noted.ui.categories.CatIcons.of(k.icon), k.name, end = if (k.id == now) "כאן עכשיו" else null, inset = k.id in tree.parentOf) {
                    overlays.sheet.close()
                    if (k.id != now) {
                        moveTo(k)
                        toasts.show("עבר ל״${k.name}״", com.ohav.noted.ui.categories.CatIcons.of(k.icon))
                    }
                }
            }
        }
    }

    fun saveTemplate() {
        val (title, blocks) = state.content()
        val row = live ?: n
        com.ohav.noted.ui.templates.openSaveTemplate(app, overlays, toasts, title, blocks, NoteColor.of(row.color), row.categoryId)
    }

    fun menu() {
        keyboard?.hide()
        overlays.sheet.show("הפתק") {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NoteColor.entries.forEach { col ->
                    val on = col == color
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .press(scale = .88f) {
                                scope.launch { app.notes.setColor(listOf(n.id), col) }
                            }
                            .clip(Squircle(14.dp))
                            .background(c.note(col))
                            .drawBehind {
                                if (on) {
                                    val o = Squircle(14.dp).createOutline(size, layoutDirection, this)
                                    drawOutline(o, c.ink, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
                                }
                            },
                    )
                }
            }
            val hereCat = tree.flat.firstOrNull { it.id == (live ?: n).categoryId }
            if (live?.shareInfo?.readOnly != true) SheetRow(com.ohav.noted.ui.categories.CatIcons.of(hereCat?.icon.orEmpty()), "החלפת קטגוריה", end = hereCat?.name) {
                overlays.sheet.close()
                scope.launch { delay(180); pickCategory() }
            }
            SheetRow(Ph.UsersThree, "שיתוף", end = live?.shareInfo?.takeIf { it.shared }?.let { "${it.members.size} משתתפים" }) {
                overlays.sheet.close()
                scope.launch { delay(180); share() }
            }
            val inShade = com.ohav.noted.reminders.Shade.note(n.id) in com.ohav.noted.reminders.Shade.held.value
            SheetRow(if (inShade) Ph.NotificationFill else Ph.Notification, if (inShade) "הסרה מחלון ההתראות" else "הצמדה לחלון ההתראות") {
                overlays.sheet.close()
                com.ohav.noted.ui.home.toggleShade(app, toasts, live ?: n)
            }
            if (live?.shareInfo?.readOnly != true) SheetRow(Ph.ShoppingCart, if (state.shop) "חזרה לפתק רגיל" else "המרה לרשימת קניות") {
                overlays.sheet.close()
                val on = !state.shop
                state.setShop(on)
                haptics.confirm()
                if (on) toasts.show("כל מוצר עבר למחלקה שלו", Ph.ShoppingCart, action = "ביטול", millis = 4000) { state.undo() }
                else toasts.show("חזר לפתק רגיל", Ph.ShoppingCart, action = "ביטול", millis = 4000) { state.undo() }
            }
            if (state.shop && !state.readOnly) SheetRow(Ph.ListBullets, "מחלקות הקניות") {
                overlays.sheet.close()
                scope.launch { delay(180); deptsSheet(overlays, state, toasts) }
            }
            // everything that takes the note somewhere else, behind one row
            SheetRow(Ph.Export, "ייצוא, העתקה ותבנית") {
                overlays.sheet.close()
                scope.launch {
                    delay(180)
                    com.ohav.noted.ui.export.openExportSheet(app, overlays, toasts, scope, onTemplate = ::saveTemplate) {
                        val (title, blocks) = state.content()
                        val row = live ?: n
                        com.ohav.noted.backup.NoteExport.Doc(
                            title, blocks, NoteColor.of(row.color),
                            app.notes.categoriesNow().firstOrNull { it.id == row.categoryId }?.name.orEmpty(),
                            row.updatedAt,
                        )
                    }
                }
            }
            SheetRow(Ph.ArrowCounterClockwise, "ביטול כל השינויים מהפתיחה") {
                overlays.sheet.close()
                if (!state.changedSinceOpen) { toasts.show("אין שינויים לבטל", Ph.Info); return@SheetRow }
                scope.launch {
                    val ok = overlays.dialog.confirm(
                        title = "לחזור לגרסה מהפתיחה?",
                        text = "כל מה שנכתב מאז שנפתח הפתק יימחק. אפשר לבטל עם ״ברירה״.",
                        icon = Ph.ArrowCounterClockwise, danger = true,
                        confirm = "חזרה לגרסה", cancel = "השאר",
                    )
                    if (ok) state.revertAll()
                }
            }
            SheetRow(Ph.ClockCounterClockwise, "גרסאות קודמות") {
                overlays.sheet.close()
                scope.launch { delay(180); openHistory(app, overlays, toasts, scope, state) }
            }
            SheetRow(Ph.Trash, "העברה לסל", danger = true, last = true) {
                overlays.sheet.close()
                app.scope.launch { app.notes.trash(listOf(n.id)) }
                nav.toCard = false
                close()
                toasts.show("הפתק הועבר לסל המחזור", Ph.Trash, action = "ביטול", millis = 5000) {
                    app.scope.launch { app.notes.restore(listOf(n.id)) }
                }
            }
        }
    }

    BackHandler { close() }

    // Every frame of the transform is layout + draw only: nothing here reads p during composition.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val density = LocalDensity.current
        val fullW = constraints.maxWidth
        val fullH = constraints.maxHeight
        val fab = with(density) {
            // no card to grow from: rise from the + button's corner
            Rect(Offset(30.dp.toPx(), fullH - 190.dp.toPx()), androidx.compose.ui.geometry.Size(66.dp.toPx(), 66.dp.toPx()))
        }
        val fromCard = nav.from.width > 1f
        val cardShadow = Shadows.card(c.isDark)
        val floatShadow = Shadows.float(c.isDark)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = nav.p.value.coerceIn(0f, 1f) * .5f }
                .background(c.scrim),
        )
        Box(
            Modifier
                // going to the trash: nothing to land on, so the folding page shrinks away and fades
                // on its last stretch, shadow and all, instead of vanishing at the card's size
                .graphicsLayer {
                    if (nav.toCard || !nav.closing) return@graphicsLayer
                    val e = (nav.p.value / .5f).coerceIn(0f, 1f)
                    alpha = e
                    val k = .6f + .4f * e
                    scaleX = k; scaleY = k
                    val r = nav.rectNow
                    if (fullW > 0 && fullH > 0) transformOrigin = TransformOrigin(r.center.x / fullW, r.center.y / fullH)
                }
                .layout { m, _ ->
                    val p = nav.p.value
                    // folding back (or held by a finger): follow the card live, it may still be moving
                    val r = (if (nav.closing || nav.held) nav.target() else null) ?: nav.from.takeIf { fromCard } ?: fab
                    nav.rectNow = r
                    fun lerp(a: Float, b: Float) = a + (b - a) * p
                    val w = lerp(r.width, fullW.toFloat()).roundToInt().coerceAtLeast(1)
                    val h = lerp(r.height, fullH.toFloat()).roundToInt().coerceAtLeast(1)
                    val pl = m.measure(Constraints.fixed(w, h))
                    // absolute placement: x is a left edge in every layout direction
                    layout(fullW, fullH) { pl.place(lerp(r.left, 0f).roundToInt(), lerp(r.top, 0f).roundToInt()) }
                }
                // the card's own shadow at the ends (so landing in the stack changes nothing), a
                // floating one in flight, gone on the full page — never an elevation outline that pops
                .softShadow {
                    val p = nav.p.value.coerceIn(0f, 1f)
                    val k = 1f - p
                    if (k <= 0f) return@softShadow null
                    val landing = fromCard && nav.toCard
                    val sh = lerpShadow(cardShadow, floatShadow, min(1f, p * 3f))
                        .fade(min(1f, k * 3f) * (if (landing) 1f else min(1f, p * 4f)))
                    ShadowFrame(sh, 30.dp * k, bg.value)
                }
                .graphicsLayer {
                    val k = (1f - nav.p.value).coerceIn(0f, 1f)
                    shape = if (k > 0f) Squircle(30.dp * k) else RectangleShape
                    clip = true
                }
                .drawBehind { drawRect(bg.value) }
                // the page owns every touch inside it, gaps included
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        ) {
            // the card's own face, at the card's size, fades as the page grows out of it
            val face by remember { derivedStateOf { nav.p.value < .4f } }
            if (face && fromCard && nav.toCard && (nav.closing || nav.held || !nav.fresh)) {
                CardFace(live ?: n, nav, Modifier.graphicsLayer {
                    alpha = (1f - nav.p.value * 3.2f).coerceIn(0f, 1f)
                    // fade by modulating each draw instead of an offscreen copy every frame
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                })
            }
            Box(
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .layout { m, _ ->
                        val pl = m.measure(Constraints.fixed(fullW, fullH))
                        layout(fullW, fullH) { pl.placeRelative(0, 0) }
                    }
                    .graphicsLayer {
                        alpha = ((nav.p.value - .22f) / .6f).coerceIn(0f, 1f)
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                    },
            ) {
                CompositionLocalProvider(LocalPaper provides c.note(color), LocalRemind provides remind, LocalRemindPlace provides remindPlace) {
                    EditorPage(
                        state, nav,
                        onBack = { close() }, onMenu = ::menu, onShare = ::share,
                        onPin = { com.ohav.noted.ui.home.toggleShade(app, toasts, live ?: n) },
                        onPull = { f -> if (!nav.held) { keyboard?.hide(); focus.clearFocus() }; nav.drag(scope, f) },
                        onRelease = { open, v -> nav.letGo(open, v) },
                        toasts = toasts,
                        catLine = { if (nav.askCat && live?.shareInfo?.readOnly != true) CategoryLine(tree, live?.categoryId ?: n.categoryId, ::moveTo) },
                        twinLine = { TwinCard(twin, ::jumpTo) { twinOff = Twins.norm(state.title.text) } },
                        createdAt = n.createdAt,
                    )
                }
            }
        }
    }
}

/** The home card exactly as it sits in the stack (open), so the transform starts and ends on it. */
@Composable
private fun CardFace(n: NoteEntity, nav: EditorNav, modifier: Modifier) {
    val blocks = remember(n.blocks) { Blocks.parse(n.blocks) }
    var full by remember { mutableStateOf(0) }
    Box(
        modifier.layout { m, cons ->
            val r = nav.rectNow
            val pl = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
            layout(cons.maxWidth, cons.maxHeight) { pl.placeRelative(0, 0) }
        },
    ) {
        NoteCard(
            n = n, blocks = blocks, expanded = true,
            onFullHeight = { full = it }, onClick = {}, onLongClick = {}, onToggleCheck = {}, onOpenEditor = {},
            clipped = full > nav.rectNow.height + 1f,
        )
    }
}

/** Replaces the system selection menu with floating circles over the selection. */
@Stable
private class Bubble : TextToolbar {
    var rect by mutableStateOf<Rect?>(null)
    var onCopy: (() -> Unit)? = null
    var onPaste: (() -> Unit)? = null
    var onCut: (() -> Unit)? = null
    var onSelectAll: (() -> Unit)? = null
    override var status: TextToolbarStatus by mutableStateOf(TextToolbarStatus.Hidden)
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        this.rect = rect
        onCopy = onCopyRequested
        onPaste = onPasteRequested
        onCut = onCutRequested
        onSelectAll = onSelectAllRequested
        status = TextToolbarStatus.Shown
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
    }
}

@Composable
private fun EditorPage(
    state: EditorState,
    nav: EditorNav,
    onBack: () -> Unit,
    onMenu: () -> Unit,
    onShare: () -> Unit,
    onPin: () -> Unit,
    onPull: (Float) -> Unit,
    onRelease: (open: Boolean, velocity: Float) -> Unit,
    toasts: ToastState,
    catLine: @Composable () -> Unit = {},
    twinLine: @Composable () -> Unit = {},
    createdAt: Long = 0L,
) {
    val c = Noted.colors
    val haptics = Noted.haptics
    val bubble = remember { Bubble() }
    val media = rememberMediaHost(state, toasts)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    val scroll = rememberScrollState()
    val overlays = LocalOverlays.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val remindNow = LocalRemind.current
    val focusNow = LocalFocusManager.current
    val keyboardNow = LocalSoftwareKeyboardController.current
    // opened from the quick-create widget: start what was asked for once the page has grown in
    LaunchedEffect(state) {
        val start = nav.start ?: return@LaunchedEffect
        delay(380)
        nav.start = null
        if (nav.closing) return@LaunchedEffect
        when (start) {
            Start.VOICE -> media.record()
            Start.CAMERA -> media.camera()
            Start.REMIND -> remindNow("", null)
        }
    }

    // Pull down from the top of the page → the page folds back into its card. Only a drag that
    // starts with the page already at its top counts; a scroll that reaches the top just stops.
    val pullDist = with(density) { 560.dp.toPx() }
    val pullNow by rememberUpdatedState(onPull)
    val releaseNow by rememberUpdatedState(onRelease)
    val dismiss = remember(scroll) {
        PullToDismiss(
            dist = pullDist,
            closing = { nav.closing },
            onPull = { pullNow(it) },
            onRelease = { open, v -> releaseNow(open, v) },
        )
    }

    fun blockMenu(id: String) {
        haptics.light()
        // the sheet takes over: no keyboard under it, no caret handle floating over it
        keyboardNow?.hide()
        focusNow.clearFocus(force = true)
        val kind = state.blocks.firstOrNull { it.id == id }?.type
        overlays.sheet.show(if (kind != null && kind in TEXT_TYPES) "שורה" else "בלוק") {
            val blk = state.blocks.firstOrNull { it.id == id }
            val said = blk?.takeIf { it.type == BlockType.Voice }?.let { com.ohav.noted.data.MediaExtra.voice(it.extra)?.text }.orEmpty()
            if (said.isNotBlank()) SheetRow(Ph.TextT, "התמלול כטקסט בפתק") { state.addTextAfter(id, said); overlays.sheet.close() }
            if (blk != null && blk.type in TEXT_TYPES && blk.text.isNotBlank()) {
                val has = com.ohav.noted.data.MediaExtra.pics(blk.extra).size
                // the line's picture first: paste (when the clipboard has one) / camera / gallery
                if (has < MAX_LINE_PICS) LinePicTiles(media, overlays, id, Modifier.padding(top = 4.dp, bottom = 10.dp))
                if (has > 0) SheetRow(Ph.Image, if (has > 1) "הסרת $has התמונות מהשורה" else "הסרת התמונה מהשורה") {
                    state.clearLinePic(id)
                    overlays.sheet.close()
                    toasts.show(if (has > 1) "התמונות הוסרו מהשורה" else "התמונה הוסרה מהשורה", Ph.Trash, action = "ביטול", millis = 4000) { state.undo() }
                }
                SheetRow(Ph.Copy, "העתקת השורה") {
                    overlays.sheet.close()
                    ctx.getSystemService(android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("noted", blk.text.replace("\u200B", "").trim()))
                    haptics.confirm()
                    toasts.show("השורה הועתקה", Ph.Copy)
                }
            }
            // a line's own reminder lives here (the note's is the bell at the top)
            if (blk != null && blk.type in LIST_TYPES && blk.text.isNotBlank()) SheetRow(Ph.Bell, "תזכורת לשורה") {
                overlays.sheet.close()
                scope.launch { delay(180); remindNow(id, blk.text) }
            }
            SheetRow(Ph.ArrowUp, "הזזה למעלה") { state.moveBy(id, -1); overlays.sheet.close() }
            SheetRow(Ph.ArrowDown, "הזזה למטה") { state.moveBy(id, 1); overlays.sheet.close() }
            SheetRow(Ph.CopySimple, "שכפול") { state.duplicate(id); overlays.sheet.close() }
            SheetRow(Ph.Trash, "מחיקה", danger = true, last = true) {
                state.delete(id)
                overlays.sheet.close()
                toasts.show("הבלוק נמחק", Ph.Trash, action = "ביטול", millis = 4000) { state.undo() }
            }
        }
    }

    CompositionLocalProvider(LocalTextToolbar provides bubble, LocalMedia provides media) {
        // absolute top-left: the overlays below are positioned by left edges in root coordinates
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }, contentAlignment = AbsoluteAlignment.TopLeft) {
            Column(Modifier.fillMaxSize().imePadding()) {
                // top bar: back · undo · redo · more
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp).height(60.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BarIcon(Ph.CaretStart, "חזרה", c.noteInk, onClick = onBack)
                    Spacer(Modifier.weight(1f))
                    if (!state.readOnly) {
                        // RTL: "back in time" points right
                        BarIcon(Ph.ArrowUUpRight, "ברירה", c.noteInk, enabled = state.canUndo) { state.undo(); haptics.tick() }
                        BarIcon(Ph.ArrowUUpLeft, "חזרה על פעולה", c.noteInk, enabled = state.canRedo) { state.redo(); haptics.tick() }
                    }
                    val others = state.share.members.filter { it.uid != state.me }
                    if (state.share.shared && others.isNotEmpty()) {
                        Box(Modifier.height(48.dp).press(scale = .9f, onClick = onShare).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            com.ohav.noted.ui.share.FacePile(others, 28.dp, ring = LocalPaper.current, max = 2)
                        }
                    }
                    // pin to the notification shade: one tap on, one tap off; lit while held
                    val held by com.ohav.noted.reminders.Shade.held.collectAsState()
                    val pinned = com.ohav.noted.reminders.Shade.note(state.noteId) in held
                    BarIcon(
                        if (pinned) Ph.NotificationFill else Ph.Notification,
                        if (pinned) "הסרה מחלון ההתראות" else "הצמדה לחלון ההתראות", c.noteInk, on = pinned,
                    ) { onPin() }
                    BarIcon(
                        if (LocalReminders.current[state.noteId] != null || LocalPlaceChips.current[state.noteId] != null) Ph.BellRingingFill else Ph.Bell, "תזכורת", c.noteInk,
                    ) { remindNow("", null) }
                    BarIcon(Ph.DotsThreeVertical, "עוד", c.noteInk, onClick = onMenu)
                }
                // the note's top: when it was made, its title, its chips
                val head: @Composable () -> Unit = {
                    if (createdAt > 0L) CreatedLine(createdAt)
                    TitleField(state)
                    twinLine()
                    if (state.readOnly) {
                        val owner = state.share.ownerMember
                        NoteReminderChip(Ph.Eye, "צפייה בלבד" + (owner?.let { " · של ${it.first}" } ?: "")) { onShare() }
                    }
                    LocalReminders.current[state.noteId]?.let { r -> NoteReminderChip(if (r.repeat.repeats) Ph.Repeat else Ph.BellRinging, r.chip()) { remindNow("", null) } }
                    LocalPlaceChips.current[state.noteId]?.let { pc ->
                        val remindPlaceNow = LocalRemindPlace.current
                        NoteReminderChip(if (pc.leave) Ph.SignOut else Ph.MapPin, pc.text + if (pc.always) " · בכל פעם" else "") { remindPlaceNow("", null) }
                    }
                    catLine()
                }
                // a shopping list has a screen of its own
                if (state.shop) ShopList(state, media, toasts, dismiss, Modifier.weight(1f).fillMaxWidth(), head)
                else Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(scroll) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                dismiss.armed = scroll.value == 0
                            }
                        }
                        .nestedScroll(dismiss)
                        .verticalScroll(scroll)
                        .padding(start = 22.dp, end = 22.dp, top = 6.dp),
                ) {
                    head()
                    Spacer(Modifier.height(10.dp))
                    BlockList(state, onBlockMenu = ::blockMenu, toasts = toasts)
                    // tap under the last block → keep writing at the end
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp)
                            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = !state.readOnly) {
                                state.tapBelow()
                            },
                    )
                }
                if (media.recording) {
                    com.ohav.noted.ui.media.RecorderPanel(media.recorder, onCancel = media::cancelRecording, onDone = media::finishRecording)
                } else if (!state.readOnly) {
                    if (state.shop) ShopAddBar(state, toasts) else SmartBar(state, toasts)
                }
            }
            SelectionBubble(bubble, origin, state)
            MediaOverlays(media)
        }
    }
}

/**
 * Nested-scroll side of "pull the page down to close": once armed (the drag began at the top),
 * whatever the page can't scroll further down becomes the pull; scrolling back up eats it first.
 */
internal class PullToDismiss(
    val dist: Float,
    val closing: () -> Boolean,
    val onPull: (Float) -> Unit,
    val onRelease: (open: Boolean, velocity: Float) -> Unit,
) : NestedScrollConnection {
    var armed = false
    private var pulled = 0f

    private fun pull(d: Float) {
        pulled = max(0f, pulled + d)
        onPull(1f - (pulled / dist).coerceIn(0f, 1f))
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (pulled > 0f && available.y < 0f) {
            val used = max(available.y, -pulled)
            pull(used)
            return Offset(0f, used)
        }
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (armed && source == NestedScrollSource.UserInput && available.y > 0f && !closing()) {
            pull(available.y)
            return Offset(0f, available.y)
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        armed = false
        if (pulled <= 0f) return Velocity.Zero
        val v = available.y
        val shut = v > 900f || (pulled > dist * .18f && v > -400f)
        pulled = 0f
        onRelease(!shut, -v / dist)
        return available
    }
}

@Composable
private fun BarIcon(icon: ImageVector, desc: String, tint: Color, enabled: Boolean = true, on: Boolean = false, onClick: () -> Unit) {
    val c = Noted.colors
    val a by animateFloatAsState(if (enabled) 1f else .3f, Motion.glide(), label = "barIcon")
    val bg by animateColorAsState(if (on) c.accent else c.accent.copy(alpha = 0f), Motion.glide(), label = "barIconBg")
    val fg by animateColorAsState(if (on) c.accentInk else tint, Motion.glide(), label = "barIconFg")
    Box(
        Modifier.size(46.dp).graphicsLayer { alpha = a }.clip(CircleShape).press(enabled = enabled, scale = .86f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(bg))
        Icon(icon, desc, Modifier.size(24.dp), tint = fg)
    }
}

/** The note's reminder under its title — tap to change it. */
@Composable
private fun NoteReminderChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    val c = Noted.colors
    val paper = LocalPaper.current
    Row(
        Modifier
            .padding(top = 10.dp)
            .press(scale = .95f, onClick = onClick)
            .clip(androidx.compose.foundation.shape.AbsoluteRoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp))
            .background(c.noteInk)
            .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = paper)
        Text(text, style = Noted.type.label, color = paper, maxLines = 1)
    }
}

/** When the note was written — "נוצר היום · 14:32", quiet above the title. */
@Composable
private fun CreatedLine(at: Long) {
    val c = Noted.colors
    val day by produceState(java.time.LocalDate.now()) {
        while (true) {
            val now = java.time.ZonedDateTime.now()
            kotlinx.coroutines.delay(java.time.Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis() + 500)
            value = java.time.LocalDate.now()
        }
    }
    val text = remember(at, day) { "נוצר " + createdLabel(at, day) }
    Text(
        text,
        style = Noted.type.label,
        color = c.noteInk2.copy(alpha = .7f),
        maxLines = 1,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

internal fun createdLabel(at: Long, today: java.time.LocalDate = java.time.LocalDate.now()): String {
    val he = java.util.Locale.forLanguageTag("he")
    val t = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
    val d = t.toLocalDate()
    val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(t)
    val days = java.time.temporal.ChronoUnit.DAYS.between(d, today)
    val day = when {
        days == 0L -> "היום"
        days == 1L -> "אתמול"
        days == 2L -> "שלשום"
        days in 3..6 -> "ביום " + listOf("שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת", "ראשון")[d.dayOfWeek.value - 1]
        d.year == today.year -> java.time.format.DateTimeFormatter.ofPattern("d 'ב'MMMM", he).format(d)
        else -> java.time.format.DateTimeFormatter.ofPattern("d 'ב'MMMM yyyy", he).format(d)
    }
    return "$day · $time"
}

@Composable
private fun TitleField(state: EditorState) {
    val c = Noted.colors
    val t = Noted.type
    Box {
        if (state.title.text.isEmpty()) Text("כותרת", style = t.title, color = c.noteInk2.copy(alpha = .45f))
        DoubleTapWord { taps ->
            BasicTextField(
                value = state.title,
                onValueChange = state::onTitle,
                readOnly = state.readOnly,
                textStyle = t.title.copy(color = c.noteInk, textDirection = TextDirection.Content),
                cursorBrush = SolidColor(c.noteInk),
                keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                modifier = taps
                    .fillMaxWidth()
                    .focusRequester(state.titleFocus)
                    .onFocusChanged { if (it.isFocused) state.focused = null },
            )
        }
    }
}

/**
 * Over a list's done rows, in the manner of the shopping list's cart: how many, a tap folds / unfolds them,
 * and "clear" at the far edge — below the free room, out of the way of writing.
 */
@Composable
private fun DoneBar(count: Int, open: Boolean, glide: () -> Float, onToggle: () -> Unit, onClear: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, Motion.glide()) }
    val turn by animateFloatAsState(if (open) 1f else 0f, Motion.glide(), label = "doneTurn")
    Row(
        Modifier
            .fillMaxWidth()
            .height(DONE_BAR)
            .graphicsLayer { alpha = shown.value.coerceIn(0f, 1f); translationY = glide() }
            .padding(bottom = 8.dp)
            .press(scale = .98f, onClick = onToggle)
            .clip(com.ohav.noted.design.Shapes.sm)
            .background(c.noteInk.copy(alpha = .06f))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ph.Checks, null, Modifier.size(17.dp), tint = c.noteInk2)
        Text("בוצעו · $count", style = t.meta, color = c.noteInk, modifier = Modifier.padding(start = 8.dp))
        Icon(Ph.CaretDown, if (open) "סגירה" else "פתיחה", Modifier.padding(start = 6.dp).size(13.dp).graphicsLayer { rotationZ = turn * 180f }, tint = c.noteInk2)
        Box(Modifier.weight(1f))
        com.ohav.noted.ui.home.ClearDone(patch = false, onClear = onClear)
    }
}

/** Height of [DoneBar], with the air under it. */
private val DONE_BAR = 52.dp

/** Free room between a list's open rows and its done ones: about three rows. */
private val DONE_ROOM = 104.dp

/** Blocks with drag-to-reorder from their handle; neighbours glide out of the way. */
@Composable
private fun BlockList(state: EditorState, onBlockMenu: (String) -> Unit, toasts: ToastState) {
    val haptics = Noted.haptics
    val scope = rememberCoroutineScope()
    val heights = remember { mutableStateMapOf<String, Int>() }
    val shifts = remember { HashMap<String, Animatable<Float, AnimationVector1D>>() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableStateOf(0f) }

    fun shiftOf(id: String) = shifts.getOrPut(id) { Animatable(0f) }

    // done rows sit apart, below open room for the next rows: a tap there starts one
    val parts by remember(state) { derivedStateOf { state.doneParts() } }
    val room = with(LocalDensity.current) { DONE_ROOM.roundToPx() }
    val bar = with(LocalDensity.current) { DONE_BAR.roundToPx() }
    // how unfolded each row is (1 = all of it); a done row folds under its list's bar
    val folds = remember { HashMap<String, Animatable<Float, AnimationVector1D>>() }
    val folded by remember(state) { derivedStateOf { state.folded() } }
    fun barKey(k: Int) = "bar:$k"
    /** Each row's top (and each done bar's) in the column if the rows stood as [list] (heights are known, so tops are sums). */
    fun tops(list: List<EdBlock> = state.blocks): Map<String, Float> {
        val p = state.doneParts(list)
        val over = HashMap<String, Int>()
        val under = HashMap<String, Int>()
        p.forEachIndexed { k, d -> if (d.seam != null) over[d.seam] = k else under[d.last] = k }
        val out = HashMap<String, Float>()
        var y = 0f
        for (b in list) {
            over[b.id]?.let { k -> y += room; out[barKey(k)] = y; y += bar }
            out[b.id] = y
            y += (heights[b.id] ?: 0) * (folds[b.id]?.value ?: 1f)
            under[b.id]?.let { k -> out[barKey(k)] = y; y += bar }
        }
        return out
    }
    /** Rows whose top changed glide there from where they were. */
    fun glide(before: Map<String, Float>, after: Map<String, Float>, except: String? = null) = after.forEach { (k, y) ->
        val d = (before[k] ?: y) - y
        if (d != 0f && k != except) shiftOf(k).let { a -> scope.launch { a.snapTo(a.value + d); a.animateTo(0f, Motion.glide()) } }
    }

    fun clear(id: String) {
        val before = tops()
        val n = state.clearDone(id)
        if (n == 0) return
        glide(before, tops())
        haptics.medium()
        toasts.show(com.ohav.noted.data.clearedText(n), Ph.Broom, "ביטול") { state.undo() }
    }

    // the caret never stays in a row that folded away; sent into one, it unfolds them
    val focusManager = LocalFocusManager.current
    LaunchedEffect(folded) { if (state.focused in folded) focusManager.clearFocus() }
    LaunchedEffect(state.pendingFocus) { if (state.pendingFocus?.first in folded) state.doneOpen = true }

    // a ticked row waits for its tick to draw, then sinks to the bottom of its list together with
    // any other ticked meanwhile; every row that moved glides from where it was
    LaunchedEffect(state.sinking) {
        if (state.sinking == null) return@LaunchedEffect
        delay(420)
        snapshotFlow { dragId }.first { it == null }
        val before = tops()
        state.sink()
        glide(before, tops())
    }

    Column(Modifier.fillMaxWidth()) {
        // numbering restarts after anything that isn't a numbered row, and per indent level
        val counters = IntArray(4)
        state.blocks.forEachIndexed { i, b ->
            val num = if (b.type == BlockType.Num) {
                val lvl = b.indent.coerceIn(0, 3)
                for (k in lvl + 1..3) counters[k] = 0
                counters[lvl] += 1
                counters[lvl]
            } else { counters.fill(0); 0 }
            val dragging = dragId == b.id
            androidx.compose.runtime.key(b.id) {
                val sh = shiftOf(b.id)
                // lifted → dropped eases on glide: scale and shadow settle, they don't snap off
                val up = animateFloatAsState(if (dragging) 1f else 0f, Motion.glide(), label = "blockLift")
                // a row from someone else unfolds into place, and any outside change glows for a moment
                val arrival = state.arrivals[b.id]
                val grow = remember { Animatable(if (arrival?.fresh == true) 0f else 1f) }
                val glow = remember { Animatable(0f) }
                val wash = Noted.colors.accent
                LaunchedEffect(arrival) {
                    if (arrival == null) return@LaunchedEffect
                    if (arrival.fresh) launch { grow.animateTo(1f, Motion.glide()) }
                    glow.animateTo(1f, Motion.glide())
                    delay(900)
                    glow.animateTo(0f, Motion.glide())
                }
                if (parts.any { it.seam == b.id }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(DONE_ROOM)
                            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "שורה חדשה") {
                                haptics.light()
                                state.tapRoom(b.id)
                            },
                    )
                    val k = parts.indexOfFirst { it.seam == b.id }
                    DoneBar(state.doneIn(b.id), state.doneOpen, { shiftOf(barKey(k)).value }, { haptics.tick(); state.doneOpen = !state.doneOpen }) { clear(b.id) }
                }
                val hide = b.id in folded
                val fold = remember { Animatable(if (hide) 0f else 1f) }.also { folds[b.id] = it }
                LaunchedEffect(hide) { fold.animateTo(if (hide) 0f else 1f, Motion.glide()) }
                val inSight by remember { derivedStateOf { fold.value > 0f } }
                if (!hide || inSight) Box(
                    Modifier
                        .zIndex(if (dragging || up.value > .01f) 1f else 0f)
                        // only while unfolding: a lifted row's shadow and scale must not be cut
                        .then(if (grow.value < 1f || fold.value < 1f) Modifier.clipToBounds() else Modifier)
                        .layout { m, c ->
                            val p = m.measure(c)
                            val g = grow.value.coerceIn(0f, 1f) * fold.value.coerceIn(0f, 1f)
                            layout(p.width, (p.height * g).roundToInt()) { p.placeRelativeWithLayer(0, 0) { alpha = g } }
                        }
                        .onSizeChanged { heights[b.id] = it.height }
                        .graphicsLayer {
                            translationY = if (dragging) dragDy else sh.value
                            val k = 1f + .02f * up.value.coerceIn(0f, 1f)
                            scaleX = k; scaleY = k
                            shadowElevation = 10.dp.toPx() * up.value.coerceIn(0f, 1f)
                            shape = RoundedCornerShape(14.dp)
                        }
                        .drawBehind {
                            val a = glow.value.coerceIn(0f, 1f)
                            if (a > 0f) drawRoundRect(wash.copy(alpha = .16f * a), cornerRadius = CornerRadius(14.dp.toPx()))
                        },
                ) {
                    BlockRow(
                        state, b, num,
                        onHandleTap = { onBlockMenu(b.id) },
                        onDragStart = { dragId = b.id; dragDy = 0f; haptics.medium() },
                        onDrag = { dy ->
                            dragDy += dy
                            val idx = state.indexOf(b.id)
                            val dir = if (dragDy > 0f) 1 else -1
                            if (idx >= 0 && dragDy != 0f) {
                                // how far the row itself travels by trading places (the room above the done rows may move too)
                                val before = tops()
                                var after = before
                                var step = 0f
                                var to = idx
                                // folded rows take no room: go past them to the next thing in sight
                                while (step == 0f && to + dir in state.blocks.indices) {
                                    to += dir
                                    after = tops(state.blocks.toMutableList().apply { add(to, removeAt(idx)) })
                                    step = after.getValue(b.id) - before.getValue(b.id)
                                }
                                if (step != 0f && (step > 0f) == (dragDy > 0f) && kotlin.math.abs(dragDy) > kotlin.math.abs(step) / 2) {
                                    state.move(idx, to)
                                    dragDy -= step
                                    glide(before, after, except = b.id)
                                    haptics.tick()
                                }
                            }
                        },
                        onDragEnd = {
                            val a = shiftOf(b.id)
                            val from = dragDy
                            dragId = null
                            dragDy = 0f
                            scope.launch { a.snapTo(from); a.animateTo(0f, Motion.glide()) }
                            haptics.light()
                        },
                        toasts = toasts,
                    )
                }
                val foot = parts.indexOfFirst { it.seam == null && it.last == b.id }
                if (foot >= 0) DoneBar(state.doneIn(b.id), state.doneOpen, { shiftOf(barKey(foot)).value }, { haptics.tick(); state.doneOpen = !state.doneOpen }) { clear(b.id) }
            }
        }
    }
}

private fun styleFor(type: BlockType, base: TextStyle, display: TextStyle, h2: TextStyle): TextStyle = when (type) {
    BlockType.H1 -> display
    BlockType.H2 -> h2
    BlockType.H3 -> base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, lineHeight = 25.sp)
    BlockType.Quote -> base.copy(fontStyle = FontStyle.Italic)
    else -> base
}

@Composable
private fun BlockRow(
    state: EditorState,
    b: EdBlock,
    num: Int,
    onHandleTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    toasts: ToastState,
) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val focused = state.focused == b.id
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val handle by animateFloatAsState(if (focused) 1f else 0f, Motion.glide(), label = "handle")
    // the field only scrolls itself into view on focus; a line that wraps on its own while typing
    // would slide under the smart bar, so keep the caret's line (plus a little air) on screen
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val air = with(LocalDensity.current) { 18.dp.toPx() }
    var lastLine by remember { mutableStateOf(-1) }

    LaunchedEffect(state.pendingFocus) {
        val pf = state.pendingFocus ?: return@LaunchedEffect
        if (pf.first != b.id) return@LaunchedEffect
        state.pendingFocus = null
        b.value = b.value.copy(selection = TextRange((pf.second + 1).coerceIn(1, b.value.text.length)))
        runCatching { b.focus.requestFocus() }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .padding(start = (b.indent * 22).dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (b.type in MEDIA_TYPES) {
            Box(Modifier.weight(1f)) { MediaBlock(state, b, armed = state.armedDelete == b.id) }
        } else if (b.type == BlockType.Divider) {
            Box(
                Modifier
                    .weight(1f)
                    .height(30.dp)
                    .clickable(remember { MutableInteractionSource() }, indication = null) { onHandleTap() },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.fillMaxWidth().height(1.5.dp).background(c.noteInk.copy(alpha = .18f))) }
        } else {
            Lead(state, b, num, focused, toasts)
            val base = t.note.copy(fontSize = 17.sp, lineHeight = 26.sp, textDirection = TextDirection.Content)
            val display = t.noteTitle.copy(textDirection = TextDirection.Content)
            val h2 = t.cardTitle.copy(fontSize = t.cardTitle.fontSize * .82f, lineHeight = t.cardTitle.lineHeight * .82f, textDirection = TextDirection.Content)
            var style = styleFor(b.type, base, display, h2).copy(color = c.noteInk)
            if (b.type == BlockType.Check && b.done) style = style.copy(color = c.noteInk2, textDecoration = TextDecoration.LineThrough)
            val quote = b.type == BlockType.Quote
            Box(
                Modifier
                    .weight(1f)
                    .padding(top = if (b.type == BlockType.H1 || b.type == BlockType.H2) 10.dp else 4.dp, bottom = 4.dp)
                    .then(if (quote) Modifier.height(IntrinsicSize.Min) else Modifier),
            ) {
                if (b.text.isEmpty() && focused) {
                    Text(
                        when (b.type) {
                            BlockType.P -> if (state.blocks.size == 1) "כותבים כאן…" else "כתיבה…"
                            BlockType.H1, BlockType.H2, BlockType.H3 -> "כותרת"
                            BlockType.Check -> "משימה"
                            BlockType.Quote -> "ציטוט"
                            else -> "פריט"
                        },
                        style = style.copy(color = c.noteInk2.copy(alpha = .5f), textDecoration = null),
                        modifier = Modifier.padding(start = if (quote) 14.dp else 0.dp),
                    )
                } else if (b.text.isEmpty() && state.blocks.size == 1 && state.focused == null) {
                    Text("כותבים כאן…", style = style.copy(color = c.noteInk2.copy(alpha = .5f)))
                }
                if (quote) Box(Modifier.width(3.dp).fillMaxHeight().background(c.noteInk, RoundedCornerShape(2.dp)))
                DoubleTapWord { taps ->
                    BasicTextField(
                        value = b.value,
                        onValueChange = { state.onValue(b, it) },
                        readOnly = state.readOnly,
                        textStyle = style,
                        cursorBrush = SolidColor(c.noteInk),
                        visualTransformation = RichTransformation(b.spans, c.isDark, 1),
                        keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                        onTextLayout = { l ->
                            val at = b.value.selection.end.coerceIn(0, l.layoutInput.text.length)
                            val line = l.getLineForOffset(at)
                            if (state.focused == b.id && b.value.selection.collapsed && line != lastLine && lastLine >= 0) {
                                val r = l.getCursorRect(at)
                                scope.launch { bring.bringIntoView(r.copy(top = r.top - air / 2, bottom = r.bottom + air)) }
                            }
                            lastLine = line
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (quote) 14.dp else 0.dp)
                            .then(taps)
                            .bringIntoViewRequester(bring)
                            .focusRequester(b.focus)
                            .onFocusChanged {
                                if (it.isFocused) { state.focused = b.id; state.armedDelete = null }
                                else if (state.focused == b.id) state.focused = null
                            },
                    )
                }
            }
            val lineTime = LocalReminders.current[ReminderEntity.idFor(state.noteId, b.id)]
            val linePlace = LocalPlaceChips.current[ReminderEntity.idFor(state.noteId, b.id)]
            if (lineTime != null || linePlace != null) Row(Modifier.padding(top = 8.dp, start = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                lineTime?.let { r ->
                    val remindNow = LocalRemind.current
                    Row(
                        Modifier.press(scale = .9f) { remindNow(b.id, b.text) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(if (r.repeat.repeats) Ph.Repeat else Ph.Bell, "תזכורת לשורה", Modifier.size(15.dp), tint = c.noteInk2)
                        Text(fmtRel(r.occAt), style = t.meta, color = c.noteInk2, maxLines = 1)
                    }
                }
                linePlace?.let { pc ->
                    val remindPlaceNow = LocalRemindPlace.current
                    Row(
                        Modifier.press(scale = .9f) { remindPlaceNow(b.id, b.text) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(if (pc.leave) Ph.SignOut else Ph.MapPin, "תזכורת מקום לשורה", Modifier.size(15.dp), tint = c.noteInk2)
                        Text(pc.text, style = t.meta, color = c.noteInk2, maxLines = 1)
                    }
                }
            }
        }
        // the line's own pictures: small at its end (more peek from behind), tap to page them full size
        if (b.type in TEXT_TYPES && b.extra.isNotEmpty()) {
            val pics = com.ohav.noted.data.MediaExtra.pics(b.extra)
            if (pics.isNotEmpty()) {
                val media = LocalMedia.current
                com.ohav.noted.ui.media.PicStack(
                    pics, 38.dp, LocalPaper.current.takeOrElse { c.surface }, Modifier.padding(top = 2.dp, start = 6.dp), maxPx = 160,
                ) { haptics.light(); media?.viewer = b.id to 0 }
            }
        }
        // a ticked line: its own × (long press on the box still works too). Copy lives in the line's ⠿ menu
        if (b.type == BlockType.Check && !state.readOnly) com.ohav.noted.ui.home.DoneDelete(b.done, Modifier.padding(top = 4.dp)) {
            // never hands the caret to a neighbour: the keyboard stays down (it may only have been
            // swiped away while this line kept focus)
            if (focused) { focusManager.clearFocus(force = true); keyboard?.hide() }
            state.delete(b.id, focusNear = false)
            toasts.show("השורה נמחקה", Ph.Trash, "ביטול") { state.undo() }
        }
        // someone else wrote or ticked this line: their face beside it
        val who = state.share.takeIf { it.shared }?.let { sh -> sh.by[b.id]?.takeIf { it != state.me }?.let { sh.member(it) } }
        if (who != null && b.type !in MEDIA_TYPES && b.type != BlockType.Divider && (b.text.isNotBlank() || b.done)) {
            com.ohav.noted.ui.share.Face(who, 20.dp, Modifier.padding(top = 9.dp, start = 4.dp))
        }
        // drag handle: tap → block menu, drag → reorder
        if (!state.readOnly) Box(
            Modifier
                .padding(top = 4.dp)
                .size(30.dp, 30.dp)
                .graphicsLayer { alpha = handle * .6f + if (b.type == BlockType.Divider || b.type in MEDIA_TYPES) .4f else 0f }
                .clip(RoundedCornerShape(9.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null) { onHandleTap() }
                .pointerInput(b.id) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd,
                    ) { ch, d -> ch.consume(); onDrag(d.y) }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Ph.DotsSixVertical, "גרירה", Modifier.size(18.dp), tint = c.noteInk2) }
    }
}

/** What sits before the text: bullet, number, checkbox. */
@Composable
private fun Lead(state: EditorState, b: EdBlock, num: Int, focused: Boolean, toasts: ToastState) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    when (b.type) {
        BlockType.Bullet -> Box(Modifier.padding(top = 4.dp).size(26.dp, 26.dp), contentAlignment = Alignment.Center) {
            val ring = b.indent % 2 == 1
            Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(if (ring) Color.Transparent else c.noteInk)
                    .drawBehind { if (ring) drawCircle(c.noteInk, size.minDimension / 2 - 0.75.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())) },
            )
        }
        BlockType.Num -> Box(Modifier.padding(top = 4.dp).widthIn(min = 26.dp), contentAlignment = Alignment.TopStart) {
            Text("$num.", style = t.note.copy(fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold), color = c.noteInk)
        }
        BlockType.Check -> {
            val p by animateFloatAsState(if (b.done) 1f else 0f, Motion.touch(), label = "edCheck")
            Box(
                Modifier
                    .padding(top = 5.dp, end = 10.dp)
                    .size(24.dp)
                    .pressLong(
                        scale = .82f,
                        onLongClick = {
                            // long press removes the whole row (instead of erasing it word by word); undo brings it back
                            if (state.readOnly) { haptics.reject(); toasts.show("יש לך הרשאת צפייה בפתק הזה", Ph.Eye); return@pressLong }
                            state.delete(b.id)
                            toasts.show("השורה נמחקה", Ph.Trash, "ביטול") { state.undo() }
                        },
                    ) {
                        if (state.readOnly) { haptics.reject(); toasts.show("יש לך הרשאת צפייה בפתק הזה", Ph.Eye); return@pressLong }
                        state.toggleCheck(b); if (b.done) haptics.confirm()
                    }
                    .clip(Squircle(8.dp))
                    .background(c.noteInk.copy(alpha = p))
                    .drawBehind {
                        val o = Squircle(8.dp).createOutline(size, layoutDirection, this)
                        drawOutline(o, c.noteInk.copy(alpha = .55f + .45f * p), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (p > .05f) Icon(Ph.Check, null, Modifier.size(15.dp).graphicsLayer { scaleX = p; scaleY = p }, tint = if (c.isDark) Color.Black else Color.White)
            }
        }
        else -> Unit
    }
}

/** The floating circles over a selection: bold, marker, list, copy, cut, paste. */
@Composable
private fun SelectionBubble(bubble: Bubble, origin: Offset, state: EditorState) {
    val c = Noted.colors
    val haptics = Noted.haptics
    val clipboard = LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val shown = bubble.status == TextToolbarStatus.Shown && bubble.rect != null
    // presence fades on glide; the pop is the touch spring (its overshoot only scales, never toggles)
    val fade = animateFloatAsState(if (shown) 1f else 0f, Motion.glide(), label = "bubbleFade")
    val pop = animateFloatAsState(if (shown) 1f else 0f, Motion.touch(), label = "bubble")
    val present by remember { derivedStateOf { fade.value > .002f } }
    val r = bubble.rect ?: return
    if (!shown && !present) return
    val density = LocalDensity.current
    val screenWDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    var w by remember { mutableStateOf(0) }
    val inBlock = state.current != null
    val overlays = LocalOverlays.current
    val items = buildList<Act> {
        if (inBlock) {
            add(Act(Ph.TextB, "מודגש") { state.style(Rich.BOLD); haptics.tick() })
            add(Act(Ph.Highlighter, "מרקר") {
                val on = state.current?.let { Rich.inkOf(it.spans, it.sel.min, it.sel.max, "h:") } != null
                state.ink("h:", if (on) null else Ink.Orange); haptics.tick()
            })
            if (state.current?.sel?.collapsed == false) add(Act(Ph.Link, "קישור") { bubble.hide(); state.inlineLinkSheet(overlays) })
            add(Act(Ph.ListBullets, "לרשימה") { state.setType(BlockType.Bullet); bubble.hide(); haptics.tick() })
        }
        // the field's own copy runs in a coroutine that can be gone by the time the circle is tapped
        // (it copied nothing): the selected text goes to the clipboard here first
        fun grab() {
            val v = state.current?.value ?: state.title
            val txt = v.getSelectedText().text.replace(SENTINEL, "")
            if (txt.isNotEmpty()) {
                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("noted", txt))
            }
        }
        bubble.onCopy?.let { f -> add(Act(Ph.Copy, "העתקה") { grab(); f(); bubble.hide(); haptics.tick() }) }
        bubble.onCut?.let { f -> add(Act(Ph.Scissors, "גזירה") { grab(); f(); bubble.hide() }) }
        bubble.onPaste?.let { f ->
            add(Act(Ph.ClipboardText, "הדבקה") {
                // multi-line pastes become blocks
                val txt = clipboard.getText()?.text
                if (txt != null && txt.contains('\n') && inBlock) state.paste(txt) else f()
                bubble.hide()
            })
        }
    }
    if (items.isEmpty()) return
    with(density) {
        val screenW = screenWDp.dp.toPx()
        val above = r.top - origin.y - 64.dp.toPx()
        val y = if (above > 80.dp.toPx()) above else r.bottom - origin.y + 14.dp.toPx()
        val cx = (r.left + r.right) / 2 - origin.x
        val x = (cx - w / 2f).coerceIn(12.dp.toPx(), max(12.dp.toPx(), screenW - w - 12.dp.toPx()))
        Row(
            Modifier
                .absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { w = it.width }
                .graphicsLayer {
                    val p = pop.value
                    alpha = fade.value.coerceIn(0f, 1f); scaleX = .7f + .3f * p; scaleY = .7f + .3f * p; translationY = (1f - p) * 8.dp.toPx()
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items.forEach { (icon, label, act) ->
                val on = when (icon) {
                    Ph.TextB -> state.isOn(Rich.BOLD)
                    else -> false
                }
                Box(
                    Modifier
                        .size(46.dp)
                        .softShadow(Shadows.float(c.isDark), 23.dp, c.inverse)
                        .clip(CircleShape)
                        .background(if (on) c.accent else c.inverse)
                        .press(scale = .86f, onClick = act),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, label, Modifier.size(20.dp), tint = if (on) c.accentInk else c.inverseInk) }
            }
        }
    }
}

private data class Act(val icon: ImageVector, val label: String, val run: () -> Unit)

private enum class BarMode { Insert, Text, List, Format }
private enum class SubBar { None, Heading, Color, Mark }

/**
 * Dark floating bar above the keyboard; its row changes with the context:
 * empty line → insert, selection → format, inside a list → indent / convert, otherwise text types.
 * A button can open a sub-bar above it (headings, ink, marker).
 */
@Composable
private fun SmartBar(state: EditorState, toasts: ToastState) {
    val c = Noted.colors
    val media = LocalMedia.current
    val overlays = LocalOverlays.current
    val clipboard = LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val haptics = Noted.haptics
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val b = state.current
    val vis = animateFloatAsState(if (b != null) 1f else 0f, Motion.glide(), label = "bar")
    val present by remember { derivedStateOf { vis.value > .01f } }
    var sub by remember { mutableStateOf(SubBar.None) }
    LaunchedEffect(b?.id) { sub = SubBar.None }
    if (b == null && !present) return
    val mode = when {
        b == null -> BarMode.Text
        !b.sel.collapsed -> BarMode.Format
        b.type in LIST_TYPES -> BarMode.List
        b.type == BlockType.P && b.text.isEmpty() -> BarMode.Insert
        else -> BarMode.Text
    }
    // headings belong to a plain line, ink and marker to a selection
    LaunchedEffect(mode) {
        val ink = sub == SubBar.Color || sub == SubBar.Mark
        if (mode == BarMode.List || mode == BarMode.Insert || ink != (mode == BarMode.Format)) sub = SubBar.None
    }

    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .graphicsLayer { alpha = vis.value; translationY = (1f - vis.value) * 30.dp.toPx() },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedContent(
            targetState = sub,
            transitionSpec = { (fadeIn(Motion.glide()) + scaleIn(Motion.touch(), .9f)).togetherWith(fadeOut(Motion.glide()) + scaleOut(Motion.glide(), .9f)) },
            label = "sub",
        ) { s ->
            when (s) {
                SubBar.None -> Spacer(Modifier.height(0.dp))
                SubBar.Heading -> BarShell { BarScroll {
                    BarBtn(Ph.TextHOne, "כותרת גדולה", b?.type == BlockType.H1) { state.setType(BlockType.H1); sub = SubBar.None }
                    BarBtn(Ph.TextHTwo, "כותרת בינונית", b?.type == BlockType.H2) { state.setType(BlockType.H2); sub = SubBar.None }
                    BarBtn(Ph.TextHThree, "כותרת קטנה", b?.type == BlockType.H3) { state.setType(BlockType.H3); sub = SubBar.None }
                    BarBtn(Ph.Quotes, "ציטוט", b?.type == BlockType.Quote) { state.setType(BlockType.Quote); sub = SubBar.None }
                } }
                SubBar.Color, SubBar.Mark -> BarShell { BarScroll {
                    val prefix = if (s == SubBar.Color) "c:" else "h:"
                    val now = b?.let { Rich.inkOf(it.spans, it.sel.min, it.sel.max, prefix) }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).press(scale = .85f) { state.ink(prefix, null); haptics.tick() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(26.dp).clip(CircleShape).drawBehind {
                            drawCircle(c.inverseInk2, size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                            drawLine(c.inverseInk2, Offset(size.width * .2f, size.height * .8f), Offset(size.width * .8f, size.height * .2f), 2.dp.toPx())
                        })
                    }
                    Ink.entries.forEach { ink ->
                        val on = now == ink.name
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).press(scale = .85f) { state.ink(prefix, ink); haptics.tick() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(if (on) 30.dp else 26.dp).clip(CircleShape)
                                    .background(if (s == SubBar.Color) ink.ink(true) else ink.mark(false).copy(alpha = .9f))
                                    .drawBehind { if (on) drawCircle(c.inverseInk, size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) },
                            )
                        }
                    }
                } }
            }
        }
        // one shell for every mode: the tools change and scroll inside it, "done" stays put at its end
        BarShell {
            AnimatedContent(
                targetState = mode,
                transitionSpec = { (fadeIn(Motion.glide()) + scaleIn(Motion.touch(), .96f)).togetherWith(fadeOut(Motion.glide())) },
                label = "bar",
                modifier = Modifier.weight(1f),
            ) { m ->
                BarScroll {
                    when (m) {
                        BarMode.Insert -> {
                            BarBtn(Ph.CheckSquare, "צ׳קבוקס") { state.insert(BlockType.Check) }
                            BarBtn(Ph.ListBullets, "תבליטים") { state.insert(BlockType.Bullet) }
                            BarBtn(Ph.ListNumbers, "מספור") { state.insert(BlockType.Num) }
                            BarBtn(Ph.TextHOne, "כותרת", sub == SubBar.Heading) { sub = if (sub == SubBar.Heading) SubBar.None else SubBar.Heading }
                            BarBtn(Ph.Minus, "קו מפריד") { state.insert(BlockType.Divider) }
                            BarBtn(Ph.Image, "תמונה") { media?.imageSheet(overlays) }
                            BarBtn(Ph.Link, "קישור") {
                                val clip = runCatching { clipboard.getText()?.text }.getOrNull()?.let(com.ohav.noted.data.LinkPreview::normalize)
                                media?.linkSheet(overlays, clip)
                            }
                            BarBtn(Ph.Microphone, "הקלטה") { media?.record(); keyboard?.hide(); focusManager.clearFocus() }
                            BarBtn(Ph.ScribbleLoop, "ציור") { media?.draw(); keyboard?.hide(); focusManager.clearFocus() }
                            BarBtn(Ph.MapPin, "מקום") {
                                state.placeSheet(ctx.applicationContext as com.ohav.noted.NotedApp, overlays, toasts)
                                keyboard?.hide(); focusManager.clearFocus()
                            }
                        }
                        BarMode.Format -> {
                            // the system menu doesn't always come up over a selection: copying lives in the bar too
                            BarBtn(Ph.Copy, "העתקה") {
                                val txt = b?.value?.getSelectedText()?.text?.replace(SENTINEL, "").orEmpty()
                                if (txt.isNotEmpty()) {
                                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                                        ?.setPrimaryClip(android.content.ClipData.newPlainText("noted", txt))
                                    toasts.show("הועתק", Ph.Copy)
                                }
                            }
                            BarBtn(Ph.TextB, "מודגש", state.isOn(Rich.BOLD)) { state.style(Rich.BOLD) }
                            BarBtn(Ph.TextItalic, "נטוי", state.isOn(Rich.ITALIC)) { state.style(Rich.ITALIC) }
                            BarBtn(Ph.TextUnderline, "קו תחתי", state.isOn(Rich.UNDER)) { state.style(Rich.UNDER) }
                            BarBtn(Ph.TextStrikethrough, "קו חוצה", state.isOn(Rich.STRIKE)) { state.style(Rich.STRIKE) }
                            BarBtn(Ph.Palette, "צבע טקסט", sub == SubBar.Color) { sub = if (sub == SubBar.Color) SubBar.None else SubBar.Color }
                            BarBtn(Ph.Highlighter, "מרקר", sub == SubBar.Mark) { sub = if (sub == SubBar.Mark) SubBar.None else SubBar.Mark }
                            BarBtn(Ph.Link, "קישור", state.linkAt() != null) { state.inlineLinkSheet(overlays) }
                            BarBtn(Ph.X, "ניקוי עיצוב") { state.clearStyles() }
                        }
                        BarMode.List -> {
                            BarBtn(Ph.TextIndent, "הזחה") { state.indent(1) }
                            BarBtn(Ph.TextOutdent, "ביטול הזחה") { state.indent(-1) }
                            BarBtn(Ph.CheckSquare, "צ׳קבוקס", b?.type == BlockType.Check) { state.setType(BlockType.Check) }
                            BarBtn(Ph.ListBullets, "תבליטים", b?.type == BlockType.Bullet) { state.setType(BlockType.Bullet) }
                            BarBtn(Ph.ListNumbers, "מספור", b?.type == BlockType.Num) { state.setType(BlockType.Num) }
                            BarBtn(Ph.TextB, "מודגש", state.isOn(Rich.BOLD)) { state.style(Rich.BOLD) }
                        }
                        BarMode.Text -> {
                            state.linkAt()?.let { url -> BarBtn(Ph.ArrowSquareOut, "פתיחת הקישור") { com.ohav.noted.ui.media.openUrl(ctx, url) } }
                            BarBtn(Ph.TextHOne, "כותרת", sub == SubBar.Heading || b?.type in setOf(BlockType.H1, BlockType.H2, BlockType.H3, BlockType.Quote)) {
                                sub = if (sub == SubBar.Heading) SubBar.None else SubBar.Heading
                            }
                            BarBtn(Ph.CheckSquare, "צ׳קבוקס") { state.setType(BlockType.Check) }
                            BarBtn(Ph.ListBullets, "תבליטים") { state.setType(BlockType.Bullet) }
                            BarBtn(Ph.ListNumbers, "מספור") { state.setType(BlockType.Num) }
                            BarBtn(Ph.TextB, "מודגש", state.isOn(Rich.BOLD)) { state.style(Rich.BOLD) }
                            BarBtn(Ph.TextItalic, "נטוי", state.isOn(Rich.ITALIC)) { state.style(Rich.ITALIC) }
                        }
                    }
                }
            }
            Box(Modifier.padding(horizontal = 3.dp).width(1.5.dp).height(26.dp).background(c.inverseInk2.copy(alpha = .3f)))
            BarBtn(Ph.Check, "סיום") { keyboard?.hide(); focusManager.clearFocus(); haptics.light() }
        }
    }
}

@Composable
private fun BarShell(content: @Composable RowScope.() -> Unit) {
    val c = Noted.colors
    Row(
        Modifier
            .fillMaxWidth()
            .softShadow(Shadows.float(c.isDark), 22.dp, c.inverse)
            .clip(Squircle(22.dp))
            .background(c.inverse)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The bar's buttons, scrolling sideways; a side with more behind it fades out. */
@Composable
private fun BarScroll(content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val w = 20.dp.toPx()
                val behind = (scroll.value / w).coerceIn(0f, 1f)
                val ahead = ((scroll.maxValue - scroll.value) / w).coerceIn(0f, 1f)
                if (behind == 0f && ahead == 0f) return@drawWithContent
                val rtl = layoutDirection == LayoutDirection.Rtl
                val edge = w / size.width
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 1f - if (rtl) ahead else behind),
                        edge to Color.Black,
                        1f - edge to Color.Black,
                        1f to Color.Black.copy(alpha = 1f - if (rtl) behind else ahead),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(scroll),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/** A bar button; a long press shows its name above it (the bar stays icons only). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BarBtn(icon: ImageVector, desc: String, on: Boolean = false, onClick: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val bg by animateColorAsState(if (on) c.accent else Color.Transparent, Motion.glide(), label = "barBg")
    val fg by animateColorAsState(if (on) c.accentInk else c.inverseInk, Motion.glide(), label = "barFg")
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .84f else 1f, Motion.touch(), label = "barPress")
    var hint by remember { mutableStateOf(false) }
    // the name stays while the finger is down, and a moment after
    LaunchedEffect(hint, pressed) { if (hint && !pressed) { delay(1100); hint = false } }
    val shown = animateFloatAsState(if (hint) 1f else 0f, Motion.touch(), label = "barHint")
    val fade = animateFloatAsState(if (hint) 1f else 0f, Motion.glide(), label = "barHintFade")
    Box(
        Modifier
            .size(44.dp)
            .graphicsLayer { scaleX = s; scaleY = s }
            .combinedClickable(
                interactionSource = source, indication = null,
                onLongClick = { haptics.medium(); hint = true },
            ) { haptics.tick(); onClick() }
            .clip(Squircle(14.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, Modifier.size(22.dp), tint = fg)
        if (hint || fade.value > .01f) {
            val up = with(LocalDensity.current) { -(44 + 10).dp.roundToPx() }
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, up),
                properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false),
            ) {
                Text(
                    desc,
                    style = t.label,
                    color = c.inverseInk,
                    maxLines = 1,
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = fade.value.coerceIn(0f, 1f)
                            val k = .8f + .2f * shown.value
                            scaleX = k; scaleY = k
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
                            translationY = (1f - shown.value) * 6.dp.toPx()
                        }
                        .softShadow(Shadows.float(c.isDark), 12.dp, c.inverse)
                        .clip(Squircle(12.dp))
                        .background(c.inverse)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

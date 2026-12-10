package com.ohav.noted.ui.reminders

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ohav.noted.NotedApp
import com.ohav.noted.data.ReminderEntity
import com.ohav.noted.data.Repeat
import com.ohav.noted.design.Btn
import com.ohav.noted.design.BtnKind
import com.ohav.noted.design.IconButton
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.NotedSwitch
import com.ohav.noted.design.Overlays
import com.ohav.noted.design.Ph
import com.ohav.noted.design.Shapes
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.press
import com.ohav.noted.reminders.Alarm
import com.ohav.noted.reminders.Notifier
import com.ohav.noted.ui.home.fmtRel
import com.ohav.noted.ui.places.PlacePermissionCard
import com.ohav.noted.ui.places.placesReady
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private const val DAYS_AHEAD = 120

@Stable
private class PickerModel(start: LocalDateTime, repeat: Repeat, val existing: ReminderEntity?) {
    var at by mutableStateOf(start)
    /** Where it rings: "" both, "phone", "pc" — the two device icons in the set bar. */
    var ringOn by mutableStateOf(existing?.ringOn ?: "")
    var repeat by mutableStateOf(repeat)
    var calOpen by mutableStateOf(false)
    var calMonth by mutableStateOf(YearMonth.from(start))
    var untilMonth by mutableStateOf(YearMonth.from(start).plusMonths(1))
    var asking by mutableStateOf(false)
    var saved = false
    private val initial = start to repeat
    val dirty get() = at != initial.first || repeat != initial.second || ringOn != (existing?.ringOn ?: "")
}

/**
 * Opens the reminder picker for a note, or for one line of it ([blockId]). The sheet guards
 * against losing a changed time; after saving it asks for whatever permission is missing.
 */
fun openReminderPicker(
    app: NotedApp, overlays: Overlays, toasts: ToastState, scope: CoroutineScope,
    noteId: String, blockId: String = "", line: String? = null, startPlace: Boolean = false,
) {
    scope.launch {
        val existing = app.reminders.get(noteId, blockId)
        // a one-shot that already rang isn't "set" any more (the bell says so too); the row is kept
        // only so "next time" from its notification can re-arm it
        val placeRow = app.places.reminder(noteId, blockId)
        val existingPlace = placeRow?.takeIf { !it.fired }
        val allPlaces = app.places.all()
        val hasPlaces = allPlaces.isNotEmpty()
        val use = app.places.usage()
        val prefs = app.getSharedPreferences("reminder_ui", android.content.Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val start = existing?.takeIf { it.occAt > now }?.let {
            Instant.ofEpochMilli(it.occAt).atZone(ZoneId.systemDefault()).toLocalDateTime()
        } ?: When.default()
        val m = PickerModel(start, existing?.repeat ?: Repeat.None, existing)
        val pm = PlacePickModel(existingPlace, startWithFinder = !hasPlaces, use = use) { id ->
            if (prefs.contains("dir_$id")) prefs.getBoolean("dir_$id", false) to prefs.getBoolean("alw_$id", false) else null
        }
        val answers = Answers.best(prefs, allPlaces, use)
        // with nothing set, the switch alone pins the note to the shade (no time needed)
        val pinned = com.ohav.noted.reminders.NoteShade.pinned(app, noteId)
        val ui = PickerUi(
            // a set reminder opens straight on its editor (filled in); with both set, both stay folded
            section = when {
                startPlace && existingPlace == null -> Section.Place
                existing != null && existingPlace == null -> Section.Time
                existingPlace != null && existing == null -> Section.Place
                else -> Section.None
            },
            // the two toggles keep the last choice
            sticky = existing?.sticky ?: existingPlace?.sticky ?: (pinned || prefs.getBoolean("sticky", false)),
            drop = existing?.dropAfter ?: existingPlace?.dropAfter ?: prefs.getBoolean("drop", false),
        )
        val sheet = overlays.sheet
        val setPlace: () -> Unit = {
            val pid = pm.placeId
            if (pid != null) app.scope.launch(Dispatchers.Main) {
                app.places.set(
                    noteId, blockId, pid, pm.leave, pm.always,
                    if (pm.windowOn) pm.days else emptySet(),
                    if (pm.windowOn) pm.from else null, if (pm.windowOn) pm.to else null,
                    sticky = ui.sticky, dropAfter = ui.drop && !pm.always,
                )
                pm.saved = true
                Answers.usedPlace(prefs, pid, pm.leave, pm.always)
                prefs.edit().putBoolean("sticky", ui.sticky).putBoolean("drop", ui.drop).apply()
                val p = app.places.place(pid)
                toasts.show("תזכורת נקבעה · ${PlaceWords.trigger(pm.leave, p)} · ${p?.name.orEmpty()}", if (p?.isDevice == true) Ph.Bluetooth else Ph.MapPin, action = "ביטול") {
                    app.scope.launch { if (placeRow != null) app.places.restoreReminder(placeRow) else app.places.remove(noteId, blockId) }
                }
                // a device needs no location: the picker already asked for "nearby devices"
                if (p?.isDevice == true || placesReady(app)) sheet.close()
                else { sheet.setTitle(""); ui.askingPlace = true }
            }
        }
        val setTime: () -> Unit = {
            app.scope.launch(Dispatchers.Main) {
                val r = app.reminders.set(noteId, blockId, m.at, m.repeat, sticky = ui.sticky, dropAfter = ui.drop && !m.repeat.repeats, ringOn = m.ringOn)
                m.saved = true
                prefs.edit().putBoolean("sticky", ui.sticky).putBoolean("drop", ui.drop).apply()
                toasts.show("תזכורת נקבעה · ${fmtRel(r.occAt)}", Ph.BellRinging, action = "ביטול") {
                    app.scope.launch { if (existing != null) app.reminders.restore(existing) else app.reminders.remove(noteId, blockId) }
                }
                if (Notifier.permitted(app) && Alarm.canExact(app)) sheet.close()
                else { sheet.setTitle(""); m.asking = true }
            }
        }
        val remove: (() -> Unit)? = existing?.let { old ->
            fun() {
                app.scope.launch(Dispatchers.Main) {
                    app.reminders.remove(noteId, blockId)
                    m.saved = true
                    sheet.close()
                    toasts.show("התזכורת הוסרה", Ph.BellSlash, action = "ביטול") {
                        app.scope.launch { app.reminders.restore(old) }
                    }
                }
            }
        }
        val removePlace: (() -> Unit)? = existingPlace?.let { old ->
            fun() {
                app.scope.launch(Dispatchers.Main) {
                    app.places.remove(noteId, blockId)
                    pm.saved = true
                    sheet.close()
                    toasts.show("תזכורת המקום הוסרה", Ph.BellSlash, action = "ביטול") {
                        app.scope.launch { app.places.restoreReminder(old) }
                    }
                }
            }
        }
        val bare = existing == null && existingPlace == null
        val sticky0 = ui.sticky
        val drop0 = ui.drop
        // closing without a reminder: the switch the user flipped pins (or lets go of) the note itself
        val pinOnClose: () -> Unit = {
            if (bare && ui.stickyTouched && !m.saved && !pm.saved && ui.sticky != pinned) app.scope.launch(Dispatchers.Main) {
                val n = app.notes.get(noteId) ?: return@launch
                if (ui.sticky && !Notifier.permitted(app)) { toasts.show("צריך לאשר התראות בהגדרות המכשיר", Ph.BellSlash); return@launch }
                com.ohav.noted.reminders.NoteShade.toggle(app, n)
                toasts.show(
                    if (ui.sticky) "מוצמד לחלון ההתראות" else "הוסר מחלון ההתראות",
                    if (ui.sticky) Ph.NotificationFill else Ph.Notification, action = "ביטול",
                ) { app.scope.launch { app.notes.get(noteId)?.let { com.ohav.noted.reminders.NoteShade.toggle(app, it) } } }
            }
        }
        sheet.show(
            if (blockId.isEmpty()) "תזכורת" else "תזכורת לשורה",
            guard = {
                val togglesMoved = !bare && ui.section != Section.None && (ui.sticky != sticky0 || ui.drop != drop0)
                val dirty = (m.dirty && !m.saved) || (pm.dirty && !pm.saved) || (togglesMoved && !m.saved && !pm.saved)
                val leave = !dirty || overlays.dialog.confirm(
                    "לצאת בלי לקבוע?", "מה שבחרת לא יישמר.", Ph.BellSlash,
                    confirm = "צא בלי לשמור", cancel = "המשך לבחור",
                )
                if (leave) pinOnClose()
                leave
            },
            footer = {
                val bar = when {
                    m.asking || ui.askingPlace -> 0
                    ui.section == Section.Time -> 1
                    ui.section == Section.Place && pm.step == PlacePickModel.Step.Choose -> 2
                    else -> 0
                }
                AnimatedContent(
                    targetState = bar,
                    transitionSpec = { (fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide())).using(SizeTransform { _, _ -> Motion.glide() }) },
                    label = "setBar",
                ) { b ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        when (b) {
                            1 -> TimeSetBar(m, setTime)
                            2 -> PlaceSetBar(app, pm, setPlace)
                        }
                    }
                }
            },
        ) {
            AnimatedContent(
                targetState = if (m.asking) 1 else if (ui.askingPlace) 2 else 0,
                transitionSpec = { (fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide())).using(SizeTransform { _, _ -> Motion.glide() }) },
                label = "pickerStep",
            ) { step ->
                Column {
                    when (step) {
                        1 -> PermissionCard(onDone = { sheet.close() })
                        2 -> PlacePermissionCard(saved = true, onDone = { sheet.close() })
                        else -> {
                            val haptics = Noted.haptics
                            if (!line.isNullOrBlank()) LineRow(line)
                            if (!bare) {
                                // what's set is the whole sheet: a tap on it unfolds its own details,
                                // ready with what was chosen; nothing else competes with it
                                if (existing != null && remove != null) {
                                    val rep = When.repeat(existing.repeat)
                                    Unfold(ui.section == Section.Time, block = {
                                        CurrentRow(
                                            Ph.BellRinging, fmtRel(existing.occAt) + if (rep.isEmpty()) "" else " · $rep",
                                            open = ui.section == Section.Time,
                                            onEdit = { ui.section = if (ui.section == Section.Time) Section.None else Section.Time },
                                            onRemove = remove,
                                        )
                                    }) { PickerBody(m, onRemove = null, extra = {}) }
                                }
                                if (existingPlace != null && removePlace != null) {
                                    val ep = allPlaces.find { it.id == existingPlace.placeId }
                                    if (existing != null) Spacer(Modifier.height(8.dp))
                                    Unfold(ui.section == Section.Place, block = {
                                        CurrentRow(
                                            if (ep?.isDevice == true) Ph.Bluetooth else Ph.MapPin,
                                            PlaceWords.trigger(existingPlace.leave, ep) + " · " + (ep?.name ?: "מקום") + if (existingPlace.always) " · בכל פעם" else "",
                                            open = ui.section == Section.Place,
                                            onEdit = { ui.section = if (ui.section == Section.Place) Section.None else Section.Place },
                                            onRemove = removePlace,
                                        )
                                    }) { PlacePickBody(app, pm, null, onSet = setPlace, onRemove = null) }
                                }
                                // the toggles belong to the edit: they show (and save) with it
                                AnimatedVisibility(
                                    ui.section != Section.None,
                                    enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
                                    exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
                                ) {
                                    Column {
                                        Spacer(Modifier.height(8.dp))
                                        StickyRow(ui.sticky) { ui.sticky = it; ui.stickyTouched = true }
                                        if (ui.section == Section.Place) DropRow(ui.drop, available = !pm.always, unavailable = "בכל פעם — נשארת לפעם הבאה") { ui.drop = it }
                                        else DropRow(ui.drop, available = !m.repeat.repeats, unavailable = "תזכורת חוזרת — נשארת לפעם הבאה") { ui.drop = it }
                                    }
                                }
                                return@Column
                            }
                            // two blocks: a tap on the main part is the whole answer (sets, closes, the
                            // toast can take it back); the side button unfolds the details below
                            val (bestTime, bestPlace) = answers
                            var picked by remember { mutableStateOf(false) }
                            val pickTime = {
                                if (!picked) {
                                    picked = true
                                    haptics.confirm()
                                    Answers.used(prefs, bestTime.key)
                                    m.at = bestTime.time!!.at
                                    m.repeat = Repeat.None
                                    setTime()
                                }
                            }
                            Unfold(ui.section == Section.Time, block = { AnswerBlock(
                                bestTime.icon, false, bestTime.name, bestTime.sub,
                                "זמן אחר", Ph.CalendarDots, open = ui.section == Section.Time, done = picked && ui.section != Section.Place,
                                onMain = pickTime,
                                onOther = { ui.section = if (ui.section == Section.Time) Section.None else Section.Time },
                            ) }) { PickerBody(m, onRemove = null, extra = {}) }
                            Spacer(Modifier.height(8.dp))
                            var asking by remember { mutableStateOf(false) }
                            val p = bestPlace?.place
                            Unfold(ui.section == Section.Place, block = { if (p != null) {
                                val pickPlace = { leave: Boolean ->
                                    if (!picked) {
                                        picked = true
                                        haptics.confirm()
                                        pm.placeId = p.id
                                        pm.leave = leave
                                        pm.always = bestPlace.always
                                        pm.windowOn = false
                                        setPlace()
                                    }
                                }
                                AnswerBlock(
                                    bestPlace.icon, bestPlace.flip, p.name,
                                    Answers.trigger(p, false) + " או " + Answers.trigger(p, true) + if (bestPlace.always) " · בכל פעם" else "",
                                    "מקום אחר", Ph.MapPinPlus, open = ui.section == Section.Place, done = false,
                                    onMain = { haptics.light(); asking = true },
                                    onOther = { asking = false; ui.section = if (ui.section == Section.Place) Section.None else Section.Place },
                                    ask = if (asking && ui.section != Section.Place) {
                                        {
                                            DirectionHalf(Ph.SignIn, Answers.trigger(p, false), p.name, arrive = true, remembered = !bestPlace.leave, on = picked && !pm.leave) { pickPlace(false) }
                                            DirectionHalf(Ph.SignOut, Answers.trigger(p, true), p.name, arrive = false, remembered = bestPlace.leave, on = picked && pm.leave) { pickPlace(true) }
                                        }
                                    } else null,
                                )
                            } else {
                                AnswerBlock(
                                    Ph.MapPin, false, "מקום", "כשאגיע או כשאצא",
                                    "מקום חדש", Ph.MapPinPlus, open = ui.section == Section.Place, done = false,
                                    onMain = { ui.section = if (ui.section == Section.Place) Section.None else Section.Place },
                                    onOther = { ui.section = if (ui.section == Section.Place) Section.None else Section.Place },
                                )
                            } }) { PlacePickBody(app, pm, null, onSet = setPlace, onRemove = null) }
                            // the two toggles stay under the blocks
                            Spacer(Modifier.height(16.dp))
                            StickyRow(
                                ui.sticky,
                                sub = when {
                                    !bare || picked -> null
                                    ui.sticky && pinned && !ui.stickyTouched -> "הפתק מוצמד לחלון ההתראות"
                                    ui.sticky && ui.stickyTouched && !pinned -> "גם בלי זמן — נצמד לחלון כשסוגרים"
                                    !ui.sticky && ui.stickyTouched && pinned -> "יוסר מחלון ההתראות כשסוגרים"
                                    else -> null
                                },
                            ) { ui.sticky = it; ui.stickyTouched = true }
                            // where a quick answer rings (the "other time" set bar has its own)
                            AnimatedVisibility(
                                ui.section == Section.None,
                                enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
                                exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
                            ) { RingOnRow(m) }
                            when (ui.section) {
                                Section.Time -> DropRow(ui.drop, available = !m.repeat.repeats, unavailable = "תזכורת חוזרת — נשארת לפעם הבאה") { ui.drop = it }
                                Section.Place -> DropRow(ui.drop, available = !pm.always, unavailable = "בכל פעם — נשארת לפעם הבאה") { ui.drop = it }
                                Section.None -> DropRow(ui.drop, available = true, unavailable = "") { ui.drop = it }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class Section { None, Time, Place }

@Stable
private class PickerUi(section: Section, sticky: Boolean, drop: Boolean) {
    /** Which detail is unfolded under the ready answers (at most one). */
    var section by mutableStateOf(section)
    /** Shared by both kinds: once it rang, the reminder goes away by itself. */
    var drop by mutableStateOf(drop)
    /** Shared by both kinds: once it rings, it stays in the shade until removed by hand. */
    var sticky by mutableStateOf(sticky)
    /** Flipped by hand in this sheet — only then does closing without a time pin the note. */
    var stickyTouched by mutableStateOf(false)
    var askingPlace by mutableStateOf(false)
}

/** The note line the reminder is for, quiet above everything. */
@Composable
private fun LineRow(line: String) {
    val c = Noted.colors
    val t = Noted.type
    Row(
        Modifier.fillMaxWidth().padding(bottom = 16.dp).clip(Shapes.sm).background(c.bg).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Ph.CheckSquare, null, Modifier.size(20.dp), tint = c.ink2)
        Text(line, style = t.bodyStrong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A reminder that's already set: what and when, and a remove button right on it. */
@Composable
private fun CurrentRow(icon: ImageVector, label: String, open: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val caret by animateFloatAsState(if (open) 180f else 0f, Motion.glide(), label = "rowCaret")
    val edge by animateColorAsState(if (open) c.ink else c.line, Motion.glide(), label = "rowEdge")
    Row(
        Modifier
            .fillMaxWidth()
            .press(scale = .98f, haptic = false) { haptics.light(); onEdit() }
            .clip(Shapes.md)
            .border(1.5.dp, edge, Shapes.md)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = c.accent)
        Column(Modifier.weight(1f)) {
            Text(if (open) "עריכה" else "נקבעה · לחיצה לעריכה", style = t.caption, color = c.ink3)
            Text(label, style = t.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Ph.CaretDown, null, Modifier.size(18.dp).graphicsLayer { rotationZ = caret }, tint = c.ink2)
        Row(
            Modifier
                .press(scale = .94f, haptic = false) { haptics.confirm(); onRemove() }
                .clip(Shapes.sm)
                .background(c.dangerSoft)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Ph.BellSlash, null, Modifier.size(18.dp), tint = c.danger)
            Text("הסרה", style = t.label.copy(fontWeight = FontWeight.SemiBold), color = c.danger)
        }
    }
}

/**
 * A block and its details, unfolding right under it. As they grow, the block and as much of the
 * details as fits are brought into view — the block itself never scrolls off the top.
 */
@Composable
private fun Unfold(open: Boolean, block: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val reveal = remember { BringIntoViewRequester() }
    val viewport = com.ohav.noted.design.LocalSheetViewport.current
    val air = with(LocalDensity.current) { 12.dp.toPx() }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // only the unfolding itself scrolls: later growth inside (a repeat option adding a row) stays put
    var revealUntil by remember { mutableStateOf(0L) }
    LaunchedEffect(open) { if (open) revealUntil = android.os.SystemClock.uptimeMillis() + 700 }
    LaunchedEffect(Unit) {
        var last = 0
        snapshotFlow { size }.collectLatest { s ->
            if (android.os.SystemClock.uptimeMillis() < revealUntil && s.height > last) {
                val room = (viewport.intValue - air).takeIf { it > 0 } ?: s.height.toFloat()
                runCatching { reveal.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -air, s.width.toFloat(), minOf(s.height.toFloat(), room))) }
            }
            last = s.height
        }
    }
    Column(Modifier.bringIntoViewRequester(reveal).onSizeChanged { size = it }) {
        block()
        AnimatedVisibility(
            open,
            enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
            exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
        ) {
            Column(Modifier.padding(top = 16.dp, bottom = 8.dp), content = content)
        }
    }
}

private val BLOCK_H = 76.dp

/**
 * One long block: the main part answers in a tap; the side button unfolds the details. [ask], when
 * set, takes the main part's place (a place asks: arriving or leaving?).
 */
@Composable
private fun AnswerBlock(
    icon: ImageVector, flip: Boolean, name: String, sub: String,
    other: String, otherIcon: ImageVector, open: Boolean, done: Boolean,
    onMain: () -> Unit, onOther: () -> Unit,
    ask: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val bg by animateColorAsState(if (done) c.inverse else c.bg, Motion.glide(), label = "blockBg")
    val fg by animateColorAsState(if (done) c.inverseInk else c.ink, Motion.glide(), label = "blockFg")
    val fg2 by animateColorAsState(if (done) c.inverseInk2 else c.ink2, Motion.glide(), label = "blockFg2")
    val sideBg by animateColorAsState(if (open) c.inverse else c.bg, Motion.glide(), label = "sideBg")
    val sideFg by animateColorAsState(if (open) c.inverseInk else c.ink2, Motion.glide(), label = "sideFg")
    Row(Modifier.fillMaxWidth().height(BLOCK_H), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AnimatedContent(
            targetState = ask,
            transitionSpec = { fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide()) },
            contentKey = { it != null },
            modifier = Modifier.weight(1f).fillMaxHeight(),
            label = "blockAsk",
        ) { a ->
            if (a != null) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { a() }
            } else {
                Row(
                    Modifier.fillMaxSize().press(scale = .97f, haptic = false, onClick = onMain).clip(Shapes.md).background(bg).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(icon, null, Modifier.size(26.dp).graphicsLayer { if (flip) scaleX = -1f }, tint = fg)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = t.body.copy(fontWeight = FontWeight.SemiBold), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sub, style = t.label, color = fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Column(
            Modifier
                .width(84.dp)
                .fillMaxHeight()
                .press(scale = .95f, haptic = false) { haptics.light(); onOther() }
                .clip(Shapes.md)
                .background(sideBg),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(otherIcon, null, Modifier.size(22.dp), tint = sideFg)
            Spacer(Modifier.height(4.dp))
            Text(other, style = t.caption, color = sideFg, maxLines = 1)
        }
    }
}

/**
 * Arriving / leaving: half of a place block once it's tapped. Arriving is tinted with its arrow
 * turned in toward the door; leaving stays plain, outlined, its arrow heading away. The usual one
 * carries a dot.
 */
@Composable
private fun RowScope.DirectionHalf(icon: ImageVector, label: String, place: String, arrive: Boolean, remembered: Boolean, on: Boolean, onClick: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val bg by animateColorAsState(if (on) c.inverse else if (arrive) c.accentSoft else c.surface, Motion.glide(), label = "dirBg")
    val fg by animateColorAsState(if (on) c.inverseInk else c.ink, Motion.glide(), label = "dirFg")
    val tint by animateColorAsState(if (on) c.inverseInk else if (arrive) c.accent else c.ink2, Motion.glide(), label = "dirTint")
    val fg2 by animateColorAsState(if (on) c.inverseInk2 else c.ink2, Motion.glide(), label = "dirFg2")
    Row(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .press(scale = .95f, haptic = false, onClick = onClick)
            .clip(Shapes.md)
            .background(bg)
            .then(if (arrive) Modifier else Modifier.border(1.5.dp, c.line, Shapes.md))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // SignIn / SignOut both point the same way: arriving's is mirrored, so the two face apart
        Icon(icon, null, Modifier.size(22.dp).graphicsLayer { if (arrive) scaleX = -1f }, tint = tint)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, style = t.body.copy(fontWeight = FontWeight.SemiBold), color = fg, maxLines = 1)
                if (remembered) Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
            }
            Text(place, style = t.label, color = fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ColumnScope.PickerBody(m: PickerModel, onRemove: (() -> Unit)?, extra: @Composable () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val today = LocalDate.now()
    val strip = rememberLazyListState(
        initialFirstVisibleItemIndex = (ChronoUnit.DAYS.between(today, m.at.toLocalDate()).toInt() - 2).coerceIn(0, DAYS_AHEAD - 1),
    )

    // ---- month label: the strip's month, or the open calendar's
    val stripMonth by remember {
        derivedStateOf {
            val vis = strip.layoutInfo.visibleItemsInfo
            val sel = ChronoUnit.DAYS.between(today, m.at.toLocalDate()).toInt()
            if (vis.isNotEmpty() && sel in vis.first().index..vis.last().index) YearMonth.from(m.at)
            else YearMonth.from(today.plusDays(strip.firstVisibleItemIndex + 1L))
        }
    }
    val label = if (m.calOpen) m.calMonth else stripMonth
    val caret by animateFloatAsState(if (m.calOpen) 180f else 0f, Motion.glide(), label = "caret")
    Row(
        Modifier.press(scale = .96f) {
            m.calOpen = !m.calOpen
            if (m.calOpen) m.calMonth = YearMonth.from(m.at)
        }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("${When.MONTHS[label.monthValue - 1]} ${label.year}", style = t.bodyStrong, color = c.ink)
        Icon(Ph.CaretDown, null, Modifier.size(18.dp).graphicsLayer { rotationZ = caret }, tint = c.ink2)
    }
    Spacer(Modifier.height(10.dp))

    AnimatedContent(
        targetState = m.calOpen,
        transitionSpec = { (fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide())).using(SizeTransform { _, _ -> Motion.glide() }) },
        label = "cal",
    ) { open ->
        if (open) {
            MonthGrid(
                month = m.calMonth, selected = m.at.toLocalDate(), min = today,
                onMonth = { m.calMonth = it },
                onPick = { d -> m.at = d.atTime(m.at.toLocalTime()) },
            )
        } else {
            DayStrip(strip, today, m.at.toLocalDate()) { d -> m.at = d.atTime(m.at.toLocalTime()) }
        }
    }
    // keep the chosen day in view when a shortcut moves it
    LaunchedEffect(m.at.toLocalDate()) {
        val idx = ChronoUnit.DAYS.between(today, m.at.toLocalDate()).toInt()
        val vis = strip.layoutInfo.visibleItemsInfo
        if (idx in 0 until DAYS_AHEAD && vis.isNotEmpty() && (idx <= vis.first().index || idx >= vis.last().index)) {
            strip.animateScrollToItem((idx - 2).coerceAtLeast(0))
        }
    }
    Spacer(Modifier.height(18.dp))

    // ---- giant digits: drag to roll, tap to type (0 = hours, 1 = minutes, -1 = none)
    var edit by remember { mutableIntStateOf(-1) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Digits(
                m.at.hour, stepPx = 30.dp, max = 24, editing = edit == 0,
                onEdit = { on -> edit = if (on) 0 else if (edit == 0) -1 else edit },
                onSet = { v, full -> m.at = m.at.withHour(v); if (full) edit = 1 },
            ) { d, _ -> m.at = m.at.withHour(Math.floorMod(m.at.hour + d, 24)) }
            Text(":", style = digitStyle(), color = c.ink3, modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 10.dp))
            Digits(
                m.at.minute, stepPx = 26.dp, max = 60, editing = edit == 1,
                onEdit = { on -> edit = if (on) 1 else if (edit == 1) -1 else edit },
                onSet = { v, full -> m.at = m.at.withMinute(v); if (full) edit = -1 },
            ) { d, _ ->
                // a drag moves in fives (37 → 40 → 45)
                val now = m.at.minute
                val next = if (d > 0) (now / 5 + 1) * 5 else (now + 4) / 5 * 5 - 5
                m.at = m.at.withMinute(Math.floorMod(next, 60))
            }
        }
    }
    Text(
        if (edit >= 0) "מקלידים שעה · אחרי שתי ספרות עוברים לדקות" else "גוררים למעלה או למטה · הקשה על המספר = הקלדה", style = t.caption, color = c.ink3, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
    Spacer(Modifier.height(22.dp))

    // ---- repeat
    RepeatPicker(m)
    Spacer(Modifier.height(24.dp))

    extra()
    if (onRemove != null) {
        Spacer(Modifier.height(6.dp))
        Btn("הסרת התזכורת", Modifier.fillMaxWidth(), icon = Ph.BellSlash, kind = BtnKind.Quiet, onClick = onRemove)
    }
}

/** The summary and the set button, pinned under the sheet's scroll so they're always a tap away. */
@Composable
private fun TimeSetBar(m: PickerModel, onSet: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val scope = rememberCoroutineScope()
    val now = LocalDateTime.now()
    val past = m.at <= now
    val sub = When.until(m.at, now) + When.repeat(m.repeat).let { if (it.isEmpty()) "" else " · $it" } +
        when (m.ringOn) { "phone" -> " · רק בטלפון"; "pc" -> " · רק במחשב"; else -> "" }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(sub, style = t.label, color = if (past) c.danger else c.ink2, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(10.dp))
        RingOn(m)
    }
    val shake = remember { Animatable(0f) }
    Btn(
        (if (m.existing != null) "עדכן תזכורת · " else "קבע תזכורת · ") + When.short(m.at),
        Modifier.fillMaxWidth().graphicsLayer {
            translationX = shake.value * 8.dp.toPx()
            alpha = if (past) .45f else 1f
        },
        icon = Ph.BellRinging, kind = BtnKind.Dark,
    ) {
        if (m.at <= LocalDateTime.now()) {
            haptics.reject()
            scope.launch { shake.snapTo(0f); shake.animateTo(0f, Motion.touch(), initialVelocity = 14f) }
        } else {
            haptics.confirm()
            onSet()
        }
    }
}

/** The same choice as a row under the quick answers, styled like the switch above it. */
@Composable
private fun RingOnRow(m: PickerModel) {
    val c = Noted.colors
    val t = Noted.type
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
            .clip(Shapes.md)
            .background(c.bg)
            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Ph.BellRinging, null, Modifier.size(22.dp), tint = c.ink2)
        Column(Modifier.weight(1f)) {
            Text("איפה מצלצל", style = t.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
            AnimatedContent(m.ringOn, transitionSpec = { fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide()) }, label = "ringOnSub") { r ->
                Text(when (r) { "phone" -> "רק בטלפון"; "pc" -> "רק במחשב"; else -> "בטלפון ובמחשב" }, style = t.label, color = if (r.isEmpty()) c.ink3 else c.accent)
            }
        }
        RingOn(m)
    }
}

/** Phone / computer: where it rings. Both on by default; at least one always stays on. */
@Composable
private fun RingOn(m: PickerModel) {
    val haptics = Noted.haptics
    val phone = m.ringOn != "pc"
    val pc = m.ringOn != "phone"
    fun set(p: Boolean, d: Boolean): Boolean {
        if (!p && !d) { haptics.reject(); return false }
        m.ringOn = if (p && d) "" else if (p) "phone" else "pc"
        haptics.toggle(p && d)
        return true
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        RingDevice(Ph.DeviceMobile, "מצלצל בטלפון", phone) { set(!phone, pc) }
        RingDevice(Ph.Desktop, "מצלצל במחשב", pc) { set(phone, !pc) }
    }
}

@Composable
private fun RingDevice(icon: ImageVector, label: String, on: Boolean, onTap: () -> Boolean) {
    val c = Noted.colors
    val bg by animateColorAsState(if (on) c.accentSoft else c.accentSoft.copy(alpha = 0f), Motion.glide(), label = "ringOnBg")
    val tint by animateColorAsState(if (on) c.accent else c.ink3.copy(alpha = .5f), Motion.glide(), label = "ringOnTint")
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .graphicsLayer { translationX = shake.value * 5.dp.toPx() }
            .size(34.dp).clip(CircleShape).background(bg)
            .press(scale = .84f, haptic = false) {
                if (!onTap()) scope.launch { shake.snapTo(0f); shake.animateTo(0f, Motion.touch(), initialVelocity = 14f) }
            }
            .semantics { contentDescription = label; stateDescription = if (on) "פועל" else "כבוי" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        // off: a thin stroke across, so it reads as "not here" and not just pale
        androidx.compose.animation.AnimatedVisibility(!on, enter = fadeIn(Motion.glide()), exit = fadeOut(Motion.glide())) {
            Box(Modifier.size(width = 22.dp, height = 1.8.dp).graphicsLayer { rotationZ = -45f }.background(tint, CircleShape))
        }
    }
}

private fun Modifier.bleed(x: Dp) = layout { measurable, constraints ->
    val px = x.roundToPx()
    val p = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * px, maxWidth = constraints.maxWidth + 2 * px))
    layout(constraints.maxWidth, p.height) { p.place(-px, 0) }
}

@Composable
private fun DayStrip(state: LazyListState, today: LocalDate, selected: LocalDate, onPick: (LocalDate) -> Unit) {
    val haptics = Noted.haptics
    LazyRow(
        state = state,
        modifier = Modifier.bleed(20.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(DAYS_AHEAD) { i ->
            val d = today.plusDays(i.toLong())
            DayTile(d, i == 0, d == selected) { onPick(d); haptics.tick() }
        }
    }
}

@Composable
private fun DayTile(d: LocalDate, today: Boolean, on: Boolean, onClick: () -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val bg by animateColorAsState(if (on) c.inverse else c.bg, Motion.glide(), label = "dayBg")
    val fg by animateColorAsState(if (on) c.inverseInk else if (today) c.accent else c.ink, Motion.glide(), label = "dayFg")
    Column(
        Modifier.width(56.dp).height(72.dp).press(scale = .92f, haptic = false, onClick = onClick).clip(Squircle(18.dp)).background(bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(if (today) "היום" else When.day(d), style = t.caption, color = fg.copy(alpha = .75f), maxLines = 1)
        Text("${d.dayOfMonth}", style = t.barTitle, color = fg)
    }
}

/** A month of days, Sunday on the start side. Days before [min] are out of reach. */
@Composable
internal fun MonthGrid(month: YearMonth, selected: LocalDate?, min: LocalDate, onMonth: (YearMonth) -> Unit, onPick: (LocalDate) -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ph.CaretStart, "חודש קודם") { onMonth(month.minusMonths(1)); haptics.tick() }
            Text(
                "${When.MONTHS[month.monthValue - 1]} ${month.year}", style = t.bodyStrong, color = c.ink,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
            IconButton(Ph.CaretEnd, "חודש הבא") { onMonth(month.plusMonths(1)); haptics.tick() }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            When.DAYS.forEach { Text(it, style = t.caption, color = c.ink3, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        val first = month.atDay(1)
        val lead = first.dayOfWeek.value % 7
        val cells = lead + month.lengthOfMonth()
        val today = LocalDate.now()
        for (w in 0 until (cells + 6) / 7) {
            Row(Modifier.fillMaxWidth()) {
                for (k in 0 until 7) {
                    val n = w * 7 + k - lead + 1
                    Box(Modifier.weight(1f).height(46.dp), contentAlignment = Alignment.Center) {
                        if (n in 1..month.lengthOfMonth()) {
                            val d = month.atDay(n)
                            val out = d < min
                            val on = d == selected
                            val bg by animateColorAsState(if (on) c.inverse else c.inverse.copy(alpha = 0f), Motion.glide(), label = "calBg")
                            Box(
                                Modifier.size(40.dp).clip(CircleShape)
                                    .then(if (d == today && !on) Modifier.background(c.accentSoft) else Modifier)
                                    .background(bg)
                                    .press(enabled = !out, scale = .88f, haptic = false) { onPick(d); haptics.tick() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$n", style = t.label,
                                    color = when { on -> c.inverseInk; out -> c.ink3.copy(alpha = .5f); d == today -> c.accent; else -> c.ink },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun digitStyle() = Noted.type.hero.copy(fontSize = 80.sp, lineHeight = 84.sp, fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold)

/**
 * Two giant digits: drag up/down (a tick per [stepPx]). Slow drags are precise; a fast flick still
 * covers ground (×1.6 past 1.2 dp/ms). A tap turns them into a field: every digit typed applies at
 * once ([onSet], `full` = both digits in), Done or leaving it ends typing.
 */
@Composable
private fun Digits(
    value: Int, stepPx: Dp, max: Int, editing: Boolean,
    onEdit: (Boolean) -> Unit, onSet: (Int, Boolean) -> Unit, onStep: (Int, Boolean) -> Unit,
) {
    val c = Noted.colors
    val haptics = Noted.haptics
    val step = with(LocalDensity.current) { stepPx.toPx() }
    val stepNow by rememberUpdatedState(onStep)
    var active by remember { mutableStateOf(false) }
    var dir by remember { mutableIntStateOf(1) }
    val bg by animateColorAsState(if (active || editing) c.accentSoft else c.bg, Motion.glide(), label = "digitBg")
    val s by animateFloatAsState(if (active || editing) 1.04f else 1f, Motion.touch(), label = "digitScale")
    fun bump(d: Int, drag: Boolean) {
        dir = d
        stepNow(d, drag)
        haptics.tick()
    }
    Box(
        Modifier
            .graphicsLayer { scaleX = s; scaleY = s }
            .size(132.dp, 112.dp)
            .clip(Squircle(26.dp))
            .background(bg)
            .then(
                if (editing) Modifier
                else Modifier
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = { active = true; tryAwaitRelease(); active = false }) { haptics.light(); onEdit(true) }
                    }
                    .pointerInput(step) {
                        var acc = 0f
                        var done = 0
                        var last = 0L
                        val fast = 1.2.dp.toPx()
                        detectVerticalDragGestures(
                            onDragStart = { acc = 0f; done = 0; last = 0L; active = true },
                            onDragEnd = { active = false },
                            onDragCancel = { active = false },
                        ) { change, dy ->
                            change.consume()
                            val dt = if (last == 0L) 16L else (change.uptimeMillis - last).coerceAtLeast(1L)
                            last = change.uptimeMillis
                            acc -= dy * if (kotlin.math.abs(dy) / dt > fast) 1.6f else 1f
                            val want = (acc / step).toInt()
                            while (done != want) {
                                val d = if (want > done) 1 else -1
                                done += d
                                bump(d, true)
                            }
                        }
                    },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (editing) {
            val shown = "%02d".format(value)
            var tf by remember { mutableStateOf(TextFieldValue(shown, TextRange(0, shown.length))) }
            val focus = remember { FocusRequester() }
            var had by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { focus.requestFocus() }
            BasicTextField(
                value = tf,
                onValueChange = { nv ->
                    val digits = nv.text.filter(Char::isDigit).takeLast(2)
                    val v = digits.toIntOrNull()
                    if (v != null && v >= max) { haptics.reject(); return@BasicTextField }
                    tf = TextFieldValue(digits, TextRange(digits.length))
                    if (v != null) { haptics.tick(); onSet(v, digits.length == 2) }
                },
                textStyle = digitStyle().copy(color = c.ink, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(c.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onEdit(false) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged {
                    if (it.isFocused) had = true else if (had) onEdit(false)
                },
            )
        } else AnimatedContent(
            targetState = value,
            transitionSpec = {
                val d = dir
                (slideInVertically(Motion.touch()) { h -> d * h * 7 / 10 } + fadeIn(Motion.glide()))
                    .togetherWith(slideOutVertically(Motion.touch()) { h -> -d * h * 7 / 10 } + fadeOut(Motion.glide()))
                    .using(SizeTransform(clip = true))
            },
            label = "digits",
        ) { v -> Text("%02d".format(v), style = digitStyle(), color = c.ink) }
    }
}

private val KIND_LABELS = listOf(
    Repeat.Kind.None to "ללא", Repeat.Kind.Daily to "יומי", Repeat.Kind.Days to "ימים",
    Repeat.Kind.Monthly to "חודשי", Repeat.Kind.Custom to "מותאם",
)

@Composable
private fun RepeatPicker(m: PickerModel) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val density = LocalDensity.current
    val r = m.repeat
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Ph.Repeat, null, Modifier.size(20.dp), tint = c.ink2)
        Text("חזרה", style = t.section, color = c.ink2)
    }
    Spacer(Modifier.height(8.dp))

    // tabs with a sliding underline (measured, absolute — the underline doesn't flip in RTL)
    val xs = remember { mutableStateMapOf<Repeat.Kind, Pair<Float, Float>>() }
    val cur = xs[r.kind]
    val ux by animateDpAsState(with(density) { (cur?.first ?: 0f).toDp() }, Motion.glide(), label = "ulineX")
    val uw by animateDpAsState(with(density) { (cur?.second ?: 0f).toDp() }, Motion.glide(), label = "ulineW")
    Box(Modifier.fillMaxWidth().clip(Shapes.md).background(c.bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            KIND_LABELS.forEach { (k, label) ->
                val on = r.kind == k
                val col by animateColorAsState(if (on) c.ink else c.ink3, Motion.glide(), label = "tabCol")
                Box(
                    Modifier.weight(1f).height(48.dp)
                        .onPlaced { lc -> xs[k] = lc.positionInParent().x + with(density) { 4.dp.toPx() } to lc.size.width.toFloat() }
                        .press(scale = .92f, haptic = false) {
                            if (k == r.kind) return@press
                            haptics.tick()
                            m.repeat = when (k) {
                                Repeat.Kind.None -> Repeat.None
                                Repeat.Kind.Days -> Repeat(k, days = setOf(m.at.dayOfWeek.value), until = r.until)
                                Repeat.Kind.Custom -> Repeat(k, every = 2, unit = Repeat.Step.Day, until = r.until)
                                else -> Repeat(k, until = r.until)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = t.label, color = col, maxLines = 1) }
            }
        }
        if (cur != null) {
            Box(
                Modifier.align(AbsoluteAlignment.BottomLeft).absoluteOffset(x = ux + uw * .2f, y = (-7).dp)
                    .size(uw * .6f, 3.dp).clip(RoundedCornerShape(2.dp)).background(c.accent),
            )
        }
    }

    AnimatedVisibility(
        r.kind == Repeat.Kind.Days,
        enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
        exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in 0 until 7) {
                val iso = if (i == 0) 7 else i
                val on = iso in r.days
                val bg by animateColorAsState(if (on) c.inverse else c.bg, Motion.glide(), label = "wdBg")
                val fg by animateColorAsState(if (on) c.inverseInk else c.ink2, Motion.glide(), label = "wdFg")
                Box(
                    Modifier.size(42.dp).press(scale = .86f, haptic = false) {
                        if (on && r.days.size == 1) { haptics.reject(); return@press }
                        haptics.toggle(!on)
                        m.repeat = r.copy(days = if (on) r.days - iso else r.days + iso)
                    }.clip(CircleShape).background(bg),
                    contentAlignment = Alignment.Center,
                ) { Text(When.DAYS[i], style = t.label, color = fg) }
            }
        }
    }

    AnimatedVisibility(
        r.kind == Repeat.Kind.Custom,
        enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
        exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("כל", style = t.bodyStrong, color = c.ink)
            Row(Modifier.clip(Shapes.md).background(c.bg), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Ph.Minus, "פחות") {
                    if (r.every <= 1) haptics.reject() else { haptics.tick(); m.repeat = r.copy(every = r.every - 1) }
                }
                AnimatedContent(r.every, transitionSpec = { fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide()) }, label = "every") { n ->
                    Text("$n", style = t.barTitle, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.width(34.dp))
                }
                IconButton(Ph.Plus, "יותר") {
                    if (r.every >= 99) haptics.reject() else { haptics.tick(); m.repeat = r.copy(every = r.every + 1) }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(Repeat.Step.Day to "ימים", Repeat.Step.Week to "שבועות", Repeat.Step.Month to "חודשים").forEach { (u, label) ->
                    val on = r.unit == u
                    val bg by animateColorAsState(if (on) c.inverse else c.bg, Motion.glide(), label = "unitBg")
                    val fg by animateColorAsState(if (on) c.inverseInk else c.ink2, Motion.glide(), label = "unitFg")
                    Box(
                        Modifier.weight(1f).height(44.dp).press(scale = .92f) { m.repeat = r.copy(unit = u) }.clip(Shapes.sm).background(bg),
                        contentAlignment = Alignment.Center,
                    ) { Text(label, style = t.caption, color = fg, maxLines = 1) }
                }
            }
        }
    }

    AnimatedVisibility(
        r.repeats,
        enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
        exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
    ) {
        Column(Modifier.padding(top = 14.dp)) {
            Row(
                Modifier.fillMaxWidth().press(scale = .97f) {
                    m.repeat = if (r.until == null) {
                        val u = m.at.toLocalDate().plusMonths(1)
                        m.untilMonth = YearMonth.from(u)
                        r.copy(until = u)
                    } else r.copy(until = null)
                }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Ph.CalendarCheck, null, Modifier.size(22.dp), tint = c.ink2)
                Column(Modifier.weight(1f)) {
                    Text("עד תאריך", style = t.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
                    Text(
                        r.until?.let { "${When.dayFull(it)}, ${it.dayOfMonth} ב${When.MONTHS[it.monthValue - 1]}" } ?: "בלי סוף",
                        style = t.caption, color = c.ink3,
                    )
                }
                NotedSwitch(r.until != null)
            }
            AnimatedVisibility(
                r.until != null,
                enter = expandVertically(Motion.glide()) + fadeIn(Motion.glide()),
                exit = shrinkVertically(Motion.glide()) + fadeOut(Motion.glide()),
            ) {
                MonthGrid(
                    month = m.untilMonth, selected = r.until, min = m.at.toLocalDate(),
                    onMonth = { m.untilMonth = it },
                    onPick = { d -> m.repeat = r.copy(until = d) },
                )
            }
        }
    }
}

/** "Keep it in the notifications" — one switch for both modes, above the set button. */
@Composable
internal fun StickyRow(on: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
            .clip(Shapes.md)
            .background(c.bg)
            .press(scale = .98f, haptic = false) { haptics.toggle(!on); onChange(!on) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(if (on) Ph.NotificationFill else Ph.Notification, null, Modifier.size(22.dp), tint = if (on) c.accent else c.ink2)
        Column(Modifier.weight(1f)) {
            Text("להשאיר בהתראות", style = t.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
            AnimatedContent(sub, transitionSpec = { fadeIn(Motion.glide()) togetherWith fadeOut(Motion.glide()) }, label = "stickySub") { s ->
                Text(s ?: "אחרי שהיא מצלצלת — נשארת עד שמסירים", style = t.label, color = if (s != null && on) c.accent else c.ink3)
            }
        }
        NotedSwitch(on)
    }
}

/**
 * "Delete it after it rings" — a check box under the switch. A series (or "every time") can't go
 * away after one ring: the box then rests dimmed and says why, instead of vanishing.
 */
@Composable
internal fun DropRow(on: Boolean, available: Boolean, unavailable: String, onChange: (Boolean) -> Unit) {
    val c = Noted.colors
    val t = Noted.type
    val haptics = Noted.haptics
    val checked = on && available
    val fill by animateFloatAsState(if (checked) 1f else 0f, Motion.glide(), label = "dropFill")
    val pop by animateFloatAsState(if (checked) 1f else 0f, Motion.touch(), label = "dropPop")
    val dim by animateFloatAsState(if (available) 1f else .45f, Motion.glide(), label = "dropDim")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
            .graphicsLayer { alpha = dim }
            .clip(Shapes.md)
            .background(c.bg)
            .press(scale = .98f, haptic = false) {
                if (!available) { haptics.reject(); return@press }
                haptics.toggle(!on); onChange(!on)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Ph.Trash, null, Modifier.size(22.dp), tint = if (checked) c.accent else c.ink2)
        Column(Modifier.weight(1f)) {
            Text("למחוק אחרי ההתראה", style = t.body.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
            Text(if (available) "צלצלה — והתזכורת יורדת מהפתק ומהלוח" else unavailable, style = t.label, color = c.ink3)
        }
        // the box: ink fills from the centre, the tick draws itself on the touch spring
        Box(
            Modifier
                .size(26.dp)
                .clip(Squircle(8.dp))
                .drawBehind {
                    val w = 2.dp.toPx()
                    drawRoundRect(c.ink3, cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    if (fill > 0f) {
                        val r = size.minDimension / 2 * 1.5f * fill
                        drawCircle(c.accent, r)
                    }
                    // presence on the glide (never toggled by the touch spring's overshoot), length on touch
                    if (fill > .01f) {
                        val p = androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width * .26f, size.height * .52f)
                            lineTo(size.width * .44f, size.height * .70f)
                            lineTo(size.width * .76f, size.height * .33f)
                        }
                        val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(p, false) }
                        val seg = androidx.compose.ui.graphics.Path()
                        m.getSegment(0f, m.length * pop.coerceIn(0f, 1f), seg, true)
                        drawPath(seg, c.accentInk, style = androidx.compose.ui.graphics.drawscope.Stroke(2.4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                },
        )
    }
}

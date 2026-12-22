package com.ohav.noted.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import com.ohav.noted.ui.bin.Shelf
import com.ohav.noted.ui.bin.ShelfScreen
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.ohav.noted.NotedApp
import com.ohav.noted.design.Btn
import com.ohav.noted.design.BtnKind
import com.ohav.noted.design.DialogHost
import com.ohav.noted.design.LocalOverlays
import com.ohav.noted.design.Overlays
import com.ohav.noted.design.SheetHost
import com.ohav.noted.design.Motion
import com.ohav.noted.design.Noted
import com.ohav.noted.design.Ph
import com.ohav.noted.design.Shadows
import com.ohav.noted.design.Squircle
import com.ohav.noted.design.ToastHost
import com.ohav.noted.design.ToastState
import com.ohav.noted.design.press
import com.ohav.noted.design.softShadow
import com.ohav.noted.ui.common.EmptyArt
import com.ohav.noted.ui.common.EmptyState
import com.ohav.noted.ui.categories.CategoriesScreen
import com.ohav.noted.ui.editor.EditorHost
import com.ohav.noted.ui.editor.EditorNav
import com.ohav.noted.ui.home.HomeScreen
import com.ohav.noted.ui.places.PlacesScreen
import com.ohav.noted.ui.reminders.LocalReminders
import com.ohav.noted.ui.reminders.LocalPlaceChips
import com.ohav.noted.ui.reminders.PlaceChip
import com.ohav.noted.ui.reminders.PlaceWords
import com.ohav.noted.ui.reminders.Agenda
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ohav.noted.ui.settings.SettingsScreen
import com.ohav.noted.ui.share.SharedScreen
import com.ohav.noted.ui.share.openJoinSheet

/** Shared chrome state between the home stack and the floating nav. */
@Stable
class Chrome {
    /** Nav + FAB stepped aside (scrolling down). */
    var navAway by mutableStateOf(false)

    /** Nav replaced by something else (selection bar). */
    var navHidden by mutableStateOf(false)

    /** A card is unfolded on the home stack: nav + FAB step aside so it gets the room. */
    var cardOpen by mutableStateOf(false)

    /** Bumped when the active Home tab is tapped again → scroll to top. */
    var scrollTopTick by mutableIntStateOf(0)

    /** The note editor, opened as a container transform over everything. */
    val editor = EditorNav()

    /** A category Home should switch to (a shared folder just joined); Home clears it. */
    var showCat by mutableStateOf<String?>(null)
}

enum class Tab(val label: String, val icon: ImageVector, val iconOn: ImageVector) {
    Home("בית", Ph.House, Ph.HouseFill),
    Shared("משותף", Ph.UsersThree, Ph.UsersThreeFill),
    Agenda("לוח", Ph.CalendarBlank, Ph.CalendarBlankFill),
    Places("מקומות", Ph.MapPin, Ph.MapPinFill),
}

@Composable
fun NotedRoot(app: NotedApp, openNote: MutableState<String?>, invite: MutableState<String?>) {
    var screen by rememberSaveable { mutableStateOf("main") }
    // categories open from settings or from home; back returns to whichever it was
    var catsFrom by rememberSaveable { mutableStateOf("main") }
    // so do the archive and the bin
    var shelfFrom by rememberSaveable { mutableStateOf("settings") }
    fun openShelf(s: Shelf, from: String) { shelfFrom = from; screen = if (s == Shelf.Trash) "trash" else "archive" }
    val toasts = remember { ToastState() }
    val overlays = remember { Overlays() }
    val lock = remember { com.ohav.noted.ui.lock.LockState() }
    val privFlags by app.privacy.flags.collectAsStateWithLifecycle()
    val privacy = com.ohav.noted.ui.lock.PrivacyView(privFlags, app.privacy.unlocked)
    BackHandler(enabled = screen != "main") {
        screen = when (screen) { "categories" -> catsFrom; "archive", "trash" -> shelfFrom; else -> "main" }
    }
    // a reminder notification was tapped: back to the main screen, where the note opens
    LaunchedEffect(openNote.value, invite.value) { if (openNote.value != null || invite.value != null) screen = "main" }
    // a computer's QR scanned with the phone's camera: straight to approving it
    val linkIn by com.ohav.noted.sync.Linked.incoming.collectAsStateWithLifecycle()
    LaunchedEffect(linkIn) {
        val id = linkIn ?: return@LaunchedEffect
        com.ohav.noted.sync.Linked.incoming.value = null
        val uid = app.account.user.value?.uid
        if (uid == null) { screen = "settings"; toasts.show("מתחברים לחשבון, ואז סורקים שוב את הקוד במחשב", com.ohav.noted.design.Ph.Info, millis = 4200); return@LaunchedEffect }
        screen = "settings"
        com.ohav.noted.ui.settings.openLinked(overlays, toasts, uid, id)
    }
    // a linked computer asks to open a category locked there: the code / fingerprint here answers it
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val askUid = app.account.user.collectAsStateWithLifecycle().value?.uid
    val asks by remember(askUid) { askUid?.let { com.ohav.noted.sync.Linked.asks(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList<com.ohav.noted.sync.Linked.UnlockAsk>()) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val asked = remember { HashSet<String>() }
    LaunchedEffect(asks) {
        val a = asks.firstOrNull { it.id !in asked } ?: return@LaunchedEffect
        asked += a.id
        com.ohav.noted.sync.Push.clear(ctx, "unlock:${a.id}")
        val dev = a.devName.ifBlank { "המחשב" }
        val cat = a.catName.ifBlank { "קטגוריה נעולה" }
        lock.ask(
            subtitle = "„$cat” ב$dev",
            title = "פתיחה במחשב",
            onCancel = { app.scope.launch { com.ohav.noted.sync.Linked.answer(a.id, false) } },
        ) {
            app.scope.launch { com.ohav.noted.sync.Linked.answer(a.id, true) }
            toasts.show("„$cat” נפתחה ב$dev", com.ohav.noted.design.Ph.LockSimpleOpen)
        }
    }
    val reminders by app.reminders.all.collectAsStateWithLifecycle(initialValue = emptyList())
    val remindersById = remember(reminders) { reminders.associateBy { it.id } }
    val placeReminders by app.places.reminders.collectAsStateWithLifecycle(initialValue = emptyList())
    val places by app.places.places.collectAsStateWithLifecycle(initialValue = emptyList())
    val placeChips = remember(placeReminders, places) {
        val byId = places.associateBy { it.id }
        placeReminders.filter { !it.fired }.associate { it.id to PlaceChip(PlaceWords.chip(it, byId[it.placeId]), it.leave, it.always) }
    }

    CompositionLocalProvider(
        LocalOverlays provides overlays, LocalReminders provides remindersById, LocalPlaceChips provides placeChips,
        com.ohav.noted.ui.lock.LocalPrivacy provides privacy, com.ohav.noted.ui.lock.LocalLock provides lock,
    ) {
    Box(Modifier.fillMaxSize().background(Noted.colors.bg)) {
        AnimatedContent(
            modifier = Modifier.graphicsLayer {
                val b = overlays.blur
                renderEffect = if (Build.VERSION.SDK_INT >= 31 && b > .01f) BlurEffect(b * 10.dp.toPx(), b * 10.dp.toPx(), TileMode.Clamp) else null
            },
            targetState = screen,
            transitionSpec = {
                // RTL: going deeper enters from the left (end side), back returns from the right.
                val forward = targetState == "categories" || targetState in setOf("archive", "trash") || targetState == "settings" && initialState == "main"
                (slideInHorizontally(Motion.glide()) { if (forward) -it / 3 else it / 3 } + fadeIn(Motion.glide()))
                    .togetherWith(slideOutHorizontally(Motion.glide()) { if (forward) it / 4 else -it / 4 } + fadeOut(Motion.glide()))
            },
            label = "screen",
        ) { s ->
            when (s) {
                "settings" -> SettingsScreen(
                    app, toasts, onBack = { screen = "main" }, onCategories = { catsFrom = "settings"; screen = "categories" },
                    onShelf = { openShelf(it, "settings") },
                )
                "archive" -> ShelfScreen(app, toasts, Shelf.Archive, onBack = { screen = shelfFrom })
                "trash" -> ShelfScreen(app, toasts, Shelf.Trash, onBack = { screen = shelfFrom })
                "categories" -> CategoriesScreen(app, toasts, overlays, onBack = { screen = catsFrom })
                else -> MainScreen(app, toasts, openNote, invite, onSettings = { screen = "settings" }, onCategories = { catsFrom = "main"; screen = "categories" }, onShelf = { openShelf(it, "main") })
            }
        }
        overlays.layer?.invoke()
        SheetHost(overlays.sheet)
        DialogHost(overlays.dialog)
        ToastHost(toasts, Modifier.align(Alignment.BottomCenter), lift = if (screen == "main") 90.dp else 0.dp)
        com.ohav.noted.ui.lock.LockHost(app, lock, overlays)
    }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun MainScreen(app: NotedApp, toasts: ToastState, openNote: MutableState<String?>, invite: MutableState<String?>, onSettings: () -> Unit, onCategories: () -> Unit, onShelf: (Shelf) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val chrome = remember { Chrome() }
    val lock = com.ohav.noted.ui.lock.LocalLock.current
    // a locked note opens only after the code / a fingerprint, and locks again once the editor lets go
    DisposableEffect(chrome.editor) {
        chrome.editor.gate = { n, retry ->
            if (app.privacy.open(n.id)) true
            else {
                lock.ask(n.title.ifBlank { null }) { app.privacy.unlock(n.id); retry() }
                false
            }
        }
        onDispose { chrome.editor.gate = null }
    }
    LaunchedEffect(chrome.editor) {
        snapshotFlow { chrome.editor.note?.id }.collect { id -> if (id == null || id != app.privacy.unlocked) app.privacy.relock() }
    }
    val density = LocalDensity.current
    val shift = with(density) { 28.dp.roundToPx() }
    val config = LocalConfiguration.current
    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }

    fun midRect() = with(density) {
        val w = config.screenWidthDp.dp.toPx()
        val h = config.screenHeightDp.dp.toPx()
        Rect(16.dp.toPx(), h / 2 - 100.dp.toPx(), w - 16.dp.toPx(), h / 2 + 100.dp.toPx())
    }
    // The editor is taken by another note: let a closing one land, or put an open one away (it saves
    // on dispose), so a notification / the widget always gets to show its note.
    suspend fun freeEditor() {
        val ed = chrome.editor
        if (ed.closing) snapshotFlow { ed.note }.first { it == null }
        else if (ed.note != null) ed.finish()
    }
    // Open a note from a notification (from its card when home shows it, else mid-screen) or the
    // widget's + (a fresh note). Collected, not keyed on the value: clearing it must not cancel the
    // open halfway through the database work — that left a new note created but never shown.
    val overlays = LocalOverlays.current
    LaunchedEffect(Unit) {
        snapshotFlow { openNote.value }.filterNotNull().collect { id ->
            openNote.value = null
            if (id.startsWith(com.ohav.noted.MainActivity.NEW_PREFIX)) {
                // the widget's + / quick create: a fresh note ("<mode>:<category>", "" = my "בית", else my first category)
                val spec = id.removePrefix(com.ohav.noted.MainActivity.NEW_PREFIX)
                val mode = spec.substringBefore(':')
                val want = spec.substringAfter(':', "")
                if (want == com.ohav.noted.data.SHARED_VIEW) {
                    // the widget on "משותף": a new shared note, living in the shared tab until it's placed
                    tab = Tab.Shared
                    val n = app.notes.create("", com.ohav.noted.design.NoteColor.entries[((System.currentTimeMillis() / 1000) % 8).toInt()])
                    freeEditor()
                    chrome.editor.open(n, midRect(), fresh = true, start = mode)
                    toasts.show("כשהפתק מוכן — מזמינים אליו", Ph.UsersThree, action = "הזמנה", millis = 6000) {
                        com.ohav.noted.ui.share.openShareSheet(app, overlays, toasts, app.scope, n.id)
                    }
                    return@collect
                }
                val known = want.isNotEmpty() && app.notes.categoriesNow().any { it.id == want }
                val cat = (if (known) want else app.notes.categoriesDefault()) ?: return@collect
                tab = Tab.Home
                if (known) chrome.showCat = cat
                val first = if (mode == com.ohav.noted.ui.editor.Start.LIST)
                    listOf(com.ohav.noted.data.Block(java.util.UUID.randomUUID().toString(), com.ohav.noted.data.BlockType.Check)) else emptyList()
                val n = app.notes.create(cat, com.ohav.noted.design.NoteColor.entries[((System.currentTimeMillis() / 1000) % 8).toInt()], blocks = first)
                freeEditor()
                chrome.editor.open(n, midRect(), fresh = true, start = mode, askCat = !known)
                return@collect
            }
            val n = app.notes.get(id)?.takeIf { it.trashedAt == null } ?: run { toasts.show("הפתק כבר לא קיים", Ph.Info); return@collect }
            if (chrome.editor.note?.id == id && !chrome.editor.closing) return@collect
            freeEditor()
            chrome.editor.open(n, chrome.editor.cardRect?.invoke(id) ?: midRect())
        }
    }
    // an invite link was opened: join, then the note opens from the shared tab
    LaunchedEffect(Unit) {
        snapshotFlow { invite.value }.filterNotNull().collect { token ->
        invite.value = null
        openJoinSheet(app, overlays, toasts, token, onFolder = { id -> tab = Tab.Home; chrome.showCat = id }) { n ->
            tab = Tab.Shared
            chrome.editor.open(n, midRect())
        }
        }
    }
    val notes by app.notes.notes.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by app.notes.categories.collectAsStateWithLifecycle(initialValue = emptyList())
    // someone changed a shared note, or shared one with me, since I last looked
    val news by com.ohav.noted.sync.News.ids.collectAsStateWithLifecycle()
    val hasNews = remember(news, notes) { news.isNotEmpty() && notes.any { it.id in news } }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                // tabs further along sit to the left in RTL
                val dir = if (targetState.ordinal > initialState.ordinal) -1 else 1
                (slideInHorizontally(Motion.glide()) { dir * shift } + fadeIn(Motion.glide()))
                    .togetherWith(fadeOut(Motion.glide()))
            },
            label = "tab",
        ) { t ->
            when (t) {
                Tab.Home -> HomeScreen(app, toasts, chrome, onSettings, onCategories, onShelf)
                Tab.Shared -> SharedScreen(app, toasts, notes, categories, onFolder = { id -> chrome.showCat = id; tab = Tab.Home }) { n, rect, fresh -> chrome.editor.open(n, rect ?: midRect(), fresh) }
                Tab.Agenda -> TabPage("לוח") {
                    Agenda(notes, categories) { n, rect -> chrome.editor.open(n, rect) }
                }
                Tab.Places -> PlacesScreen(app, toasts, notes, settled = transition.currentState == EnterExitState.Visible) { n ->
                    val rect = with(density) {
                        val w = config.screenWidthDp.dp.toPx()
                        val h = config.screenHeightDp.dp.toPx()
                        Rect(16.dp.toPx(), h / 2 - 100.dp.toPx(), w - 16.dp.toPx(), h / 2 + 100.dp.toPx())
                    }
                    chrome.editor.open(n, rect)
                }
            }
        }
        BottomNav(
            tab = tab,
            away = chrome.navAway || chrome.navHidden || chrome.cardOpen && tab == Tab.Home,
            badge = if (tab != Tab.Shared && hasNews) Tab.Shared else null,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) { picked ->
            if (picked == tab) {
                if (picked == Tab.Home) chrome.scrollTopTick++
            } else {
                tab = picked
                chrome.navAway = false
            }
        }
        EditorHost(app, chrome.editor, toasts)
    }
}

/** Other tabs: giant title like the home category, content under it. */
@Composable
private fun TabPage(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.statusBarsPadding().padding(top = 14.dp).height(64.dp))
        Text(title, style = Noted.type.cat, color = Noted.colors.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp))
        content()
        Box(Modifier.height(140.dp))
    }
}

/** Floating light bar. The active tab gets a sliding accent-tinted squircle, a filled accent icon and its label. */
@Composable
private fun BottomNav(tab: Tab, away: Boolean, badge: Tab?, modifier: Modifier = Modifier, onSelect: (Tab) -> Unit) {
    val c = Noted.colors
    val awayP by animateFloatAsState(if (away) 1f else 0f, Motion.glide(), label = "navAway")
    BoxWithConstraints(
        modifier
            .navigationBarsPadding()
            .padding(start = 22.dp, end = 22.dp, bottom = 18.dp)
            .fillMaxWidth()
            .height(74.dp)
            .graphicsLayer { translationY = awayP * size.height * 1.4f + awayP * 40.dp.toPx() },
    ) {
        val itemW = (maxWidth - 16.dp) / Tab.entries.size
        val x by animateDpAsState(8.dp + itemW * tab.ordinal + 8.dp, Motion.glide(), label = "ind")
        Box(
            Modifier
                .fillMaxSize()
                .softShadow(Shadows.float(c.isDark), 30.dp, c.surface)
                .clip(Squircle(30.dp))
                .background(c.surface)
                .drawBehind {
                    val o = Squircle(30.dp).createOutline(size, layoutDirection, this)
                    drawOutline(o, c.line, style = Stroke(1.5.dp.toPx()))
                },
        ) {
            // offset() follows layout direction, so the indicator counts from the right in RTL
            Box(Modifier.offset(x = x, y = 9.dp).size(itemW - 16.dp, 56.dp).clip(Squircle(22.dp)).background(c.accentSoft))
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                Tab.entries.forEach { t -> NavItem(t, t == tab, t == badge, Modifier.weight(1f)) { onSelect(t) } }
            }
        }
    }
}

@Composable
private fun NavItem(t: Tab, on: Boolean, badge: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Noted.colors
    val col by animateColorAsState(if (on) c.accent else c.ink2, Motion.glide(), label = "navCol")
    val p by animateFloatAsState(if (on) 1f else 0f, Motion.glide(), label = "navOn")
    val lift by animateFloatAsState(if (on) 1f else 0f, Motion.touch(), label = "navLift")
    Box(modifier.fillMaxHeight().press(scale = .9f, onClick = onClick), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (on) t.iconOn else t.icon, t.label,
                Modifier.size(22.dp).graphicsLayer { translationY = -lift * 1.dp.toPx() }, tint = col,
            )
            Box(Modifier.height(16.dp * p + 1.dp).graphicsLayer { alpha = p; translationY = (1f - p) * 4.dp.toPx() }) {
                Text(t.label, style = Noted.type.tiny, color = col, maxLines = 1)
            }
        }
        if (badge) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 15.dp).offset(x = 14.dp)
                    .size(13.dp).clip(CircleShape).background(c.surface).padding(2.5.dp).clip(CircleShape).background(c.accent),
            )
        }
    }
}

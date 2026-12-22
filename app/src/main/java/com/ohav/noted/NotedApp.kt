package com.ohav.noted

import android.app.Application
import com.ohav.noted.data.NotedDatabase
import com.ohav.noted.data.NotesRepository
import com.ohav.noted.places.Places
import com.ohav.noted.reminders.Notifier
import com.ohav.noted.reminders.Reminders
import com.ohav.noted.settings.SettingsRepository
import com.ohav.noted.sync.Account
import com.ohav.noted.sync.Sharing
import com.ohav.noted.sync.Sync
import com.ohav.noted.update.Updater
import com.ohav.noted.widget.NotedWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class NotedApp : Application() {
    val scope = CoroutineScope(SupervisorJob())
    lateinit var db: NotedDatabase private set
    lateinit var notes: NotesRepository private set
    lateinit var settings: SettingsRepository private set
    lateinit var updater: Updater private set
    lateinit var reminders: Reminders private set
    lateinit var places: Places private set
    lateinit var account: Account private set
    lateinit var sync: Sync private set
    lateinit var sharing: Sharing private set
    lateinit var bin: com.ohav.noted.sync.Bin private set
    lateinit var privacy: com.ohav.noted.data.Privacy private set
    lateinit var backup: com.ohav.noted.backup.Backup private set
    lateinit var templates: com.ohav.noted.data.Templates private set
    lateinit var wear: com.ohav.noted.wear.WearLink private set

    lateinit var ocr: com.ohav.noted.data.Ocr private set

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        com.ohav.noted.data.Shop.init(this)
        db = NotedDatabase.create(this)
        notes = NotesRepository(db)
        templates = com.ohav.noted.data.Templates(db)
        privacy = com.ohav.noted.data.Privacy(this)
        reminders = Reminders(this, db)
        places = Places(this, db)
        Notifier.ensureChannel(this)
        com.ohav.noted.reminders.Shade.load(this)
        com.ohav.noted.sync.News.load(this)
        settings = SettingsRepository(this)
        updater = Updater(this)
        account = Account(this, scope)
        sync = Sync(this, db, account, scope).also { it.start() }
        sharing = Sharing(account, sync, notes)
        backup = com.ohav.noted.backup.Backup(this)
        bin = com.ohav.noted.sync.Bin(this, notes, reminders, places, account, sync, sharing)
        // the watch app's copy of the notes follows every change (a no-op without Wear OS)
        wear = com.ohav.noted.wear.WearLink(this).also { it.start() }
        // the text in pictures and PDFs, for search
        ocr = com.ohav.noted.data.Ocr(this, db, scope).also { it.start() }
        scope.launch { notes.seedIfEmpty() }
        // a new note left empty when the app went away with it open: gone, like closing it would have
        val launched = System.currentTimeMillis()
        scope.launch {
            notes.leftovers(before = launched).forEach { id ->
                if (reminders.get(id) == null && places.reminder(id) == null) sync.discard(id)
            }
        }
        // the bin keeps a note 30 days; then media files no note (nor the cloud's copy of one) points at
        scope.launch {
            bin.sweep()
            // earlier versions age out (60 days, thinning as they go); a note gone for good takes its own
            runCatching { notes.versions.thin(notes.allIds()) }
            val keep = HashSet(notes.filesInUse(except = emptySet()))
            keep += notes.versions.files()
            db.sync().shadows().forEach { keep += com.ohav.noted.data.Media.namesIn(it.json) }
            val gone = com.ohav.noted.data.Media.sweep(this@NotedApp, keep)
            gone.chunked(500).forEach { db.sync().dropMedia(it) }
            sync.forgetRead(gone)
        }
        scope.launch { updater.check(quiet = true) }
        // anything missed while we weren't running rings now; after that, every change re-arms the alarm
        scope.launch {
            reminders.fireDue()
            reminders.observeTick().debounce(250).collect { reminders.schedule() }
        }
        // notes pinned to the shade follow their content
        scope.launch { notes.notes.drop(1).debounce(600).collect { com.ohav.noted.reminders.NoteShade.refresh(this@NotedApp, it) } }
        // fences follow every change to places / place reminders / notes (throttled inside)
        scope.launch { places.observeTick().debounce(400).collect { places.sync() } }
        // home-screen widgets follow notes, categories, reminders and the look (a no-op without widgets)
        scope.launch {
            combine(notes.notes, notes.categories, settings.settings, reminders.all, places.reminders, privacy.flags, com.ohav.noted.data.Ticked.version) { _ -> }.drop(1).debounce(500)
                .collect { NotedWidget.refresh(this@NotedApp) }
        }
    }
}

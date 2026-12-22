package com.ohav.noted.sync

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.ohav.noted.data.Blocks
import com.ohav.noted.data.Media
import com.ohav.noted.data.MediaExtra
import com.ohav.noted.data.NotesRepository
import com.ohav.noted.data.shareInfo
import com.ohav.noted.places.Places
import com.ohav.noted.reminders.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The recycle bin's far end: deleting notes for good. A note goes with its reminders (time and
 * place), the media files no other note still uses (here and, for my own notes, in the cloud)
 * and its cloud copy — or, for a note someone shared with me, my seat in it.
 */
class Bin(
    private val ctx: Context,
    private val notes: NotesRepository,
    private val reminders: Reminders,
    private val places: Places,
    private val account: Account,
    private val sync: Sync,
    private val sharing: Sharing,
) {
    suspend fun purge(ids: List<String>) {
        if (ids.isEmpty()) return
        val gone = ids.mapNotNull { notes.get(it) }
        // versions the site kept that never came here: they (and their files) go with the note
        withTimeoutOrNull(4_000) { coroutineScope { gone.forEach { launch { sync.fetchVersions(it.id) } } } }
        val keep = notes.filesInUse(except = ids.toSet()) + notes.versions.files(exceptNotes = ids.toSet())
        val uid = account.user.value?.uid
        val storage = if (account.available && uid != null) runCatching { FirebaseStorage.getInstance() }.getOrNull() else null
        for (n in gone) {
            reminders.removeAll(n.id)
            places.removeAll(n.id)
            val sh = n.shareInfo
            // someone else's note shared with me alone: step out, or it comes back with the next pull
            if (!sh.isOwner && sh.folder.isEmpty() && uid != null) sharing.leave(n.id)
            // someone else's note in a folder shared with me: I can't step out of one note, so it stays gone for me alone
            if (!sh.isOwner && sh.folder.isNotEmpty() && uid != null && account.available) {
                runCatching { FirebaseFirestore.getInstance().collection("notes").document(n.id).update("u.$uid.purged", true) }
            }
            val files = (Blocks.parse(n.blocks).flatMap { MediaExtra.files(it) } + notes.versions.filesOf(listOf(n.id))).distinct().filter { it !in keep }
            notes.versions.dropNotes(listOf(n.id))
            sync.discard(n.id)
            withContext(Dispatchers.IO) { files.forEach { Media.file(ctx, it).delete() } }
            sync.forgetRead(files)
            // not awaited: offline, the delete waits like any other write; others' uploads stay (rules)
            if (sh.isOwner && storage != null) files.forEach { f -> runCatching { storage.reference.child("users/$uid/media/$f").delete() } }
        }
    }

    /** Notes that sat in the bin longer than [DAYS]: gone (on every launch). */
    suspend fun sweep(now: Long = System.currentTimeMillis()) = purge(notes.trashedBefore(now - DAYS * DAY_MS))

    companion object {
        const val DAYS = 30
        const val DAY_MS = 24L * 60 * 60 * 1000

        /** Whole days left before a note thrown at [trashedAt] is deleted (0 = today). */
        fun daysLeft(trashedAt: Long, now: Long = System.currentTimeMillis()): Int =
            ((trashedAt + DAYS * DAY_MS - now) / DAY_MS).toInt().coerceIn(0, DAYS)
    }
}

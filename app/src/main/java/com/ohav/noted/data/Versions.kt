package com.ohav.noted.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * An earlier state of a note — what it held right before a change worth being able to undo.
 * Synced to `users/{uid}/versions/{id}` (text only: media files stay where they are and are kept
 * while a version points at them).
 */
@Entity(tableName = "versions")
data class NoteVersionEntity(
    @PrimaryKey val id: String,
    val noteId: String,
    val at: Long,
    val title: String,
    val blocks: String,
    /** Why it was kept: [Why]. */
    val why: String,
    val synced: Boolean = false,
)

@Dao
interface VersionDao {
    @Query("SELECT * FROM versions WHERE noteId = :noteId AND why != 'gone' ORDER BY at DESC")
    fun observe(noteId: String): Flow<List<NoteVersionEntity>>

    @Query("SELECT * FROM versions WHERE noteId = :noteId AND why != 'gone' ORDER BY at DESC LIMIT 1")
    suspend fun latest(noteId: String): NoteVersionEntity?

    @Query("SELECT * FROM versions WHERE why != 'gone'")
    suspend fun all(): List<NoteVersionEntity>

    @Query("SELECT * FROM versions WHERE noteId IN (:noteIds) AND why != 'gone'")
    suspend fun forNotes(noteIds: List<String>): List<NoteVersionEntity>

    @Query("SELECT * FROM versions WHERE synced = 0")
    fun observeUnsynced(): Flow<List<NoteVersionEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(v: NoteVersionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(v: List<NoteVersionEntity>)

    @Query("UPDATE versions SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Query("DELETE FROM versions WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)

    /** Synced ones leave a tombstone until the cloud copy is deleted too. */
    @Query("UPDATE versions SET why = 'gone', title = '', blocks = '', synced = 0 WHERE id IN (:ids) AND synced = 1")
    suspend fun bury(ids: List<String>)

    @Query("DELETE FROM versions WHERE id IN (:ids) AND synced = 0 AND why != 'gone'")
    suspend fun deleteUnsent(ids: List<String>)
}

object Why {
    /** The note as it was before a new round of editing (after a pause, or hours since the last version). */
    const val SESSION = "session"
    /** Right before a lot went at once (rows, a chunk of text, a photo / recording). */
    const val DELETE = "delete"
    /** Right before another device's / person's change replaced or removed something here. */
    const val SYNC = "sync"
    /** Right before an earlier version was brought back. */
    const val RESTORE = "restore"
    /** A tombstone: removed here, its cloud copy still to delete. */
    const val GONE = "gone"
}

/** When a version is worth keeping, and which ones stay as they age. Pure: tested on the JVM. */
object VersionRules {
    const val MIN = 60_000L
    const val HOUR = 60 * MIN
    const val DAY = 24 * HOUR
    /** A write after this long a quiet spell starts a new round of editing. */
    const val PAUSE = 20 * MIN
    /** However steady the editing, a version at least this often. */
    const val STALE = 6 * HOUR
    const val KEEP_DAYS = 60
    const val MAX_PER_NOTE = 40

    enum class Source { EDIT, SYNC }
    private val KEPT_MEDIA = setOf(BlockType.Images, BlockType.Voice, BlockType.Draw, BlockType.Link, BlockType.Place, BlockType.Pdf)

    private fun Block.weight() = text.trim().length + if (type in KEPT_MEDIA) 40 else 0
    fun blank(title: String, blocks: List<Block>) = title.isBlank() && blocks.all { it.weight() == 0 }

    /** Non-empty rows gone, characters lost overall, media rows gone. */
    data class Loss(val rows: Int, val chars: Int, val media: Int)

    fun loss(old: List<Block>, new: List<Block>): Loss {
        val ids = new.mapTo(HashSet()) { it.id }
        val gone = old.filter { it.id !in ids && it.weight() > 0 }
        return Loss(gone.size, old.sumOf { it.weight() } - new.sumOf { it.weight() }, gone.count { it.type in KEPT_MEDIA })
    }

    /** Why the note as it is ([oldTitle]/[old]) should be kept before becoming [newTitle]/[new]; null = not worth it. */
    fun reason(
        oldTitle: String, old: List<Block>, newTitle: String, new: List<Block>, source: Source,
        lastWriteAt: Long, latestVersionAt: Long?, now: Long,
    ): String? {
        if (blank(oldTitle, old)) return null
        if (oldTitle == newTitle && old == new) return null
        val l = loss(old, new)
        return when {
            source == Source.SYNC && (l.rows >= 1 || l.chars >= 15 || (oldTitle.isNotBlank() && oldTitle != newTitle)) -> Why.SYNC
            l.rows >= 2 || l.chars >= 60 || l.media >= 1 -> Why.DELETE
            now - lastWriteAt >= PAUSE -> Why.SESSION
            latestVersionAt == null || now - latestVersionAt >= STALE -> Why.SESSION
            else -> null
        }
    }

    /**
     * [list] newest first, without repeats: what the site wrote over is kept there and here, the same
     * content twice in a row — it shows once, at the time it was first kept.
     */
    fun tidy(list: List<NoteVersionEntity>): List<NoteVersionEntity> {
        val rows = list.map { Blocks.parse(it.blocks) }
        return list.filterIndexed { i, v -> i == list.lastIndex || v.title != list[i + 1].title || rows[i] != rows[i + 1] }
    }

    /**
     * Which of one note's versions go: everything from the last 2 days (up to 20), then the newest
     * of each day up to 2 weeks, the newest of each week up to [KEEP_DAYS]; nothing older.
     */
    fun thin(ats: List<Pair<String, Long>>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Set<String> {
        val drop = HashSet<String>()
        val seen = HashSet<String>()
        var recent = 0
        var kept = 0
        for ((id, at) in ats.sortedByDescending { it.second }) {
            val age = now - at
            val keep = when {
                age > KEEP_DAYS * DAY -> false
                age <= 2 * DAY -> recent++ < 20
                age <= 14 * DAY -> seen.add("d" + Instant.ofEpochMilli(at).atZone(zone).toLocalDate())
                else -> seen.add("w" + ChronoUnit.WEEKS.between(Instant.EPOCH.atZone(zone).toLocalDate(), Instant.ofEpochMilli(at).atZone(zone).toLocalDate()))
            }
            if (keep && kept < MAX_PER_NOTE) kept++ else drop += id
        }
        return drop
    }
}

class Versions(db: NotedDatabase) {
    private val dao = db.versions()

    fun observe(noteId: String): Flow<List<NoteVersionEntity>> = dao.observe(noteId)

    /** Called right before [cur]'s content is replaced: keeps it when [VersionRules.reason] says so. */
    suspend fun beforeWrite(cur: NoteEntity, newTitle: String, newBlocks: List<Block>, source: VersionRules.Source, now: Long = System.currentTimeMillis()) {
        val old = Blocks.parse(cur.blocks)
        val latest = dao.latest(cur.id)
        val why = VersionRules.reason(cur.title, old, newTitle, newBlocks, source, cur.updatedAt, latest?.at, now) ?: return
        put(cur.id, cur.title, cur.blocks, why, latest, now)
    }

    /** Keeps the note as it is now, whatever the rules say (before an earlier version replaces it). */
    suspend fun keepNow(noteId: String, title: String, blocks: List<Block>, why: String) {
        if (VersionRules.blank(title, blocks)) return
        put(noteId, title, Blocks.serialize(blocks), why, dao.latest(noteId), System.currentTimeMillis())
    }

    private suspend fun put(noteId: String, title: String, blocks: String, why: String, latest: NoteVersionEntity?, now: Long) {
        // the same content twice is one version
        if (latest != null && latest.title == title && Blocks.parse(latest.blocks) == Blocks.parse(blocks)) return
        dao.insert(NoteVersionEntity(UUID.randomUUID().toString(), noteId, now, title, blocks, why))
    }

    /** From another device (the cloud): kept as they are. */
    suspend fun absorb(list: List<NoteVersionEntity>) = dao.insertAll(list.map { it.copy(synced = true) })

    /** Ages every note's versions out (on launch); versions of notes no longer here go with them. */
    suspend fun thin(liveNoteIds: Set<String>, now: Long = System.currentTimeMillis()) {
        val all = dao.all()
        val drop = all.filter { it.noteId !in liveNoteIds }.map { it.id }.toMutableSet()
        all.filter { it.noteId in liveNoteIds }.groupBy { it.noteId }.values.forEach { vs ->
            drop += VersionRules.thin(vs.map { it.id to it.at }, now)
        }
        drop(drop.toList())
    }

    suspend fun dropNotes(noteIds: List<String>) = drop(dao.forNotes(noteIds).map { it.id })

    private suspend fun drop(ids: List<String>) {
        if (ids.isEmpty()) return
        // never sent: just gone; sent: a tombstone, so sync deletes the cloud copy too
        ids.chunked(500).forEach { dao.deleteUnsent(it); dao.bury(it) }
    }

    /** Media files any version points at (kept on the device while it does). */
    suspend fun files(exceptNotes: Set<String> = emptySet()): Set<String> =
        dao.all().filter { it.noteId !in exceptNotes }.flatMapTo(HashSet()) { v -> Blocks.parse(v.blocks).flatMap { MediaExtra.files(it) } }

    suspend fun filesOf(noteIds: List<String>): Set<String> =
        dao.forNotes(noteIds).flatMapTo(HashSet()) { v -> Blocks.parse(v.blocks).flatMap { MediaExtra.files(it) } }
}

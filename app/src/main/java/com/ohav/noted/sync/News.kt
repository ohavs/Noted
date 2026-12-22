package com.ohav.noted.sync

import android.content.Context
import android.content.SharedPreferences
import com.ohav.noted.data.Block
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Shared notes someone else changed (or shared with me) since I last looked: the dot on the shared
 * tab, and on the note's row there. Sync marks them; opening the note, or leaving the tab, clears.
 */
object News {
    private const val KEY = "ids"
    private const val HUSH_MS = 2 * 60_000L
    private var prefs: SharedPreferences? = null
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids

    /** A folder I just joined: its notes pouring in aren't news. Folder id → until when. */
    private val hushed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("shared_news", Context.MODE_PRIVATE)
        prefs = p
        _ids.value = p.getStringSet(KEY, null).orEmpty().toSet()
    }

    @Synchronized private fun set(next: Set<String>) {
        if (next == _ids.value) return
        _ids.value = next
        prefs?.edit()?.putStringSet(KEY, next)?.apply()
    }

    fun mark(id: String) = set(_ids.value + id)
    fun seen(id: String) = set(_ids.value - id)
    fun clear() = set(emptySet())

    fun hush(folder: String) { hushed[folder] = System.currentTimeMillis() + HUSH_MS }
    fun isHushed(folder: String) = folder.isNotEmpty() && (hushed[folder] ?: 0L) > System.currentTimeMillis()

    /**
     * Did someone other than [me] change what the note says? [by] = block id → who last wrote it,
     * [author] = who wrote the note last. Ticking a line or moving it isn't news (as with notifications).
     */
    fun byOthers(
        me: String, author: String?, by: Map<String, String>,
        oldTitle: String, old: List<Block>, title: String, now: List<Block>,
    ): Boolean {
        val was = old.associateBy { it.id }
        fun says(b: Block) = b.text.trim() to b.extra
        fun blank(b: Block) = b.text.isBlank() && b.extra.isEmpty()
        val wrote = now.any { b ->
            val who = by[b.id]
            val prev = was[b.id]
            who != null && who != me && if (prev == null) !blank(b) else says(prev) != says(b)
        }
        if (wrote) return true
        if (author == null || author == me) return false
        val ids = now.mapTo(HashSet()) { it.id }
        return oldTitle != title || old.any { it.id !in ids && !blank(it) }
    }
}

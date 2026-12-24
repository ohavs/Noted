package com.ohav.noted.data

import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Block types mirror the prototype editor. */
enum class BlockType { P, H1, H2, H3, Quote, Bullet, Num, Check, Divider, Images, Voice, Draw, Link, Place, Pdf }

/**
 * Inline style over [start, end) of a block's text.
 * [style]: "b" bold, "i" italic, "u" underline, "s" strike, "c:<Ink>" text colour, "h:<Ink>" marker.
 */
data class Span(val start: Int, val end: Int, val style: String)

data class Block(
    val id: String,
    val type: BlockType,
    val text: String = "",
    val done: Boolean = false,
    val indent: Int = 0,
    val spans: List<Span> = emptyList(),
    /** Per-type payload of media blocks as a JSON object (see [MediaExtra]); empty for text. */
    val extra: String = "",
)

object Blocks {
    fun parse(json: String): List<Block> = runCatching {
        val a = JSONArray(json)
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            val sp = o.optJSONArray("spans")
            Block(
                id = o.optString("id"),
                type = runCatching { BlockType.valueOf(o.optString("type", "P")) }.getOrDefault(BlockType.P),
                text = o.optString("text"),
                done = o.optBoolean("done"),
                indent = o.optInt("indent"),
                spans = if (sp == null) emptyList() else List(sp.length()) { j ->
                    val s = sp.getJSONObject(j)
                    Span(s.optInt("s"), s.optInt("e"), s.optString("t"))
                },
                extra = o.optJSONObject("x")?.toString().orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    fun serialize(blocks: List<Block>): String = JSONArray().apply {
        blocks.forEach { b ->
            val o = JSONObject().put("id", b.id).put("type", b.type.name).put("text", b.text).put("done", b.done).put("indent", b.indent)
            if (b.extra.isNotEmpty()) runCatching { o.put("x", JSONObject(b.extra)) }
            if (b.spans.isNotEmpty()) {
                o.put("spans", JSONArray().apply { b.spans.forEach { put(JSONObject().put("s", it.start).put("e", it.end).put("t", it.style)) } })
            }
            put(o)
        }
    }.toString()
}

/**
 * A ticked checklist row sinks to the bottom of its list; unticked, it rises back above the done ones.
 * The list = the run of checklist rows around [i] at its indent (deeper rows travel with their parent).
 * [list] already holds the new state of row [i]. Shared by the repository, the editor and (copied) the watch.
 * [seat]: where rows stood when row [i] was ticked (lower = higher up; null = unknown). Unticked with one,
 * the row goes back above the open row that was below it then, instead of to the end of the open rows.
 */
fun <T> sinkChecked(list: List<T>, i: Int, isCheck: (T) -> Boolean, indent: (T) -> Int, done: (T) -> Boolean, seat: ((T) -> Int?)? = null): List<T> {
    if (i !in list.indices || !isCheck(list[i])) return list
    val lvl = indent(list[i])
    var s = i
    while (s > 0 && isCheck(list[s - 1]) && indent(list[s - 1]) >= lvl) s--
    var e = i
    while (e < list.lastIndex && isCheck(list[e + 1]) && indent(list[e + 1]) >= lvl) e++
    var k = s
    while (k <= e && indent(list[k]) > lvl) k++
    val head = s until k
    val units = ArrayList<IntRange>()
    while (k <= e) {
        val st = k++
        while (k <= e && indent(list[k]) > lvl) k++
        units += st until k
    }
    val mine = units.firstOrNull { i in it } ?: return list
    val others = units.filter { it != mine }
    val open = others.indexOfFirst { done(list[it.first]) }.let { if (it < 0) others.size else it }
    val mySeat = seat?.invoke(list[i])
    val at = when {
        done(list[i]) -> others.size
        // right above the first open row that stood below it then (rows added since have no seat)
        mySeat != null -> (0 until open).firstOrNull { k -> seat(list[others[k].first])?.let { it > mySeat } == true }
            ?: (0 until open).lastOrNull { k -> seat(list[others[k].first]) != null }?.plus(1) ?: open
        else -> open
    }
    val ordered = others.toMutableList().apply { add(at, mine) }
    if (ordered == units) return list
    return list.subList(0, s) + head.map { list[it] } + ordered.flatMap { r -> r.map { list[it] } } + list.subList(e + 1, list.size)
}

/** Every ticked row below the open ones in its list (rows ticked before sinking existed, or while it was cut short). Stable. */
fun <T> settleChecked(list: List<T>, isCheck: (T) -> Boolean, indent: (T) -> Int, done: (T) -> Boolean): List<T> {
    var out = list
    for (x in list.filter { isCheck(it) && done(it) }) out = sinkChecked(out, out.indexOfFirst { it === x }, isCheck, indent, done)
    return out
}

/** A list with done rows in it: its [rows], and where its done part begins ([seam]; null when only deeper rows are done). */
data class DoneList(val rows: IntRange, val seam: Int?)

/**
 * Every list (run of checklist rows) with something done. The done part begins at the first ticked row at the
 * list's own indent: the editor leaves open room above it, to write the next rows in.
 */
fun <T> doneLists(list: List<T>, isCheck: (T) -> Boolean, indent: (T) -> Int, done: (T) -> Boolean): List<DoneList> {
    val out = ArrayList<DoneList>()
    var i = 0
    while (i < list.size) {
        if (!isCheck(list[i])) { i++; continue }
        val s = i
        while (i < list.size && isCheck(list[i])) i++
        val rows = s until i
        if (rows.none { done(list[it]) }) continue
        val lvl = rows.minOf { indent(list[it]) }
        out += DoneList(rows, rows.firstOrNull { indent(list[it]) == lvl && done(list[it]) })
    }
    return out
}

/** The rows folded away with the done ones: every ticked row, and whatever sits under it. */
fun <T> doneRows(list: List<T>, isCheck: (T) -> Boolean, indent: (T) -> Int, done: (T) -> Boolean): List<T> {
    var under = -1 // indent of the ticked row above, while still inside it
    return list.filter { r ->
        if (!isCheck(r)) { under = -1; return@filter false }
        if (under >= 0 && indent(r) > under) return@filter true
        under = if (done(r)) indent(r) else -1
        under >= 0
    }
}

/** Clearing the done [rows]: the ones that stay → their indent then (an open row under a cleared one moves up a level). */
fun <T> keptRows(rows: List<T>, isCheck: (T) -> Boolean, indent: (T) -> Int, done: (T) -> Boolean): List<Pair<T, Int>> {
    val gone = ArrayList<Int>() // indents of the cleared rows this one sits under
    val out = ArrayList<Pair<T, Int>>()
    for (r in rows) {
        if (!isCheck(r)) { gone.clear(); out += r to indent(r); continue }
        while (gone.isNotEmpty() && gone.last() >= indent(r)) gone.removeAt(gone.lastIndex)
        if (done(r)) gone += indent(r) else out += r to indent(r) - gone.size
    }
    return out
}

fun List<Block>.withoutDone(): List<Block> =
    keptRows(this, { it.type == BlockType.Check }, { it.indent }, { it.done }).map { (b, lvl) -> if (b.indent == lvl) b else b.copy(indent = lvl) }

/** "3 שורות נוקו" — after clearing [n] done rows. */
fun clearedText(n: Int): String = if (n == 1) "שורה אחת נוקתה" else "$n שורות נוקו"

fun List<Block>.settleChecked(): List<Block> = settleChecked(this, { it.type == BlockType.Check }, { it.indent }, { it.done })

fun List<Block>.sinkChecked(id: String): List<Block> =
    sinkChecked(this, indexOfFirst { it.id == id }, { it.type == BlockType.Check }, { it.indent }, { it.done })

/**
 * Rows ticked a moment ago. A done row stays in sight (struck through, at the bottom) for [SHOW_MS]
 * on the widget and the home card, then folds away; the editor always shows it.
 */
object Ticked {
    const val SHOW_MS = 4_000L
    private val at = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Bumps on a tick and again when it expires, so views re-filter. */
    val version = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun mark(blockId: String, scope: kotlinx.coroutines.CoroutineScope) {
        at[blockId] = System.currentTimeMillis()
        version.value++
        scope.launch {
            kotlinx.coroutines.delay(SHOW_MS + 150)
            at.entries.removeAll { System.currentTimeMillis() - it.value > SHOW_MS }
            version.value++
        }
    }

    /** Whether [b] shows on a glance surface: anything but a done row that wasn't just ticked. */
    fun shows(b: Block): Boolean =
        b.type != BlockType.Check || !b.done || at[b.id]?.let { System.currentTimeMillis() - it <= SHOW_MS } == true
}

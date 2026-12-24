package com.ohav.noted.ui.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.ohav.noted.data.Block
import com.ohav.noted.data.BlockType
import com.ohav.noted.data.LinkInfo
import com.ohav.noted.data.LinkPreview
import com.ohav.noted.data.MediaExtra
import com.ohav.noted.data.Pic
import com.ohav.noted.data.Shop
import org.json.JSONObject
import com.ohav.noted.data.Span
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Every text field starts with this invisible character. Deleting it is how a backspace at the
 * start of a block shows up (soft keyboards send nothing for an empty field otherwise).
 */
/** Pictures one line (a shopping item, a task) can hold. */
const val MAX_LINE_PICS = 8

const val SENTINEL = "​"

val TEXT_TYPES = setOf(BlockType.P, BlockType.H1, BlockType.H2, BlockType.H3, BlockType.Quote, BlockType.Bullet, BlockType.Num, BlockType.Check)
val LIST_TYPES = setOf(BlockType.Bullet, BlockType.Num, BlockType.Check)
private val PRUNED = LIST_TYPES + setOf(BlockType.H1, BlockType.H2, BlockType.H3, BlockType.Quote)
val MEDIA_TYPES = setOf(BlockType.Images, BlockType.Voice, BlockType.Draw, BlockType.Link, BlockType.Place, BlockType.Pdf)

@Stable
class EdBlock(val id: String, type: BlockType, text: String, done: Boolean, indent: Int, spans: List<Span>, extra: String = "") {
    var type by mutableStateOf(type)
    var extra by mutableStateOf(extra)
    var done by mutableStateOf(done)
    var indent by mutableStateOf(indent)
    var spans by mutableStateOf(spans)
    var value by mutableStateOf(TextFieldValue(SENTINEL + text, TextRange(SENTINEL.length + text.length)))
    val focus = FocusRequester()

    val text: String get() = value.text.removePrefix(SENTINEL)

    /** Selection in text coordinates (without the sentinel). */
    val sel: TextRange get() = TextRange(max(0, value.selection.min - 1), max(0, value.selection.max - 1))

    fun setText(t: String, cursor: Int = t.length) {
        value = TextFieldValue(SENTINEL + t, TextRange(cursor.coerceIn(0, t.length) + 1))
    }

    /** Takes another side's version of this block, keeping the cursor where it was. */
    fun update(b: Block) {
        type = b.type; extra = b.extra; done = b.done; indent = b.indent; spans = b.spans
        if (text != b.text) {
            val len = SENTINEL.length + b.text.length
            value = TextFieldValue(SENTINEL + b.text, TextRange(value.selection.start.coerceIn(1, len), value.selection.end.coerceIn(1, len)))
        }
    }

    /** A shopping-list heading's category ("" = not one). */
    val shopKey: String get() = Shop.headingKey(type, extra)

    fun toBlock() = Block(
        id, type, if (type in TEXT_TYPES) text else "", done, indent,
        if (type in TEXT_TYPES) spans else emptyList(),
        // media payload, or a text line's own small picture
        if (type in MEDIA_TYPES || type in TEXT_TYPES) extra else "",
    )

    companion object {
        fun of(b: Block) = EdBlock(b.id, b.type, b.text, b.done, b.indent, b.spans, b.extra)
        fun new(type: BlockType = BlockType.P, text: String = "", spans: List<Span> = emptyList(), indent: Int = 0, extra: String = "") =
            EdBlock(UUID.randomUUID().toString(), type, text, false, indent, spans, extra)
    }
}

private data class Snap(val title: String, val blocks: List<Block>, val focus: String?, val cursor: Int)

@Stable
class EditorState(val noteId: String, title: String, blocks: List<Block>) {
    var title by mutableStateOf(TextFieldValue(title, TextRange(title.length)))
    val blocks = mutableStateListOf<EdBlock>().apply {
        addAll(blocks.map(EdBlock::of).let { l -> com.ohav.noted.data.settleChecked(l, { it.type == BlockType.Check }, { it.indent }, { it.done }) })
        if (none { it.type in TEXT_TYPES }) add(EdBlock.new())
    }
    val titleFocus = FocusRequester()

    /** What the store held when this editor last met it — the base of every merge on save. */
    var base: Pair<String, List<Block>> = title to blocks

    /** Block with keyboard focus (null = title / nothing). */
    var focused by mutableStateOf<String?>(null)

    /** Who the note is shared with (and whether I may only look). */
    var share by mutableStateOf(com.ohav.noted.data.Share.None)
    var me by mutableStateOf<String?>(null)
    val readOnly: Boolean get() = share.readOnly

    /** Focus request for the next composition: block id → cursor (text coordinates). */
    var pendingFocus by mutableStateOf<Pair<String, Int>?>(null)

    /** Media block marked by a backspace right under it; the next backspace removes it. */
    var armedDelete by mutableStateOf<String?>(null)

    /** Styles armed with a collapsed cursor; applied to whatever is typed next. */
    var pending by mutableStateOf(emptySet<String>())

    /** Bumped on every content change — autosave and the undo buttons watch it. */
    var version by mutableStateOf(0)
        private set

    init {
        // ticked rows that sat above open ones were just settled: saved like any edit
        if (this.blocks.take(blocks.size).map { it.id } != blocks.map { it.id }) version = 1
        // a shopping list opens laid out, with its row to add with
        if (shop) {
            val before = this.blocks.filter { it.text.isNotBlank() || it.type !in TEXT_TYPES }.map { it.id }
            if (retitleShop()) version = 1
            arrangeShop()
            if (this.blocks.filter { it.text.isNotBlank() || it.type !in TEXT_TYPES }.map { it.id } != before) version = 1
        }
    }

    private val original = snap()
    private val undo = ArrayList<Snap>()
    private val redo = ArrayList<Snap>()
    private var lastPush = 0L
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    val current: EdBlock? get() = blocks.firstOrNull { it.id == focused }
    fun indexOf(id: String) = blocks.indexOfFirst { it.id == id }

    fun content(): Pair<String, List<Block>> = title.text.trim() to blocks.map { it.toBlock() }
    val isEmpty: Boolean get() = title.text.isBlank() && blocks.all { it.type in TEXT_TYPES && it.text.isBlank() }

    /** A new note closed empty: dropped, so nothing may save it back. */
    var discarded = false

    private fun snap() = Snap(title.text, blocks.map { it.toBlock() }, focused, current?.sel?.max ?: 0)

    /** Record the state before a change. Typing coalesces into one step per pause. */
    private fun record(structural: Boolean) {
        val now = System.currentTimeMillis()
        if (structural || now - lastPush > 900 || undo.isEmpty()) {
            undo += snap()
            if (undo.size > 200) undo.removeAt(0)
            redo.clear()
        }
        lastPush = if (structural) 0L else now
        canUndo = undo.isNotEmpty()
        canRedo = false
    }

    private fun changed() { version++ }

    private fun restore(s: Snap) {
        title = TextFieldValue(s.title, TextRange(s.title.length))
        waiting = emptyMap()
        blocks.clear()
        blocks.addAll(s.blocks.map(EdBlock::of))
        if (blocks.none { it.type in TEXT_TYPES }) blocks.add(EdBlock.new())
        val f = s.focus?.takeIf { id -> blocks.any { it.id == id } }
        if (f != null) pendingFocus = f to s.cursor
        changed()
    }

    fun undo() {
        val s = undo.removeLastOrNull() ?: return
        redo += snap()
        restore(s)
        lastPush = 0L
        canUndo = undo.isNotEmpty(); canRedo = true
    }

    fun redo() {
        val s = redo.removeLastOrNull() ?: return
        undo += snap()
        restore(s)
        lastPush = 0L
        canUndo = true; canRedo = redo.isNotEmpty()
    }

    val changedSinceOpen: Boolean get() = snap().let { it.title != original.title || it.blocks != original.blocks }

    fun revertAll() {
        record(true)
        restore(original)
    }

    /** An earlier version, whole (one undo step). */
    fun restoreVersion(t: String, list: List<Block>) {
        record(true)
        restore(Snap(t, list, null, 0))
    }

    /**
     * One row of an earlier version ([from]) back: its old content if the row is still here, else
     * re-inserted under the nearest row that came before it there (or above the nearest after it).
     */
    fun restoreRow(b: Block, from: List<Block>) {
        record(true)
        val here = blocks.firstOrNull { it.id == b.id }
        if (here != null) here.update(b)
        else {
            val k = from.indexOfFirst { it.id == b.id }
            val before = (k - 1 downTo 0).firstNotNullOfOrNull { j -> indexOf(from[j].id).takeIf { it >= 0 } }
            val after = (k + 1 until from.size).firstNotNullOfOrNull { j -> indexOf(from[j].id).takeIf { it >= 0 } }
            blocks.add(before?.plus(1) ?: after ?: blocks.size, EdBlock.of(b))
        }
        arrivals[b.id] = Arrival(fresh = here == null)
        changed()
    }

    /** One outside change to a row; a new instance each time, so the row replays its cue. */
    class Arrival(val fresh: Boolean)

    /** Rows someone else just added ([Arrival.fresh]) or changed, for the row to show it. */
    val arrivals = mutableStateMapOf<String, Arrival>()

    /**
     * Shows a merged version (changes from another device / a notification) without
     * touching what the editor changed itself; not an undo step and not a save.
     */
    fun absorb(t: String, list: List<Block>) {
        if (title.text.trim() != t) title = TextFieldValue(t, TextRange(min(title.selection.end, t.length)))
        val byId = blocks.associateBy { it.id }
        val next = list.map { b ->
            byId[b.id]?.also { e ->
                if (e.toBlock() != b) {
                    if (e.text != b.text || e.done != b.done) arrivals[b.id] = Arrival(fresh = false)
                    e.update(b)
                }
            } ?: EdBlock.of(b).also { arrivals[b.id] = Arrival(fresh = true) }
        }
        if (next.map { it.id } != blocks.map { it.id }) {
            blocks.clear()
            blocks.addAll(next)
        }
        if (blocks.none { it.type in TEXT_TYPES }) blocks.add(EdBlock.new())
        if (focused != null && blocks.none { it.id == focused }) focused = null
    }

    fun onTitle(v: TextFieldValue) {
        if (v.text.contains('\n')) {
            // Enter in the title moves into the note
            title = TextFieldValue(v.text.replace("\n", ""), TextRange(v.text.indexOf('\n')))
            val first = blocks.firstOrNull { it.type in TEXT_TYPES } ?: EdBlock.new().also { blocks.add(0, it) }
            pendingFocus = first.id to 0
            return
        }
        if (v.text != title.text) { record(false); title = v; changed() } else title = v
    }

    /** Every edit of a block's field lands here: Enter splits, a lost sentinel is a backspace at the start. */
    fun onValue(b: EdBlock, v: TextFieldValue) {
        if (!v.text.startsWith(SENTINEL)) { backspaceAtStart(b); return }
        val oldText = b.text
        val newText = v.text.removePrefix(SENTINEL)
        if (newText == oldText) {
            if (v.selection != b.value.selection) pending = emptySet()
            b.value = v.copy(selection = clampSel(v.selection, v.text.length))
            return
        }
        record(false)
        armedDelete = null
        var spans = Rich.shift(oldText, newText, b.spans)
        // armed styles cover what was just typed
        if (pending.isNotEmpty() && newText.length > oldText.length) {
            val end = v.selection.max - 1
            val start = end - (newText.length - oldText.length)
            if (start >= 0) pending.forEach { st -> spans = Rich.normalize(spans + Span(start, end, st)) }
        }
        if (newText.contains('\n')) { split(b, newText, spans); changed(); return }
        if (oldText.isEmpty() && b.type == BlockType.P && newText.length > 8) {
            LinkPreview.normalize(newText)?.takeIf { newText.contains('.') && (newText.startsWith("http") || newText.startsWith("www.")) }?.let { url ->
                b.setText("")
                b.spans = emptyList()
                b.type = BlockType.Link
                b.extra = MediaExtra.ofLink(LinkInfo(url, site = LinkPreview.host(url)))
                val n = EdBlock.new()
                blocks.add(indexOf(b.id) + 1, n)
                pendingFocus = n.id to 0
                changed()
                return
            }
        }
        b.spans = spans
        b.value = v.copy(selection = clampSel(v.selection, v.text.length))
        markdown(b)
        changed()
    }

    private fun clampSel(s: TextRange, len: Int) = TextRange(s.start.coerceIn(1, len), s.end.coerceIn(1, len))

    /** "- ", "1. ", "[] ", "# ", "> ", "---" at the start of a paragraph turn it into that block. */
    private fun markdown(b: EdBlock) {
        if (b.type != BlockType.P) return
        val t = b.text
        val rules = listOf(
            "- " to BlockType.Bullet, "* " to BlockType.Bullet, "1. " to BlockType.Num, "[] " to BlockType.Check,
            "### " to BlockType.H3, "## " to BlockType.H2, "# " to BlockType.H1, "> " to BlockType.Quote,
        )
        rules.firstOrNull { t.startsWith(it.first) }?.let { (k, type) ->
            b.type = type
            b.spans = Rich.offset(Rich.slice(b.spans, k.length, t.length), 0)
            b.setText(t.drop(k.length), max(0, b.sel.max - k.length))
            return
        }
        if (t == "---") {
            val i = indexOf(b.id)
            b.type = BlockType.Divider
            b.setText("")
            val next = EdBlock.new()
            blocks.add(i + 1, next)
            pendingFocus = next.id to 0
        }
    }

    /** The last Enter: block id → when. Some keyboards deliver the same Enter twice to the row it left. */
    private var lastSplit: Pair<String, Long> = "" to 0L

    private fun split(b: EdBlock, newText: String, spans: List<Span>) {
        val now = System.nanoTime() / 1_000_000
        if (lastSplit.first == b.id && now - lastSplit.second < 600) {
            b.setText(b.text, b.sel.max)
            return
        }
        lastSplit = b.id to now
        val lines = newText.split('\n')
        // Enter on an empty list row / quote / heading leaves that format instead of adding a row
        if (lines.size == 2 && lines[0].isEmpty() && lines[1].isEmpty() && b.type != BlockType.P) {
            if (b.indent > 0 && b.type in LIST_TYPES) b.indent-- else b.type = BlockType.P
            b.setText("")
            return
        }
        val nextType = when (b.type) {
            BlockType.Bullet, BlockType.Num, BlockType.Check -> b.type
            else -> BlockType.P
        }
        var pos = 0
        val i = indexOf(b.id)
        val made = ArrayList<EdBlock>()
        lines.forEachIndexed { k, line ->
            val sp = Rich.slice(spans, pos, pos + line.length)
            if (k == 0) {
                b.spans = sp
                b.setText(line)
            } else {
                made += EdBlock.new(nextType, line, sp, if (nextType == b.type) b.indent else 0)
            }
            pos += line.length + 1
        }
        // Enter at the end of a done row: the new one is still to do, so it goes above the done rows;
        // a done row cut in two stays done
        val fresh = made.singleOrNull()?.takeIf { it.text.isEmpty() }
        val seam = if (b.type == BlockType.Check && b.done && fresh != null && !shop) seams().let { s ->
            (i downTo 0).takeWhile { blocks[it].type == BlockType.Check }.firstOrNull { blocks[it].id in s }
        } else null
        if (seam != null && fresh != null) {
            fresh.indent = blocks[seam].indent
            blocks.add(seam, fresh)
        } else {
            if (b.type == BlockType.Check && b.done) made.forEach { if (it.text.isNotEmpty()) it.done = true }
            blocks.addAll(i + 1, made)
        }
        made.lastOrNull()?.let { pendingFocus = it.id to if (lines.size == 2) 0 else it.text.length }
    }

    private fun backspaceAtStart(b: EdBlock) {
        val i = indexOf(b.id)
        // keep the sentinel in place whatever happens
        b.setText(b.text, 0)
        when {
            b.type in LIST_TYPES && b.indent > 0 -> { record(true); b.indent-- }
            b.type != BlockType.P -> { record(true); b.type = BlockType.P }
            i > 0 -> {
                val prev = blocks[i - 1]
                // first backspace marks the picture / recording above, the second one removes it
                if (prev.type in MEDIA_TYPES && armedDelete != prev.id) { armedDelete = prev.id; return }
                if (prev.shopKey.isNotEmpty()) return
                record(true)
                if (prev.type !in TEXT_TYPES) {
                    armedDelete = null
                    blocks.removeAt(i - 1)
                } else {
                    val at = prev.text.length
                    prev.spans = Rich.normalize(prev.spans + Rich.offset(b.spans, at))
                    prev.setText(prev.text + b.text, at)
                    blocks.removeAt(i)
                    pendingFocus = prev.id to at
                }
            }
            else -> return
        }
        changed()
    }

    // ---- toolbar actions ------------------------------------------------------------------

    fun toggleCheck(b: EdBlock) {
        record(true)
        // remember where it stood: unticked before leaving the note, it goes back there
        if (!b.done) seats[b.id] = blocks.mapIndexed { k, x -> x.id to k }.toMap()
        waiting = if (b.id in waiting) waiting - b.id else waiting + (b.id to b.done)
        b.done = !b.done; changed(); sinking = b.id to ++sinks
    }

    /** Per row ticked in this session: every row's position at that moment (ids → index). */
    private val seats = HashMap<String, Map<String, Int>>()

    /** Rows whose sink hasn't played yet, in the order they were ticked → what they were before the tick. */
    private var waiting by mutableStateOf<Map<String, Boolean>>(emptyMap())

    /** The editor closing within the pause: applied before the last save. */
    fun flushSink() { if (waiting.isNotEmpty()) sink() }

    /** A row just ticked / unticked: [BlockList] lets the tick play, then calls [sink]. */
    var sinking by mutableStateOf<Pair<String, Int>?>(null)
        private set
    private var sinks = 0

    /** Moves every waiting row to the bottom of its checklist (done) or back above the done rows; false if all stay. Part of the tick's undo step. */
    fun sink(): Boolean {
        val ids = waiting.keys
        waiting = emptyMap()
        if (shop) return arrangeShop().also { if (it) changed() }
        val now = blocks.toList()
        var out = now
        for (id in ids) {
            val seat = seats[id]
            out = com.ohav.noted.data.sinkChecked(out, out.indexOfFirst { it.id == id }, { it.type == BlockType.Check }, { it.indent }, { it.done }, seat?.let { m -> { b: EdBlock -> m[b.id] } })
        }
        if (out === now) return false
        out.forEachIndexed { k, b -> if (blocks[k] !== b) blocks[k] = b }
        changed()
        return true
    }

    /**
     * Lists with done rows, for [BlockList]: free room above the row each one's done part opens with ([DonePart.seam]), and
     * the line that counts and clears them there — or under the list's last row ([DonePart.last]) when only deeper rows
     * are done. A row still waiting to sink counts as it was.
     */
    fun doneParts(list: List<EdBlock> = blocks): List<DonePart> =
        if (readOnly || shop) emptyList()
        else com.ohav.noted.data.doneLists(list, { it.type == BlockType.Check }, { it.indent }, { waiting[it.id] ?: it.done })
            .map { l -> DonePart(l.seam?.let { list[it].id }, list[l.rows.last].id) }

    /** Whether the done rows are unfolded (closed when the note opens, like the shopping list's cart). */
    var doneOpen by mutableStateOf(false)

    /** Rows folded away under their list's done bar. */
    fun folded(): Set<String> =
        if (doneOpen || readOnly || shop) emptySet()
        else com.ohav.noted.data.doneRows(blocks, { it.type == BlockType.Check }, { it.indent }, { waiting[it.id] ?: it.done }).mapTo(HashSet()) { it.id }

    data class DonePart(val seam: String?, val last: String)

    private fun seams(): Set<String> = doneParts().mapNotNullTo(HashSet()) { it.seam }

    /** The list row [id] is in. */
    private fun rowsAround(id: String): List<EdBlock> {
        val i = indexOf(id)
        if (blocks.getOrNull(i)?.type != BlockType.Check) return emptyList()
        var s = i
        while (s > 0 && blocks[s - 1].type == BlockType.Check) s--
        return blocks.drop(s).takeWhile { it.type == BlockType.Check }
    }

    fun doneIn(id: String): Int = rowsAround(id).count { it.done }

    /** Removes the done rows of the list row [id] is in (one undo step); returns how many went. */
    fun clearDone(id: String): Int {
        val rows = rowsAround(id)
        val gone = rows.filter { it.done }
        if (gone.isEmpty()) return 0
        record(true)
        com.ohav.noted.data.keptRows(rows, { true }, { it.indent }, { it.done }).forEach { (b, lvl) -> b.indent = lvl }
        blocks.removeAll(gone)
        waiting = waiting - gone.map { it.id }.toSet()
        if (blocks.none { it.type in TEXT_TYPES }) blocks.add(EdBlock.new())
        if (gone.any { it.id == focused }) focused = null
        changed()
        return gone.size
    }

    /** Tap on the free room above the done row [id]: the list's next open row, ready to type in (an empty line already there is used). */
    fun tapRoom(id: String) {
        val i = indexOf(id).takeIf { it >= 0 } ?: return
        val lvl = blocks[i].indent
        val prev = blocks.getOrNull(i - 1)
        if (prev != null && prev.text.isEmpty() && (prev.type == BlockType.P || prev.type == BlockType.Check && !prev.done)) {
            if (prev.type == BlockType.P) { record(true); prev.type = BlockType.Check; prev.indent = lvl; changed() }
            pendingFocus = prev.id to 0
            return
        }
        record(true)
        val b = EdBlock.new(BlockType.Check, indent = lvl)
        blocks.add(i, b)
        pendingFocus = b.id to 0
        changed()
    }

    /** The done part the note ends with (an empty line after it doesn't count): its first row. */
    private fun lastSeam(): String? {
        var e = blocks.lastIndex
        if (e > 0 && blocks[e].type == BlockType.P && blocks[e].text.isEmpty()) e--
        if (blocks.getOrNull(e)?.let { it.type == BlockType.Check && it.done } != true) return null
        val s = seams()
        for (k in e downTo 0) {
            if (blocks[k].type != BlockType.Check) return null
            if (blocks[k].id in s) return blocks[k].id
        }
        return null
    }

    /** Turns the focused block into [type]; the same type again goes back to a paragraph. */
    fun setType(type: BlockType) {
        val b = current ?: return
        record(true)
        b.type = if (b.type == type) BlockType.P else type
        if (b.type !in LIST_TYPES) b.indent = 0
        changed()
    }

    fun indent(by: Int) {
        val b = current ?: return
        if (b.type !in LIST_TYPES) return
        val n = (b.indent + by).coerceIn(0, 3)
        if (n == b.indent) return
        record(true); b.indent = n; changed()
    }

    /**
     * A tap under the last block: keep writing there. An empty last row takes the caret; after a
     * list (checkbox / bullet / number) the new row continues that list, above its done rows.
     */
    fun tapBelow() {
        lastSeam()?.let { return tapRoom(it) }
        val last = blocks.lastOrNull()
        if (last != null && last.type in TEXT_TYPES && last.text.isEmpty()) {
            // an empty paragraph right under a list becomes the list's next row
            val prev = blocks.getOrNull(blocks.lastIndex - 1)
            if (last.type == BlockType.P && prev != null && prev.type in LIST_TYPES) {
                record(true); last.type = prev.type; last.indent = prev.indent; changed()
            }
            pendingFocus = last.id to 0
            return
        }
        record(true)
        val b = if (last != null && last.type in LIST_TYPES) EdBlock.new(last.type, indent = last.indent) else EdBlock.new()
        blocks.add(b)
        pendingFocus = b.id to 0
        changed()
    }

    /** Adds a block under the focused one (an empty paragraph is converted in place). */
    fun insert(type: BlockType) {
        val b = current
        if (b == null && type == BlockType.Check) lastSeam()?.let { return tapRoom(it) }
        record(true)
        if (type == BlockType.Divider) {
            val i = b?.let { indexOf(it.id) } ?: blocks.lastIndex
            val d = EdBlock.new(BlockType.Divider)
            val next = EdBlock.new()
            blocks.add(i + 1, d)
            blocks.add(i + 2, next)
            pendingFocus = next.id to 0
        } else if (b != null && b.text.isEmpty() && b.type == BlockType.P) {
            b.type = type
            pendingFocus = b.id to 0
        } else {
            val i = b?.let { indexOf(it.id) } ?: blocks.lastIndex
            val n = EdBlock.new(type)
            blocks.add(i + 1, n)
            pendingFocus = n.id to 0
        }
        changed()
    }

    fun style(st: String) {
        val b = current ?: return
        val s = b.sel
        if (s.collapsed) { pending = if (st in pending) pending - st else pending + st; return }
        record(true)
        b.spans = Rich.toggle(b.spans, s.min, s.max, st)
        changed()
    }

    fun ink(prefix: String, ink: Ink?) {
        val b = current ?: return
        val s = b.sel
        if (s.collapsed) {
            pending = pending.filterNot { it.startsWith(prefix) }.toSet() + listOfNotNull(ink?.let { prefix + it.name })
            return
        }
        record(true)
        b.spans = Rich.setInk(b.spans, s.min, s.max, prefix, ink?.name)
        changed()
    }

    /** Link over the selection (null removes it). */
    fun setLink(url: String?) {
        val b = current ?: return
        val s = b.sel
        if (s.collapsed) return
        record(true)
        b.spans = Rich.setInk(b.spans, s.min, s.max, Rich.LINK, url)
        changed()
    }

    /** Address of the link under the cursor / selection, if any. */
    fun linkAt(): String? {
        val b = current ?: return null
        val s = b.sel
        return b.spans.firstOrNull { it.style.startsWith(Rich.LINK) && it.start <= s.min && it.end >= max(s.max, s.min + 1) }?.style?.drop(Rich.LINK.length)
    }

    fun clearStyles() {
        val b = current ?: return
        val s = b.sel
        pending = emptySet()
        if (s.collapsed) return
        record(true); b.spans = Rich.clear(b.spans, s.min, s.max); changed()
    }

    fun isOn(st: String): Boolean {
        val b = current ?: return false
        val s = b.sel
        return if (s.collapsed) st in pending else Rich.has(b.spans, s.min, s.max, st)
    }

    fun move(from: Int, to: Int) {
        if (from == to || from !in blocks.indices || to !in blocks.indices) return
        record(true)
        blocks.add(to, blocks.removeAt(from))
        changed()
    }

    fun moveBy(id: String, by: Int) = indexOf(id).let { move(it, (it + by).coerceIn(0, blocks.lastIndex)) }

    fun duplicate(id: String) {
        val i = indexOf(id).takeIf { it >= 0 } ?: return
        val b = blocks[i]
        record(true)
        blocks.add(i + 1, EdBlock.new(b.type, b.text, b.spans, b.indent, b.extra).also { it.done = b.done })
        changed()
    }

    /**
     * Leaving the note: list rows, headings and quotes that were added and left empty go (a plain
     * empty line stays — it's spacing). Recorded, so undo still brings them back while open.
     */
    fun prune(): Boolean {
        if (readOnly) return false
        val gone = blocks.filter { it.type in PRUNED && it.text.isBlank() }
        if (gone.isEmpty()) return false
        record(true)
        blocks.removeAll(gone)
        if (blocks.none { it.type in TEXT_TYPES }) blocks.add(EdBlock.new())
        changed()
        return true
    }

    /**
     * The caret moved on from [id] to another line: a list row, heading or quote left there empty
     * goes (like [prune] does on leaving). Recorded, so undo brings it back.
     */
    fun dropIfEmpty(id: String) {
        if (readOnly || shop || focused == id) return
        val b = blocks.firstOrNull { it.id == id } ?: return
        if (b.type !in PRUNED || b.text.isNotBlank() || blocks.count { it.type in TEXT_TYPES } < 2) return
        record(true)
        blocks.remove(b)
        changed()
    }

    /** [focusNear]: move the caret to the neighbour (off for the ×, so the keyboard doesn't pop up). */
    fun delete(id: String, focusNear: Boolean = true) {
        val i = indexOf(id).takeIf { it >= 0 } ?: return
        record(true)
        val wasText = blocks[i].type in TEXT_TYPES
        blocks.removeAt(i)
        if (blocks.none { it.type in TEXT_TYPES }) blocks.add(EdBlock.new())
        // a category left empty loses its heading
        if (shop) arrangeShop()
        val near = blocks.getOrNull(min(i, blocks.lastIndex))
        if (focusNear && wasText && near != null && near.type in TEXT_TYPES) pendingFocus = near.id to near.text.length
        changed()
    }

    // ---- media ------------------------------------------------------------------------------

    /**
     * Puts a media block next to [anchor] (the line that had focus when it was asked for): an empty
     * line keeps its place under the new block, otherwise it goes below with a fresh line after it.
     * Focus is not taken back, so the keyboard doesn't cover what was just added.
     */
    fun insertMedia(type: BlockType, extra: String, anchor: String?): EdBlock {
        record(true)
        val m = EdBlock.new(type, extra = extra)
        val a = anchor?.let { id -> blocks.firstOrNull { it.id == id } }
            ?: blocks.lastOrNull()?.takeIf { it.type == BlockType.P && it.text.isEmpty() }
        if (a != null && a.type == BlockType.P && a.text.isEmpty()) {
            blocks.add(indexOf(a.id), m)
        } else {
            val i = a?.let { indexOf(it.id) } ?: blocks.lastIndex
            blocks.add(i + 1, m)
            blocks.add(i + 2, EdBlock.new())
        }
        changed()
        return m
    }

    /** New pictures join the Images block right above an empty anchor line, or start a new block. */
    fun addPics(anchor: String?, pics: List<Pic>) {
        if (pics.isEmpty()) return
        val a = anchor?.let { id -> blocks.firstOrNull { it.id == id } }
        val prev = when {
            a == null -> blocks.lastOrNull()?.let { last -> if (last.type == BlockType.P && last.text.isEmpty()) blocks.getOrNull(blocks.lastIndex - 1) else last }
            a.type == BlockType.P && a.text.isEmpty() -> blocks.getOrNull(indexOf(a.id) - 1)
            else -> a
        }
        if (prev != null && prev.type == BlockType.Images && pics.all { it.doc } == MediaExtra.pics(prev.extra).all { it.doc }) {
            record(true)
            prev.extra = MediaExtra.ofPics(MediaExtra.pics(prev.extra) + pics)
            changed()
        } else insertMedia(BlockType.Images, MediaExtra.ofPics(pics), anchor)
    }

    /** Replaces a media block's payload (one undo step). */
    fun setExtra(id: String, extra: String) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        if (b.extra == extra) return
        record(true)
        b.extra = extra
        changed()
    }

    /** Payload updates that aren't the user's edit (a link preview arriving) — no undo step. */
    fun patchExtra(id: String, extra: String) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        if (b.extra != extra) { b.extra = extra; changed() }
    }

    /** A paragraph with [text] right under block [id] (e.g. a recording's transcript). */
    fun addTextAfter(id: String, text: String) {
        val i = indexOf(id).takeIf { it >= 0 } ?: return
        record(true)
        val n = EdBlock.new(BlockType.P, text)
        blocks.add(i + 1, n)
        pendingFocus = n.id to text.length
        changed()
    }

    fun removePic(id: String, index: Int) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        val pics = MediaExtra.pics(b.extra)
        if (index !in pics.indices) return
        if (b.type in TEXT_TYPES) {
            if (pics.size == 1) clearLinePic(id)
            else setExtra(id, withLinePics(b.extra, pics.filterIndexed { i, _ -> i != index }))
        } else if (pics.size == 1) delete(id) else setExtra(id, MediaExtra.ofPics(pics.filterIndexed { i, _ -> i != index }))
    }

    /** Adds pictures to a line's own (shown small at its end, the next ones peeking from behind). */
    fun addLinePics(id: String, add: List<Pic>) {
        val b = blocks.firstOrNull { it.id == id }?.takeIf { it.type in TEXT_TYPES } ?: return
        setExtra(b.id, withLinePics(b.extra, MediaExtra.pics(b.extra) + add))
    }

    /** A line's payload [x] with its pictures set to [pics] (its quantity / category kept). */
    private fun withLinePics(x: String, pics: List<Pic>): String {
        if (pics.isEmpty()) return Shop.put(x, "pics", "")
        val o = if (x.isEmpty()) JSONObject() else runCatching { JSONObject(x) }.getOrDefault(JSONObject())
        return o.put("pics", JSONObject(MediaExtra.ofPics(pics.take(MAX_LINE_PICS))).getJSONArray("pics")).toString()
    }

    /** Takes a line's picture off (keeping its quantity / category). */
    fun clearLinePic(id: String) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        setExtra(id, Shop.put(b.extra, "pics", ""))
    }

    // ---- shopping list --------------------------------------------------------------------

    /** The cart's ticked items are showing (folded away by default). */
    var cartOpen by mutableStateOf(false)

    /** The note is a shopping list (it has the cart heading). */
    val shop: Boolean get() = blocks.any { it.shopKey == Shop.CART }

    /** Shopping list on (category headings, the cart) or off (headings go, the items stay). */
    fun setShop(on: Boolean) {
        if (on == shop) return
        record(true)
        if (on) {
            // written lines become items
            // written lines become items; the note's own headings and empty lines go (the list has its departments)
            blocks.removeAll { it.type in setOf(BlockType.H1, BlockType.H2, BlockType.H3) || (it.type in TEXT_TYPES && it.text.isBlank()) }
            blocks.forEach { b -> if (b.type in TEXT_TYPES && b.type != BlockType.Check) { b.type = BlockType.Check; b.indent = 0 } }
            blocks.add(EdBlock.new(BlockType.H3, Shop.cart.title, extra = Shop.put("", "shop", Shop.CART)))
            arrangeShop()
        } else {
            blocks.removeAll { it.shopKey.isNotEmpty() }
            if (blocks.none { it.type in TEXT_TYPES }) blocks.add(EdBlock.new())
        }
        changed()
    }

    /**
     * Adds an item typed into the list ("2 חלב", "עגבניות 1 ק״ג", "במבה x3" bring their quantity);
     * returns it, or null for nothing typed.
     */
    fun addItem(typed: String): EdBlock? {
        val (name, q) = Shop.parse(typed)
        if (name.isBlank()) return null
        record(true)
        val b = EdBlock.new(BlockType.Check, name, extra = Shop.put("", "q", q))
        blocks.add(b)
        Shop.bought(name)
        arrangeShop()
        changed()
        return b
    }

    /** Renames item [id] (its category is found again unless it was picked by hand). */
    fun renameItem(id: String, text: String) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        val t = text.trim()
        if (t.isEmpty() || t == b.text) return
        record(true)
        b.spans = emptyList()
        b.setText(t)
        arrangeShop()
        changed()
    }

    /** Item [id]'s quantity ("" = none). */
    fun setQty(id: String, q: String) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        setExtra(id, Shop.put(b.extra, "q", q.trim()))
    }

    /** Moves item [id] to category [key] by hand (and this device learns it). */
    fun setItemCat(id: String, key: String) {
        val b = blocks.firstOrNull { it.id == id } ?: return
        Shop.learn(b.text, key)
        record(true)
        b.extra = Shop.put(b.extra, "cat", key)
        arrangeShop()
        changed()
    }

    /** The departments were rearranged (names, order, added, removed): the list follows. */
    fun relayoutShop() {
        if (!shop) return
        val titled = retitleShop()
        if (arrangeShop() || titled) changed()
    }

    /** Department headings take their department's current name; returns whether any changed. */
    private fun retitleShop(): Boolean {
        var any = false
        blocks.forEach { b ->
            val k = b.shopKey
            if (k.isEmpty() || k == Shop.CART) return@forEach
            val title = Shop.cat(k).takeIf { it.key == k }?.title ?: return@forEach
            if (b.text != title) { b.setText(title); any = true }
        }
        return any
    }

    /** Deletes every item in the cart (one undo step). */
    fun clearCart(): Int {
        val gone = blocks.filter { it.type == BlockType.Check && it.done }
        if (gone.isEmpty()) return 0
        record(true)
        blocks.removeAll(gone)
        changed()
        return gone.size
    }

    /**
     * Lays the list out: what isn't an item first, then each
     * category heading with its open items (store order), then the cart with the ticked ones.
     * Returns whether anything moved.
     */
    fun arrangeShop(): Boolean {
        if (!shop) return false
        val now = blocks.toList()
        val headings = now.filter { it.shopKey.isNotEmpty() }.associateBy { it.shopKey }
        val items = now.filter { it.type == BlockType.Check && it.shopKey.isEmpty() }
        val lead = now.filter { it.type != BlockType.Check && it.shopKey.isEmpty() && (it.type != BlockType.P || it.text.isNotBlank() || it.id == focused) }
        val open = items.filter { !it.done && it.text.isNotBlank() }
        val byCat = open.groupBy { Shop.categoryOf(it.text, it.extra) }
        val out = ArrayList<EdBlock>(now.size + 4)
        out += lead
        for (k in Shop.cats) {
            val list = byCat[k.key] ?: continue
            out += headings[k.key] ?: EdBlock.new(BlockType.H3, k.title, extra = Shop.put("", "shop", k.key))
            out += list
        }
        out += headings[Shop.CART] ?: EdBlock.new(BlockType.H3, Shop.cart.title, extra = Shop.put("", "shop", Shop.CART))
        out += items.filter { it.done && it.text.isNotBlank() }
        out.forEach { if (it.type == BlockType.Check) it.indent = 0 }
        if (out.map { it.id } == now.map { it.id }) return false
        blocks.clear()
        blocks.addAll(out)
        return true
    }

    /** Paste plain text at the cursor of the focused block (multi-line becomes several blocks). */
    fun paste(text: String) {
        val b = current ?: return
        val s = b.value.selection
        val t = b.value.text
        onValue(b, TextFieldValue(t.substring(0, s.min) + text + t.substring(s.max), TextRange(s.min + text.length)))
    }
}

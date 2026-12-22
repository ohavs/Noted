package com.ohav.noted.data

/**
 * What a search looks through and where it hit: a note's title and every line of it, including what
 * media says — a recording's transcript, a link's title and address, a place's name and address, a PDF's name.
 */
object Search {
    data class Line(val type: BlockType, val text: String)

    /** A note that matched [q]; [line] = the first body line with it (null: only the title has it). */
    data class Hit(val q: String, val line: Line?)

    fun lines(blocks: List<Block>): List<Line> = blocks.mapNotNull { b ->
        val text = when (b.type) {
            BlockType.Voice -> MediaExtra.voice(b.extra)?.text
            BlockType.Link -> MediaExtra.link(b.extra)?.let { l -> listOf(l.title, l.site, l.desc, l.url).filter { it.isNotBlank() }.joinToString(" · ") }
            BlockType.Place -> MediaExtra.place(b.extra)?.let { p -> listOf(p.name, p.address).filter { it.isNotBlank() }.joinToString(" · ") }
            BlockType.Pdf -> MediaExtra.pdf(b.extra)?.label
            else -> b.text
        }.orEmpty().replace("\u200B", "")
        if (text.isBlank()) null else Line(b.type, text)
    }

    /** [body] is null for a locked note: only its title may be searched. */
    fun find(q: String, title: String, body: List<Line>?): Hit? {
        if (q.isBlank()) return null
        val line = body?.firstOrNull { it.text.contains(q, true) }
        return if (line != null || title.contains(q, true)) Hit(q, line) else null
    }

    /** Every place [q] sits in [text] (end exclusive). */
    fun ranges(text: String, q: String): List<Pair<Int, Int>> = buildList {
        if (q.isEmpty()) return@buildList
        var i = text.indexOf(q, 0, ignoreCase = true)
        while (i >= 0) {
            add(i to i + q.length)
            i = text.indexOf(q, i + q.length, ignoreCase = true)
        }
    }

    /** One line of [text] that has [q] near its start, so a match deep in a long line isn't cut off. */
    fun excerpt(text: String, q: String, lead: Int = 18): String {
        val flat = text.replace('\n', ' ').trim()
        val at = flat.indexOf(q, ignoreCase = true)
        if (at <= lead) return flat
        val space = flat.indexOf(' ', at - lead)
        val from = if (space in 0 until at) space + 1 else at
        return "…" + flat.substring(from)
    }
}

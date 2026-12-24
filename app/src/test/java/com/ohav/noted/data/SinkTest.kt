package com.ohav.noted.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SinkTest {
    private fun c(id: String, done: Boolean = false, indent: Int = 0) = Block(id, BlockType.Check, id, done, indent)
    private fun ids(l: List<Block>) = l.joinToString(" ") { it.id }

    @Test fun settleMovesEveryTickedRowDownInOrder() {
        val l = listOf(c("a", true), c("b", true), c("c"), c("d", true), c("e"))
        assertEquals("c e a b d", ids(l.settleChecked()))
    }

    @Test fun settleKeepsListsApartAndChildrenWithParents() {
        val l = listOf(c("a", true), c("a1", indent = 1), c("b"), Block("p", BlockType.P, "x"), c("x", true), c("y"))
        assertEquals("b a a1 p y x", ids(l.settleChecked()))
    }

    @Test fun settledListIsUntouched() {
        val l = listOf(c("a"), c("b", true))
        assertEquals(l, l.settleChecked())
    }

    private fun seams(l: List<Block>) = doneLists(l, { it.type == BlockType.Check }, { it.indent }, { it.done }).joinToString(" ") { d -> d.seam?.let { l[it].id } ?: ("under " + l[d.rows.last].id) }

    @Test fun seamIsWhereEachListsDoneRowsBegin() {
        assertEquals("b", seams(listOf(c("a"), c("b", true), c("d", true))))
        assertEquals("a", seams(listOf(c("a", true))))
        assertEquals("under b", seams(listOf(c("a"), c("a1", true, 1), c("b"))))
        assertEquals("b y", seams(listOf(c("a"), c("b", true), Block("p", BlockType.P, "x"), c("x"), c("y", true))))
        assertEquals("", seams(emptyList()))
    }

    @Test fun doneRowsFoldWithWhatIsUnderThem() {
        val l = listOf(c("a"), c("a1", true, 1), c("a2", indent = 1), Block("p", BlockType.P, "x"), c("b", true), c("b1", indent = 1), c("d", true), c("e"))
        assertEquals("a1 b b1 d", ids(doneRows(l, { it.type == BlockType.Check }, { it.indent }, { it.done })))
    }

    @Test fun clearingKeepsOpenRowsAndLiftsOrphans() {
        val l = listOf(c("a"), c("a1", true, 1), c("a2", indent = 2), Block("p", BlockType.P, "x"), c("b", true), c("b1", indent = 1), c("d", true))
        assertEquals("a0 a21 p0 b10", l.withoutDone().joinToString(" ") { it.id + it.indent })
    }

    private fun seatSink(l: List<Block>, id: String, seat: Map<String, Int>) =
        sinkChecked(l, l.indexOfFirst { it.id == id }, { it.type == BlockType.Check }, { it.indent }, { it.done }) { seat[it.id] }

    @Test fun untickedReturnsToItsSeat() {
        // a b c d, b ticked (sank to the end), then unticked in the same session
        val seat = mapOf("a" to 0, "b" to 1, "c" to 2, "d" to 3)
        val l = listOf(c("a"), c("c"), c("d"), c("b"))
        assertEquals("a b c d", ids(seatSink(l, "b", seat)))
    }

    @Test fun untickedFirstRowGoesBackToTop() {
        val seat = mapOf("a" to 0, "b" to 1, "c" to 2)
        assertEquals("a b c", ids(seatSink(listOf(c("b"), c("c"), c("a")), "a", seat)))
    }

    @Test fun seatSkipsRowsAddedOrTickedSince() {
        // a b c, b ticked; then a ticked too and n added: b goes back above c, below the new row
        val seat = mapOf("a" to 0, "b" to 1, "c" to 2)
        val l = listOf(c("n"), c("c"), c("b"), c("a", true))
        assertEquals("n b c a", ids(seatSink(l, "b", seat)))
    }
}

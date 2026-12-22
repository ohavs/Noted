package com.ohav.noted.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class VersionsTest {
    private fun p(id: String, text: String) = Block(id, BlockType.P, text)
    private val now = 1_800_000_000_000L
    private val m = VersionRules.MIN
    private val edit = VersionRules.Source.EDIT

    private fun why(old: List<Block>, new: List<Block>, source: VersionRules.Source = edit, lastWrite: Long = now - m, latest: Long? = now - m, oldTitle: String = "t", newTitle: String = "t") =
        VersionRules.reason(oldTitle, old, newTitle, new, source, lastWrite, latest, now)

    @Test fun typingAlongKeepsNothing() {
        assertNull(why(listOf(p("a", "hello")), listOf(p("a", "hello there"))))
    }

    @Test fun firstWriteAfterAPauseKeepsTheNoteAsItWas() {
        assertEquals(Why.SESSION, why(listOf(p("a", "hello")), listOf(p("a", "hello!")), lastWrite = now - 25 * m))
    }

    @Test fun hoursOfSteadyEditingStillGetAVersion() {
        assertEquals(Why.SESSION, why(listOf(p("a", "x")), listOf(p("a", "xy")), latest = now - 7 * VersionRules.HOUR))
        assertEquals(Why.SESSION, why(listOf(p("a", "x")), listOf(p("a", "xy")), latest = null))
    }

    @Test fun bigDeletionsAreKept() {
        val old = listOf(p("a", "one"), p("b", "two"), p("c", "three"))
        assertEquals(Why.DELETE, why(old, listOf(p("c", "three"))))
        assertEquals(Why.DELETE, why(listOf(p("a", "x".repeat(80))), listOf(p("a", "x"))))
        assertEquals(Why.DELETE, why(listOf(p("a", "hi"), Block("i", BlockType.Images, "")), listOf(p("a", "hi"))))
        // one short row gone isn't
        assertNull(why(old, old.drop(1)))
    }

    @Test fun anOutsideChangeThatRemovesSomethingIsKept() {
        val old = listOf(p("a", "one"), p("b", "two"))
        assertEquals(Why.SYNC, why(old, old.take(1), source = VersionRules.Source.SYNC))
        assertEquals(Why.SYNC, why(old, old, source = VersionRules.Source.SYNC, newTitle = "other"))
        assertNull(why(old, old + p("c", "three"), source = VersionRules.Source.SYNC))
    }

    @Test fun anEmptyNoteHasNothingToKeep() {
        assertNull(why(listOf(p("a", "")), listOf(p("a", "x")), lastWrite = 0, latest = null, oldTitle = ""))
    }

    @Test fun thinningKeepsRecentAllThenOnePerDayThenPerWeek() {
        val zone = ZoneId.of("Asia/Jerusalem")
        val h = VersionRules.HOUR
        val d = VersionRules.DAY
        val vs = listOf(
            "r1" to now - h, "r2" to now - 5 * h, // recent: both stay
            "d1" to now - 4 * d, "d2" to now - 4 * d - 10 * m, // same day: the newer stays
            "w1" to now - 30 * d, "w2" to now - 30 * d - 2 * h, // same week: the newer stays
            "old" to now - 61 * d,
        )
        assertEquals(setOf("d2", "w2", "old"), VersionRules.thin(vs, now, zone))
    }

    @Test fun theSameContentKeptHereAndOnTheSiteShowsOnce() {
        fun v(id: String, at: Long, text: String) = NoteVersionEntity(id, "n", at, "t", Blocks.serialize(listOf(p("a", text))), Why.SESSION)
        assertEquals(listOf("site", "z"), VersionRules.tidy(listOf(v("phone", 3, "x"), v("site", 2, "x"), v("z", 1, "y"))).map { it.id })
        assertEquals(emptyList<NoteVersionEntity>(), VersionRules.tidy(emptyList()))
    }
}

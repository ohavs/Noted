package com.ohav.noted.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTest {
    private val voice = Block("v", BlockType.Voice, extra = MediaExtra.ofVoice(Voice("a.m4a", 5, listOf(1, 2), "לקבוע תור לרופא שיניים")))
    private val link = Block("l", BlockType.Link, extra = MediaExtra.ofLink(LinkInfo("https://example.com/x", title = "מתכון לחלה")))
    private val place = Block("p", BlockType.Place, extra = MediaExtra.ofPlace(PlaceInfo("סופר שכונתי", "הרצל 5", 32.0, 34.0)))
    private val lines = Search.lines(listOf(Block("t", BlockType.P, "שורה רגילה"), voice, link, place))

    @Test fun findsWhatMediaSays() {
        assertEquals(BlockType.Voice, Search.find("רופא", "", lines)?.line?.type)
        assertEquals(BlockType.Link, Search.find("חלה", "", lines)?.line?.type)
        assertEquals(BlockType.Link, Search.find("EXAMPLE.com", "", lines)?.line?.type)
        assertEquals(BlockType.Place, Search.find("הרצל", "", lines)?.line?.type)
        // file names and other payload stay out of it
        assertNull(Search.find("m4a", "", lines))
    }

    @Test fun lockedNoteByTitleOnly() {
        assertNull(Search.find("רופא", "סודי", null))
        assertEquals(null, Search.find("סוד", "סודי", null)!!.line)
        assertNull(Search.find(" ", "סודי", lines))
    }

    @Test fun rangesAndExcerpt() {
        assertEquals(listOf(0 to 2, 3 to 5), Search.ranges("Ab aB", "ab"))
        assertEquals("חלב וביצים", Search.excerpt("חלב\nוביצים", "ביצים"))
        val cut = Search.excerpt("משפט ארוך מאוד שממשיך וממשיך עד שבסוף מגיע החלק עם המילה עגבניות", "עגבניות")
        assertEquals("…", cut.take(1))
        assertEquals(true, cut.length < 40 && cut.endsWith("המילה עגבניות"))
        // one long word before it: the cut lands on the match itself
        assertEquals("…zz", Search.excerpt("x".repeat(40) + "zz", "zz"))
    }
}

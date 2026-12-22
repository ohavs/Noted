package com.ohav.noted.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTest {
    private val voice = Block("v", BlockType.Voice, extra = MediaExtra.ofVoice(Voice("a.m4a", 5, listOf(1, 2), "לקבוע תור לרופא שיניים")))
    private val link = Block("l", BlockType.Link, extra = MediaExtra.ofLink(LinkInfo("https://example.com/x", title = "מתכון לחלה")))
    private val place = Block("p", BlockType.Place, extra = MediaExtra.ofPlace(PlaceInfo("סופר שכונתי", "הרצל 5", 32.0, 34.0)))
    private val pdf = Block("d", BlockType.Pdf, extra = MediaExtra.ofPdf(PdfFile("0123456789abcdef0123.pdf", "חוזה שכירות.PDF", 1_300_000, 3, "0123456789abcdef0124.webp", .7f)))
    private val lines = Search.lines(listOf(Block("t", BlockType.P, "שורה רגילה"), voice, link, place, pdf))

    @Test fun findsWhatMediaSays() {
        assertEquals(BlockType.Voice, Search.find("רופא", "", lines)?.line?.type)
        assertEquals(BlockType.Link, Search.find("חלה", "", lines)?.line?.type)
        assertEquals(BlockType.Link, Search.find("EXAMPLE.com", "", lines)?.line?.type)
        assertEquals(BlockType.Place, Search.find("הרצל", "", lines)?.line?.type)
        // file names and other payload stay out of it
        assertNull(Search.find("m4a", "", lines))
        assertEquals("חוזה שכירות", Search.find("שכירות", "", lines)?.line?.text)
        assertNull(Search.find("abcdef", "", lines))
    }

    @Test fun pdfPayload() {
        val p = MediaExtra.pdf(pdf.extra)!!
        assertEquals("PDF\u200F · 3 עמודים · 1.2MB", p.meta)
        assertEquals("PDF\u200F · עמוד אחד · 5KB", PdfFile("a.pdf", "a.pdf", 5200, 1).meta)
        assertEquals("מסמך", PdfFile("a.pdf", ".pdf", 0).label)
        // both the file and its cover are kept, synced and backed up
        assertEquals(listOf("0123456789abcdef0123.pdf", "0123456789abcdef0124.webp"), MediaExtra.files(pdf))
        assertEquals(MediaExtra.files(pdf).toSet(), Media.namesIn(pdf.extra).toSet())
        // a line's own picture counts too
        assertEquals(listOf("x.webp"), MediaExtra.files(Block("c", BlockType.Check, "חלב", extra = MediaExtra.ofPics(listOf(Pic("x.webp", 1f))))))
    }

    @Test fun pdfCopyStopsPastTheLimit() {
        val out = java.io.ByteArrayOutputStream()
        assertEquals(5L, Media.copyUpTo(ByteArray(5).inputStream(), out, 10))
        assertEquals(true, Media.copyUpTo(ByteArray(300_000).inputStream(), java.io.ByteArrayOutputStream(), 100_000) in 100_001..299_999)
    }

    @Test fun findsWhatPicturesSay() {
        val scan = Block("i", BlockType.Images, extra = MediaExtra.ofPics(listOf(Pic("a.webp", 1f), Pic("b.webp", 1f, doc = true))))
        val milk = Block("c", BlockType.Check, "חלב", extra = MediaExtra.ofPics(listOf(Pic("c.webp", 1f))))
        val all = Search.lines(listOf(scan, milk, pdf), mapOf("b.webp" to "דמי השכירות\nהחודשיים", "c.webp" to "חלב תנובה 3%", "0123456789abcdef0123.pdf" to "סעיף ביטול"))
        // a phrase broken over two printed lines
        assertEquals(BlockType.Images, Search.find("השכירות החודשיים", "", all)?.line?.type)
        assertEquals(BlockType.Images, Search.find("תנובה", "", all)?.line?.type)
        assertEquals(BlockType.Pdf, Search.find("ביטול", "", all)?.line?.type)
        // what was written comes before what a picture says
        assertEquals(BlockType.Check, Search.find("חלב", "", all)?.line?.type)
        assertEquals(1, Search.lines(listOf(scan, milk)).size)
    }

    @Test fun ocrKeepsWordsAndDropsNoise() {
        fun w(t: String, sure: Int, first: Boolean = false) = OcrText.Word(t, sure.toFloat(), first)
        // real readings of a sharp page; a doubtful word stays in a line that is clearly text
        assertEquals(
            "דמי השכירות החודששיים 4,800 ש\"ח\nWi-Fi password: Sunrise2024",
            OcrText.clean(listOf(w("דמי", 92, true), w("השכירות", 92), w("החודששיים", 42), w("4,800", 95), w("ש״ח", 90), w("Wi-Fi", 95, true), w("password:", 96), w("Sunrise2024\u200F", 92))),
        )
        // and of leaves and cloth with no text at all
        assertEquals("", OcrText.clean(listOf(w("ו", 9, true), w("שש", 50), w("a", 23), w("op", 52), w("2", 80, true), w("%", 81), w("|", 96, true), w("|", 95), w("==", 64))))
        assertEquals("", OcrText.clean(emptyList()))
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

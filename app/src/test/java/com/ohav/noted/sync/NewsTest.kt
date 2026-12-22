package com.ohav.noted.sync

import com.ohav.noted.data.Block
import com.ohav.noted.data.BlockType
import org.junit.Assert.assertEquals
import org.junit.Test

class NewsTest {
    private val a = Block("a", BlockType.Check, "חלב")
    private val b = Block("b", BlockType.Check, "לחם")
    private fun news(author: String?, by: Map<String, String>, now: List<Block>, title: String = "קניות") =
        News.byOthers("me", author, by, "קניות", listOf(a, b), title, now)

    @Test fun someoneElsesLineIsNews() {
        assertEquals(true, news("dana", mapOf("c" to "dana"), listOf(a, b, Block("c", BlockType.Check, "ביצים"))))
        assertEquals(true, news("dana", mapOf("a" to "dana"), listOf(a.copy(text = "חלב סויה"), b)))
        assertEquals(true, news("dana", emptyMap(), listOf(a)))
        assertEquals(true, news("dana", emptyMap(), listOf(a, b), title = "קניות לשבת"))
    }

    @Test fun mineTicksAndBlanksAreNot() {
        assertEquals(false, news("me", mapOf("a" to "me"), listOf(a.copy(text = "חלב סויה"))))
        assertEquals(false, news("dana", mapOf("a" to "dana"), listOf(a.copy(done = true), b)))
        assertEquals(false, news("dana", mapOf("a" to "dana"), listOf(b, a)))
        assertEquals(false, news("dana", mapOf("c" to "dana"), listOf(a, b, Block("c", BlockType.Check))))
    }
}

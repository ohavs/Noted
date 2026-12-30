package com.ohav.noted.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ShopTest {
    private fun cat(s: String) = Shop.categoryOf(s, "")

    @Test fun commonItems() {
        assertEquals("dairy", cat("חלב נטול לקטוז"))
        assertEquals("veg", cat("נענע"))
        assertEquals("veg", cat("בזיליקום"))
        assertEquals("veg", cat("עגבניות שרי"))
        assertEquals("bread", cat("פיתות"))
        assertEquals("clean", cat("נייר טואלט"))
        assertEquals("other", cat("מתנה לדני"))
    }

    @Test fun longestPhraseWins() {
        assertEquals("pantry", cat("חלב קוקוס"))
        assertEquals("pantry", cat("פלפל שחור"))
        assertEquals("veg", cat("פלפל אדום"))
        assertEquals("care", cat("מרכך שיער"))
        assertEquals("clean", cat("מרכך כביסה"))
    }

    @Test fun prefixAndPunctuation() {
        assertEquals("dairy", cat("והחלב!"))
        assertEquals("dairy", cat("קוטג' 5%"))
        assertEquals("veg", cat("ג'ינג'ר"))
    }

    @Test fun cardLeavesOutLoosePictures() {
        val pic = Block("p", BlockType.Images, extra = """{"pics":[{"f":"a.jpg"}]}""")
        val veg = Block("h", BlockType.H3, "ירקות", extra = Shop.put("", "shop", "veg"))
        val item = Block("i", BlockType.Check, "מלפפון", extra = """{"pics":[{"f":"b.jpg"}]}""")
        val cart = Block("c", BlockType.H3, "בעגלה", extra = Shop.put("", "shop", Shop.CART))
        val text = Block("t", BlockType.P, "לזכור שקיות")
        // a shopping list: headings and items (with their own photos) only; any other note: everything
        assertEquals(listOf(veg, item, cart), Shop.onCard(listOf(pic, text, veg, item, cart)))
        assertEquals(listOf(pic, text, item), Shop.onCard(listOf(pic, text, item)))
    }

    @Test fun handPickedWins() {
        assertEquals("frozen", Shop.categoryOf("חלב", Shop.put("", "cat", "frozen")))
    }

    @Test fun extraKeys() {
        val x = Shop.put(Shop.put("", "q", "2"), "cat", "veg")
        assertEquals("2", Shop.qty(x))
        assertEquals("", Shop.qty(Shop.put(x, "q", "")))
        assertEquals("cart", Shop.headingKey(BlockType.H3, Shop.put("", "shop", "cart")))
        assertEquals("", Shop.headingKey(BlockType.P, Shop.put("", "shop", "cart")))
    }

    @Test fun typedQuantity() {
        assertEquals("חלב" to "2", Shop.parse("2 חלב"))
        assertEquals("חלב" to "", Shop.parse("1 חלב"))
        assertEquals("עגבניות" to "1.5 ק״ג", Shop.parse("עגבניות 1.5 ק\"ג"))
        assertEquals("במבה" to "3", Shop.parse("במבה x3"))
        assertEquals("גבינה 5%" to "", Shop.parse("גבינה 5%"))
        assertEquals("פלפל אדום" to "", Shop.parse("  פלפל   אדום "))
        assertEquals("שמנת" to "250 גרם", Shop.parse("250 גרם שמנת"))
    }
}

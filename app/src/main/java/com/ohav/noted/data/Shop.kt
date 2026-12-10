package com.ohav.noted.data

import android.content.Context
import org.json.JSONObject

/**
 * Shopping-list mode. A note is a shopping list while it has the cart heading: the list is plain
 * blocks (category headings are H3 lines with `{"shop": key}` in their extra, items are checkbox
 * rows), so every other surface — the site, the widget, the watch — shows it as it is.
 * Items find their category in a built-in dictionary, or in what this device learned when an item
 * was moved by hand.
 */
object Shop {
    data class Cat(val key: String, val emoji: String, val name: String) {
        val title: String get() = "$emoji $name"
    }

    const val CART = "cart"

    /** In the order of a walk through the supermarket. */
    val cats = listOf(
        Cat("veg", "🥬", "פירות וירקות"),
        Cat("bread", "🍞", "לחם ומאפים"),
        Cat("dairy", "🥛", "חלב וביצים"),
        Cat("meat", "🍗", "בשר ודגים"),
        Cat("pantry", "🥫", "מזווה ובישול"),
        Cat("snacks", "🍫", "חטיפים ומתוקים"),
        Cat("drinks", "🥤", "שתייה"),
        Cat("frozen", "🧊", "קפואים"),
        Cat("clean", "🧽", "ניקיון ובית"),
        Cat("care", "🧴", "טיפוח, פארם ותינוקות"),
        Cat("other", "🛍️", "שונות"),
    )
    val cart = Cat(CART, "🛒", "בעגלה")
    private val byKey = (cats + cart).associateBy { it.key }
    fun cat(key: String): Cat = byKey[key] ?: cats.last()

    // ------------------------------------------------------------------ line payload

    private fun obj(x: String): JSONObject = if (x.isEmpty()) JSONObject() else runCatching { JSONObject(x) }.getOrDefault(JSONObject())

    fun get(x: String, key: String): String = obj(x).optString(key)

    /** [x] with [key] set ("" removes it). */
    fun put(x: String, key: String, value: String): String {
        val o = obj(x)
        if (value.isEmpty()) o.remove(key) else o.put(key, value)
        return if (o.length() == 0) "" else o.toString()
    }

    /** The heading's category key ("" = not a shopping heading). */
    fun headingKey(type: BlockType, x: String): String =
        if (type == BlockType.H3 && x.isNotEmpty() && x.contains("\"shop\"")) get(x, "shop") else ""

    fun isList(blocks: List<Block>): Boolean = blocks.any { headingKey(it.type, it.extra) == CART }

    fun qty(x: String): String = if (x.isEmpty()) "" else get(x, "q")

    // ------------------------------------------------------------------ categories

    private val niqqud = Regex("[֑-ׇ]")
    private val junk = Regex("[^\\p{L}\\s]")
    fun norm(s: String): String = s.lowercase().replace(niqqud, "").replace(junk, " ").replace(Regex("\\s+"), " ").trim()

    private var prefs: android.content.SharedPreferences? = null
    fun init(ctx: Context) { prefs = ctx.getSharedPreferences("shop", Context.MODE_PRIVATE) }

    /** Remembers that [text] belongs in [key] (on this device). */
    fun learn(text: String, key: String) {
        val n = norm(text).ifEmpty { return }
        prefs?.edit()?.putString(n, key)?.apply()
    }

    /** The item's category: chosen by hand ([x] `cat`), learned, or from the dictionary. */
    fun categoryOf(text: String, x: String): String {
        get(x, "cat").takeIf { it.isNotEmpty() && it in byKey && it != CART }?.let { return it }
        val n = norm(text)
        if (n.isEmpty()) return "other"
        prefs?.getString(n, null)?.takeIf { it in byKey }?.let { return it }
        return guess(n)
    }

    private val words: List<Pair<List<String>, String>> by lazy {
        DICT.flatMap { (key, list) -> list.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { norm(it).split(' ') to key } }
            .sortedByDescending { (w, _) -> w.sumOf { it.length } + w.size }
    }

    /** The word itself, or with "ה" / "ו" in front ("החלב", "והחלב"). */
    private fun tokenMatches(t: String, w: String): Boolean =
        t == w || (t.length in w.length + 1..w.length + 2 && t.endsWith(w) && t.dropLast(w.length).all { it == 'ה' || it == 'ו' })

    /** The dictionary's guess for normalized text [n]: the longest phrase found in it wins. */
    fun guess(n: String): String {
        val toks = n.split(' ')
        for ((w, key) in words) {
            for (i in 0..toks.size - w.size) {
                if (w.indices.all { k -> tokenMatches(toks[i + k], w[k]) }) return key
            }
        }
        return "other"
    }

    private val DICT = listOf(
        "veg" to """
            עגבניה, עגבניות, עגבניות שרי, שרי, מלפפון, מלפפונים, גמבה, גמבות, פלפל, פלפלים, פלפל אדום, פלפל חריף, חסה, כרוב, כרובית, ברוקולי,
            גזר, גזרים, בצל, בצלים, בצל ירוק, שום, תפוח אדמה, תפוחי אדמה, תפודים, בטטה, בטטות, קישוא, קישואים, חציל, חצילים, דלעת, דלורית,
            פטריות, פטריה, תירס, אפונה, שעועית ירוקה, סלק, צנון, צנונית, סלרי, כרפס, לפת, קולרבי, תרד, עלי בייבי, רוקט, ארוגולה, נבטים,
            פטרוזיליה, כוסברה, שמיר, נענע, בזיליקום, רוזמרין, טימין, מרווה, עירית, ג'ינג'ר, זנגביל, לימון, לימונים, ליים, תפוח, תפוחים,
            תפוח עץ, אגס, אגסים, בננה, בננות, תפוז, תפוזים, קלמנטינה, קלמנטינות, אשכולית, אשכוליות, ענבים, אבטיח, מלון, תות, תותים, אבוקדו,
            מנגו, אננס, קיווי, שזיף, שזיפים, אפרסק, אפרסקים, נקטרינה, משמש, דובדבנים, רימון, רימונים, תמרים, תאנים, פירות, ירקות, פירות יער
        """,
        "bread" to """
            לחם, לחמים, לחמניה, לחמניות, פיתה, פיתות, באגט, חלה, חלות, טורטיה, טורטיות, לאפה, לאפות, קרואסון, קרואסונים, מאפה, מאפים,
            בורקס, עוגה, עוגות, עוגיות, פרוסות, לחם קל, לחם מלא, כעך, בייגל, מצות, פריכיות
        """,
        "dairy" to """
            חלב, חלב טרי, חלב שקדים, חלב סויה, חלב שיבולת שועל, שוקו, יוגורט, יוגורטים, מעדן, מעדנים, דנונה, גבינה, גבינות, גבינה לבנה,
            גבינה צהובה, קוטג', קוטג, בולגרית, פטה, מוצרלה, פרמזן, צפתית, לבנה, לבנייה, שמנת, שמנת מתוקה, שמנת חמוצה, שמנת לבישול, חמאה,
            מרגרינה, ביצים, ביצה, תבנית ביצים, אשל, גיל, מילקי, פודינג, קפיר, ריקוטה, מסקרפונה, טופו
        """,
        "meat" to """
            בשר, בשר טחון, טחון, עוף, עופות, חזה עוף, פרגית, פרגיות, כרעיים, שוקיים, כנפיים, שניצל, שניצלים, הודו, סטייק, אנטריקוט, צלעות,
            כבד, נקניק, נקניקיות, נקניקים, פסטרמה, סלמי, קבב, המבורגר, המבורגרים, דג, דגים, סלמון, אמנון, טונה טריה, בקלה, דניס, לוקוס, שרימפס
        """,
        "pantry" to """
            אורז, פסטה, ספגטי, פתיתים, קוסקוס, בורגול, קינואה, עדשים, חומוס יבש, שעועית, גריסים, קמח, סוכר, מלח, פלפל שחור, תבלינים, פפריקה,
            כורכום, כמון, קינמון, שמרים, אבקת אפייה, סודה לשתייה, וניל, שמן, שמן זית, שמן קנולה, חומץ, רוטב, רוטב עגבניות, רסק, רסק עגבניות,
            קטשופ, מיונז, חרדל, טחינה, חומוס, ממרח, דבש, ריבה, נוטלה, חמאת בוטנים, סילאן, שימורים, טונה, תירס שימורים, זיתים, מלפפונים חמוצים,
            חמוצים, קורנפלקס, דגני בוקר, גרנולה, שיבולת שועל, קוואקר, מרק, אבקת מרק, אטריות, נודלס, פירורי לחם, קמח תירס, קקאו, קפה, נס קפה,
            תה, שקדים, אגוזים, בוטנים, צימוקים, פירות יבשים, חלב קוקוס, רוטב סויה
        """,
        "snacks" to """
            במבה, ביסלי, צ'יפס, צ'יפסים, חטיף, חטיפים, שוקולד, שוקולדים, ממתקים, סוכריות, מסטיק, וופל, וופלים, קרקרים, בייגלה, פופקורן,
            גלידה, גלידות, מארז, פסק זמן, קליק, כיף כף, עוגיות שוקולד, גרעינים, פיצוחים
        """,
        "drinks" to """
            מים, מים מינרליים, בקבוק מים, שישיה, סודה, קולה, קוקה קולה, ספרייט, פאנטה, משקה, משקאות, מיץ, מיצים, מיץ תפוזים, פטל, תרכיז,
            בירה, בירות, יין, יינות, וודקה, ערק, סיידר, נביעות, תה קר, אייס קפה
        """,
        "frozen" to """
            קפוא, קפואים, קפואה, ירקות קפואים, אפונה קפואה, שעועית קפואה, פיצה, פיצה קפואה, בורקס קפוא, ציפס קפוא, צ'יפס קפוא, שניצל קפוא,
            קרח, קוביות קרח, בצק עלים, בצק
        """,
        "clean" to """
            נייר טואלט, טואלט, מגבות נייר, נייר סופג, טישו, ממחטות, סבון כלים, סבון, נוזל כלים, אבקת כביסה, ג'ל כביסה, מרכך כביסה, מרכך,
            אקונומיקה, כלור, מטליות, ספוג, ספוגים, שקיות זבל, שקיות, נייר כסף, נייר אפייה, ניילון נצמד, מנקה, תרסיס, סנו, אל סבון, טבליות למדיח,
            מדיח, מפיות, צלחות חד פעמיות, כוסות חד פעמיות, סכו"ם חד פעמי, נרות, סוללות, נורה, גפרורים, מצית
        """,
        "care" to """
            שמפו, מרכך שיער, סבון גוף, תחליב רחצה, משחת שיניים, מברשת שיניים, חוט דנטלי, דאודורנט, דיאודורנט, קרם, קרם גוף, קרם הגנה, תחבושות,
            טמפונים, פדים, סכיני גילוח, קצף גילוח, מגבונים, חיתולים, טיטולים, מטרנה, סימילאק, תמ"ל, פלסטרים, אקמול, נורופן, אדוויל, ויטמינים,
            צמר גפן, מקלוני אוזניים, ג'ל שיער, תרסיס לשיער
        """,
    )
}

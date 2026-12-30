package com.ohav.noted.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Shopping-list mode. A note is a shopping list while it has the cart heading: the list is plain
 * blocks (category headings are H3 lines with `{"shop": key}` in their extra, items are checkbox
 * rows), so every other surface — the site, the widget, the watch — shows it as it is.
 * Items find their category in a built-in dictionary, or in what this device learned when an item
 * was moved by hand. The departments themselves (names, order, new ones) are the user's own: one
 * arrangement for every shopping list, kept with the account (`users/{uid}/prefs/shop`).
 */
object Shop {
    data class Cat(val key: String, val emoji: String, val name: String) {
        val title: String get() = "$emoji $name"
    }

    const val CART = "cart"

    /** The built-in departments, in the order of a walk through the supermarket. */
    val defaults = listOf(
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

    /** Where anything without a department lands; it can be renamed but never removed. */
    const val OTHER = "other"

    /** The departments in use, in store order (Compose state: lists re-sort as it changes). */
    var cats by mutableStateOf(defaults)
        private set
    private var byKey = cats.associateBy { it.key }

    fun cat(key: String): Cat = if (key == CART) cart else byKey[key] ?: byKey[OTHER] ?: cats.last()
    private fun active(key: String) = key in byKey

    /** When the departments were last arranged (0 = never touched: the built-in ones). */
    var deptsAt = 0L
        private set

    /** Sends an arrangement to the account (set by sync while signed in). */
    var upload: ((json: String, at: Long) -> Unit)? = null

    fun deptsJson(list: List<Cat> = cats): String =
        JSONArray().apply { list.forEach { put(JSONObject().put("k", it.key).put("e", it.emoji).put("n", it.name)) } }.toString()

    private fun parseDepts(json: String): List<Cat>? = runCatching {
        val a = JSONArray(json)
        List(a.length()) { i -> a.getJSONObject(i).let { Cat(it.getString("k"), it.optString("e"), it.getString("n")) } }
            .filter { it.key.isNotEmpty() && it.key != CART && it.name.isNotBlank() }.distinctBy { it.key }
    }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { l -> if (l.any { it.key == OTHER }) l else l + defaults.last() }

    private fun use(list: List<Cat>, at: Long) {
        cats = list
        byKey = list.associateBy { it.key }
        deptsAt = at
        depts?.edit()?.putString("list", deptsJson(list))?.putLong("at", at)?.apply()
    }

    /** The user arranged the departments (this device): saved, and sent to the account. */
    fun setDepts(list: List<Cat>) {
        val l = list.filter { it.name.isNotBlank() }.distinctBy { it.key }.let { l -> if (l.any { it.key == OTHER }) l else l + defaults.last() }
        if (l == cats) return
        val at = maxOf(System.currentTimeMillis(), deptsAt + 1)
        use(l, at)
        upload?.invoke(deptsJson(l), at)
    }

    /** Another device's arrangement: newer than this one's wins. */
    fun applyRemote(json: String?, at: Long) {
        if (at <= deptsAt) return
        use(parseDepts(json.orEmpty()) ?: return, at)
    }

    /** A key for a department the user adds. */
    fun newKey(): String = "u" + java.lang.Long.toString(System.currentTimeMillis(), 36)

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

    /**
     * What the note holds besides the list itself: a picture, a link or a text line that belongs to no
     * item. The list's own screen keeps these in a section at its foot; the card leaves them out.
     */
    fun isLoose(type: BlockType, text: String, x: String): Boolean =
        type != BlockType.Check && headingKey(type, x).isEmpty() && (type !in WRITTEN || text.isNotBlank())

    private val WRITTEN = setOf(BlockType.P, BlockType.H1, BlockType.H2, BlockType.H3, BlockType.Quote, BlockType.Bullet, BlockType.Num)

    /** The rows a card shows: all of them, or for a shopping list just the list. */
    fun onCard(blocks: List<Block>): List<Block> =
        if (isList(blocks)) blocks.filterNot { isLoose(it.type, it.text, it.extra) } else blocks

    fun qty(x: String): String = if (x.isEmpty()) "" else get(x, "q")

    // ------------------------------------------------------------------ typing an item

    private const val UNITS = "ק\"ג|ק״ג|קג|קילו|גרם|גר|ליטר|ל'|מ\"ל|מ״ל|יח'|יח׳|יחידות|אריזות|אריזה|חבילות|חבילה|בקבוקים|שקיות"
    private val lead = Regex("^(\\d+(?:[.,]\\d+)?)\\s*($UNITS)?\\s+(.+)$")
    private val trail = Regex("^(.+?)\\s+[x×*]?\\s*(\\d+(?:[.,]\\d+)?)\\s*($UNITS)?$")
    private val times = Regex("^(.+?)\\s*[x×*]\\s*(\\d+)$")

    private fun unitOf(u: String?): String = when (u.orEmpty()) {
        "" -> ""; "ק\"ג", "ק״ג", "קג", "קילו" -> "ק״ג"; "גרם", "גר" -> "גרם"; "ליטר", "ל'" -> "ליטר"; "מ\"ל", "מ״ל" -> "מ״ל"
        "יח'", "יח׳", "יחידות" -> ""; else -> u.orEmpty()
    }

    private fun qtyOf(n: String, u: String?): String {
        val num = n.replace(',', '.')
        val unit = unitOf(u)
        if (unit.isEmpty() && (num == "1" || num == "0")) return ""
        return if (unit.isEmpty()) num else "$num $unit"
    }

    /** What was typed → (item, quantity): "2 חלב", "עגבניות 1.5 ק״ג", "במבה x3". */
    fun parse(typed: String): Pair<String, String> {
        val t = typed.trim().replace(Regex("\\s+"), " ")
        times.matchEntire(t)?.let { return it.groupValues[1].trim() to qtyOf(it.groupValues[2], null) }
        lead.matchEntire(t)?.let { return it.groupValues[3].trim() to qtyOf(it.groupValues[1], it.groupValues[2]) }
        trail.matchEntire(t)?.let { return it.groupValues[1].trim() to qtyOf(it.groupValues[2], it.groupValues[3]) }
        return t to ""
    }

    // ------------------------------------------------------------------ what I usually buy

    private var hist: android.content.SharedPreferences? = null

    /** Counts an item as bought once more (for the suggestions). */
    fun bought(name: String) {
        val h = hist ?: return
        val k = name.trim().ifEmpty { return }
        val n = h.getString(k, null)?.substringBefore('|')?.toIntOrNull() ?: 0
        h.edit().putString(k, "${n + 1}|${System.currentTimeMillis()}").apply()
    }

    /**
     * Suggestions for what's being typed (by how often, then how recently, it was bought); with
     * nothing typed, the usual ones. Items already on the list ([have], normalized) are left out.
     */
    fun suggest(typed: String, have: Set<String>, max: Int = 8): List<String> {
        val h = hist ?: return emptyList()
        val q = norm(parse(typed).first)
        return h.all.entries.asSequence()
            .mapNotNull { (k, v) -> (v as? String)?.split('|')?.let { p -> Triple(k, p.getOrNull(0)?.toIntOrNull() ?: 0, p.getOrNull(1)?.toLongOrNull() ?: 0L) } }
            .filter { (k, _, _) -> norm(k) !in have && norm(k) != q }
            .filter { (k, n, _) -> if (q.isEmpty()) n >= 2 else norm(k).let { it.startsWith(q) || it.split(' ').any { w -> w.startsWith(q) } } }
            .sortedWith(compareByDescending<Triple<String, Int, Long>> { it.second }.thenByDescending { it.third })
            .take(max).map { it.first }.toList()
    }

    // ------------------------------------------------------------------ categories

    private val niqqud = Regex("[֑-ׇ]")
    private val junk = Regex("[^\\p{L}\\s]")
    fun norm(s: String): String = s.lowercase().replace(niqqud, "").replace(junk, " ").replace(Regex("\\s+"), " ").trim()

    private var prefs: android.content.SharedPreferences? = null
    private var depts: android.content.SharedPreferences? = null
    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("shop", Context.MODE_PRIVATE)
        hist = ctx.getSharedPreferences("shop_hist", Context.MODE_PRIVATE)
        depts = ctx.getSharedPreferences("shop_depts", Context.MODE_PRIVATE).also { p ->
            val l = p.getString("list", null)?.let { parseDepts(it) }
            if (l != null) { cats = l; byKey = l.associateBy { it.key }; deptsAt = p.getLong("at", 0L) }
        }
    }

    /** Remembers that [text] belongs in [key] (on this device). */
    fun learn(text: String, key: String) {
        val n = norm(text).ifEmpty { return }
        prefs?.edit()?.putString(n, key)?.apply()
    }

    /** The item's category: chosen by hand ([x] `cat`), learned, or from the dictionary. */
    fun categoryOf(text: String, x: String): String {
        get(x, "cat").takeIf { active(it) }?.let { return it }
        val n = norm(text)
        if (n.isEmpty()) return OTHER
        prefs?.getString(n, null)?.takeIf { active(it) }?.let { return it }
        // a built-in department the user removed: its items go to "other"
        return guess(n).takeIf { active(it) } ?: OTHER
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

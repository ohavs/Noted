package com.ohav.noted.widget

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxWidth
import androidx.glance.LocalContext
import androidx.test.core.app.ApplicationProvider
import com.ohav.noted.data.CategoryEntity
import com.ohav.noted.data.NoteEntity
import com.ohav.noted.settings.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.io.File

/**
 * Diagnostic only (runs when WIDGET_PROBE=1): renders widget cards through Glance → RemoteViews → real views
 * and writes the view tree to build/widget-probe.txt, to see which rows come out empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WidgetProbeTest {
    private val out = StringBuilder()

    private fun b(type: String, text: String = "", done: Boolean = false) =
        """{"id":"${type}_${text.hashCode()}","type":"$type","text":"$text","done":$done}"""

    private fun note(id: String, title: String, vararg blocks: String) = NoteEntity(
        id = id, title = title, blocks = "[" + blocks.joinToString(",") + "]", color = "", categoryId = "",
        position = 0.0, createdAt = 0, updatedAt = 0,
    )

    private val notes = listOf(
        note("a", "TAMA 58", b("H2", "מה חסר"), b("Check", "סטנד"), b("Check", "פדל"), b("Divider"), b("H2", "לקנות"), b("Check", "מקלות")),
        note("b", "רק טקסט", b("P", "שורה ראשונה"), b("P", "שורה שנייה"), b("P", "שורה שלישית")),
        note("c", "צ'קים", b("Check", "אחד"), b("Check", "שתיים"), b("Check", "שלוש")),
        note("d", "קו ואז טקסט", b("P", "לפני"), b("Divider"), b("P", "אחרי"), b("P", "עוד")),
        note("e", "", b("H1", "כותרת"), b("P", "גוף"), b("Bullet", "נקודה")),
    )

    private fun dump(v: View, depth: Int) {
        val pad = "  ".repeat(depth)
        val name = runCatching { v.resources.getResourceEntryName(v.id) }.getOrDefault(v.id.toString())
        val vis = when (v.visibility) { View.VISIBLE -> ""; View.INVISIBLE -> " INVISIBLE"; else -> " GONE" }
        val extra = when (v) {
            is TextView -> " text='${v.text}' color=#${Integer.toHexString(v.currentTextColor)} lines=${v.maxLines}"
            is ImageView -> " drawable=${v.drawable != null}"
            else -> ""
        }
        out.append("$pad${v.javaClass.simpleName} #$name ${v.width}x${v.height}$vis$extra\n")
        if (v is ViewGroup) for (i in 0 until v.childCount) dump(v.getChildAt(i), depth + 1)
    }

    private fun render(label: String, w: GlanceAppWidget) = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        out.append("\n===== $label =====\n")
        val rv = runCatching { w.compose(ctx, size = DpSize(360.dp, 700.dp)) }
            .onFailure { out.append("compose failed: $it\n${it.stackTraceToString().take(2000)}\n") }.getOrNull() ?: return@runBlocking
        val parent = FrameLayout(ctx)
        val v = runCatching { rv.apply(ctx, parent) }
            .onFailure { out.append("apply failed: $it\n${it.stackTraceToString().take(3000)}\n") }.getOrNull() ?: return@runBlocking
        parent.addView(v)
        val dm = ctx.resources.displayMetrics
        parent.measure(View.MeasureSpec.makeMeasureSpec((360 * dm.density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((2000 * dm.density).toInt(), View.MeasureSpec.AT_MOST))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        dump(parent, 0)
    }

    /** The low drawing (two short rows) at the sizes a dense home-screen grid gives, as pictures: build/widget-low-*.png. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun low() {
        assumeTrue(System.getenv("WIDGET_PROBE") == "1")
        val cats = listOf(CategoryEntity("home", "בית", 0), CategoryEntity("work", "עבודה", 1), CategoryEntity("long", "רשימות לטיול הגדול", 2))
        val mine = notes.map { it.copy(categoryId = "home") }
        fun shot(label: String, w: Int, h: Int, list: List<NoteEntity> = mine, chosen: String? = null, open: Boolean = false) =
            picture(label, w, h) { Main(list, cats, AppSettings(), chosen, open, emptyMap()) }
        // the default name has to fit the rail whole (Robolectric's ellipsize doesn't measure, so check the width drawn)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val wide = titleBitmap(ctx, "כל הפתקים", 18f, maxDp = 58f, shrink = true).width / ctx.resources.displayMetrics.density
        assertTrue("rail title is ${wide}dp", wide <= 59f)
        shot("all-340x85", 340, 85)
        shot("long-340x108", 340, 108, chosen = "long")
        shot("menu-340x100", 340, 100, open = true)
        shot("narrow-200x85", 200, 85, chosen = "home")
        shot("full-340x165", 340, 165)
    }

    private fun picture(label: String, w: Int, h: Int, content: @Composable () -> Unit) = runBlocking {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val rv = object : GlanceAppWidget() {
            override val sizeMode = SizeMode.Exact
            override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent(content)
        }.compose(act, size = DpSize(w.dp, h.dp))
        val d = act.resources.displayMetrics.density
        val parent = AppWidgetHostView(act)
        act.setContentView(parent, ViewGroup.LayoutParams((w * d).toInt(), (h * d).toInt()))
        parent.addView(rv.apply(act, parent))
        repeat(5) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }
        val b = Bitmap.createBitmap((w * d).toInt(), (h * d).toInt(), Bitmap.Config.ARGB_8888)
        parent.measure(View.MeasureSpec.makeMeasureSpec(b.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(b.height, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, b.width, b.height)
        parent.draw(Canvas(b))
        File("build/widget-low-$label.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        out.append("\n===== $label =====\n")
        dump(parent, 0)
        File("build/widget-low.txt").writeText(out.toString())
    }

    @Test
    fun probe() {
        assumeTrue(System.getenv("WIDGET_PROBE") == "1")
        ShadowLog.stream = System.out
        val c = WColors(AppSettings())
        render("cards in a Column", object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
                Column(GlanceModifier.fillMaxWidth()) { notes.forEach { Card(it, c, LocalContext.current) } }
            }
        })
        render("cards in a LazyColumn", object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
                LazyColumn(GlanceModifier.fillMaxWidth()) { items(notes, itemId = { it.id.hashCode().toLong() }) { Card(it, c, LocalContext.current) } }
            }
        })
        File("build/widget-probe.txt").writeText(out.toString())
        println(out)
    }
}

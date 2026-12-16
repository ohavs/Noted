package com.ohav.noted.widget

import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxWidth
import androidx.glance.LocalContext
import androidx.test.core.app.ApplicationProvider
import com.ohav.noted.data.NoteEntity
import com.ohav.noted.settings.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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

    @Test
    fun probe() {
        assumeTrue(System.getenv("WIDGET_PROBE") == "1")
        ShadowLog.stream = System.out
        val c = WColors(AppSettings())
        render("cards in a Column", object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
                Column(GlanceModifier.fillMaxWidth()) { notes.take(2).forEach { Card(it, c, LocalContext.current) } }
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

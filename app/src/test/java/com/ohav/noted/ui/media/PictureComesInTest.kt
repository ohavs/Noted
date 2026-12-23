package com.ohav.noted.ui.media

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ohav.noted.data.Media
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A picture that can't be shown right now is not a blank square until the next launch. Run by touch-probe.yml. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureComesInTest {
    private val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java)) }
    }).around(compose)

    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private lateinit var shown: State<ImageBitmap?>

    private fun show(name: String) {
        scope.launch { Media.wanted.collect { asked += it } }
        compose.setContent { shown = rememberMediaBitmap(name, 64) }
        compose.waitForIdle()
    }

    private fun picture(name: String) = Media.file(app, name).outputStream().use {
        Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }

    @After fun done() = scope.cancel()

    @Test fun missingIsAskedForAndComesInWhenItLands() {
        val name = "00000000000000000001.webp"
        show(name)
        assertNull(shown.value)
        assertEquals(listOf(name), asked)
        picture(name)
        Media.arrived.tryEmit(name)
        compose.waitUntil(5_000) { shown.value != null }
    }

    @Test fun anEmptyFileCountsAsMissing() {
        val name = "00000000000000000002.webp"
        Media.file(app, name).writeBytes(ByteArray(0))
        show(name)
        assertEquals(listOf(name), asked)
    }

    @Test fun oneFailedReadIsTriedAgain() {
        val name = "00000000000000000003.webp"
        Media.file(app, name).writeBytes(ByteArray(64) { 7 })
        compose.mainClock.autoAdvance = false
        show(name)
        compose.mainClock.advanceTimeBy(200)
        assertNull(shown.value)
        picture(name)
        compose.mainClock.autoAdvance = true
        compose.waitUntil(20_000) { shown.value != null }
    }
}

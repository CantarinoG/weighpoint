package com.weighpoint.app

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.weighpoint.app.widget.WidgetContent
import com.weighpoint.app.widget.WidgetState
import com.weighpoint.core.History
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.Unit
import com.weighpoint.core.model.WeighIn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the widget the way a launcher would. The pictures end up in app/build/widgets. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "w392dp-h850dp-440dpi")
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val before = Sample().history
    private val after = Sample(weighed = 81.2).history

    private fun draw(name: String, height: Int = 200, content: @Composable () -> kotlin.Unit): List<String> = runBlocking {
        val size = DpSize(356.dp, height.dp)
        val views = GlanceRemoteViews().compose(context, size, content = content).remoteViews
        val density = context.resources.displayMetrics.density
        val (w, h) = (size.width.value * density).toInt() to (size.height.value * density).toInt()
        // Lists only fill inside a widget host.
        val frame = AppWidgetHostView(context)
        frame.addView(views.apply(context, frame))
        repeat(2) {
            frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, w, h)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { frame.draw(Canvas(it)) }
        File("build/widgets").mkdirs()
        File("build/widgets/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fun texts(v: View): List<String> = when (v) {
            is TextView -> listOf("${v.text}".also { t -> assertTrue("$name: '$t' is cut off", (v.layout?.getEllipsisCount(0) ?: 0) == 0) })
            is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
            else -> emptyList()
        }
        texts(frame)
    }

    private fun widget(name: String, height: Int, h: History?, state: WidgetState = WidgetState()) = draw(name, height) { WidgetContent(h, state) }

    private val picks = listOf("Weight today", "Type it", "81.1", "81.2", "81.3", "81.4", "81.5")

    @Test fun `offers the weights around the last one at every size`() {
        assertEquals(picks, widget("one", 90, before))
        assertEquals(picks, widget("two", 200, before))
        assertEquals(picks, widget("three", 306, before).take(7))
        assertTrue("To goal" in widget("four", 420, before))
        assertEquals(picks, widget("one-low", 70, before))
        assertEquals("the lowest height a phone gives two rows", picks, widget("two-low", 170, before))
    }

    @Test fun `shows today once weighed, and the way back`() {
        val texts = listOf("81.2", "kg", "−0.1 kg", "since yesterday", "Change")
        assertEquals(texts, widget("one-done", 90, after)); assertEquals(texts, widget("two-done", 200, after)); widget("three-done", 306, after)
        assertEquals(listOf("Change today", "Type it", "81.0", "81.1", "81.2", "81.3", "81.4"), widget("two-edit", 200, after, WidgetState(editing = true)))
    }

    @Test fun `flips to the statistics`() {
        val texts = widget("two-stats", 200, after, WidgetState(stats = true))
        assertEquals(listOf("This week", "30 days", "To goal"), texts.filter { it in setOf("This week", "30 days", "To goal") }); assertFalse("–" in texts)
    }

    @Test fun `the arrows move it, until there is a new last weight`() {
        assertEquals("80.8", widget("moved", 200, before, WidgetState(middle = 808, around = 813))[4])
        assertEquals("81.3", widget("moved-old", 200, before, WidgetState(middle = 808, around = 820))[4])
    }

    @Test fun `pounds, a first day, a gap, signed out and large text`() {
        assertEquals("179.2", widget("pounds", 200, Sample(unit = Unit.Lb).history)[4])
        assertEquals("Add your first weight", widget("empty", 90, History(emptyList(), emptyList(), Profile(), before.today)).single())
        assertTrue("Open Weighpoint" in widget("signed-out", 200, null))
        val one = History(listOf(WeighIn("2026-12-24", 80.0, updatedAt = 1)), emptyList(), Profile(), before.today)
        assertEquals(listOf("80.0", "kg", "Change"), widget("first", 200, one)); assertTrue("–" in widget("first-stats", 200, one, WidgetState(stats = true)))
        org.robolectric.RuntimeEnvironment.setFontScale(1.5f)
        widget("large-text", 200, before); widget("large-text-done", 306, after)
    }
}

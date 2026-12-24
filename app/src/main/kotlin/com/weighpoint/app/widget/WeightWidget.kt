package com.weighpoint.app.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.weighpoint.app.MainActivity
import com.weighpoint.app.R
import com.weighpoint.app.account.Account
import com.weighpoint.app.container
import com.weighpoint.app.ui.Colors
import com.weighpoint.app.ui.Glyphs
import com.weighpoint.app.ui.ProgressChart
import com.weighpoint.app.ui.Window
import com.weighpoint.app.ui.dayName
import com.weighpoint.app.ui.rangeOf
import com.weighpoint.app.ui.shown
import com.weighpoint.core.History
import com.weighpoint.core.mondayOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import kotlin.math.abs

/** What the user last did in one widget. Weights are in tenths of the unit shown. */
data class WidgetState(
    /** Choosing another weight although today has one. */
    val editing: Boolean = false,
    /** The weight in the middle, as long as the last weight is still [around]. */
    val middle: Int? = null, val around: Int? = null,
    val stats: Boolean = false,
)

/** Saves today's weight with one tap, above the graph and the statistics. */
class WeightWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.container
        today.value = LocalDate.now()
        val shown = combine(container.weights.data, today, container.account.state) { data, day, account ->
            data.history(day).takeIf { account is Account.State.SignedIn }
        }
        val first = shown.first()
        provideContent {
            val history by shown.collectAsState(first)
            val p = currentState<Preferences>()
            WidgetContent(history, WidgetState(p[EDITING] == true, p[MIDDLE], p[AROUND], p[STATS] == true))
        }
    }

    companion object {
        val EDITING = booleanPreferencesKey("editing")
        val MIDDLE = intPreferencesKey("middle")
        val AROUND = intPreferencesKey("around")
        val STATS = booleanPreferencesKey("stats")

        /** A widget cannot follow the clock by itself. */
        private val today = MutableStateFlow(LocalDate.now())

        suspend fun redraw(context: Context) {
            today.value = LocalDate.now()
            WeightWidget().updateAll(context)
        }
    }
}

class WeightWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = WeightWidget()
}

private fun open(context: Context, what: String): Action = actionStartActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, what))

/** Null [h] means signed out. */
@Composable
fun WidgetContent(h: History?, state: WidgetState) {
    val context = LocalContext.current
    val height = LocalSize.current.height
    if (h == null || h.isEmpty) return Frame {
        Box(GlanceModifier.fillMaxSize().clickable(open(context, if (h == null) MainActivity.TODAY else MainActivity.TYPE)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (height > 140.dp) {
                    Line(if (h == null) "Sign in to save your weight." else "Your graph starts with your first weigh-in.")
                    Spacer(GlanceModifier.height(12.dp))
                }
                Box(GlanceModifier.width(210.dp).height(44.dp).background(ImageProvider(R.drawable.widget_button)), contentAlignment = Alignment.Center) {
                    Line(if (h == null) "Open Weighpoint" else "Add your first weight", color = Colors.OnChampagne, bold = true)
                }
            }
        }
    }
    val weight = h[h.today]
    val choosing = weight == null || state.editing
    val top = if (choosing) HEAD + 46.dp else 62.dp
    Frame {
        if (height < 140.dp) return@Frame Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // One row of icons is lower on some phones than on others.
            if (choosing) Picks(h, state, (height - 9.dp - HEAD - 3.dp).coerceIn(28.dp, 46.dp)) else Weighed(h, weight!!)
        }
        if (choosing) Picks(h, state) else Weighed(h, weight!!)
        val room = height - top - 6.dp - 9.dp
        if (height < 250.dp) {
            Box(GlanceModifier.fillMaxWidth().padding(top = 6.dp).defaultWeight().clickable(actionRunCallback<Flip>()), contentAlignment = Alignment.Center) {
                if (state.stats) Stats(h) else Graph(h, room, rows = false)
            }
        } else {
            Box(GlanceModifier.fillMaxWidth().padding(top = 6.dp).defaultWeight().clickable(open(context, MainActivity.PROGRESS))) { Graph(h, room - STATS - 5.dp, rows = true) }
            Spacer(GlanceModifier.height(4.dp))
            Box(GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(Colors.Hair))) {}
            Box(GlanceModifier.fillMaxWidth().height(STATS).clickable(open(context, MainActivity.PROGRESS)), contentAlignment = Alignment.Center) { Stats(h) }
        }
    }
}

private val STATS = 52.dp
private val HEAD = 38.dp

@Composable
private fun Frame(content: @Composable ColumnScope.() -> Unit) = GlanceTheme {
    Column(
        // The drawable rounds the corners before Android 12, where cornerRadius does nothing.
        GlanceModifier.fillMaxSize().appWidgetBackground().background(ImageProvider(R.drawable.widget_background)).cornerRadius(26.dp)
            .padding(start = 12.dp, end = 12.dp, bottom = 9.dp),
        content = content,
    )
}

private fun fontScale(context: Context) = context.resources.configuration.fontScale

@Composable
private fun Line(text: String, modifier: GlanceModifier = GlanceModifier, color: Color = Colors.Ink, size: Int = 16, bold: Boolean = false, light: Boolean = false, center: Boolean = false) {
    // The space is fixed, so very large system text only grows this far.
    val scale = fontScale(LocalContext.current)
    Text(
        text, modifier, maxLines = 1,
        style = TextStyle(
            ColorProvider(color), (size * minOf(scale, 1.1f) / scale).sp, if (bold) FontWeight.Medium else FontWeight.Normal,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
            fontFamily = if (light) androidx.glance.text.FontFamily("sans-serif-light") else null,
        ),
    )
}

/** The five weights closest to the last one, because a widget cannot be typed in or slid. */
@Composable
private fun Picks(h: History, state: WidgetState, size: Dp = 46.dp) {
    val context = LocalContext.current
    val unit = h.profile.unit
    val last = unit.tenths(h[h.last!!]!!)
    val range = rangeOf(unit)
    val middle = (state.middle?.takeIf { state.around == last } ?: last).coerceIn(range.first + 2, range.last - 2)
    Column(GlanceModifier.fillMaxWidth()) {
        Row(GlanceModifier.fillMaxWidth().height(HEAD).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Line(if (h[h.today] == null) "Weight today" else "Change today", GlanceModifier.defaultWeight())
            Box(GlanceModifier.fillMaxHeight().padding(horizontal = 8.dp).clickable(open(context, MainActivity.TYPE)), contentAlignment = Alignment.Center) { Line("Type it", color = Colors.Champagne, size = 15) }
        }
        Row(GlanceModifier.fillMaxWidth().height(size), verticalAlignment = Alignment.CenterVertically) {
            Arrow(Glyphs.BACK, "Lighter weights", Move.to(middle - 5, last))
            for (tenths in middle - 2..middle + 2) {
                Box(GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 2.5.dp)) {
                    Box(
                        GlanceModifier.fillMaxSize().background(ImageProvider(if (tenths == last) R.drawable.widget_pick_last else R.drawable.widget_pick))
                            .clickable(actionRunCallback<Save>(actionParametersOf(Save.TENTHS to tenths, Save.UNIT to unit.name)))
                            .semantics { contentDescription = "Save ${shown(tenths)} ${unit.label}" },
                        contentAlignment = Alignment.Center,
                    ) { Line(shown(tenths), size = if (middle >= 1000) 16 else 18) }
                }
            }
            Arrow(Glyphs.NEXT, "Heavier weights", Move.to(middle + 5, last))
        }
    }
}

@Composable
private fun Arrow(glyph: String, label: String, action: Action) =
    Box(GlanceModifier.width(32.dp).fillMaxHeight().clickable(action), contentAlignment = Alignment.Center) {
        val context = LocalContext.current
        Image(ImageProvider(picture(context, 20.dp, 20.dp) { density ->
            val scale = 20 * density / 24
            scale(scale, scale)
            drawPath(PathParser.createPathFromPathData(glyph), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Colors.Champagne.toArgb(); style = Paint.Style.STROKE; strokeWidth = 1.7f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            })
        }), label, GlanceModifier.size(20.dp))
    }

@Composable
private fun Weighed(h: History, weight: Double) {
    val context = LocalContext.current
    val unit = h.profile.unit
    Row(GlanceModifier.fillMaxWidth().height(62.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(GlanceModifier.defaultWeight().fillMaxHeight().clickable(open(context, MainActivity.TODAY)), verticalAlignment = Alignment.CenterVertically) {
            Line(unit.show(weight), size = 40, light = true)
            Spacer(GlanceModifier.width(5.dp))
            Line(unit.label, GlanceModifier.padding(top = 14.dp), color = Colors.Mute)
            Spacer(GlanceModifier.width(12.dp))
            h.lastBefore(h.today)?.let { before ->
                val change = unit.signed(weight - h[before]!!)
                Column {
                    Line(if (change.first().isDigit()) "No change" else "$change ${unit.label}", size = 15)
                    Line("since ${if (before == h.today - 1) "yesterday" else dayName(before, h.today)}", color = Colors.Mute, size = 14)
                }
            }
        }
        Box(GlanceModifier.fillMaxHeight().padding(horizontal = 8.dp).clickable(actionRunCallback<Edit>()), contentAlignment = Alignment.Center) { Line("Change", color = Colors.Champagne, size = 15) }
    }
}

@Composable
private fun Graph(h: History, height: Dp, rows: Boolean) {
    val context = LocalContext.current
    val width = LocalSize.current.width - 24.dp
    val picture = picture(context, width, height) { density ->
        val text = density * fontScale(context).coerceIn(.85f, 1.1f)
        ProgressChart(h, h.profile.unit, Window.usual(h), width.value * density, height.value * density, density, text, full = false, rows = rows).draw(this)
    }
    Image(ImageProvider(picture), "Graph of your last weeks", GlanceModifier.fillMaxSize(), ContentScale.Fit)
}

@Composable
private fun Stats(h: History) {
    val unit = h.profile.unit
    val facts = listOf(
        "This week" to h.change(mondayOf(h.today))?.let { unit.signed(it) },
        "30 days" to h.changeOver(30)?.let { unit.signed(it) },
        "To goal" to h.forecast?.left?.let { unit.show(abs(it)) },
    )
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        facts.forEachIndexed { i, (name, value) ->
            if (i > 0) Box(GlanceModifier.width(1.dp).height(44.dp).background(ColorProvider(Colors.Hair))) {}
            Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Line(value ?: "–", size = 21)
                    if (value != null) Line(" ${unit.label}", color = Colors.Mute, size = 14)
                }
                Line(name, color = Colors.Mute, size = 14)
            }
        }
    }
}

/** Widgets cannot draw, so everything drawn reaches them as a picture. */
private fun picture(context: Context, width: Dp, height: Dp, draw: Canvas.(density: Float) -> Unit): Bitmap {
    val density = context.resources.displayMetrics.density
    return Bitmap.createBitmap((width.value * density).toInt().coerceAtLeast(1), (height.value * density).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        .also { Canvas(it).draw(density) }
}

class Save : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val tenths = parameters[TENTHS] ?: return
        val unit = com.weighpoint.core.model.Unit.valueOf(parameters[UNIT] ?: return)
        context.container.weights.setWeight(LocalDate.now(), unit.kg(tenths))
        updateAppWidgetState(context, glanceId) { it.remove(WeightWidget.EDITING); it.remove(WeightWidget.MIDDLE) }
        context.container.reminders.refresh()
    }

    companion object {
        val TENTHS = ActionParameters.Key<Int>("tenths")
        val UNIT = ActionParameters.Key<String>("unit")
    }
}

class Move : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { it[WeightWidget.MIDDLE] = parameters[MIDDLE]!!; it[WeightWidget.AROUND] = parameters[AROUND]!! }
        WeightWidget().update(context, glanceId)
    }

    companion object {
        private val MIDDLE = ActionParameters.Key<Int>("middle")
        private val AROUND = ActionParameters.Key<Int>("around")
        fun to(middle: Int, around: Int): Action = actionRunCallback<Move>(actionParametersOf(MIDDLE to middle, AROUND to around))
    }
}

class Edit : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { it[WeightWidget.EDITING] = true; it.remove(WeightWidget.MIDDLE) }
        WeightWidget().update(context, glanceId)
    }
}

/** Switches between the graph and the statistics where there is only room for one. */
class Flip : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { it[WeightWidget.STATS] = it[WeightWidget.STATS] != true }
        WeightWidget().update(context, glanceId)
    }
}

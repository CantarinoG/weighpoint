package com.weighpoint.app.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.weighpoint.core.History
import com.weighpoint.core.mondayOf
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
fun ProgressScreen(vm: MainViewModel, h: History) = Page {
    Title("Progress", modifier = Modifier.padding(vertical = 18.dp))
    if (h.isEmpty) {
        Muted("Your graph starts with your first weigh-in.", Modifier.padding(bottom = 18.dp))
        return@Page Btn("Add a weight", Modifier.fillMaxWidth(), Tone.Main) { vm.log(h.today) }
    }
    Graph(vm, h)
    Weeks(h)
    Btn("All weigh-ins", Modifier.fillMaxWidth().padding(top = 26.dp)) { vm.push(Route.Entries) }
}

@Composable
private fun ColumnScope.Graph(vm: MainViewModel, h: History) {
    val unit = h.profile.unit
    val settings by vm.settings.collectAsState()
    val scope = rememberCoroutineScope()
    // Null follows the latest weigh-in.
    var moved by remember { mutableStateOf<Window?>(null) }
    var day by remember { mutableStateOf<Int?>(null) }
    val window = (moved ?: Window.usual(h)).within(h)
    val widest = remember(h) { Window.all(h) }
    val density = LocalDensity.current

    fun step(factor: Float) {
        vm.knowsZoom()
        day = null
        val from = window
        val to = from.zoom(factor, 1f, h)
        scope.launch { animate(0f, 1f, animationSpec = Motion.normal()) { t, _ -> moved = Window(from.from + (to.from - from.from) * t, from.to + (to.to - from.to) * t) } }
    }

    val at = day?.coerceIn(h.first!!, h.last!!) ?: window.lastDay
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Muted("7-day average")
            Row {
                Text(unit.show(h.trend(at)!!), Modifier.alignByBaseline(), fontSize = 48.sp, lineHeight = 54.sp, fontWeight = FontWeight.Light)
                Text(unit.label, Modifier.alignByBaseline().padding(start = 6.dp), color = Colors.Mute, fontSize = 18.sp)
            }
            Muted("${dayName(at, h.today)}, ${h[at]?.let { "weighed ${unit.show(it)}" } ?: "no weigh-in"}")
            h.kcalOn(at)?.let { kcal ->
                Row(verticalAlignment = Alignment.CenterVertically) { Swatch(Color(shade(kcal, h))); Muted("${kcalText(kcal)} kcal a day") }
            }
            val monday = mondayOf(at)
            Muted(h.change(monday)?.let { "${unit.signed(it)} ${unit.label} ${if (monday == mondayOf(h.today)) "so far this week" else "that week"}" } ?: "First week")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(Glyphs.MINUS, "Zoom out", size = 46.dp, enabled = window.size < widest.size - .01f) { step(1.6f) }
            RoundButton(Glyphs.PLUS, "Zoom in", size = 46.dp, enabled = window.size > Window.CLOSEST + .01f) { step(.625f) }
        }
    }

    var group by remember { mutableIntStateOf(1) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val chart = with(density) { ProgressChart(h, unit, window, maxWidth.toPx(), 314.dp.toPx(), 1.dp.toPx(), 1.sp.toPx(), day) }
        SideEffect { group = chart.group }
        val latest by rememberUpdatedState(chart)
        val data by rememberUpdatedState(h)
        // Several movements can arrive before the next redraw, so each builds on the one before it and not on what is drawn.
        fun now() = (moved ?: Window.usual(data)).within(data)
        Canvas(
            Modifier.fillMaxWidth().height(314.dp).pointerInput(kotlin.Unit) {
                graphGestures(
                    onTap = { day = latest.dayAt(it) },
                    onMove = { pixels -> day = null; moved = now().let { it.move(-latest.shareOf(pixels) * it.size) }.within(data) },
                    onZoom = { factor, x -> vm.knowsZoom(); day = null; moved = now().zoom(factor, latest.share(x), data) },
                )
            }.semantics { contentDescription = "Graph of your weight from ${short(window.firstDay, h.today)} to ${short(window.lastDay, h.today)}. The numbers are listed below it." },
        ) { drawIntoCanvas { chart.draw(it.nativeCanvas) } }
    }
    Key(h, group)
    if (!settings.knowsZoom) Muted("Pinch to zoom, drag to move, tap to read a day.", Modifier.padding(top = 10.dp))
    Stats(h, window)
}

/** Up and down still scrolls the page; sideways and two fingers belong to the graph. */
private suspend fun PointerInputScope.graphGestures(onTap: (Float) -> kotlin.Unit, onMove: (Float) -> kotlin.Unit, onZoom: (Float, Float) -> kotlin.Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var mine = false
    while (true) {
        val event = awaitPointerEvent()
        val fingers = event.changes.filter { it.pressed }
        if (fingers.isEmpty()) {
            if (!mine && event.changes.none { it.isConsumed }) onTap(down.position.x)
            break
        }
        if (fingers.size > 1) {
            mine = true
            val (a, b) = fingers
            val now = abs(a.position.x - b.position.x)
            val before = abs(a.previousPosition.x - b.previousPosition.x)
            // Fingers right above each other say nothing about sideways zooming.
            val least = 24.dp.toPx()
            val middle = event.calculateCentroid(useCurrent = true)
            if (before > least && now > least && now != before) onZoom(before / now, middle.x)
        } else {
            val way = fingers[0].position - down.position
            if (!mine) {
                if (event.changes.any { it.isConsumed } || (abs(way.y) > viewConfiguration.touchSlop && abs(way.y) > abs(way.x))) break
                if (abs(way.x) > viewConfiguration.touchSlop) mine = true
            }
            if (mine) onMove(fingers[0].positionChange().x)
        }
        if (mine) event.changes.forEach { it.consume() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Key(h: History, group: Int) = FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    val several = h.periods.map { it.kcal }.distinct().size > 1
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(30.dp, 3.dp).clip(CircleShape).background(if (several) Brush.horizontalGradient(SHADES.map(::Color)) else Brush.horizontalGradient(listOf(Colors.Champagne, Colors.Champagne))))
        Muted(if (several) "Average, darker is more kcal" else "7-day average")
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF857A71)))
        Muted("Weigh-in")
    }
    Muted("Numbers show the change every ${if (group == 1) "week" else "$group weeks"}")
}

@Composable
private fun Stats(h: History, window: Window) {
    val unit = h.profile.unit
    val s = h.span(window.firstDay, window.lastDay) ?: return Muted("No weigh-ins in these days.", Modifier.padding(top = 30.dp))
    val length = s.to - s.from + 1
    Row(Modifier.padding(top = 30.dp, bottom = 4.dp)) {
        Text("${short(s.from, h.today)} to ${short(s.to, h.today)}", Modifier.alignByBaseline(), fontSize = 18.sp)
        Muted(if (length < 60) "$length ${if (length == 1) "day" else "days"}" else "${(length / 30.4).roundToInt()} months", Modifier.alignByBaseline().padding(start = 10.dp))
    }
    fun pace(perWeek: Double?) = perWeek?.let { "${unit.signed(it, 2)} ${unit.label} a week" }
    Fact("Change", "${unit.signed(s.change)} ${unit.label}", "Between averages")
    Fact("Pace", pace(s.perWeek) ?: "Too few weigh-ins")
    s.kcal?.let { Fact("Calories", "${kcalText(it)} a day", if (s.periods.size > 1) "Average" else null) }
    Fact("Lowest", "${unit.show(h[s.lowest]!!)} ${unit.label}", short(s.lowest, h.today))
    Fact("Highest", "${unit.show(h[s.highest]!!)} ${unit.label}", short(s.highest, h.today))
    Fact("Days weighed", "${s.weighed} of $length")
    h.bmi(h.trend(s.to)!!)?.let { Fact("BMI", "%.1f".format(java.util.Locale.ROOT, it), "From your average and height") }
    if (s.periods.isNotEmpty()) {
        Section("What each amount did")
        for (p in s.periods.reversed()) {
            Fact("${kcalText(p.kcal)} kcal a day", pace(h.rate(p.from, p.to)?.times(7)) ?: "Too few days", "${short(p.from, h.today)} to ${short(p.to, h.today)}", Color(shade(p.kcal, h)))
        }
    }
}

/** The last eight weeks as bars, which hang down when weight was lost. */
@Composable
private fun Weeks(h: History) {
    val unit = h.profile.unit
    val weeks = remember(h) { (7 downTo 0).map { back -> (mondayOf(h.last!!) - back * 7).let { it to h.change(it) } } }
    if (weeks.count { it.second != null } < 2) return
    var chosen by remember { mutableIntStateOf(7) }
    val toGoal = sign(h.profile.goalKg?.let { it - h.trend(h.last!!)!! } ?: -1.0).let { if (it == 0.0) -1.0 else it }
    val up = weeks.maxOf { maxOf(it.second ?: 0.0, 0.0) }
    val down = weeks.maxOf { maxOf(-(it.second ?: 0.0), 0.0) }
    val most = maxOf(up + down, .3)

    Section("Last 8 weeks")
    val (monday, change) = weeks[chosen]
    Row {
        Text("${short(monday, h.today)} to ${short(minOf(monday + 6, h.last!!), h.today)}: ")
        Text(change?.let { "${unit.signed(it)} ${unit.label}" } ?: "not enough weigh-ins", fontWeight = FontWeight.Medium)
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        weeks.forEachIndexed { i, (m, c) ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (i == chosen) Color(0x24CDAC8C) else Color.Transparent)
                    .selectable(i == chosen, role = Role.Tab) { chosen = i }
                    .semantics { contentDescription = "Week of ${shortOnly(m)}, ${c?.let { "${unit.signed(it)} ${unit.label}" } ?: "no data"}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                    val room = size.height - 16.dp.toPx()
                    val zero = 8.dp.toPx() + (up / most * room).toFloat()
                    drawLine(Color(0xFF8D8279), Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx())
                    if (c != null) {
                        val tall = maxOf((abs(c) / most * room).toFloat(), 2.dp.toPx())
                        val wide = 22.dp.toPx()
                        val left = (size.width - wide) / 2
                        val color = if (sign(c) == toGoal) Colors.Champagne else Color(0xFF6B615A)
                        val top = if (c > 0) zero - tall else zero
                        val round = minOf(4.dp.toPx(), tall)
                        drawRoundRect(color, Offset(left, top), Size(wide, tall), CornerRadius(round))
                        // Only the end away from the line is round.
                        drawRect(color, Offset(left, if (c > 0) zero - round else zero), Size(wide, round))
                    }
                }
                val shown = i == chosen || (i % 2 == 1 && abs(i - chosen) != 1)
                Text(if (shown) shortOnly(m) else "", Modifier.padding(bottom = 6.dp), color = if (i == chosen) Colors.Ink else Colors.Mute, fontSize = 12.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
            }
        }
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        for ((color, name) in if (h.profile.goalKg == null) listOf(Colors.Champagne to "Lost", Color(0xFF6B615A) to "Gained") else listOf(Colors.Champagne to "Toward your goal", Color(0xFF6B615A) to "Away from it")) {
            Row(verticalAlignment = Alignment.CenterVertically) { Swatch(color); Muted(name) }
        }
    }
}

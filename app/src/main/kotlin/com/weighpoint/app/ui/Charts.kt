package com.weighpoint.app.ui

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import com.weighpoint.core.History
import com.weighpoint.core.model.Unit
import com.weighpoint.core.mondayOf
import com.weighpoint.core.weekOf
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

// Everything here draws on a plain Android canvas, because a widget can only show pictures and should look like the app.

private val DAY_DOT = 0xFF857A71.toInt()
private val GRID = 0xFF2A2725.toInt()
private val WEEK = 0xFF453F3A.toInt()
private val CROSS = 0xFF8D8279.toInt()

/** From the fewest calories to the most. */
val SHADES = listOf(0xFFF8E7CF, 0xFFD9AE78, 0xFFB87632, 0xFF8A4A17).map { it.toInt() }

/** Deepens as the calories rise, between the fewest and the most the user ever ate. */
fun shade(kcal: Int?, history: History): Int {
    val all = history.periods.map { it.kcal }
    val lo = all.minOrNull()
    val hi = all.maxOrNull()
    if (kcal == null || lo == null || hi == null || lo == hi) return Colors.Champagne.toArgb()
    val at = ((kcal - lo).toFloat() / (hi - lo)).coerceIn(0f, 1f) * 3
    val i = minOf(2, at.toInt())
    return androidx.core.graphics.ColorUtils.blendARGB(SHADES[i], SHADES[i + 1], at - i)
}

private fun onShade(color: Int) = if (androidx.core.graphics.ColorUtils.calculateLuminance(color) > .16) Colors.OnChampagne.toArgb() else Colors.Ink.toArgb()

/** Round numbers around [lo] to [hi], in the unit that is shown. */
class Scale(lo: Double, hi: Double, private val unit: Unit, private val top: Float, private val bottom: Float) {
    private val step = listOf(.5, 1.0, 2.0, 5.0, 10.0).firstOrNull { (unit.of(hi) - unit.of(lo)) / it <= 5 } ?: 20.0
    private val from = floor(unit.of(lo) / step + 1e-9) * step
    private val to = maxOf(ceil(unit.of(hi) / step - 1e-9) * step, from + step)
    val decimals = if (step < 1) 1 else 0
    val lines = generateSequence(from) { it + step }.takeWhile { it <= to + 1e-6 }.toList()
    fun lineY(shown: Double) = (top + (to - shown) / (to - from) * (bottom - top)).toFloat()
    fun y(kg: Double) = lineY(unit.of(kg))
}

/** Pens and text for one canvas. [dp] and [sp] are pixels. */
class Brushes(private val canvas: Canvas, private val dp: Float, private val sp: Float) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float = 1f, dash: Pair<Float, Float>? = null) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        trace(path, color, width, dash)
    }

    fun trace(path: Path, color: Int, width: Float, dash: Pair<Float, Float>? = null) {
        stroke.color = color
        stroke.strokeWidth = width * dp
        stroke.pathEffect = dash?.let { DashPathEffect(floatArrayOf(it.first * dp, it.second * dp), 0f) }
        canvas.drawPath(path, stroke)
    }

    fun dot(x: Float, y: Float, radius: Float, color: Int) { fill.color = color; canvas.drawCircle(x, y, radius * dp, fill) }

    /** A dot that stands clear of the line it sits on. */
    fun end(x: Float, y: Float, radius: Float, color: Int) { dot(x, y, radius + 2, Colors.Black.toArgb()); dot(x, y, radius, color) }

    fun bar(left: Float, top: Float, right: Float, bottom: Float, round: Float, color: Int) {
        fill.color = color
        val r = minOf(round * dp, (right - left) / 2)
        canvas.drawRoundRect(RectF(left, top, right, bottom), r, r, fill)
    }

    fun width(value: String, size: Float = 12f, bold: Boolean = false): Float { text.textSize = size * sp; text.typeface = if (bold) medium else Typeface.DEFAULT; return text.measureText(value) }

    fun text(value: String, x: Float, y: Float, align: Paint.Align = Paint.Align.LEFT, color: Int = Colors.Mute.toArgb(), size: Float = 12f, bold: Boolean = false, halo: Boolean = false) {
        text.textSize = size * sp
        text.typeface = if (bold) medium else Typeface.DEFAULT
        text.textAlign = align
        if (halo) {
            text.style = Paint.Style.STROKE; text.strokeWidth = 5 * dp; text.strokeJoin = Paint.Join.ROUND; text.color = Colors.Black.toArgb()
            canvas.drawText(value, x, y, text)
        }
        text.style = Paint.Style.FILL
        text.color = color
        canvas.drawText(value, x, y, text)
    }
}

/** The days shown, which can start and end in between two of them while the user moves the graph. */
data class Window(val from: Float, val to: Float) {
    val size get() = to - from
    val firstDay get() = ceil(from - 1e-3f).toInt()
    val lastDay get() = floor(to + 1e-3f).toInt()

    companion object {
        const val CLOSEST = 14f
        private const val USUAL = 45f

        private fun widest(h: History) = h.last!!.let { minOf(h.first!!.toFloat(), it - CLOSEST) to it.toFloat() }
        fun usual(h: History) = h.last!!.let { Window(it - USUAL, it.toFloat()) }.within(h)
        fun all(h: History) = widest(h).let { Window(it.first, it.second) }
    }

    /** The closest window that has something to show. */
    fun within(h: History): Window {
        val (lo, hi) = widest(h)
        val size = size.coerceIn(CLOSEST, hi - lo)
        val end = to.coerceIn(lo + size, hi)
        return Window(end - size, end)
    }

    fun move(days: Float) = Window(from + days, to + days)

    /** [factor] above 1 shows more days. The day at [at], from 0 to 1 across the graph, stays where it is. */
    fun zoom(factor: Float, at: Float, h: History): Window {
        val (lo, hi) = widest(h)
        val new = (size * factor).coerceIn(CLOSEST, hi - lo)
        val fixed = from + size * at
        return Window(fixed - new * at, fixed + new * (1 - at)).within(h)
    }
}

/** Every weigh-in, the 7-day average coloured by calories, and how much each week changed. */
class ProgressChart(
    private val h: History, private val unit: Unit, private val window: Window, private val width: Float, private val height: Float,
    private val dp: Float, private val sp: Float, private val day: Int? = null,
    /** The app also has a scale, the goal and room for a selected day. */
    private val full: Boolean = true,
    /** The calories with their numbers, and the dates. */
    private val rows: Boolean = true,
) {
    private val left = 6 * dp
    private val right = width - (if (full) 38 * dp else 0f) - 8 * dp
    private val hasStrip = rows && h.periods.isNotEmpty()
    private val bottomRows = (if (hasStrip) 26 * dp else 0f) + 8 * sp + 12 * sp + (if (rows) 22 * sp else 0f)
    private val plot = height - bottomRows

    /** How many weeks one number under the graph stands for, so that it always fits. */
    val group = listOf(1, 2, 4, 8, 12, 26, 52).firstOrNull { it * 7 / window.size * (right - left) >= 43 * maxOf(sp, dp) } ?: 52

    fun x(day: Float) = left + (day - window.from) / window.size * (right - left)
    fun share(x: Float) = ((x - left) / (right - left)).coerceIn(0f, 1f)
    fun dayAt(x: Float) = Math.round(window.from + share(x) * window.size).coerceIn(maxOf(window.firstDay, h.first!!), window.lastDay)
    fun shareOf(pixels: Float) = pixels / (right - left)

    /** A day covers the half before it and the half after it. */
    private fun edge(day: Int) = x(day - .5f).coerceIn(left, right)

    fun draw(canvas: Canvas) {
        val b = Brushes(canvas, dp, sp)
        val a = window.firstDay
        val z = window.lastDay
        val days = h.daysIn(a, z)
        val averages = (maxOf(a, h.first!!)..z).mapNotNull { d -> h.average(d)?.let { d to it } }
        val values = days.map { h[it]!! } + averages.map { it.second }
        if (values.isEmpty()) return
        val goal = h.profile.goalKg?.takeIf {
            // A goal far away would squeeze everything else flat.
            full && window.size >= 44 && abs(it - values.last()) <= maxOf(8.0, 2 * (values.max() - values.min()))
        }
        val y: (Double) -> Float
        if (full) {
            val scale = Scale(minOf(values.min(), goal ?: values.min()), maxOf(values.max(), goal ?: values.max()), unit, 8 * dp, plot - 8 * dp)
            y = scale::y
            day?.let { b.bar(edge(mondayOf(it)), 4 * dp, edge(mondayOf(it) + 7), height - (if (rows) 20 * sp else 0f), 4f, 0x2BCDAC8C) }
            for (v in scale.lines) {
                b.line(0f, scale.lineY(v), right + 8 * dp, scale.lineY(v), GRID)
                b.text("%.${scale.decimals}f".format(java.util.Locale.ROOT, v), width, scale.lineY(v) + 4 * sp, Paint.Align.RIGHT)
            }
        } else {
            val range = maxOf(values.max() - values.min(), .5)
            val lo = (values.max() + values.min() - range) / 2
            y = { (plot - 7 * dp - (it - lo) / range * (plot - 14 * dp)).toFloat() }
        }

        val weeks = generateSequence(mondayOf(a)) { it + 7 }.takeWhile { it <= z }.filter { x(it - .5f) in left + 1..right - 1 }.toList()
        for (m in weeks) {
            val main = weekOf(m) % group == 0
            if (main || group <= 4) b.line(x(m - .5f), 8 * dp, x(m - .5f), if (main) height - (if (rows) 18 * sp else 0f) else plot - 8 * dp, if (main) WEEK else GRID)
        }
        if (goal != null) {
            b.line(0f, y(goal), right + 8 * dp, y(goal), Colors.Mute.toArgb(), 1.5f, 6f to 4f)
            b.text("Goal ${unit.show(goal)}", 2 * dp, y(goal) - 7 * dp, halo = true)
        }
        val radius = minOf(3f, 1.6f + 20 / window.size)
        for (d in days) b.dot(x(d.toFloat()), y(h[d]!!), radius, DAY_DOT)

        // Each amount of calories starts where the one before it ended, so the line has no gaps.
        val parts = h.periods.ifEmpty { null }?.map { Triple(it.from - 1, it.to, shade(it.kcal, h)) } ?: listOf(Triple(a, z, shade(null, h)))
        for ((from, to, color) in parts) {
            val path = Path()
            averages.filter { it.first in from..to }.forEachIndexed { i, (d, v) -> if (i == 0) path.moveTo(x(d.toFloat()), y(v)) else path.lineTo(x(d.toFloat()), y(v)) }
            b.trace(path, color, if (full) 3f else 2.5f)
        }
        if (day != null) b.line(x(day.toFloat()), 4 * dp, x(day.toFloat()), plot + (if (hasStrip) 26 * dp else 0f), CROSS)
        val at = day ?: z
        h.trend(at)?.let { b.end(x(at.toFloat()), y(it), if (full) 6f else 5.5f, shade(h.kcalOn(at), h)) }

        var top = plot
        if (hasStrip) {
            for (p in h.periods) {
                val l = edge(maxOf(p.from, a)) + dp
                val r = edge(minOf(p.to, z) + 1) - dp
                if (p.to < a || p.from > z || r - l < 1) continue
                val color = shade(p.kcal, h)
                b.bar(l, top + 4 * dp, r, top + 25 * dp, 4f, color)
                val label = kcalText(p.kcal).let { n -> if (!full && b.width("$n kcal", bold = true) + 14 * dp < r - l) "$n kcal" else n }
                if (b.width(label, bold = true) + 12 * dp < r - l) b.text(label, l + 7 * dp, top + 14.5f * dp + 4.3f * sp, color = onShade(color), bold = true)
            }
            if (full) b.text("kcal", width, top + 14.5f * dp + 4.3f * sp, Paint.Align.RIGHT)
            top += 26 * dp
        }
        val changes = top + 16 * sp
        for (m in generateSequence(mondayOf(a) - 7 * Math.floorMod(weekOf(a), group)) { it + 7 * group }.takeWhile { it <= z }) {
            val l = edge(m)
            val r = edge(m + 7 * group)
            val text = h.change(m, group)?.let { unit.signed(it) } ?: continue
            if (r - l >= b.width(text, 13f) + 3 * dp) b.text(text, (l + r) / 2, changes, Paint.Align.CENTER, Colors.Ink.toArgb(), 13f)
        }
        if (full) b.text(unit.label, width, changes, Paint.Align.RIGHT)
        if (rows) for (m in weeks.filter { weekOf(it) % group == 0 }) {
            val label = shortOnly(m)
            val half = b.width(label) / 2
            val at0 = x(m - .5f)
            if (at0 - half >= 0 && at0 + half <= width - (if (full) 30 * dp else 0f)) b.text(label, at0, height - 4 * sp, Paint.Align.CENTER)
        }
    }
}

/** The average so far, and where the calories lead. */
class ForecastChart(private val h: History, private val unit: Unit, private val width: Float, private val height: Float, private val dp: Float, private val sp: Float) {
    fun draw(canvas: Canvas) {
        val b = Brushes(canvas, dp, sp)
        val f = h.forecast ?: return
        val z = h.last!!
        val a = maxOf(h.first!!, z - 56)
        val rate = f.rate ?: 0.0
        val ahead = (f.days ?: 120).coerceAtLeast(14)
        val end = if (f.days != null && f.days!! > 0) h.profile.goalKg!! else f.now + rate * ahead
        val past = (a..z).mapNotNull { d -> h.average(d)?.let { d to it } }
        val goal = h.profile.goalKg
        val all = past.map { it.second } + end + listOfNotNull(goal)
        val bottom = height - 22 * sp
        val right = width - 46 * dp
        val scale = Scale(all.min(), all.max(), unit, 8 * dp, bottom - 8 * dp)
        fun x(d: Int) = 6 * dp + (d - a).toFloat() / (z + ahead - a) * (right - 6 * dp)
        for (v in scale.lines) {
            b.line(0f, scale.lineY(v), right + 8 * dp, scale.lineY(v), GRID)
            b.text("%.${scale.decimals}f".format(java.util.Locale.ROOT, v), width, scale.lineY(v) + 4 * sp, Paint.Align.RIGHT)
        }
        if (goal != null) {
            b.line(0f, scale.y(goal), right + 8 * dp, scale.y(goal), Colors.Mute.toArgb(), 1.5f, 6f to 4f)
            b.text("Goal ${unit.show(goal)}", 2 * dp, scale.y(goal) + (if (goal > f.now) 16 * sp else -7 * dp), halo = true)
        }
        val gold = Colors.Champagne.toArgb()
        val path = Path()
        past.forEachIndexed { i, (d, v) -> if (i == 0) path.moveTo(x(d), scale.y(v)) else path.lineTo(x(d), scale.y(v)) }
        b.trace(path, gold, 3f)
        b.line(x(z), scale.y(f.now), x(z + ahead), scale.y(end), gold, 3f, .1f to 7f)
        b.end(x(z), scale.y(f.now), 5.5f, gold)
        val last = short(z + ahead, h.today)
        val now = if (z == h.today) "Today" else shortOnly(z)
        val lastLeft = x(z + ahead) - b.width(last)
        if (x(z) + b.width(now) / 2 + 8 * dp < lastLeft) b.text(now, maxOf(x(z), b.width(now) / 2), height - 4 * sp, Paint.Align.CENTER)
        b.text(last, x(z + ahead), height - 4 * sp, Paint.Align.RIGHT)
    }
}

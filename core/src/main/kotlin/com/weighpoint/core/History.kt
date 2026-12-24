package com.weighpoint.core

import com.weighpoint.core.model.Calories
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.WeighIn
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil

/** Rough energy in one kilogram of body weight. */
const val KCAL_PER_KG = 7700.0

/** Weeks run from Monday to Sunday. Days are counted as in [LocalDate.toEpochDay], and day 0 was a Thursday. */
fun weekOf(day: Int): Int = Math.floorDiv(day + 3, 7)
fun mondayOf(day: Int): Int = weekOf(day) * 7 - 3

/** The days [from] to [to], both included, on which the user ate [kcal] a day. */
data class Period(val from: Int, val to: Int, val kcal: Int)

/** Where the current calories lead. */
data class Forecast(
    val now: Double,
    /** Kilograms a day; null when there are too few weigh-ins to tell. */
    val rate: Double?,
    /** Still to go to the goal: negative when losing. Null without a goal. */
    val left: Double?,
    /** Days until the goal: 0 when there, null when it is not reached within two years. */
    val days: Int?,
)

data class Span(
    val from: Int, val to: Int, val change: Double, val perWeek: Double?, val kcal: Int?, val lowest: Int, val highest: Int, val weighed: Int,
    val periods: List<Period>,
)

/** Everything worked out from the weigh-ins. Holds no clock: [today] is given. */
class History(weighIns: List<WeighIn>, calories: List<Calories>, val profile: Profile, val today: Int) {
    private val kg = weighIns.filter { !it.deleted }.associate { it.date.toEpochDay().toInt() to it.kg }.filterKeys { it <= today }.toSortedMap()
    val days: List<Int> = kg.keys.toList()
    val first: Int? = days.firstOrNull()
    val last: Int? = days.lastOrNull()
    val isEmpty get() = days.isEmpty()

    /** The first amount is taken to hold for the time before it as well. */
    val periods: List<Period> = calories.filter { !it.deleted }.map { it.date.toEpochDay().toInt() to it.kcal }.filter { it.first <= today }.sortedBy { it.first }
        .let { c -> c.mapIndexed { i, (day, kcal) -> Period(if (i == 0) minOf(day, first ?: day) else day, (c.getOrNull(i + 1)?.first ?: (today + 1)) - 1, kcal) } }

    val kcal: Int? get() = periods.lastOrNull()?.kcal
    fun kcalOn(day: Int): Int? = periods.lastOrNull { day >= it.from }?.kcal ?: periods.firstOrNull()?.kcal

    operator fun get(day: Int): Double? = kg[day]
    fun lastBefore(day: Int): Int? = days.binarySearch(day).let { days.getOrNull((if (it >= 0) it else -it - 1) - 1) }
    fun lastUpTo(day: Int): Int? = lastBefore(day + 1)
    fun daysIn(from: Int, to: Int): List<Int> = if (from > to) emptyList() else kg.subMap(from, to + 1).keys.toList()

    private val averages = HashMap<Int, Double?>()

    /** The average of the seven days up to [day]; null when none of them has a weigh-in. */
    fun average(day: Int): Double? = averages.getOrPut(day) { kg.subMap(day - 6, day + 1).values.takeIf { it.isNotEmpty() }?.average() }

    /** As [average], but going back to the last weigh-in after a longer gap. */
    fun trend(day: Int): Double? = average(day) ?: lastUpTo(day)?.let(::average)

    /** Kilograms a day: a straight line fitted through every weigh-in. Null with too few to say anything. */
    fun rate(from: Int, to: Int): Double? {
        val d = daysIn(from, to)
        if (d.size < 7) return null
        val mx = d.average()
        val my = d.map { kg.getValue(it) }.average()
        return d.sumOf { (it - mx) * (kg.getValue(it) - my) } / d.sumOf { (it - mx) * (it - mx) }
    }

    private val recent = today - 27 to today

    /** What the body uses in a day: what was eaten, plus what the scale says was taken from the body. */
    val burn: Double? by lazy {
        val eaten = (recent.first..recent.second).filter { first != null && it >= first }.mapNotNull(::kcalOn)
        val rate = rate(recent.first, recent.second)
        // A few days of weigh-ins mostly show water coming and going.
        if (rate == null || eaten.size < 14) null else (eaten.average() - rate * KCAL_PER_KG).takeIf { it in 800.0..8000.0 }
    }

    val forecast: Forecast? by lazy {
        val now = last?.let(::average) ?: return@lazy null
        val burn = burn
        val eats = kcal
        val rate = if (burn != null && eats != null) (eats - burn) / KCAL_PER_KG else if (eats == null) rate(recent.first, recent.second).takeIf { today - first!! >= 13 } else null
        val left = profile.goalKg?.let { it - now }
        val days = when {
            left == null -> null
            abs(left) < .15 -> 0
            rate == null || rate == 0.0 -> null
            else -> ceil(left / rate).takeIf { it > 0 && it < 730 }?.toInt()
        }
        Forecast(now, rate, left, days)
    }

    /** How the average moved over [weeks] weeks from [monday] on. Null in the first week, which has nothing before it. */
    fun change(monday: Int, weeks: Int = 1): Double? {
        val last = last ?: return null
        val from = average(monday - 1) ?: return null
        return average(minOf(monday + 7 * weeks - 1, last))?.takeIf { monday <= last }?.minus(from)
    }

    /** How far the average moved in the last [days] days; null when it does not go back that far. */
    fun changeOver(days: Int): Double? {
        val last = last ?: return null
        if (last - days < first!!) return null
        return average(last)!! - (trend(last - days) ?: return null)
    }

    fun span(from: Int, to: Int): Span? {
        val a = maxOf(from, first ?: return null)
        val d = daysIn(a, to).ifEmpty { return null }
        val parts = periods.map { it.copy(from = maxOf(a, it.from), to = minOf(to, it.to)) }.filter { it.to >= it.from }
        return Span(
            a, to, trend(to)!! - trend(minOf(to, a + 6))!!, rate(a, to)?.times(7),
            parts.takeIf { it.isNotEmpty() }?.let { p -> (p.sumOf { it.kcal.toDouble() * (it.to - it.from + 1) } / p.sumOf { it.to - it.from + 1 }).let { Math.round(it).toInt() } },
            d.minBy { kg.getValue(it) }, d.maxBy { kg.getValue(it) }, d.size, parts,
        )
    }

    fun bmi(weight: Double): Double? = profile.heightCm?.let { weight / (it / 100.0 * (it / 100.0)) }

    /** How much of the way from the first weight to the goal is behind, from 0 to 1. */
    val progress: Double? by lazy {
        val start = first?.let(kg::getValue) ?: return@lazy null
        val goal = profile.goalKg ?: return@lazy null
        if (abs(start - goal) < .05) 1.0 else ((start - trend(last!!)!!) / (start - goal)).coerceIn(0.0, 1.0)
    }
}

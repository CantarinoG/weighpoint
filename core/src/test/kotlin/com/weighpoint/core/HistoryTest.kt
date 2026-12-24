package com.weighpoint.core

import com.weighpoint.core.model.*
import com.weighpoint.core.model.Unit
import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.*

private val today = LocalDate.parse("2026-12-24").toEpochDay().toInt()
private fun day(d: Int) = LocalDate.ofEpochDay(d.toLong()).toString()
private fun weigh(d: Int, kg: Double) = WeighIn(day(d), kg, updatedAt = 1)
private fun eat(d: Int, kcal: Int) = Calories(day(d), kcal, updatedAt = 1)
private fun near(expected: Double, actual: Double?, by: Double = 1e-6) = assertTrue(actual != null && abs(expected - actual) < by, "expected $expected, got $actual")

class HistoryTest {
    /** Loses 0.03 kg a day, down to 82 today. */
    private val steady = (0..60).map { weigh(today - it, 82 + it * .03) }
    private fun history(w: List<WeighIn> = steady, c: List<Calories> = listOf(eat(today - 60, 2000)), goal: Double? = 78.0) = History(w, c, Profile(goal, 178), today)

    @Test fun `weeks start on Monday`() {
        val monday = LocalDate.parse("2026-12-21").toEpochDay().toInt()
        assertEquals(monday, mondayOf(today)); assertEquals(monday, mondayOf(monday)); assertEquals(monday, mondayOf(monday + 6)); assertEquals(monday - 7, mondayOf(monday - 1))
    }

    @Test fun `averages use the weigh-ins there are`() {
        val h = history(listOf(weigh(today - 8, 90.0), weigh(today - 6, 82.0), weigh(today, 80.0)))
        near(81.0, h.average(today)); near(90.0, h.average(today - 7)); assertNull(h.average(today - 9))
        assertEquals(today - 6, h.lastBefore(today)); assertEquals(today, h.lastUpTo(today)); assertNull(h.lastBefore(today - 8))
    }

    @Test fun `trend reaches back over a long gap`() {
        val h = history(listOf(weigh(today - 30, 90.0)))
        assertNull(h.average(today)); near(90.0, h.trend(today))
    }

    @Test fun `works out what the body burns and when the goal comes`() {
        val h = history()
        near(2000 + .03 * 7700, h.burn, 1e-3)
        near(-.03, h.forecast!!.rate)
        // The average trails three days behind: 82.09, so 4.09 kg to go.
        assertEquals(137, h.forecast!!.days)
    }

    @Test fun `eating more moves the goal out of reach`() {
        val h = history(c = listOf(eat(today - 60, 2000), eat(today, 2600)))
        assertTrue(h.forecast!!.rate!! > 0); assertNull(h.forecast!!.days)
        assertEquals(2600, h.kcal); assertEquals(2000, h.kcalOn(today - 1))
    }

    @Test fun `says nothing about burning after only a few days`() {
        val h = history(steady.take(8))
        assertNull(h.burn); assertNull(h.forecast!!.rate); assertNull(h.forecast!!.days)
        assertNull(history(steady.take(3)).rate(today - 60, today))
    }

    @Test fun `without calories the pace so far is used`() {
        val h = history(c = emptyList())
        assertNull(h.burn); near(-.03, h.forecast!!.rate); assertEquals(137, h.forecast!!.days)
    }

    @Test fun `goals already reached, missing and upwards`() {
        assertEquals(0, history(goal = 82.0).forecast!!.days)
        assertNull(history(goal = null).forecast!!.left); assertNull(history(goal = null).progress)
        val gaining = History((0..60).map { weigh(today - it, 60 - it * .02) }, listOf(eat(today - 60, 3000)), Profile(65.0), today)
        assertTrue(gaining.forecast!!.days!! > 0); near((60 - .06 - 58.8) / 6.2, gaining.progress)
    }

    @Test fun `the first amount also covers the time before it`() {
        val h = history(c = listOf(eat(today - 10, 2100), eat(today - 5, 1900)))
        assertEquals(listOf(Period(today - 60, today - 6, 2100), Period(today - 5, today, 1900)), h.periods)
        assertEquals(2100, h.kcalOn(today - 40))
    }

    @Test fun `weekly changes compare averages`() {
        val h = history()
        near(-.21, h.change(mondayOf(today) - 7)); near(-.42, h.change(mondayOf(today) - 14, 2))
        near(-.03 * (today - mondayOf(today) + 1), h.change(mondayOf(today)))
        assertNull(h.change(mondayOf(today - 60))); assertNull(h.change(mondayOf(today) + 7))
        near(-.9, h.changeOver(30)); assertNull(h.changeOver(90))
    }

    @Test fun `sums up a span`() {
        val s = history(c = listOf(eat(today - 60, 2200), eat(today - 9, 2000))).span(today - 19, today)!!
        assertEquals(2100, s.kcal); assertEquals(20, s.weighed); near(-.21, s.perWeek); assertEquals(today, s.lowest); assertEquals(today - 19, s.highest)
        assertEquals(2, s.periods.size); near(-.39, s.change)
        assertNull(history(emptyList()).span(today - 9, today))
        assertEquals(today - 60, history().span(today - 500, today)!!.from)
    }

    @Test fun `an empty history, one weigh-in and deleted ones do no harm`() {
        val h = history(emptyList(), emptyList())
        assertTrue(h.isEmpty); assertNull(h.forecast); assertNull(h.progress); assertNull(h.change(mondayOf(today))); assertNull(h.kcalOn(today)); assertNull(h.trend(today))
        assertTrue(history(listOf(weigh(today, 80.0).copy(deleted = true))).isEmpty)
        assertEquals(1, history(listOf(weigh(today, 80.0))).span(today - 45, today)!!.weighed)
    }

    @Test fun `pounds read back as they were typed`() {
        for (tenths in 440..8800) assertEquals(tenths, Unit.Lb.tenths(Unit.Lb.kg(tenths)))
        for (tenths in 200..4000) assertEquals(tenths, Unit.Kg.tenths(Unit.Kg.kg(tenths)))
        assertEquals("−0.2", Unit.Kg.signed(-.21)); assertEquals("0.0", Unit.Kg.signed(-.04)); assertEquals("+1.10", Unit.Lb.signed(.5, 2))
    }
}

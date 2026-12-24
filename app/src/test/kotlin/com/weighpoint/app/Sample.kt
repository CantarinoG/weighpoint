package com.weighpoint.app

import com.weighpoint.core.History
import com.weighpoint.core.model.Calories
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.Unit
import com.weighpoint.core.model.WeighIn
import com.weighpoint.app.data.Snapshot
import java.time.LocalDate
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/** The same made-up weights as in the mockup, ending on [today]. */
class Sample(private val today: LocalDate = LocalDate.parse("2026-12-24"), weighed: Double? = null, unit: Unit = Unit.Kg) {
    private val t = 143
    private val ate = listOf(0 to 2300, 35 to 2100, 77 to 1900, 112 to 2200)
    private fun random(i: Int) = (sin(i * 12.9898 + 4.1) * 43758.5453).let { it - floor(it) }
    private fun day(i: Int) = today.minusDays((t - i).toLong()).toString()
    private val weights = buildList {
        var kg = 88.5
        for (i in 0 until t) {
            kg += (ate.last { it.first <= i }.second - 2500) / 7700.0
            if (i < 2 || i == t - 1 || random(i + 500) > .09) {
                val shown = kg + .22 * sin(i * .9) + 1.5 * exp(-((i - 99) / 5.0) * ((i - 99) / 5.0)) + (random(i) - .5) * .8
                add(WeighIn(day(i), Math.round(shown * 10) / 10.0, updatedAt = 1))
            }
        }
        if (weighed != null) add(WeighIn(day(t), weighed, updatedAt = 1))
    }
    val data = Snapshot(weights, ate.map { Calories(day(it.first), it.second, updatedAt = 1) }, Profile(78.0, 178, unit))
    val history: History = data.history(today)
}

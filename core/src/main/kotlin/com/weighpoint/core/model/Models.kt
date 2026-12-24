package com.weighpoint.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** A row that is synced. [updatedAt] decides which copy is kept. */
interface Synced {
    val updatedAt: Long
}

/** The weight on one day. There is at most one for each day. */
@Serializable
data class WeighIn(val day: String, val kg: Double, val deleted: Boolean = false, @SerialName("updated_at") override val updatedAt: Long) : Synced {
    val date: LocalDate get() = LocalDate.parse(day)
}

/** From [day] on, the user eats about [kcal] a day. */
@Serializable
data class Calories(val day: String, val kcal: Int, val deleted: Boolean = false, @SerialName("updated_at") override val updatedAt: Long) : Synced {
    val date: LocalDate get() = LocalDate.parse(day)
}

@Serializable
data class Profile(
    @SerialName("goal_kg") val goalKg: Double? = null,
    @SerialName("height_cm") val heightCm: Int? = null,
    val unit: Unit = Unit.Kg,
    @SerialName("updated_at") override val updatedAt: Long = 0,
) : Synced

/** Weights are stored in kilograms and shown in the unit the user picked, always with one decimal. */
@Serializable
enum class Unit(val label: String, private val perKg: Double) {
    @SerialName("kg") Kg("kg", 1.0),
    @SerialName("lb") Lb("lb", 2.2046226218);

    fun of(kg: Double) = kg * perKg

    /** Shown weights are counted in tenths, so stepping and typing never pile up rounding errors. */
    fun tenths(kg: Double) = (of(kg) * 10).roundToInt()

    /** Precise enough that a weight typed in pounds always reads back the same. */
    fun kg(tenths: Int) = Math.round(tenths / 10.0 / perKg * 1000) / 1000.0

    fun show(kg: Double, decimals: Int = 1): String = "%.${decimals}f".format(java.util.Locale.ROOT, of(kg))

    /** With a plus or a minus, unless it rounds to nothing. */
    fun signed(kg: Double, decimals: Int = 1): String {
        val text = show(abs(kg), decimals)
        return if (text.none { it in '1'..'9' }) text else (if (kg < 0) "−" else "+") + text
    }

    companion object {
        const val MIN_KG = 20.0
        const val MAX_KG = 400.0
    }
}

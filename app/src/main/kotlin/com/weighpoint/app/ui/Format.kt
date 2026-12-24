package com.weighpoint.app.ui

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun pattern(p: String) = DateTimeFormatter.ofPattern(p, Locale.ENGLISH)
private val longDate = pattern("EEEE, MMMM d")
private val weekDay = pattern("EEE, MMM d")
private val monthDay = pattern("MMMM d")
private val shortDay = pattern("MMM d")
private val monthDayYear = pattern("MMMM d, yyyy")
private val shortDayYear = pattern("MMM d, yyyy")
private val monthYear = pattern("MMMM yyyy")
private val month = pattern("MMMM")

fun dateOf(day: Int): LocalDate = LocalDate.ofEpochDay(day.toLong())
fun hm(minutes: Int) = "%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)
fun kcalText(kcal: Int): String = "%,d".format(Locale.ENGLISH, kcal)
fun LocalDate.long(): String = format(longDate)

/** "Dec 24", with the year when it is not the one of [today]. */
fun short(day: Int, today: Int): String = dateOf(day).let { it.format(if (it.year == dateOf(today).year) shortDay else shortDayYear) }
fun shortOnly(day: Int): String = dateOf(day).format(shortDay)

/** "May 13", with the year only when it is needed to understand it. */
fun ahead(day: Int, today: Int): String = dateOf(day).let { it.format(if (it < dateOf(today).plusMonths(11)) monthDay else monthDayYear) }

fun dayName(day: Int, today: Int): String = when (day) {
    today -> "Today"
    today - 1 -> "Yesterday"
    else -> dateOf(day).let { it.format(if (it.year == dateOf(today).year) weekDay else shortDayYear) }
}
fun monthName(day: Int, today: Int): String = dateOf(day).let { it.format(if (it.year == dateOf(today).year) month else monthYear) }

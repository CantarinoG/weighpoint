package com.weighpoint.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.weighpoint.core.History
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
fun PlanScreen(vm: MainViewModel, h: History) = Page {
    val unit = h.profile.unit
    Title("Plan", modifier = Modifier.padding(vertical = 18.dp))
    Stepper("Goal weight", h.profile.goalKg?.let { unit.show(it) }.orEmpty(), true, vm::stepGoal, 5) { text ->
        typedNumber(text)?.let { (it * 10).roundToInt() }?.takeIf { unit.kg(it) in 30.0..250.0 }?.let(vm::setGoal)
    }
    Stepper("Calories I eat a day", h.kcal?.let(::kcalText).orEmpty(), false, vm::stepKcal, 50) { text ->
        text.filter(Char::isDigit).toIntOrNull()?.takeIf { it in MainViewModel.KCAL }?.let(vm::setKcal)
    }
    Section("Where this leads")
    Text(outlook(h), Modifier.padding(bottom = 6.dp), fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Light)
    for (warning in warnings(h)) Text(warning, Modifier.padding(top = 8.dp), color = Colors.Fail, fontSize = 14.sp, lineHeight = 20.sp)
    if (h.forecast?.rate != null) {
        Canvas(Modifier.fillMaxWidth().padding(top = 14.dp).height(194.dp).semantics { contentDescription = "Your average so far, and where it leads" }) {
            drawIntoCanvas { ForecastChart(h, unit, size.width, size.height, 1.dp.toPx(), 1.sp.toPx()).draw(it.nativeCanvas) }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(16.dp, 3.dp).clip(CircleShape).background(Colors.Champagne)); Muted("7-day average")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { Box(Modifier.size(3.dp).clip(CircleShape).background(Colors.Champagne)) }; Muted("Expected", Modifier.padding(start = 4.dp))
            }
        }
    }
    val burn = h.burn
    val kcal = h.kcal
    if (burn != null && kcal != null) {
        fun round(v: Double) = (v / 10).roundToInt() * 10
        Section("What your body uses")
        Fact("You burn about", "${kcalText(round(burn))} kcal a day", "From what you ate and how your weight moved in the last 4 weeks")
        Fact("Difference", "${if (kcal < burn) "−" else "+"}${kcalText(round(abs(kcal - burn)))} kcal a day")
        Fact("Expected pace", "${unit.signed(h.forecast!!.rate!! * 7, 2)} ${unit.label} a week")
    }
    if (h.periods.isNotEmpty()) {
        Section("Calories over time")
        for (p in h.periods.reversed()) {
            Fact(if (p.to < h.today) "${short(p.from, h.today)} to ${short(p.to, h.today)}" else if (p.from == h.today) "From today" else "Since ${short(p.from, h.today)}", "${kcalText(p.kcal)} kcal")
        }
        Muted("These are estimates, and they get better the more often you weigh yourself.", Modifier.padding(top = 14.dp))
    }
}

/** What the plan comes down to, in a sentence. */
fun outlook(h: History): String {
    val unit = h.profile.unit
    val f = h.forecast ?: return "Your plan starts with your first weigh-in."
    val goal = h.profile.goalKg ?: return "Set a goal weight to see when you would reach it."
    val shown = "${unit.show(goal)} ${unit.label}"
    val rate = f.rate
    return when {
        f.days == 0 -> "You are at your goal."
        rate == null && h.kcal == null -> "Add the calories you eat, and weigh in for about two weeks, to see when you would reach $shown."
        rate == null -> "Weigh in for about two weeks to see when you would reach $shown."
        f.days != null -> "You would reach $shown around ${ahead(h.last!! + f.days!!, h.today)}."
        abs(rate * 7) < .03 -> "Your weight would stay about the same."
        sign(rate) == sign(f.left!!) -> "At this pace, $shown is more than two years away."
        else -> "${if (h.kcal == null) "At this pace" else "At this amount"} you would ${if (rate < 0) "lose" else "gain"} weight and not reach $shown."
    }
}

fun warnings(h: History): List<String> = buildList {
    val f = h.forecast
    val kcal = h.kcal
    // One percent of the body weight a week is where a change counts as fast.
    val fast = f?.rate?.let { abs(it * 7) > f.now * .01 && sign(it) == sign(f.left ?: it) } == true
    if (kcal != null && kcal < 1500) add("That is very little food for most adults. Talk to a doctor before trying it.")
    else if (fast) add("That is a fast change. Talk to a doctor before trying it.")
    if (h.profile.goalKg?.let(h::bmi)?.let { it < 18.5 } == true) add("This goal is under the healthy range for your height. Talk to a doctor before aiming for it.")
}

@Composable
private fun Stepper(name: String, value: String, decimal: Boolean, step: (Int) -> Any, by: Int, onType: (String) -> kotlin.Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        RoundButton(Glyphs.MINUS, "$name, less", size = 46.dp) { step(-by) }
        NumberInput(value, name, onType, Modifier.width(92.dp), TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center), decimal, placeholder = "Set")
        RoundButton(Glyphs.PLUS, "$name, more", size = 46.dp) { step(by) }
    }
    Hairline()
}

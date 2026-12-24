package com.weighpoint.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.weighpoint.core.History
import com.weighpoint.core.model.Unit
import kotlin.math.abs

/** Where the ruler starts for a day: at its own weight, or else at the closest one known. */
private fun startFor(h: History, day: Int): Int = h.profile.unit.tenths(h[day] ?: h.lastUpTo(day)?.let { h[it] } ?: h.first?.let { h[it] } ?: 70.0)

@Composable
fun TodayScreen(vm: MainViewModel, h: History, signInNeeded: Boolean) {
    val unit = h.profile.unit
    Page {
        Text(dateOf(h.today).long(), Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 18.dp), textAlign = TextAlign.Center)
        val weight = h[h.today]
        if (weight == null) {
            val start = startFor(h, h.today)
            var tenths by rememberSaveable(start, h.today, unit) { mutableIntStateOf(start) }
            WeightEntry(tenths, unit, "Save today", { tenths = it }) { vm.save(h.today, tenths, unit) }
        } else Weighed(vm, h, weight, unit)
        if (signInNeeded) Spacer(Modifier.height(16.dp))
        if (signInNeeded) SettingRow("Your session ended", "Weigh-ins stay on this phone until you sign in again.", "Sign in", Colors.Champagne) { vm.push(Route.SignIn) }
        if (h.isEmpty) return@Page Muted("Your graph and statistics start with your first weigh-in.", Modifier.fillMaxWidth().padding(top = 34.dp), TextAlign.Center)
        Road(vm, h)
        Section("Last weigh-ins")
        for (day in h.days.takeLast(4).reversed()) EntryRow(h, day) { vm.log(day) }
        if (h.days.size > 4) Btn("All weigh-ins", Modifier.fillMaxWidth().padding(top = 8.dp), Tone.Quiet) { vm.push(Route.Entries) }
    }
}

@Composable
private fun Weighed(vm: MainViewModel, h: History, weight: Double, unit: Unit) {
    val density = LocalDensity.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row {
            val big = with(density) { 84.dp.toSp() }
            Text(unit.show(weight), Modifier.alignByBaseline(), fontSize = big, lineHeight = big, fontWeight = FontWeight.Light, letterSpacing = (-1).sp)
            Text(unit.label, Modifier.alignByBaseline().padding(start = 8.dp), color = Colors.Mute, fontSize = with(density) { 22.dp.toSp() }, fontWeight = FontWeight.Light)
        }
        h.lastBefore(h.today)?.let { before ->
            val change = weight - h[before]!!
            val size = unit.show(abs(change))
            val whenThen = dayName(before, h.today).let { if (before == h.today - 1) "yesterday" else it }
            Text(if (unit.signed(change) == size) "Same as $whenThen" else "$size ${unit.label} ${if (change < 0) "less" else "more"} than $whenThen", Modifier.padding(top = 6.dp))
            Muted("7-day average ${unit.show(h.average(h.today)!!)}")
        }
        Btn("Change", Modifier.padding(top = 6.dp), Tone.Quiet) { vm.log(h.today) }
    }
}

/** The way from the first weight to the goal. */
@Composable
private fun Road(vm: MainViewModel, h: History) {
    val unit = h.profile.unit
    val goal = h.profile.goalKg
    val f = h.forecast ?: return
    if (goal == null) {
        Spacer(Modifier.height(24.dp))
        return SettingRow("Set a goal weight", "See how far it is and when you would get there.", "Plan", Colors.Champagne) { vm.tab(Route.Plan) }
    }
    Column(Modifier.padding(top = 24.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = "Open your plan") { vm.tab(Route.Plan) }.padding(vertical = 6.dp)) {
        val at = h.kcal?.let { " at ${kcalText(it)} kcal a day" }
        Text(if (f.days == 0) "You are at your goal" else "${unit.show(abs(f.left!!))} ${unit.label} to go", fontSize = 18.sp)
        when {
            f.days == 0 -> h.kcal?.let { Muted("${kcalText(it)} kcal a day") }
            f.days != null -> Muted("Around ${ahead(h.last!! + f.days!!, h.today)}${at ?: " at your current pace"}")
            f.rate == null -> Muted(if (h.burn == null) "A date appears after about two weeks of weigh-ins." else "Add your calories in Plan to see when.")
            else -> Muted("Not reached${at ?: " at your current pace"}")
        }
        val done = h.progress!!.toFloat()
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 13.dp).height(14.dp), contentAlignment = Alignment.CenterStart) {
            val way = maxWidth - 14.dp
            Box(Modifier.padding(horizontal = 7.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFF2A2725)))
            Box(Modifier.padding(start = 7.dp).width(way * done).height(3.dp).background(Colors.Champagne))
            Box(Modifier.offset(x = way * done).size(14.dp).clip(CircleShape).background(Colors.Champagne))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Muted("Started at ${unit.show(h[h.first!!]!!)}")
            Muted("Goal ${unit.show(goal)}")
        }
    }
}

@Composable
fun EntryRow(h: History, day: Int, onClick: () -> kotlin.Unit) {
    val unit = h.profile.unit
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = "Change", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(dayName(day, h.today), Modifier.weight(1f))
        Muted(h.lastBefore(day)?.let { unit.signed(h[day]!! - h[it]!!) } ?: "First")
        Text("${unit.show(h[day]!!)} ${unit.label}", Modifier.widthIn(min = 90.dp), textAlign = TextAlign.End)
    }
    Hairline()
}

@Composable
fun EntriesScreen(vm: MainViewModel, h: History) {
    val months = remember(h) { h.days.reversed().groupBy { dateOf(it).withDayOfMonth(1) }.values.toList() }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 120.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        item { Header("All weigh-ins", vm::back) }
        for (days in months) {
            item(key = "month ${days[0]}") { Text(monthName(days[0], h.today), Modifier.padding(top = 14.dp, bottom = 6.dp), fontSize = 18.sp) }
            items(days, key = { it }) { day -> EntryRow(h, day) { vm.log(day) } }
        }
    }
}

@Composable
fun LogScreen(vm: MainViewModel, h: History, day: Int, type: Boolean) {
    val unit = h.profile.unit
    val had = h[day] != null
    var tenths by rememberSaveable(day, unit) { mutableIntStateOf(startFor(h, day)) }
    Page {
        Header(if (had) "Change weight" else "Add weight", vm::back)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Glyphs.BACK, "Day before") { vm.log(day - 1) }
            Text(if (day >= h.today - 1) dayName(day, h.today) else dateOf(day).let { if (it.year == dateOf(h.today).year) it.long() else dayName(day, h.today) }, Modifier.weight(1f), textAlign = TextAlign.Center)
            if (day < h.today) RoundButton(Glyphs.NEXT, "Day after") { vm.log(day + 1) } else Spacer(Modifier.size(50.dp))
        }
        WeightEntry(tenths, unit, "Save", { tenths = it }, type) { vm.save(day, tenths, unit) }
        if (had) Btn("Delete this weigh-in", Modifier.fillMaxWidth().padding(top = 16.dp), Tone.Quiet, danger = true) { vm.delete(day) }
    }
}

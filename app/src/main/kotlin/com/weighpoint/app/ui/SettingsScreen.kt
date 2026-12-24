package com.weighpoint.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.weighpoint.app.account.Account
import com.weighpoint.core.History
import com.weighpoint.core.model.Unit
import com.weighpoint.core.sync.SupabaseException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel, h: History) = Page {
    Title("Settings", modifier = Modifier.padding(vertical = 18.dp))
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Unit", Modifier.weight(1f))
        for (unit in Unit.entries) {
            val on = h.profile.unit == unit
            Box(
                Modifier.size(52.dp, 44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) Color(0x2BCDAC8C) else Color.Transparent)
                    .border(1.dp, if (on) Colors.Champagne else Colors.Hair, RoundedCornerShape(22.dp)).selectable(on, role = Role.RadioButton) { vm.setUnit(unit) },
                contentAlignment = Alignment.Center,
            ) { Text(unit.label, color = if (on) Colors.Ink else Colors.Mute) }
        }
    }
    Hairline()
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Height"); Muted("Optional, for your BMI") }
        NumberInput(
            h.profile.heightCm?.toString().orEmpty(), "Height in centimetres",
            { text -> if (text.isBlank()) vm.setHeight(null) else typedNumber(text)?.roundToInt()?.takeIf { it in 100..250 }?.let { vm.setHeight(it) } },
            Modifier.width(80.dp), TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center), decimal = false, placeholder = "Set",
        )
        Muted("cm")
    }
    Hairline()
    ReminderSection(vm)
    AccountSection(vm)
}

@Composable
fun SettingRow(title: String, detail: String? = null, value: String? = null, valueColor: Color = Colors.Mute, onClick: () -> kotlin.Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Text(title); if (detail != null) Muted(detail) }
        if (value != null) Text(value, color = valueColor, fontSize = 14.sp)
    }
    Hairline()
}

private fun Context.open(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { runCatching { startActivity(SystemSettings.appDetailsIntent(this)) } }
}

@Composable
private fun ReminderSection(vm: MainViewModel) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    var picking by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    // The user leaves for system settings and comes back, so look again every time.
    LifecycleResumeEffect(kotlin.Unit) { version++; onPauseOrDispose {} }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        version++
        if (!granted) context.open(SystemSettings.appDetailsIntent(context))
    }
    val notifies = remember(version) { SystemSettings.hasNotificationPermission(context) }
    val unrestricted = remember(version) { SystemSettings.isIgnoringBatteryOptimizations(context) }
    fun allow() { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }

    Section("Reminder")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
            .toggleable(settings.remind, role = Role.Switch) { on -> vm.setReminder(on, settings.remindAt); if (on && !notifies) allow() }.padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Text("Remind me to weigh"); Muted("Only on days without a weigh-in") }
        Switch(
            settings.remind, null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Colors.OnChampagne, checkedTrackColor = Colors.Champagne,
                uncheckedThumbColor = Colors.Mute, uncheckedTrackColor = Colors.Pill, uncheckedBorderColor = Colors.Mute,
            ),
        )
    }
    Hairline()
    Expanding(settings.remind) {
        SettingRow("Time", value = hm(settings.remindAt), valueColor = Colors.Champagne) { picking = true }
        if (!notifies) SettingRow("Notifications", "Needed for the reminder", "Allow", Colors.Champagne) { allow() }
        if (!unrestricted) SettingRow("Unrestricted battery", "Keeps the reminder on time", "Allow", Colors.Champagne) { context.open(SystemSettings.batteryOptimizationIntent(context)) }
        if (SystemSettings.isXiaomi) SettingRow("Autostart", "Xiaomi phones can stop the reminder without it", if (settings.sawAutostart) "Opened" else "Open", if (settings.sawAutostart) Colors.Mute else Colors.Champagne) {
            vm.sawAutostart()
            context.open(SystemSettings.autostartIntent(context))
        }
    }
    if (picking) TimeDialog(settings.remindAt, { picking = false }) { picking = false; vm.setReminder(true, it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(at: Int, onClose: () -> kotlin.Unit, onPick: (Int) -> kotlin.Unit) = Dialog(onClose) {
    val state = rememberTimePickerState(at / 60, at % 60, is24Hour = true)
    Column(Modifier.clip(RoundedCornerShape(28.dp)).background(Colors.Pill).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TimePicker(state)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Cancel", Modifier.weight(1f), Tone.Quiet, onClick = onClose)
            Btn("Set", Modifier.weight(1f), Tone.Main) { onPick(state.hour * 60 + state.minute) }
        }
    }
}

@Composable
private fun AccountSection(vm: MainViewModel) {
    val account by vm.account.collectAsState()
    val settings by vm.settings.collectAsState()
    val unsynced by vm.unsynced.collectAsState()
    val problem by vm.syncProblem.collectAsState()
    var confirm by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Section("Account")
    Text((account as? Account.State.SignedIn)?.email.orEmpty())
    Muted("Shared with Habitlock and braindump", Modifier.padding(bottom = 6.dp))
    val last = settings.lastSyncAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    val status = when {
        problem != null -> syncMessage(problem)
        unsynced > 0 -> "$unsynced change${if (unsynced == 1) "" else "s"} waiting to upload"
        last == null -> "Not synced yet"
        else -> "Last synced ${dayName(last.toLocalDate().toEpochDay().toInt(), java.time.LocalDate.now().toEpochDay().toInt()).replaceFirstChar { if (it in "TY") it.lowercaseChar() else it }} at ${hm(last.hour * 60 + last.minute)}"
    }
    SettingRow("Sync", status, if (problem == SupabaseException.Kind.SignedOut) "Sign in" else "Sync now", Colors.Champagne) {
        if (problem == SupabaseException.Kind.SignedOut) vm.push(Route.SignIn) else vm.syncNow()
    }
    val question = confirm
    if (question == null) {
        Btn("Sign out", Modifier.fillMaxWidth().padding(top = 16.dp)) {
            scope.launch {
                // Signing out erases this phone's copy, so upload first and warn if that fails.
                vm.trySync()
                confirm = if (vm.hasUnsynced()) "Some changes are not uploaded yet and will be lost. Sign out anyway?"
                else "Your weigh-ins stay in your account and leave this phone. The reminder stops until you sign in again."
            }
        }
    } else {
        Text(question, Modifier.padding(vertical = 14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Sign out", Modifier.weight(1f), danger = true) { vm.signOut() }
            Btn("Stay", Modifier.weight(1f)) { confirm = null }
        }
    }
}

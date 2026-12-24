package com.weighpoint.app.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.weighpoint.app.MainActivity
import com.weighpoint.app.R
import com.weighpoint.app.account.Account
import com.weighpoint.app.container
import com.weighpoint.app.data.AppSettings
import com.weighpoint.app.data.SettingsRepository
import com.weighpoint.app.data.WeightRepository
import com.weighpoint.app.widget.WeightWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** What the daily reminder should do at a moment. */
data class ReminderStep(val remind: Boolean, val next: LocalDateTime?)

/** Reminds once a day, and only while the day has no weigh-in. */
fun reminderStep(settings: AppSettings, weighedToday: Boolean, now: LocalDateTime): ReminderStep {
    if (!settings.remind) return ReminderStep(false, null)
    val today = now.toLocalDate()
    val at = LocalTime.of(settings.remindAt / 60, settings.remindAt % 60)
    val settled = weighedToday || settings.reminded == today
    val due = !settled && !now.toLocalTime().isBefore(at)
    return ReminderStep(due, if (settled || due) today.plusDays(1).atTime(at) else today.atTime(at))
}

/** Keeps the reminder and the widget in line with the data. Calling [refresh] at any time, any number of times, is safe. */
class Reminders(private val context: Context, private val weights: WeightRepository, private val settings: SettingsRepository, private val account: Account) {
    private val lock = Mutex()
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    suspend fun refresh() = lock.withLock {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val weighed = weights.snapshot().weighIns.any { it.day == today.toString() }
        val signedIn = account.state.first() is Account.State.SignedIn
        val step = if (signedIn) reminderStep(settings.settings.first(), weighed, now) else ReminderStep(false, null)
        if (step.remind) {
            remind()
            settings.setReminded(today)
        }
        if (weighed || !signedIn) notifications.cancel(ID)
        setWake(0, step.next, wakes = true)
        // Nobody sees a widget while the phone sleeps, so this one waits until it wakes.
        setWake(1, today.plusDays(1).atStartOfDay(), wakes = false)
        try {
            WeightWidget.redraw(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Weighpoint", "Could not redraw the widget", e)
        }
    }

    private fun setWake(id: Int, at: LocalDateTime?, wakes: Boolean) {
        val wake = PendingIntent.getBroadcast(
            context, id, Intent(context, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) return alarms.cancel(wake)
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            if (wakes) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, wake) else alarms.setExact(AlarmManager.RTC, millis, wake)
        } catch (e: SecurityException) {
            Log.w("Weighpoint", "Exact alarms are not allowed, the reminder may be late", e)
            alarms.set(if (wakes) AlarmManager.RTC_WAKEUP else AlarmManager.RTC, millis, wake)
        }
    }

    private fun remind() {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, MainActivity.TODAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        notifications.notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(0xFFCDAC8C.toInt())
                .setContentTitle("Time to weigh yourself")
                .setContentText("Tap to save today's weight.")
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        private const val CHANNEL = "reminders"
        private const val ID = 1

        fun createChannel(context: Context) = context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
    }
}

private fun BroadcastReceiver.refresh(context: Context) {
    val pending = goAsync()
    context.container.scope.launch {
        try { context.container.reminders.refresh() } finally { pending.finish() }
    }
}

/** It is time for the reminder, or a new day has started. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = refresh(context)
}

/** Alarms do not survive a reboot, and mean something else once the clock changes. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> refresh(context)
        }
    }
}

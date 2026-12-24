package com.weighpoint.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Checks for, and shortcuts to, the system permissions the app depends on. */
object SystemSettings {
    val isXiaomi: Boolean = Build.MANUFACTURER.equals("xiaomi", ignoreCase = true) ||
        Build.MANUFACTURER.equals("redmi", ignoreCase = true) ||
        Build.MANUFACTURER.equals("poco", ignoreCase = true)

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)

    fun batteryOptimizationIntent(context: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    fun appDetailsIntent(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    /** MIUI's Autostart list. No public API reads its state, so the user confirms it manually. */
    fun autostartIntent(context: Context): Intent = firstResolvable(
        context,
        Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ),
        fallback = appDetailsIntent(context),
    )

    private fun firstResolvable(context: Context, candidate: Intent, fallback: Intent): Intent =
        if (candidate.resolveActivity(context.packageManager) != null) candidate else fallback
}

package com.phonecontrol.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.phonecontrol.Graph
import com.phonecontrol.control.AdbShell
import com.phonecontrol.control.ShizukuShell
import com.phonecontrol.control.ShizukuState
import com.phonecontrol.service.PhoneAccessibilityService

data class PermSnapshot(
    val overlay: Boolean, val notifications: Boolean, val accessibility: Boolean, val battery: Boolean, val notifListener: Boolean,
    val shizuku: ShizukuState, val adb: Boolean, val mode: String,
) {
    val backendReady: Boolean get() = when (mode) { "shizuku" -> shizuku == ShizukuState.READY; "adb" -> adb; "accessibility" -> accessibility; else -> false }
    val minimumOk: Boolean get() = overlay && notifications && backendReady
}

object Perms {
    fun snapshot(ctx: Context): PermSnapshot {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val a11y = PhoneAccessibilityService.instance != null || enabled.contains(ctx.packageName + "/")
        ShizukuShell.refresh()
        return PermSnapshot(
            overlay = Settings.canDrawOverlays(ctx),
            notifications = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
            accessibility = a11y,
            battery = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName),
            notifListener = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName),
            shizuku = ShizukuShell.state.value, adb = AdbShell.connected.value, mode = Graph.settings.state.value.accessMode,
        )
    }

    private fun go(ctx: Context, i: Intent) { try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
    fun overlay(ctx: Context) = go(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
    fun accessibility(ctx: Context) = go(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun notifListener(ctx: Context) = go(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    fun notificationsSettings(ctx: Context) = go(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    fun battery(ctx: Context) = go(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
    fun developer(ctx: Context) = go(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    fun shizukuInstall(ctx: Context) = go(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest")))
    fun shizukuOpen(ctx: Context) { ctx.packageManager.getLaunchIntentForPackage(ShizukuShell.PKG)?.let { go(ctx, it) } }
}

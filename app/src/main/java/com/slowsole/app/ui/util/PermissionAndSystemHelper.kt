package com.slowsole.app.ui.util

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.slowsole.app.domain.model.CarBluetoothDevice

data class S24PermissionChecklist(
    val fineLocation: Boolean,
    val backgroundLocation: Boolean,
    val bluetoothConnect: Boolean,
    val overlayPermission: Boolean,
    val postNotifications: Boolean,
    val batteryOptimizationIgnored: Boolean,
    /** Android 14+: needed so the Always-On view can appear on the lock screen. */
    val fullScreenIntent: Boolean = true,
    /** Optional: needed for the OK-Google Calendar Bridge (read & auto-delete [SlowSole] helper events). */
    val calendarReadWrite: Boolean = false
) {
    val criticalMissingCount: Int
        get() = listOf(
            fineLocation,
            backgroundLocation,
            bluetoothConnect,
            overlayPermission,
            postNotifications,
            batteryOptimizationIgnored
        ).count { !it }

    val allReady: Boolean
        get() = fineLocation &&
            backgroundLocation &&
            bluetoothConnect &&
            overlayPermission &&
            postNotifications &&
            batteryOptimizationIgnored
}

object PermissionAndSystemHelper {

    fun checkPermissions(context: Context): S24PermissionChecklist {
        val fine = hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val background = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            hasPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            fine
        }
        val btConnect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val overlay = Settings.canDrawOverlays(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        val calendarOk = hasPermission(context, Manifest.permission.READ_CALENDAR) &&
            hasPermission(context, Manifest.permission.WRITE_CALENDAR)

        return S24PermissionChecklist(
            fineLocation = fine,
            backgroundLocation = background,
            bluetoothConnect = btConnect,
            overlayPermission = overlay,
            postNotifications = notifications,
            batteryOptimizationIgnored = batteryIgnored,
            fullScreenIntent = canUseFullScreenIntent(context),
            calendarReadWrite = calendarOk
        )
    }

    @SuppressLint("MissingPermission")
    fun getPairedBluetoothDevices(context: Context): List<CarBluetoothDevice> {
        val btConnectOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        if (!btConnectOk) return emptyList()

        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty()
                .map { device ->
                    CarBluetoothDevice(
                        name = device.name?.takeIf { it.isNotBlank() } ?: "Unbenanntes Gerät",
                        address = device.address.orEmpty()
                    )
                }
                .sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        return nm.canUseFullScreenIntent()
    }

    fun openFullScreenIntentSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * Play-Store-compliant battery settings link (does not require REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).
     * Opens system battery optimization list or falls back to App Details -> Battery ("Nicht eingeschränkt").
     */
    fun openBatteryOptimizationSettings(context: Context) {
        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(listIntent) }.isSuccess
        if (!opened) {
            openAppDetailsSettings(context)
        }
    }

    fun openBluetoothSettings(context: Context) {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openUrlInBrowser(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun hasPermission(context: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

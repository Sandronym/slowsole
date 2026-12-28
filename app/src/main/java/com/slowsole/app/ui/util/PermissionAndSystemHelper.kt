package com.slowsole.app.ui.util

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.slowsole.app.domain.model.CarBluetoothDevice
import com.slowsole.app.service.GeminiRadarAccessibilityService

data class S24PermissionChecklist(
    val fineLocation: Boolean,
    val backgroundLocation: Boolean,
    val bluetoothConnect: Boolean,
    val overlayPermission: Boolean,
    val postNotifications: Boolean,
    val recordAudio: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val geminiAccessibilityEnabled: Boolean = false,
    /** Android 14+: needed so the Always-On view can appear on the lock screen. */
    val fullScreenIntent: Boolean = true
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
            recordAudio &&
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
        val audio = hasPermission(context, Manifest.permission.RECORD_AUDIO)
        val overlay = Settings.canDrawOverlays(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false

        return S24PermissionChecklist(
            fineLocation = fine,
            backgroundLocation = background,
            bluetoothConnect = btConnect,
            overlayPermission = overlay,
            postNotifications = notifications,
            recordAudio = audio,
            batteryOptimizationIgnored = batteryIgnored,
            geminiAccessibilityEnabled = isAccessibilityServiceEnabled(context),
            fullScreenIntent = canUseFullScreenIntent(context)
        )
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, GeminiRadarAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { entry ->
            ComponentName.unflattenFromString(entry.trim()) == expected
        }
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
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
     * Opens Android / Samsung Galaxy S24 battery optimization exemption dialog directly,
     * falling back to App Details -> Battery ("Nicht eingeschränkt") if blocked.
     */
    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val opened = runCatching { context.startActivity(directIntent) }.isSuccess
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

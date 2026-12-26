package com.slowsole.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.slowsole.app.MainActivity
import com.slowsole.app.R
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.bluetooth.BluetoothDeviceMatcher

/**
 * Battery-friendly Bluetooth ACL BroadcastReceiver:
 * - Zero WakeLocks held.
 * - Reads saved car devices synchronously (< 2 ms) via fast SharedPreferences mirror.
 * - Starts [LocationService] when a selected car connects and cleanly stops it when disconnected.
 */
class BluetoothReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != BluetoothDevice.ACTION_ACL_CONNECTED &&
            action != BluetoothDevice.ACTION_ACL_DISCONNECTED
        ) {
            return
        }

        val device: BluetoothDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        } ?: return

        val app = context.applicationContext as? SlowSoleApplication ?: return
        if (!app.settingsRepository.isAutoStartOnBluetoothEnabledFastSync()) return
        val savedCars = app.settingsRepository.getSavedCarsFastSync()
        if (savedCars.isEmpty()) return

        val hasBtConnect = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

        val deviceName = if (hasBtConnect) runCatching { device.name }.getOrNull() else null
        val deviceAddress = runCatching { device.address }.getOrNull()

        val matchedCar = BluetoothDeviceMatcher.findMatch(
            deviceName = deviceName,
            deviceAddress = deviceAddress,
            savedCars = savedCars
        ) ?: return

        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val startIntent = Intent(context, LocationService::class.java).apply {
                    this.action = LocationService.ACTION_START_DRIVING
                    putExtra(LocationService.EXTRA_CAR_NAME, matchedCar.name)
                }
                try {
                    ContextCompat.startForegroundService(context, startIntent)
                } catch (_: Throwable) {
                    // Android 12–16 background FGS restriction fallback if battery exemption / overlay isn't granted yet
                    postBackgroundStartFallbackNotification(context, matchedCar.name)
                }
            }

            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val stopIntent = Intent(context, LocationService::class.java).apply {
                    this.action = LocationService.ACTION_STOP_DRIVING
                    putExtra(LocationService.EXTRA_CAR_NAME, matchedCar.name)
                }
                runCatching { context.startService(stopIntent) }
                    .onFailure { context.stopService(Intent(context, LocationService::class.java)) }
            }
        }
    }

    private fun postBackgroundStartFallbackNotification(context: Context, carName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            ALERT_CHANNEL_ID,
            context.getString(R.string.notification_channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        )
        nm.createNotificationChannel(channel)

        val openAppIntent = PendingIntent.getActivity(
            context,
            201,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_AUTO_START_CAR_NAME, carName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_radar)
            .setContentTitle("SlowSole: „$carName“ erkannt")
            .setContentText("Tippen zum Starten (für Vollautomatik Akku-Optimierung in den Optionen deaktivieren)")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        nm.notify(FALLBACK_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val ALERT_CHANNEL_ID = "slowsole_alerts"
        private const val FALLBACK_NOTIFICATION_ID = 402
        const val EXTRA_AUTO_START_CAR_NAME = "extra_auto_start_car_name"
    }
}

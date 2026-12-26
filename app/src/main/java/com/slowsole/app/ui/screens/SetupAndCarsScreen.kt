package com.slowsole.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.slowsole.app.domain.model.CarBluetoothDevice
import com.slowsole.app.ui.theme.SlowSoleAmber
import com.slowsole.app.ui.theme.SlowSoleGreen
import com.slowsole.app.ui.util.PermissionAndSystemHelper
import com.slowsole.app.ui.util.S24PermissionChecklist

@Composable
fun SetupAndCarsScreen(
    permissions: S24PermissionChecklist,
    pairedDevices: List<CarBluetoothDevice>,
    savedCarDevices: List<CarBluetoothDevice>,
    onToggleCarDevice: (CarBluetoothDevice) -> Unit,
    onRefreshStatus: () -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshStatus()
    }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshStatus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = "Autos & S24-Setup",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Auto per Bluetooth wählen und nötige S24-Freigaben erteilen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRefreshStatus) {
                Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren")
            }
        }

        // Section 1: Bluetooth Car Selector (by friendly Bluetooth Name, no MAC typing!)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Bluetooth, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Auto-Bluetooth (${savedCarDevices.size} gewählt)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Beim Verbinden mit einem gewählten Auto startet SlowSole automatisch – beim Trennen stoppt es komplett.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!permissions.bluetoothConnect) {
                    Text(
                        text = "Für die Anzeige gekoppelter Autos wird Bluetooth-Zugriff benötigt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlowSoleAmber
                    )
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                singlePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Bluetooth-Zugriff erlauben", maxLines = 1)
                    }
                } else if (pairedDevices.isEmpty()) {
                    Text(
                        text = "Keine gekoppelten Bluetooth-Geräte gefunden. Kopple dein Auto zuerst in den Android-Bluetooth-Einstellungen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlowSoleAmber
                    )
                } else {
                    pairedDevices.forEachIndexed { idx, device ->
                        val isSelected = savedCarDevices.any {
                            it.address.equals(device.address, ignoreCase = true) ||
                                it.name.equals(device.name, ignoreCase = true)
                        }
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleCarDevice(device) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = null
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isSelected) "Auto-Start aktiv" else "Antippen zum Auswählen",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) SlowSoleGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Samsung Galaxy S24 Permissions Checklist
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Berechtigungen (Android 14+ / One UI)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                PermissionStepRow(
                    title = "1. Genauer Standort (GPS)",
                    description = "Für Tempo, Tempolimit & 500-m-Radarwarnung.",
                    granted = permissions.fineLocation,
                    actionLabel = "Erlauben",
                    onAction = {
                        runtimePermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                )

                PermissionStepRow(
                    title = "2. Standort „Immer zulassen“",
                    description = "Damit SlowSole startet, auch wenn das Handy in der Tasche steckt.",
                    granted = permissions.backgroundLocation,
                    actionLabel = "Einrichten",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            if (!permissions.fineLocation) {
                                runtimePermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            } else {
                                singlePermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            }
                        }
                    }
                )

                PermissionStepRow(
                    title = "3. Geräte in der Nähe (Bluetooth)",
                    description = "Erkennt dein Autoradio beim Ein- & Aussteigen.",
                    granted = permissions.bluetoothConnect,
                    actionLabel = "Erlauben",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            singlePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    }
                )

                PermissionStepRow(
                    title = "4. Über anderen Apps einblenden",
                    description = "Zeigt das Warnschild über Google Maps & Co.",
                    granted = permissions.overlayPermission,
                    actionLabel = "Öffnen",
                    onAction = { PermissionAndSystemHelper.openOverlaySettings(context) }
                )

                PermissionStepRow(
                    title = "5. Benachrichtigungen",
                    description = "Dezente Statusanzeige während der Fahrt.",
                    granted = permissions.postNotifications,
                    actionLabel = "Erlauben",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            singlePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )

                PermissionStepRow(
                    title = "6. Mikrofon („Hey Radar“)",
                    description = "Nur während der Fahrt aktiv – für „Hey Radar“.",
                    granted = permissions.recordAudio,
                    actionLabel = "Erlauben",
                    onAction = { singlePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                )
            }
        }

        // Section 3: Dedicated Samsung S24 Battery Optimization Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = if (permissions.batteryOptimizationIgnored) SlowSoleGreen else SlowSoleAmber
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "7. S24 Akku & „Tiefer Standby“",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = if (permissions.batteryOptimizationIgnored) {
                        "Perfekt! SlowSole ist von der Akku-Optimierung ausgenommen und startet zuverlässig per Bluetooth."
                    } else {
                        "One UI schickt Apps sonst in den „Tiefen Standby“ und blockiert den Bluetooth-Autostart. Stelle unter App-Info → Akku auf „Nicht eingeschränkt“."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { PermissionAndSystemHelper.openBatteryOptimizationSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (permissions.batteryOptimizationIgnored) "Status prüfen" else "Akku-Ausnahme aktivieren",
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = { PermissionAndSystemHelper.openAppDetailsSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("S24 App-Info öffnen", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStepRow(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (granted) SlowSoleGreen else SlowSoleAmber,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        if (!granted) {
            FilledTonalButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(actionLabel, maxLines = 1)
            }
        } else {
            Text(
                text = "OK",
                style = MaterialTheme.typography.labelLarge,
                color = SlowSoleGreen,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

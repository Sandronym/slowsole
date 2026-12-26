package com.slowsole.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowsole.app.data.repository.OsmCacheStatus
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.service.LiveDrivingState
import com.slowsole.app.ui.theme.SlowSoleAmber
import com.slowsole.app.ui.theme.SlowSoleGreen
import com.slowsole.app.ui.theme.SlowSoleRed
import com.slowsole.app.ui.util.S24PermissionChecklist
import com.slowsole.app.voice.VoicePipelineState
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    drivingState: LiveDrivingState,
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    voiceState: VoicePipelineState,
    osmCacheStatus: OsmCacheStatus,
    cachedTileCount: Int,
    onStartManualDrive: () -> Unit,
    onStopManualDrive: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenDemo: () -> Unit,
    onTriggerVoiceReport: () -> Unit
) {
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "SlowSole Cockpit",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (drivingState.isServiceRunning) {
                        "Aktiv · ${drivingState.connectedCarName ?: "Fahrt"}"
                    } else if (settings.savedCarDevices.isNotEmpty()) {
                        "Bereit für Auto-Bluetooth (${settings.savedCarDevices.joinToString { it.name }})"
                    } else {
                        "Noch kein Auto-Bluetooth ausgewählt"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = if (drivingState.isServiceRunning) SlowSoleGreen.copy(alpha = 0.2f)
                else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (drivingState.isServiceRunning) Icons.Default.BluetoothConnected else Icons.Default.BluetoothDisabled,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (drivingState.isServiceRunning) SlowSoleGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (drivingState.isServiceRunning) "AKTIV" else "STANDBY",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (drivingState.isServiceRunning) SlowSoleGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // S24 Permission warning banner if anything critical is missing
        if (permissions.criticalMissingCount > 0 || settings.savedCarDevices.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Galaxy S24 Einrichtung abschließen",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = buildString {
                                if (permissions.criticalMissingCount > 0) {
                                    append("${permissions.criticalMissingCount} Berechtigung(en) / Akku-Freigabe offen")
                                }
                                if (settings.savedCarDevices.isEmpty()) {
                                    if (isNotEmpty()) append(" · ")
                                    append("Auto-Bluetooth wählen")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    FilledTonalButton(onClick = onOpenSetup) {
                        Text("Setup")
                    }
                }
            }
        }

        // Main Speedometer & Speed Limit Card
        val cardBorderColor = when (drivingState.warningLevel) {
            WarningLevel.RADAR_ALERT -> SlowSoleRed
            WarningLevel.GENERAL_OVERSPEED -> SlowSoleAmber
            WarningLevel.NONE -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        }
        val cardBg = when (drivingState.warningLevel) {
            WarningLevel.RADAR_ALERT -> SlowSoleRed.copy(alpha = 0.16f)
            WarningLevel.GENERAL_OVERSPEED -> SlowSoleAmber.copy(alpha = 0.14f)
            WarningLevel.NONE -> MaterialTheme.colorScheme.surface
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = BorderStroke(2.dp, cardBorderColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Live Speed
                    Column {
                        Text(
                            text = "${drivingState.currentSpeedKmh.roundToInt()}",
                            fontSize = 68.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 68.sp,
                            color = when (drivingState.warningLevel) {
                                WarningLevel.RADAR_ALERT -> SlowSoleRed
                                WarningLevel.GENERAL_OVERSPEED -> SlowSoleAmber
                                WarningLevel.NONE -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = "km/h",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // EU Speed Limit Sign
                    SpeedLimitSignBadge(
                        limitKmh = drivingState.currentSpeedLimitKmh,
                        sizeDp = 88
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Warning status strip
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (drivingState.warningLevel) {
                                WarningLevel.RADAR_ALERT -> Icons.Default.Radar
                                WarningLevel.GENERAL_OVERSPEED -> Icons.Default.Speed
                                WarningLevel.NONE -> Icons.Default.CheckCircle
                            },
                            contentDescription = null,
                            tint = when (drivingState.warningLevel) {
                                WarningLevel.RADAR_ALERT -> SlowSoleRed
                                WarningLevel.GENERAL_OVERSPEED -> SlowSoleAmber
                                WarningLevel.NONE -> SlowSoleGreen
                            }
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = drivingState.warningReason,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            drivingState.currentRoadName?.let { road ->
                                Text(
                                    text = "Straße (OSM): $road",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Nearest Radar card
        drivingState.nearestRadar?.let { match ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Radar,
                        contentDescription = null,
                        tint = if (drivingState.warningLevel == WarningLevel.RADAR_ALERT) SlowSoleRed else SlowSoleAmber,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${match.camera.type.displayNameDe} voraus",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Entfernung: ${match.distanceMeters.roundToInt()} m · Limit: ${match.camera.speedLimitKmh ?: "?"} km/h",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Start/Stop Manual Drive + Open Demo Test Track
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (drivingState.isServiceRunning) {
                Button(
                    onClick = onStopManualDrive,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = SlowSoleRed)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Fahrt stoppen")
                }
            } else {
                Button(
                    onClick = onStartManualDrive,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Manuell starten")
                }
            }
            OutlinedButton(
                onClick = onOpenDemo,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Demo-Strecke")
            }
        }

        // Voice "Hey Radar" Quick Action Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sprachmeldung „Hey Radar“",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = voiceState.statusTextDe,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    voiceState.lastConfirmationDe?.let { conf ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = conf,
                            style = MaterialTheme.typography.bodySmall,
                            color = SlowSoleGreen
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = onTriggerVoiceReport,
                    shape = CircleShape,
                    modifier = Modifier.size(56.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Blitzer per Sprache melden")
                }
            }
        }

        // Telemetry Strip: GPS Power Mode + OSM 15x15 km Cache + Warning Rules Summary
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Aktive Schutz-Regeln & Status",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "• Stufe 1 (Allgemein): > ${settings.generalThresholdPercent.roundToInt()} % über Limit → dezenter Hinweis",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "• Stufe 2 (Radar): ≤ ${settings.radarDistanceMeters.roundToInt()} m voraus & > ${settings.radarThresholdPercent.roundToInt()} % → deutlicher Alarm",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "• GPS-Modus: ${drivingState.gpsPowerMode.displayNameDe}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Map,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "OSM-Cache: $cachedTileCount Kachel(n) · ${osmCacheStatus.lastSyncMessage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                drivingState.lastSystemNotice?.let { notice ->
                    Text(
                        text = "Hinweis: $notice",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlowSoleAmber
                    )
                }
            }
        }
    }
}

@Composable
fun SpeedLimitSignBadge(limitKmh: Int?, sizeDp: Int = 80) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(width = (sizeDp * 0.11f).dp, color = Color(0xFFDC2626), shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = limitKmh?.toString() ?: "--",
            color = Color(0xFF111827),
            fontSize = (sizeDp * 0.34f).sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

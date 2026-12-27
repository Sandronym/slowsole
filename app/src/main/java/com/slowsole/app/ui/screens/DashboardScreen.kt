package com.slowsole.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onStartManualDrive: () -> Unit,
    onStopManualDrive: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenDemo: () -> Unit,
    onTriggerVoiceReport: () -> Unit
) {
    val gpsActive = drivingState.isServiceRunning
    val compactButtonPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top bar: GPS status icon left, app/connection info centre, warning status right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (gpsActive) SlowSoleGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (gpsActive) SlowSoleGreen.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                )
            ) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (gpsActive) Icons.Default.GpsFixed else Icons.Default.GpsOff,
                        contentDescription = if (gpsActive) "GPS aktiv" else "GPS aus",
                        tint = if (gpsActive) SlowSoleGreen.copy(alpha = 0.9f)
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = "SlowSole",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = if (drivingState.isServiceRunning) {
                        "Aktiv · ${drivingState.connectedCarName ?: "Fahrt"}"
                    } else if (settings.savedCarDevices.isNotEmpty()) {
                        "Bereit · ${settings.savedCarDevices.joinToString { it.name }}"
                    } else {
                        "Noch kein Auto-Bluetooth gewählt"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Warner status (right top corner)
            Surface(
                shape = RoundedCornerShape(50),
                color = if (drivingState.isServiceRunning) SlowSoleGreen.copy(alpha = 0.2f)
                else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (drivingState.isServiceRunning) Icons.Default.BluetoothConnected
                        else Icons.Default.BluetoothDisabled,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (drivingState.isServiceRunning) SlowSoleGreen
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (drivingState.isServiceRunning) "AKTIV" else "STANDBY",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (drivingState.isServiceRunning) SlowSoleGreen
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // S24 Permission warning banner if anything critical is missing
        if (permissions.criticalMissingCount > 0 ||
            (settings.autoStartOnBluetoothEnabled && settings.savedCarDevices.isEmpty())
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Galaxy S24 einrichten",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = buildString {
                                if (permissions.criticalMissingCount > 0) {
                                    append("${permissions.criticalMissingCount} Freigaben offen")
                                }
                                if (settings.autoStartOnBluetoothEnabled && settings.savedCarDevices.isEmpty()) {
                                    if (isNotEmpty()) append(" · ")
                                    append("Auto-Bluetooth wählen")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenSetup,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Öffnen", maxLines = 1)
                    }
                }
            }
        }

        // Two compact rule boxes side by side
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RuleSummaryBox(
                modifier = Modifier.weight(1f),
                title = "Generell",
                valueText = "> ${settings.generalThresholdPercent.roundToInt()} %",
                subtitle = "Warnung über Limit",
                accent = SlowSoleAmber
            )
            RuleSummaryBox(
                modifier = Modifier.weight(1f),
                title = "Radar",
                valueText = "${settings.radarThresholdPercent.roundToInt()} %",
                subtitle = "${settings.radarDistanceMeters.roundToInt()} m vor Radar",
                accent = SlowSoleRed
            )
        }

        // Main speedometer & speed limit card (fills remaining height, fixed screen)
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
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = BorderStroke(2.dp, cardBorderColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                SpeedLimitSignBadge(
                    limitKmh = drivingState.currentSpeedLimitKmh,
                    sizeDp = 154
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "${drivingState.currentSpeedKmh.roundToInt()}",
                        fontSize = 52.sp,
                        lineHeight = 52.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        color = when (drivingState.warningLevel) {
                            WarningLevel.RADAR_ALERT -> SlowSoleRed
                            WarningLevel.GENERAL_OVERSPEED -> SlowSoleAmber
                            WarningLevel.NONE -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "km/h",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 7.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when (drivingState.warningLevel) {
                            WarningLevel.RADAR_ALERT -> Icons.Default.Radar
                            WarningLevel.GENERAL_OVERSPEED -> Icons.Default.Speed
                            WarningLevel.NONE -> Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = when (drivingState.warningLevel) {
                            WarningLevel.RADAR_ALERT -> SlowSoleRed
                            WarningLevel.GENERAL_OVERSPEED -> SlowSoleAmber
                            WarningLevel.NONE -> SlowSoleGreen
                        }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = drivingState.warningReason,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Nearest radar compact strip
        drivingState.nearestRadar?.let { match ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Radar,
                        contentDescription = null,
                        tint = if (drivingState.warningLevel == WarningLevel.RADAR_ALERT) SlowSoleRed else SlowSoleAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${match.camera.type.displayNameDe} voraus",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${match.distanceMeters.roundToInt()} m · ${match.camera.speedLimitKmh ?: "?"} km/h",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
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
                    contentPadding = compactButtonPadding,
                    colors = ButtonDefaults.buttonColors(containerColor = SlowSoleRed)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Fahrt stoppen", maxLines = 1)
                }
            } else {
                Button(
                    onClick = onStartManualDrive,
                    modifier = Modifier.weight(1f),
                    contentPadding = compactButtonPadding
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Fahrt starten", maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onOpenDemo,
                modifier = Modifier.weight(1f),
                contentPadding = compactButtonPadding
            ) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Teststrecke", maxLines = 1)
            }
        }

        // Voice "Hey Radar" Quick Action Card (compact)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sprachmeldung „Hey Radar“",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = voiceState.lastConfirmationDe ?: voiceState.statusTextDe,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (voiceState.lastConfirmationDe != null) SlowSoleGreen
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = onTriggerVoiceReport,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Blitzer per Sprache melden",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RuleSummaryBox(
    modifier: Modifier,
    title: String,
    valueText: String,
    subtitle: String,
    accent: Color
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
            Text(
                text = valueText,
                fontSize = 27.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SpeedLimitSignBadge(limitKmh: Int?, sizeDp: Int = 80) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(Color.Black)
            .border(width = (sizeDp * 0.11f).dp, color = Color(0xFFDC2626), shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = limitKmh?.toString() ?: "--",
            color = Color.White,
            fontSize = (sizeDp * 0.36f).sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

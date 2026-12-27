package com.slowsole.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.service.LiveDrivingState
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import com.slowsole.app.ui.util.S24PermissionChecklist
import com.slowsole.app.voice.VoicePipelineState
import kotlin.math.roundToInt

private enum class CockpitThresholdEditor { GENERAL, RADAR }

@Composable
fun DashboardScreen(
    drivingState: LiveDrivingState,
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    voiceState: VoicePipelineState,
    onStartManualDrive: () -> Unit,
    onStopManualDrive: () -> Unit,
    onOpenSetup: () -> Unit,
    onTriggerVoiceReport: () -> Unit,
    onSetGeneralThreshold: (Double) -> Unit,
    onSetRadarThreshold: (Double) -> Unit
) {
    val colors = slowSoleColors
    val gpsActive = drivingState.isServiceRunning
    val compactButtonPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    var thresholdEditor by remember { mutableStateOf<CockpitThresholdEditor?>(null) }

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
            val gpsField = if (gpsActive) ThemeField.OK else ThemeField.INACTIVE
            Surface(
                modifier = Modifier.rgbField(gpsField, RgbPart.BACKGROUND),
                shape = RoundedCornerShape(12.dp),
                color = if (gpsActive) colors.ok.copy(alpha = 0.16f) else colors.inactive,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (gpsActive) colors.okBorder else colors.inactiveBorder
                )
            ) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (gpsActive) Icons.Default.GpsFixed else Icons.Default.GpsOff,
                        contentDescription = if (gpsActive) "GPS aktiv" else "GPS aus",
                        tint = if (gpsActive) colors.okIcon else colors.inactiveIcon,
                        modifier = Modifier
                            .size(24.dp)
                            .rgbField(gpsField, RgbPart.ICON)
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
                    maxLines = 1,
                    color = colors.onBackground,
                    modifier = Modifier.rgbField(ThemeField.BACKGROUND, RgbPart.TEXT)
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
                    color = colors.onBackground.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Warner status (right top corner)
            Surface(
                modifier = Modifier.rgbField(if (drivingState.isServiceRunning) ThemeField.OK else ThemeField.INACTIVE, RgbPart.BACKGROUND),
                shape = RoundedCornerShape(50),
                color = if (drivingState.isServiceRunning) colors.ok.copy(alpha = 0.2f)
                else colors.inactive
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (drivingState.isServiceRunning) Icons.Default.BluetoothConnected
                        else Icons.Default.BluetoothDisabled,
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .rgbField(if (drivingState.isServiceRunning) ThemeField.OK else ThemeField.INACTIVE, RgbPart.ICON),
                        tint = if (drivingState.isServiceRunning) colors.okIcon
                        else colors.inactiveIcon
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (drivingState.isServiceRunning) "AKTIV" else "STANDBY",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (drivingState.isServiceRunning) colors.okText
                        else colors.onInactive
                    )
                }
            }
        }

        // S24 Permission warning banner if anything critical is missing
        if (permissions.criticalMissingCount > 0 ||
            (settings.autoStartOnBluetoothEnabled && settings.savedCarDevices.isEmpty())
        ) {
            Card(
                modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                colors = CardDefaults.cardColors(containerColor = lerp(colors.surface, colors.primary, 0.14f)),
                border = BorderStroke(1.dp, colors.primaryBorder),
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
                        tint = colors.palette.color(ThemeField.PRIMARY, RgbPart.ICON),
                        modifier = Modifier
                            .size(20.dp)
                            .rgbField(ThemeField.PRIMARY, RgbPart.ICON)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Galaxy S24 einrichten",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            color = colors.palette.color(ThemeField.PRIMARY, RgbPart.TEXT),
                            modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.TEXT)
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
                            color = colors.palette.color(ThemeField.PRIMARY, RgbPart.TEXT).copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenSetup,
                        modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        )
                    ) {
                        Text("Öffnen", maxLines = 1)
                    }
                }
            }
        }

        // Two compact rule boxes side by side; tapping the percentage edits the slider.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RuleSummaryBox(
                modifier = Modifier.weight(1f),
                title = "Generell",
                valueText = "${settings.generalThresholdPercent.roundToInt()} %",
                subtitle = "Warnung über Limit",
                field = ThemeField.WARNING,
                onClick = { thresholdEditor = CockpitThresholdEditor.GENERAL }
            )
            RuleSummaryBox(
                modifier = Modifier.weight(1f),
                title = "Radar",
                valueText = "${settings.radarThresholdPercent.roundToInt()} %",
                subtitle = "${settings.radarDistanceMeters.roundToInt()} m vor Radar",
                field = ThemeField.ALERT,
                onClick = { thresholdEditor = CockpitThresholdEditor.RADAR }
            )
        }

        // Main speedometer & speed limit card (fills remaining height, fixed screen)
        val cardBorderColor = when (drivingState.warningLevel) {
            WarningLevel.RADAR_ALERT -> colors.alertBorder
            WarningLevel.GENERAL_OVERSPEED -> colors.warningBorder
            WarningLevel.NONE -> colors.surfaceBorder
        }
        val cardBg = when (drivingState.warningLevel) {
            WarningLevel.RADAR_ALERT -> colors.alert.copy(alpha = 0.16f)
            WarningLevel.GENERAL_OVERSPEED -> colors.warning.copy(alpha = 0.14f)
            WarningLevel.NONE -> colors.surface
        }
        val speedField = when (drivingState.warningLevel) {
            WarningLevel.RADAR_ALERT -> ThemeField.ALERT
            WarningLevel.GENERAL_OVERSPEED -> ThemeField.WARNING
            WarningLevel.NONE -> ThemeField.SURFACE
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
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
                        color = colors.palette.color(speedField, RgbPart.TEXT),
                        modifier = Modifier.rgbField(speedField, RgbPart.TEXT)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "km/h",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface.copy(alpha = 0.75f),
                        modifier = Modifier.padding(bottom = 7.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusField = when (drivingState.warningLevel) {
                        WarningLevel.RADAR_ALERT -> ThemeField.ALERT
                        WarningLevel.GENERAL_OVERSPEED -> ThemeField.WARNING
                        WarningLevel.NONE -> ThemeField.OK
                    }
                    Icon(
                        imageVector = when (drivingState.warningLevel) {
                            WarningLevel.RADAR_ALERT -> Icons.Default.Radar
                            WarningLevel.GENERAL_OVERSPEED -> Icons.Default.Speed
                            WarningLevel.NONE -> Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .rgbField(statusField, RgbPart.ICON),
                        tint = colors.palette.color(statusField, RgbPart.ICON)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = drivingState.warningReason,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.palette.color(statusField, RgbPart.TEXT),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.rgbField(statusField, RgbPart.TEXT)
                    )
                }
            }
        }

        // Nearest radar compact strip
        drivingState.nearestRadar?.let { match ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val radarField = if (drivingState.warningLevel == WarningLevel.RADAR_ALERT) {
                        ThemeField.ALERT
                    } else {
                        ThemeField.WARNING
                    }
                    Icon(
                        imageVector = Icons.Default.Radar,
                        contentDescription = null,
                        tint = colors.palette.color(radarField, RgbPart.ICON),
                        modifier = Modifier
                            .size(20.dp)
                            .rgbField(radarField, RgbPart.ICON)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${match.camera.type.displayNameDe} voraus",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .rgbField(ThemeField.SURFACE, RgbPart.TEXT),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${match.distanceMeters.roundToInt()} m · ${match.camera.speedLimitKmh ?: "?"} km/h",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface.copy(alpha = 0.76f),
                        maxLines = 1
                    )
                }
            }
        }

        // Start/Stop Manual Drive (no test track button here – Demo tab is toggled in settings)
        if (drivingState.isServiceRunning) {
            Button(
                onClick = onStopManualDrive,
                modifier = Modifier
                    .fillMaxWidth()
                    .rgbField(ThemeField.ALERT, RgbPart.BACKGROUND),
                contentPadding = compactButtonPadding,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.alert,
                    contentColor = colors.alertText
                )
            ) {
                Icon(
                    Icons.Default.Stop,
                    contentDescription = null,
                    tint = colors.alertIcon,
                    modifier = Modifier
                        .size(18.dp)
                        .rgbField(ThemeField.ALERT, RgbPart.ICON)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Fahrt stoppen",
                    color = colors.alertText,
                    maxLines = 1,
                    modifier = Modifier.rgbField(ThemeField.ALERT, RgbPart.TEXT)
                )
            }
        } else {
            Button(
                onClick = onStartManualDrive,
                modifier = Modifier
                    .fillMaxWidth()
                    .rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                contentPadding = compactButtonPadding,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = colors.palette.color(ThemeField.PRIMARY, RgbPart.ICON),
                    modifier = Modifier
                        .size(18.dp)
                        .rgbField(ThemeField.PRIMARY, RgbPart.ICON)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Fahrt starten",
                    color = colors.onPrimary,
                    maxLines = 1,
                    modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.TEXT)
                )
            }
        }

        // Voice "Hey Radar" Quick Action Card (compact)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surface)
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
                        color = colors.onSurface,
                        maxLines = 1,
                        modifier = Modifier.rgbField(ThemeField.SURFACE, RgbPart.TEXT)
                    )
                    Text(
                        text = voiceState.lastConfirmationDe ?: voiceState.statusTextDe,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (voiceState.lastConfirmationDe != null) colors.okText
                        else colors.onSurface.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = onTriggerVoiceReport,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(44.dp)
                        .rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Blitzer per Sprache melden",
                        tint = colors.palette.color(ThemeField.PRIMARY, RgbPart.ICON),
                        modifier = Modifier
                            .size(22.dp)
                            .rgbField(ThemeField.PRIMARY, RgbPart.ICON)
                    )
                }
            }
        }
    }

    thresholdEditor?.let { editor ->
        val isGeneral = editor == CockpitThresholdEditor.GENERAL
        val stored = if (isGeneral) settings.generalThresholdPercent else settings.radarThresholdPercent
        var draft by remember(editor) { mutableFloatStateOf(stored.toFloat()) }
        AlertDialog(
            onDismissRequest = { thresholdEditor = null },
            title = {
                Text(
                    text = if (isGeneral) "Generell über Limit" else "Radar über Limit",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${draft.roundToInt()} %",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isGeneral) colors.warningText else colors.alertText
                    )
                    val dialogField = if (isGeneral) ThemeField.WARNING else ThemeField.ALERT
                    val sliderActive = colors.palette.color(dialogField, RgbPart.BACKGROUND)
                    Slider(
                        value = draft,
                        onValueChange = { value ->
                            draft = value
                            val rounded = value.roundToInt().toDouble()
                            if (isGeneral) onSetGeneralThreshold(rounded) else onSetRadarThreshold(rounded)
                        },
                        valueRange = if (isGeneral) 0f..30f else 0f..20f,
                        colors = SliderDefaults.colors(
                            thumbColor = sliderActive,
                            activeTrackColor = sliderActive,
                            inactiveTrackColor = colors.onSurface.copy(alpha = 0.28f),
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { thresholdEditor = null }) { Text("Fertig") }
            }
        )
    }
}

@Composable
private fun RuleSummaryBox(
    modifier: Modifier,
    title: String,
    valueText: String,
    subtitle: String,
    field: ThemeField,
    onClick: () -> Unit
) {
    val colors = slowSoleColors
    val accentBg = colors.palette.color(field, RgbPart.BACKGROUND)
    val border = colors.palette.color(field, RgbPart.BORDER)
    val accentText = colors.palette.color(field, RgbPart.TEXT)
    Card(
        modifier = modifier
            .rgbField(field, RgbPart.BACKGROUND)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = lerp(colors.surface, accentBg, 0.16f)),
        border = BorderStroke(1.dp, border.copy(alpha = 0.7f))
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
                color = accentText,
                maxLines = 1,
                modifier = Modifier.rgbField(field, RgbPart.TEXT)
            )
            Text(
                text = valueText,
                fontSize = 27.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                color = accentText,
                modifier = Modifier.rgbField(field, RgbPart.TEXT)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = accentText.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SpeedLimitSignBadge(limitKmh: Int?, sizeDp: Int = 80) {
    val colors = slowSoleColors
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(colors.signBackground)
            .border(width = (sizeDp * 0.11f).dp, color = colors.signBorder, shape = CircleShape)
            .rgbField(ThemeField.SIGN, RgbPart.BACKGROUND),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = limitKmh?.toString() ?: "--",
            color = colors.signText,
            fontSize = (sizeDp * 0.36f).sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.rgbField(ThemeField.SIGN, RgbPart.TEXT)
        )
    }
}

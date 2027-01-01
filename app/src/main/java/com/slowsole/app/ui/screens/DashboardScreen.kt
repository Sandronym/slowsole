package com.slowsole.app.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.service.LiveDrivingState
import com.slowsole.app.simulation.DemoSimulationState
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import com.slowsole.app.ui.theme.slowGlass
import com.slowsole.app.ui.theme.SlowForestGreen
import com.slowsole.app.ui.util.S24PermissionChecklist
import kotlin.math.roundToInt

private enum class CockpitThresholdEditor { GENERAL, RADAR }

@Composable
fun DashboardScreen(
    drivingState: LiveDrivingState,
    demoState: DemoSimulationState,
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    onStartManualDrive: () -> Unit,
    onStopManualDrive: () -> Unit,
    onOpenSetup: () -> Unit,
    onSetGeneralThreshold: (Double) -> Unit,
    onSetRadarThreshold: (Double) -> Unit
) {
    val colors = slowSoleColors
    val useDemoDisplay = !drivingState.isServiceRunning && demoState.isRunning
    val gpsActive = drivingState.isServiceRunning
    val displayedSpeedKmh = if (useDemoDisplay) demoState.currentSpeedKmh else drivingState.currentSpeedKmh
    val displayedSpeedLimitKmh = if (useDemoDisplay) demoState.currentSpeedLimitKmh else drivingState.currentSpeedLimitKmh
    val displayedSignExtension = if (useDemoDisplay) demoState.signExtension else drivingState.signExtension
    val displayedActiveZone = if (useDemoDisplay) demoState.activeSpeedZone else drivingState.activeSpeedZone
    val displayedWarningLevel = if (useDemoDisplay) demoState.warningLevel else drivingState.warningLevel
    val displayedWarningReason = if (useDemoDisplay) demoState.warningReason else drivingState.warningReason
    val displayedNearestRadar = if (useDemoDisplay) demoState.nearestRadar else drivingState.nearestRadar
    val isCockpitAlert = !settings.rgbModeEnabled && displayedWarningLevel != WarningLevel.NONE
    val isCockpitRadar = !settings.rgbModeEnabled && displayedWarningLevel == WarningLevel.RADAR_ALERT
    val alertPulse = if (isCockpitAlert) {
        val transition = rememberInfiniteTransition(label = "cockpit_alert_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isCockpitRadar) 680 else 1050, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulse_phase"
        ).value
    } else {
        0f
    }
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
                    text = if (drivingState.isServiceRunning) {
                        "Aktiv · ${drivingState.connectedCarName ?: "Fahrt"}"
                    } else if (useDemoDisplay) {
                        "Demo · ${demoState.currentZoneTitleDe}"
                    } else if (settings.savedCarDevices.isNotEmpty()) {
                        "Bereit · ${settings.savedCarDevices.joinToString { it.name }}"
                    } else {
                        "Noch kein Auto-Bluetooth gewählt"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground.copy(alpha = 0.88f),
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
        val pulseStrength = if (isCockpitAlert) {
            (0.5f + 0.5f * kotlin.math.sin(alertPulse * 2.0 * Math.PI).toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val alertRed = Color(0xFFDC2626)
        val brightAlertRed = Color(0xFFEF4444)
        val cardBorderColor = when {
            isCockpitAlert -> lerp(brightAlertRed, Color(0xFFFF6B6B), pulseStrength.coerceIn(0f, 1f))
            displayedWarningLevel == WarningLevel.RADAR_ALERT -> colors.alertBorder
            displayedWarningLevel == WarningLevel.GENERAL_OVERSPEED -> colors.warningBorder
            else -> colors.surfaceBorder
        }
        val cardBg = when {
            isCockpitAlert -> Color(0xFF1F0A0A).copy(alpha = 0.94f).let { base ->
                lerp(base, alertRed, if (isCockpitRadar) 0.30f else 0.18f)
            }
            displayedWarningLevel == WarningLevel.RADAR_ALERT -> colors.alert.copy(alpha = 0.16f)
            displayedWarningLevel == WarningLevel.GENERAL_OVERSPEED -> colors.warning.copy(alpha = 0.14f)
            else -> colors.surface
        }
        val speedField = when (displayedWarningLevel) {
            WarningLevel.RADAR_ALERT -> ThemeField.ALERT
            WarningLevel.GENERAL_OVERSPEED -> ThemeField.WARNING
            WarningLevel.NONE -> ThemeField.SURFACE
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .then(if (isCockpitAlert) Modifier else Modifier.slowGlass(RoundedCornerShape(24.dp), accent = SlowForestGreen, elevated = true))
                .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = if (isCockpitAlert) cardBg else cardBg.copy(alpha = 0.72f)),
            border = BorderStroke(if (isCockpitAlert) 3.dp else 1.dp, cardBorderColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                val zoneDistHint = displayedActiveZone?.remainingMeters?.roundToInt()?.takeIf { it >= 50 }?.let { m ->
                    if (m >= 1000) String.format(java.util.Locale.GERMAN, "%.1f km", m / 1000.0) else "$m m"
                }
                SpeedLimitSignBadge(
                    limitKmh = displayedSpeedLimitKmh,
                    sizeDp = 154,
                    warningLevel = if (settings.rgbModeEnabled) WarningLevel.NONE else displayedWarningLevel,
                    externalPulsePhase = if (isCockpitAlert) alertPulse else null,
                    signExtension = displayedSignExtension,
                    extensionDetailText = zoneDistHint
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "${displayedSpeedKmh.roundToInt()}",
                        fontSize = 52.sp,
                        lineHeight = 52.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        color = if (isCockpitAlert) Color.White else colors.palette.color(speedField, RgbPart.TEXT),
                        modifier = Modifier.rgbField(speedField, RgbPart.TEXT)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "km/h",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isCockpitAlert) Color.White.copy(alpha = 0.85f) else colors.onSurface.copy(alpha = 0.75f),
                        modifier = Modifier.padding(bottom = 7.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val statusField = when (displayedWarningLevel) {
                        WarningLevel.RADAR_ALERT -> ThemeField.ALERT
                        WarningLevel.GENERAL_OVERSPEED -> ThemeField.WARNING
                        WarningLevel.NONE -> ThemeField.OK
                    }
                    Icon(
                        imageVector = when (displayedWarningLevel) {
                            WarningLevel.RADAR_ALERT -> Icons.Default.Radar
                            WarningLevel.GENERAL_OVERSPEED -> Icons.Default.Speed
                            WarningLevel.NONE -> Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .rgbField(statusField, RgbPart.ICON),
                        tint = if (isCockpitAlert) Color(0xFFFEE2E2) else colors.palette.color(statusField, RgbPart.ICON)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = displayedWarningReason,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCockpitAlert) Color.White else colors.palette.color(statusField, RgbPart.TEXT),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.rgbField(statusField, RgbPart.TEXT)
                    )
                }
            }
        }

        // Nearest radar compact strip
        displayedNearestRadar?.let { match ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .slowGlass(RoundedCornerShape(16.dp), accent = SlowForestGreen)
                    .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface.copy(alpha = 0.72f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val radarField = if (displayedWarningLevel == WarningLevel.RADAR_ALERT) {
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
                androidx.compose.material3.Button(
                    onClick = { thresholdEditor = null },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = slowSoleColors.primary,
                        contentColor = slowSoleColors.onPrimary
                    ),
                    border = androidx.compose.foundation.BorderStroke(1.dp, slowSoleColors.primaryBorder)
                ) { Text("Fertig", fontWeight = FontWeight.Bold) }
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
fun SpeedLimitSignBadge(
    limitKmh: Int?,
    sizeDp: Int = 80,
    warningLevel: WarningLevel = WarningLevel.NONE,
    externalPulsePhase: Float? = null,
    signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE,
    extensionDetailText: String? = null
) {
    val colors = slowSoleColors
    val isWarning = warningLevel != WarningLevel.NONE
    val isRadar = warningLevel == WarningLevel.RADAR_ALERT

    val pulsePhase = when {
        !isWarning -> 0f
        externalPulsePhase != null -> externalPulsePhase
        else -> {
            val transition = rememberInfiniteTransition(label = "sign_warning_pulse")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = if (isRadar) 680 else 1050, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "sign_pulse_phase"
            ).value
        }
    }

    val signBg = if (isWarning) Color.White else colors.signBackground
    val signBorder = when {
        isRadar -> Color(0xFFDC2626)
        isWarning -> Color(0xFFEF4444)
        else -> colors.signBorder
    }
    val signText = if (isWarning) Color.Black else colors.signText
    val haloColor = if (isRadar) Color(0xFFEF4444) else Color(0xFFF97316)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(sizeDp.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isWarning) {
                Canvas(modifier = Modifier.requiredSize((sizeDp * 1.48f).dp)) {
                    val baseRadius = (sizeDp.dp.toPx()) / 2f
                    val maxExpand = (size.minDimension / 2f - baseRadius).coerceAtLeast(1f)
                    val center = Offset(size.width / 2f, size.height / 2f)

                    val haloAlpha = (0.34f + 0.16f * kotlin.math.sin(pulsePhase * 2.0 * Math.PI).toFloat())
                        .coerceIn(0.16f, 0.52f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                haloColor.copy(alpha = haloAlpha),
                                haloColor.copy(alpha = haloAlpha * 0.45f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = baseRadius + maxExpand
                        ),
                        radius = baseRadius + maxExpand,
                        center = center
                    )

                    fun drawRing(progress: Float) {
                        val eased = 1f - (1f - progress) * (1f - progress)
                        val ringRadius = baseRadius + eased * maxExpand
                        val alpha = (1f - progress) * if (isRadar) 0.90f else 0.72f
                        val strokeWidth = (sizeDp * 0.045f).dp.toPx() * (1f - progress * 0.4f)
                        drawCircle(
                            color = haloColor.copy(alpha = alpha.coerceIn(0f, 1f)),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = strokeWidth)
                        )
                    }

                    drawRing(pulsePhase)
                    drawRing((pulsePhase + 0.5f) % 1f)
                }
            }

            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
                    .background(signBg)
                    .border(width = (sizeDp * 0.11f).dp, color = signBorder, shape = CircleShape)
                    .rgbField(ThemeField.SIGN, RgbPart.BACKGROUND),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = limitKmh?.toString() ?: "--",
                    color = signText,
                    fontSize = (sizeDp * if ((limitKmh ?: 0) >= 100) 0.32f else 0.36f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    modifier = Modifier.rgbField(ThemeField.SIGN, RgbPart.TEXT)
                )
            }
        }

        if (signExtension != SpeedLimitSignExtension.NONE) {
            Spacer(Modifier.height(if (sizeDp >= 100) 4.dp else 2.dp))
            val isConstruction = signExtension == SpeedLimitSignExtension.CONSTRUCTION
            val extBg = if (isConstruction) Color(0xFFFACC15) else Color(0xFF2563EB)
            val extFg = if (isConstruction) Color(0xFF111827) else Color.White
            val extBorder = if (isConstruction) Color(0xFF111827) else Color(0xFF93C5FD)
            val labelText = buildString {
                append(if (sizeDp < 60) {
                    if (isConstruction) "BAUST." else "KORR."
                } else {
                    signExtension.shortBadgeDe
                })
                if (sizeDp >= 100 && !extensionDetailText.isNullOrBlank()) {
                    append(" · ")
                    append(extensionDetailText)
                }
            }
            Surface(
                shape = RoundedCornerShape(if (sizeDp >= 100) 8.dp else 5.dp),
                color = extBg,
                border = BorderStroke(if (sizeDp >= 100) 1.5.dp else 1.dp, extBorder)
            ) {
                Text(
                    text = labelText,
                    color = extFg,
                    fontSize = (if (sizeDp >= 100) 12 else if (sizeDp >= 60) 9 else 8).sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    modifier = Modifier.padding(
                        horizontal = if (sizeDp >= 100) 10.dp else 5.dp,
                        vertical = if (sizeDp >= 100) 3.dp else 1.dp
                    )
                )
            }
        }
    }
}

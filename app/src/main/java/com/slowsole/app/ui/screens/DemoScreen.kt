package com.slowsole.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.simulation.DemoSimulationState
import com.slowsole.app.simulation.DemoTrackPoint
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import com.slowsole.app.voice.VoicePipelineState
import com.slowsole.app.voice.VoiceStage
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DemoScreen(
    demoState: DemoSimulationState,
    trackSamples: List<DemoTrackPoint>,
    voiceState: VoicePipelineState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onRewind300m: () -> Unit,
    onToggleAutopilot: (Boolean) -> Unit,
    onManualSpeedChange: (Float) -> Unit,
    onToggleRealAlerts: (Boolean) -> Unit,
    onStartDemoVoiceStandby: () -> Unit,
    onStopVoiceStandby: () -> Unit,
    onTriggerDemoMicOnce: () -> Unit,
    onSubmitTextCommand: (String) -> Unit
) {
    val scroll = rememberScrollState()
    val colors = slowSoleColors
    var commandText by rememberSaveable {
        mutableStateOf("Hey Radar mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 km/h")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Teststrecke",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "6,2-km-Rundkurs mit 50/70/100/80/50-Zonen und festen & mobilen Radaren – testet Warnungen, Overlay, Ton und Sprache ohne Auto.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Live Track Canvas Visualization
        val borderColor = when (demoState.warningLevel) {
            WarningLevel.RADAR_ALERT -> colors.alert
            WarningLevel.GENERAL_OVERSPEED -> colors.warning
            WarningLevel.NONE -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(2.dp, borderColor),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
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
                            text = "${demoState.currentSpeedKmh.roundToInt()} km/h",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            color = when (demoState.warningLevel) {
                                WarningLevel.RADAR_ALERT -> colors.alert
                                WarningLevel.GENERAL_OVERSPEED -> colors.warning
                                WarningLevel.NONE -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = "${demoState.currentZoneTitleDe} · ${demoState.distanceMeters.roundToInt()} / ${demoState.totalLengthMeters.roundToInt()} m",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SpeedLimitSignBadge(limitKmh = demoState.currentSpeedLimitKmh, sizeDp = 64)
                }

                Spacer(Modifier.height(10.dp))

                TestTrackCanvas(
                    trackSamples = trackSamples,
                    radars = demoState.trackRadars,
                    currentLat = demoState.currentLocation.latitude,
                    currentLon = demoState.currentLocation.longitude,
                    warningLevel = demoState.warningLevel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(185.dp)
                )

                Spacer(Modifier.height(8.dp))
                Text(
                    text = demoState.warningReason,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when (demoState.warningLevel) {
                        WarningLevel.RADAR_ALERT -> colors.alert
                        WarningLevel.GENERAL_OVERSPEED -> colors.warning
                        WarningLevel.NONE -> colors.ok
                    }
                )
                demoState.nearestRadar?.let { match ->
                    Text(
                        text = "Nächstes Radar: ${match.camera.label ?: match.camera.type.displayNameDe} in ${match.distanceMeters.roundToInt()} m · Limit ${match.camera.speedLimitKmh ?: "?"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Playback Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (demoState.isRunning) {
                Button(
                    onClick = onPause,
                    modifier = Modifier
                        .weight(1f)
                        .rgbField(ThemeField.WARNING, RgbPart.BACKGROUND),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.warning)
                ) {
                    Icon(Icons.Default.Pause, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Pause")
                }
            } else {
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .weight(1f)
                        .rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Start")
                }
            }
            FilledTonalButton(onClick = onRewind300m) {
                Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("-300 m", maxLines = 1)
            }
            OutlinedButton(
                onClick = onReset,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Teststrecke zurücksetzen", modifier = Modifier.size(18.dp))
            }
        }

        // Speed Control & Real Overlay Switch
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Autopilot (realistische Phasen)", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Testet automatisch Stufe 1, leises Passieren (≤5%) & Stufe 2 Radar-Alarm",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = demoState.autopilotEnabled, onCheckedChange = onToggleAutopilot)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Tempo: ${demoState.manualSpeedKmh.roundToInt()} km/h",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Limit: ${demoState.currentSpeedLimitKmh} km/h",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Slider(
                    value = demoState.manualSpeedKmh,
                    onValueChange = onManualSpeedChange,
                    valueRange = 0f..150f
                )

                val limit = demoState.currentSpeedLimitKmh
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(onClick = { onManualSpeedChange(0f) }, label = { Text("0 (Ampel)") })
                    AssistChip(onClick = { onManualSpeedChange(limit.toFloat()) }, label = { Text("Limit ($limit)") })
                    AssistChip(onClick = { onManualSpeedChange((limit * 1.04f).roundToInt().toFloat()) }, label = { Text("+4% (ruhig)") })
                    AssistChip(onClick = { onManualSpeedChange((limit * 1.08f).roundToInt().toFloat()) }, label = { Text("+8% (Radar)") })
                    AssistChip(onClick = { onManualSpeedChange((limit * 1.15f).roundToInt().toFloat()) }, label = { Text("+15% (Stufe 1)") })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Echtes Overlay, Ton & Vibration auslösen", fontWeight = FontWeight.Medium)
                        Text(
                            "Zeigt das echte blinkende Warn-Schild über allen Apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = demoState.useRealOverlayAndAlerts, onCheckedChange = onToggleRealAlerts)
                }
            }
        }

        // Add New Unregistered Radar on Test Track (Voice & Text Test)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Radar auf Teststrecke melden",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "„Hey Radar“ testen – danach „-300 m“ tippen und erneut vorbeifahren. (${demoState.userAddedRadarCount} hinzugefügt)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val standbyActive = voiceState.stage == VoiceStage.STANDBY_OFFLINE_WAKEWORD
                    val voiceButtonPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    FilledTonalButton(
                        onClick = { if (standbyActive) onStopVoiceStandby() else onStartDemoVoiceStandby() },
                        modifier = Modifier.weight(1f),
                        contentPadding = voiceButtonPadding
                    ) {
                        Icon(Icons.Default.Hearing, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (standbyActive) "Hey Radar aus" else "Hey Radar an", maxLines = 1)
                    }
                    Button(
                        onClick = onTriggerDemoMicOnce,
                        modifier = Modifier.weight(1f),
                        contentPadding = voiceButtonPadding
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Einsprechen", maxLines = 1)
                    }
                }

                Text(
                    text = "Sprach-Status: ${voiceState.statusTextDe}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Sprachbefehl (Text)") },
                    maxLines = 3
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(
                        onClick = {
                            commandText = "Hey Radar mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 km/h"
                        },
                        label = { Text("Mobil vor 100m (100)") }
                    )
                    AssistChip(
                        onClick = {
                            commandText = "Hey Radar fester Blitzer in 200 Metern für 70 km/h"
                        },
                        label = { Text("Fest in 200m (70)") }
                    )
                    AssistChip(
                        onClick = {
                            commandText = "Hey Radar Ampelblitzer hier für 50"
                        },
                        label = { Text("Ampel hier (50)") }
                    )
                }

                Button(
                    onClick = { onSubmitTextCommand(commandText) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Befehl ausführen", maxLines = 1)
                }
            }
        }

        // Event Log
        if (demoState.eventLog.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Live-Protokoll",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    demoState.eventLog.take(8).forEach { entry ->
                        Text(
                            text = "• $entry",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TestTrackCanvas(
    trackSamples: List<DemoTrackPoint>,
    radars: List<RadarCamera>,
    currentLat: Double,
    currentLon: Double,
    warningLevel: WarningLevel,
    modifier: Modifier = Modifier
) {
    if (trackSamples.isEmpty()) return

    val minLat = trackSamples.minOf { it.latitude }
    val maxLat = trackSamples.maxOf { it.latitude }
    val minLon = trackSamples.minOf { it.longitude }
    val maxLon = trackSamples.maxOf { it.longitude }
    val colors = slowSoleColors
    val trackStrokeColor = colors.surfaceBorder

    Canvas(modifier = modifier) {
        val pad = 24f
        val drawW = (size.width - pad * 2).coerceAtLeast(1f)
        val drawH = (size.height - pad * 2).coerceAtLeast(1f)
        val latSpan = (maxLat - minLat).coerceAtLeast(1e-5)
        val lonSpan = (maxLon - minLon).coerceAtLeast(1e-5)

        fun toOffset(lat: Double, lon: Double): Offset {
            val x = pad + ((lon - minLon) / lonSpan).toFloat() * drawW
            val y = pad + (1f - ((lat - minLat) / latSpan).toFloat()) * drawH
            return Offset(x, y)
        }

        // Draw track loop
        val path = Path()
        trackSamples.forEachIndexed { index, pt ->
            val o = toOffset(pt.latitude, pt.longitude)
            if (index == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        path.close()
        drawPath(
            path = path,
            color = trackStrokeColor.copy(alpha = 0.55f),
            style = Stroke(width = 10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Draw radars on the loop
        for (cam in radars) {
            val pos = toOffset(cam.latitude, cam.longitude)
            val color = when {
                cam.id.startsWith("user_") -> colors.info
                cam.type == RadarType.MOBILE -> colors.warning
                else -> colors.alert
            }
            drawCircle(color = color.copy(alpha = 0.28f), radius = 16f, center = pos)
            drawCircle(color = color, radius = 8f, center = pos)
        }

        // Draw vehicle marker
        val carPos = toOffset(currentLat, currentLon)
        val carColor = when (warningLevel) {
            WarningLevel.RADAR_ALERT -> colors.alert
            WarningLevel.GENERAL_OVERSPEED -> colors.warning
            WarningLevel.NONE -> colors.primary
        }
        drawCircle(color = carColor.copy(alpha = 0.30f), radius = 22f, center = carPos)
        drawCircle(color = Color.White, radius = 11f, center = carPos)
        drawCircle(color = carColor, radius = 8f, center = carPos)
    }
}

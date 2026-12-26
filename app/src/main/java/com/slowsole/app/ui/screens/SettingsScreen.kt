package com.slowsole.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.slowsole.app.audio.AlertSoundCatalog
import com.slowsole.app.audio.SoundUrgency
import com.slowsole.app.data.settings.AudioOutputMode
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.ui.theme.SlowSoleGreen
import com.slowsole.app.ui.theme.SlowSoleRed
import com.slowsole.app.voice.VoskModelState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    voskModelState: VoskModelState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetGeneralThreshold: (Double) -> Unit,
    onSetRadarThreshold: (Double) -> Unit,
    onSetRadarDistance: (Double) -> Unit,
    onSetEnableOverlay: (Boolean) -> Unit,
    onSetEnableVibration: (Boolean) -> Unit,
    onSetEnableSound: (Boolean) -> Unit,
    onSetStage1Sound: (String) -> Unit,
    onSetStage2Sound: (String) -> Unit,
    onPreviewSound: (String) -> Unit,
    onSetAudioOutput: (AudioOutputMode) -> Unit,
    onTestAudioRouting: () -> Unit,
    onSetVoiceStandby: (Boolean) -> Unit,
    onSetDefaultRadarType: (RadarType) -> Unit,
    onDownloadVoskModel: () -> Unit,
    onDeleteVoskModel: () -> Unit,
    onSetAutoFetchOsm: (Boolean) -> Unit,
    onSetOsmSignature: (String) -> Unit
) {
    val scroll = rememberScrollState()
    var activeSoundStageTab by remember { mutableIntStateOf(1) } // 1 = Stufe 1, 2 = Stufe 2
    var signatureDraft by remember(settings.osmContributorSignature) {
        mutableStateOf(settings.osmContributorSignature)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Einstellungen",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // 1. Theme (Dark Mode Default + Light Mode)
        SettingsCard("Design & Darstellung") {
            Text(
                text = "Farbschema",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { onSetThemeMode(mode) },
                        label = { Text(mode.displayNameDe) }
                    )
                }
            }
        }

        // 2. Thresholds & Warning Zones
        SettingsCard("Warn-Schwellwerte (2 Stufen)") {
            Text(
                text = "Stufe 1 – Allgemeine Überschreitung: > ${settings.generalThresholdPercent.roundToInt()} %",
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = settings.generalThresholdPercent.toFloat(),
                onValueChange = { onSetGeneralThreshold(it.roundToInt().toDouble()) },
                valueRange = 0f..30f
            )

            Text(
                text = "Stufe 2 – Radar-Überschreitung: > ${settings.radarThresholdPercent.roundToInt()} %",
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Darunter (≤ ${settings.radarThresholdPercent.roundToInt()} %) bleibt SlowSole auch in der Radar-Zone ruhig.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = settings.radarThresholdPercent.toFloat(),
                onValueChange = { onSetRadarThreshold(it.roundToInt().toDouble()) },
                valueRange = 0f..20f
            )

            Text(
                text = "Radar-Warnabstand: ${settings.radarDistanceMeters.roundToInt()} m voraus",
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = settings.radarDistanceMeters.toFloat(),
                onValueChange = { onSetRadarDistance(((it / 50f).roundToInt() * 50).toDouble()) },
                valueRange = 200f..1500f
            )
        }

        // 3. Individual Warning Channels
        SettingsCard("Warn-Optionen (einzeln wählbar)") {
            ToggleRow(
                title = "Blinkendes Warn-Overlay",
                subtitle = "Im Normalbetrieb komplett unsichtbar; poppt nur bei Warnung auf",
                checked = settings.enableOverlay,
                onCheckedChange = onSetEnableOverlay
            )
            ToggleRow(
                title = "Vibration",
                subtitle = "Kurz bei Stufe 1, deutliches Dreifach-Muster bei Radar-Alarm",
                checked = settings.enableVibration,
                onCheckedChange = onSetEnableVibration
            )
            ToggleRow(
                title = "Ton / Sprachansage",
                subtitle = "Aktiviert die ausgewählten Signaltöne unten",
                checked = settings.enableSound,
                onCheckedChange = onSetEnableSound
            )
        }

        // 4. Audio Output (Bluetooth Car Stereo vs. Internal Phone Speaker)
        SettingsCard("Audio-Ausgang") {
            AudioOutputMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSetAudioOutput(mode) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.audioOutputMode == mode,
                        onClick = { onSetAudioOutput(mode) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mode.displayNameDe, fontWeight = FontWeight.SemiBold)
                        Text(
                            mode.subtitleDe,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = onTestAudioRouting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Audio-Ausgang jetzt testen")
            }
        }

        // 5. 12 Distinct Built-In Warning Sounds & German TTS Announcements (Separate for Stage 1 & Stage 2)
        SettingsCard("Warntöne & Sprachansagen") {
            Text(
                text = "12 Optionen – getrennt für beide Stufen wählbar, Lautsprecher-Symbol zum Probehören.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FilterChip(
                    selected = activeSoundStageTab == 1,
                    onClick = { activeSoundStageTab = 1 },
                    label = { Text("Stufe 1 (Allgemein)") }
                )
                FilterChip(
                    selected = activeSoundStageTab == 2,
                    onClick = { activeSoundStageTab = 2 },
                    label = { Text("Stufe 2 (Radar)") }
                )
            }

            val selectedId = if (activeSoundStageTab == 1) settings.stage1SoundId else settings.stage2SoundId
            val onSelect: (String) -> Unit = if (activeSoundStageTab == 1) onSetStage1Sound else onSetStage2Sound

            Spacer(Modifier.height(4.dp))
            AlertSoundCatalog.options.forEachIndexed { idx, option ->
                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(option.id) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedId == option.id,
                        onClick = { onSelect(option.id) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(option.titleDe, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${option.urgency.shortLabelDe()} · ${option.descriptionDe}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onPreviewSound(option.id) }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Probehören")
                    }
                }
            }
        }

        // 6. Two-Stage "Hey Radar" Offline Voice Standby & Vosk Model Manager
        SettingsCard("Spracheingabe „Hey Radar …“") {
            ToggleRow(
                title = "Sparsamer „Hey Radar“-Standby während der Fahrt",
                subtitle = "Außerhalb des Autos 100 % aus. Lauscht offline nur auf „Hey Radar“ und nimmt erst danach den Satz auf.",
                checked = settings.voiceStandbyEnabled,
                onCheckedChange = onSetVoiceStandby
            )

            Text(
                text = "Standard-Typ, wenn nicht angesagt:",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FilterChip(
                    selected = settings.defaultReportedRadarType == RadarType.MOBILE,
                    onClick = { onSetDefaultRadarType(RadarType.MOBILE) },
                    label = { Text("Mobil (24h)") }
                )
                FilterChip(
                    selected = settings.defaultReportedRadarType == RadarType.FIXED,
                    onClick = { onSetDefaultRadarType(RadarType.FIXED) },
                    label = { Text("Fest (OSM)") }
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Text("Offline-Sprachmodell (Deutsch, ~46 MB)", fontWeight = FontWeight.SemiBold)

            when (voskModelState) {
                is VoskModelState.NotInstalled -> {
                    Text(
                        text = "Für den sparsamen Offline-Standby („Hey Radar“ ohne Internet-Traffic) einmalig das kleine deutsche Sprachmodell laden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onDownloadVoskModel, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Offline-Modell laden (~46 MB)")
                    }
                }

                is VoskModelState.Downloading -> {
                    Text(
                        text = "Lädt herunter: ${voskModelState.progressPercent} % (${String.format("%.1f", voskModelState.downloadedMb)} MB)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    LinearProgressIndicator(
                        progress = { voskModelState.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is VoskModelState.Extracting -> {
                    Text("Entpacke Sprachmodell…", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                is VoskModelState.Ready -> {
                    Text(
                        text = "Offline-Modell installiert & einsatzbereit (0 % Cloud-Traffic im Standby).",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlowSoleGreen
                    )
                    OutlinedButton(onClick = onDeleteVoskModel) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Modell löschen")
                    }
                }

                is VoskModelState.Error -> {
                    Text(
                        text = "Fehler: ${voskModelState.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlowSoleRed
                    )
                    Button(onClick = onDownloadVoskModel, modifier = Modifier.fillMaxWidth()) {
                        Text("Erneut herunterladen")
                    }
                }
            }
        }

        // 7. OpenStreetMap Settings
        SettingsCard("OpenStreetMap (Tempolimits & feste Blitzer)") {
            ToggleRow(
                title = "Automatischer 15×15-km-Kachel-Abruf",
                subtitle = "Lädt Tempolimits & stationäre Blitzer automatisch und speichert sie lokal für Tunnel/Funklöcher",
                checked = settings.autoFetchOsmEnabled,
                onCheckedChange = onSetAutoFetchOsm
            )
            OutlinedTextField(
                value = signatureDraft,
                onValueChange = { signatureDraft = it },
                label = { Text("Signatur für OSM-Blitzer-Meldungen") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { onSetOsmSignature(signatureDraft) }
            ) {
                Text("Signatur speichern")
            }
        }
    }
}

private fun SoundUrgency.shortLabelDe(): String = when (this) {
    SoundUrgency.SUBTLE -> "Dezent"
    SoundUrgency.MODERATE -> "Hinweis"
    SoundUrgency.URGENT -> "Radar-Alarm"
    SoundUrgency.VOICE -> "Sprachansage"
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

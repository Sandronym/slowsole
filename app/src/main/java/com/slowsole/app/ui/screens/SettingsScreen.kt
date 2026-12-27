package com.slowsole.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.slowsole.app.audio.AlertSoundCatalog
import com.slowsole.app.audio.SoundUrgency
import com.slowsole.app.data.settings.AudioOutputMode
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.CarBluetoothDevice
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.ui.theme.SlowSoleAmber
import com.slowsole.app.ui.theme.SlowSoleGreen
import com.slowsole.app.ui.theme.SlowSoleRed
import com.slowsole.app.ui.util.PermissionAndSystemHelper
import com.slowsole.app.ui.util.S24PermissionChecklist
import com.slowsole.app.voice.VoskModelState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    pairedDevices: List<CarBluetoothDevice>,
    voskModelState: VoskModelState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAutoStartOnBluetooth: (Boolean) -> Unit,
    onToggleCarDevice: (CarBluetoothDevice) -> Unit,
    onRefreshStatus: () -> Unit,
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
    val context = LocalContext.current
    val scroll = rememberScrollState()
    var activeSoundStageTab by remember { mutableIntStateOf(1) } // 1 = Stufe 1, 2 = Stufe 2
    var signatureDraft by remember(settings.osmContributorSignature) {
        mutableStateOf(settings.osmContributorSignature)
    }
    var showCarsDialog by remember { mutableStateOf(false) }
    var showPermissionsDialog by remember { mutableStateOf(false) }
    var showBatteryDialog by remember { mutableStateOf(false) }
    var showGeminiDialog by remember { mutableStateOf(false) }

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
        Text(
            text = "Einstellungen",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // 1. Design: Dark/Light toggle + System checkbox
        SettingsCard("Design & Darstellung") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Dunkles Design", fontWeight = FontWeight.SemiBold)
                    Text(
                        text = when (settings.themeMode) {
                            ThemeMode.DARK -> "Dunkel aktiv"
                            ThemeMode.LIGHT -> "Hell aktiv"
                            ThemeMode.SYSTEM -> "Systemdesign überschreibt die Auswahl"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.themeMode == ThemeMode.DARK,
                    enabled = settings.themeMode != ThemeMode.SYSTEM,
                    onCheckedChange = { dark ->
                        onSetThemeMode(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                    }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onSetThemeMode(
                            if (settings.themeMode == ThemeMode.SYSTEM) ThemeMode.DARK else ThemeMode.SYSTEM
                        )
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = settings.themeMode == ThemeMode.SYSTEM,
                    onCheckedChange = { useSystem ->
                        onSetThemeMode(if (useSystem) ThemeMode.SYSTEM else ThemeMode.DARK)
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Systemdesign verwenden", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Übernimmt Hell/Dunkel automatisch vom S24",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Integrated Auto-Start + Car Bluetooth Selection
        SettingsCard("Auto-Start per Bluetooth") {
            ToggleRow(
                title = "Autostart bei Bluetooth-Verbindung",
                subtitle = "Startet SlowSole automatisch beim Verbinden eines gewählten Autos und stoppt beim Trennen.",
                checked = settings.autoStartOnBluetoothEnabled,
                onCheckedChange = onSetAutoStartOnBluetooth
            )

            Text(
                text = if (settings.autoStartOnBluetoothEnabled) {
                    "Gewählte Autos – antippen zum Ändern:"
                } else {
                    "Gewählte Autos (ausgegraut, weil Autostart aus ist):"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (settings.savedCarDevices.isEmpty()) {
                    CarDeviceBadge(
                        name = "Kein Auto gewählt – antippen",
                        active = settings.autoStartOnBluetoothEnabled,
                        onClick = {
                            onRefreshStatus()
                            showCarsDialog = true
                        }
                    )
                } else {
                    settings.savedCarDevices.forEach { car ->
                        CarDeviceBadge(
                            name = car.name,
                            active = settings.autoStartOnBluetoothEnabled,
                            onClick = {
                                onRefreshStatus()
                                showCarsDialog = true
                            }
                        )
                    }
                }
            }

            if (!permissions.bluetoothConnect) {
                Text(
                    text = "Für die Anzeige gekoppelter Autos wird Bluetooth-Zugriff benötigt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlowSoleAmber
                )
            }
        }

        // 2b. Optional Gemini automation via AccessibilityService
        CompactEntryCard(
            icon = Icons.Default.AutoAwesome,
            iconTint = if (permissions.geminiAccessibilityEnabled) SlowSoleGreen else SlowSoleAmber,
            title = "Gemini-Automatik",
            subtitle = if (permissions.geminiAccessibilityEnabled) {
                "Aktiv – „Neuer Radar …“ im Gemini-Fenster wird automatisch gemeldet"
            } else {
                "Nicht aktiv – Bedienungshilfe aktivieren"
            },
            subtitleColor = if (permissions.geminiAccessibilityEnabled) SlowSoleGreen else SlowSoleAmber,
            onClick = {
                onRefreshStatus()
                showGeminiDialog = true
            }
        )

        // 3. Permissions collapsed into a single entry that opens a dialog
        val missingPermissions = listOf(
            permissions.fineLocation,
            permissions.backgroundLocation,
            permissions.bluetoothConnect,
            permissions.overlayPermission,
            permissions.postNotifications,
            permissions.recordAudio
        ).count { !it }

        CompactEntryCard(
            icon = Icons.Default.Lock,
            iconTint = if (missingPermissions == 0) SlowSoleGreen else SlowSoleAmber,
            title = "Berechtigungen",
            subtitle = if (missingPermissions == 0) {
                "Alle Freigaben erteilt"
            } else {
                "$missingPermissions von 6 Freigaben offen"
            },
            subtitleColor = if (missingPermissions == 0) SlowSoleGreen else SlowSoleAmber,
            onClick = {
                onRefreshStatus()
                showPermissionsDialog = true
            }
        )

        // 4. Battery optimization collapsed into a single entry with sub-dialog
        CompactEntryCard(
            icon = Icons.Default.BatteryChargingFull,
            iconTint = if (permissions.batteryOptimizationIgnored) SlowSoleGreen else SlowSoleAmber,
            title = "Akku & „Tiefer Standby“",
            subtitle = if (permissions.batteryOptimizationIgnored) {
                "Nicht eingeschränkt – Start per Bluetooth zuverlässig"
            } else {
                "Noch optimiert – Autostart kann blockiert werden"
            },
            subtitleColor = if (permissions.batteryOptimizationIgnored) SlowSoleGreen else SlowSoleAmber,
            onClick = {
                onRefreshStatus()
                showBatteryDialog = true
            }
        )

        // 5. Thresholds & Warning Zones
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

        // 6. Individual Warning Channels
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

        // 7. Audio Output (Bluetooth Car Stereo vs. Internal Phone Speaker)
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

        // 8. 12 Distinct Built-In Warning Sounds & German TTS Announcements (Separate for Stage 1 & Stage 2)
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

        // 9. Two-Stage "Hey Radar" Offline Voice Standby & Vosk Model Manager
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

        // 10. OpenStreetMap Settings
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

    // --- Auto Bluetooth selection dialog ---
    if (showCarsDialog) {
        AlertDialog(
            onDismissRequest = { showCarsDialog = false },
            title = { Text("Auto-Bluetooth wählen") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Beim Verbinden mit einem angehakten Gerät startet SlowSole automatisch – beim Trennen stoppt es.",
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
                        OutlinedButton(
                            onClick = { PermissionAndSystemHelper.openBluetoothSettings(context) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Bluetooth-Einstellungen öffnen", maxLines = 1)
                        }
                    } else {
                        pairedDevices.forEachIndexed { idx, device ->
                            val isSelected = settings.savedCarDevices.any {
                                it.address.equals(device.address, ignoreCase = true) ||
                                    it.name.equals(device.name, ignoreCase = true)
                            }
                            if (idx > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleCarDevice(device) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = isSelected, onCheckedChange = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isSelected) "Ausgewählt" else "Antippen zum Auswählen",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSelected) SlowSoleGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCarsDialog = false }) { Text("Fertig") }
            }
        )
    }

    // --- Gemini automation dialog ---
    if (showGeminiDialog) {
        AlertDialog(
            onDismissRequest = { showGeminiDialog = false },
            title = { Text("Gemini-Automatik") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (permissions.geminiAccessibilityEnabled) {
                            "Aktiv. SlowSole liest im Gemini-Fenster nur Sätze wie „Neuer Radar in 100 m für 100 km/h“ oder „Neuer Blitzer vor 100 m für 100 km/h“ und meldet sie während einer laufenden Fahrt automatisch."
                        } else {
                            "Inaktiv. Aktiviere SlowSole unter Android-Einstellungen → Bedienungshilfen (bzw. „Bildschirmleser“). Dann werden „Neuer Radar …“-Ansagen im Gemini-Fenster automatisch gemeldet – ohne Teilen-Menü."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (permissions.geminiAccessibilityEnabled) SlowSoleGreen
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Hinweise:\n• Funktioniert nur während einer aktiven Fahrt mit GPS-Position.\n• Es werden keine anderen Texte gespeichert oder gesendet.\n• Bei per APK installierten Apps ggf. zuerst in App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“ erlauben.\n• SlowSole liest den Befehl direkt; Geminis Teilen-Button muss nicht gedrückt werden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { PermissionAndSystemHelper.openAccessibilitySettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (permissions.geminiAccessibilityEnabled) "Bedienungshilfen prüfen"
                            else "Bedienungshilfe aktivieren",
                            maxLines = 1
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGeminiDialog = false }) { Text("Schließen") }
            }
        )
    }

    // --- Permissions dialog ---
    if (showPermissionsDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionsDialog = false },
            title = { Text("Berechtigungen") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 500.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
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
                        description = "Damit SlowSole auch in der Tasche startet.",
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
            },
            confirmButton = {
                TextButton(onClick = { showPermissionsDialog = false }) { Text("Fertig") }
            }
        )
    }

    // --- Battery / Deep Standby sub-dialog ---
    if (showBatteryDialog) {
        AlertDialog(
            onDismissRequest = { showBatteryDialog = false },
            title = { Text("Akku & „Tiefer Standby“") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (permissions.batteryOptimizationIgnored) {
                            "Perfekt! SlowSole ist von der Akku-Optimierung ausgenommen und startet zuverlässig per Bluetooth."
                        } else {
                            "One UI schickt Apps sonst in den „Tiefen Standby“ und blockiert den Bluetooth-Autostart."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (permissions.batteryOptimizationIgnored) SlowSoleGreen else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "So gehst du auf dem Galaxy S24 vor:\n1. „Akku-Ausnahme aktivieren“ antippen und zulassen.\n2. Alternativ App-Info öffnen → Akku → „Nicht eingeschränkt“ wählen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
            },
            confirmButton = {
                TextButton(onClick = { showBatteryDialog = false }) { Text("Schließen") }
            }
        )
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
private fun CompactEntryCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    title: String,
    subtitle: String,
    subtitleColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CarDeviceBadge(
    name: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        },
        contentColor = if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (active) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Bluetooth,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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

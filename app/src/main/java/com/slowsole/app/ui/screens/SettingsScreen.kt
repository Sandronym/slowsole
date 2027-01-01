package com.slowsole.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.slowsole.app.tools.CalendarBridgeStatus
import com.slowsole.app.tools.CalendarCommandParser
import com.slowsole.app.ui.theme.RegisterRgbScroll
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.rgbAction
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import com.slowsole.app.ui.theme.slowGlass
import com.slowsole.app.ui.util.PermissionAndSystemHelper
import com.slowsole.app.ui.util.S24PermissionChecklist
import kotlin.math.roundToInt

private enum class SettingsDialog {
    DESIGN, AUTO, CARS, WARNINGS, AUDIO, CALENDAR_BRIDGE, PERMISSIONS, BATTERY, OSM
}

private data class InfoContent(val title: String, val text: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    pairedDevices: List<CarBluetoothDevice>,
    calendarBridgeStatus: CalendarBridgeStatus,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAutoStartOnBluetooth: (Boolean) -> Unit,
    onToggleCarDevice: (CarBluetoothDevice) -> Unit,
    onRefreshStatus: () -> Unit,
    onSetGeneralThreshold: (Double) -> Unit,
    onSetRadarThreshold: (Double) -> Unit,
    onSetRadarDistance: (Double) -> Unit,
    onSetEnableOverlay: (Boolean) -> Unit,
    onSetAlwaysOnDimmedSignOverlay: (Boolean) -> Unit,
    onSetEnableVibration: (Boolean) -> Unit,
    onSetEnableSound: (Boolean) -> Unit,
    onSetStage1Sound: (String) -> Unit,
    onSetStage2Sound: (String) -> Unit,
    onPreviewSound: (String) -> Unit,
    onSetAudioOutput: (AudioOutputMode) -> Unit,
    onTestAudioRouting: () -> Unit,
    onSetCalendarBridgeEnabled: (Boolean) -> Unit,
    onSetCalendarBridgeAutoDelete: (Boolean) -> Unit,
    onSetDefaultConstructionLength: (Double) -> Unit,
    onScanCalendarNow: () -> Unit,
    onShowNotice: (String) -> Unit,
    onSetAutoFetchOsm: (Boolean) -> Unit,
    onSetAllowOsmSubmissions: (Boolean) -> Unit,
    onSetOsmSignature: (String) -> Unit,
    onSetShowDemoTab: (Boolean) -> Unit,
    onSetRgbModeEnabled: (Boolean) -> Unit,
    onSetHausmeisterEnabled: (Boolean) -> Unit,
    onExitRgbMode: () -> Unit,
    onResetThemePalettes: () -> Unit
) {
    val colors = slowSoleColors
    val neutralScheme = MaterialTheme.colorScheme.copy(
        primary = colors.neutral,
        onPrimary = colors.onNeutral,
        primaryContainer = colors.neutral,
        onPrimaryContainer = colors.onNeutral,
        secondary = colors.neutral,
        onSecondary = colors.onNeutral,
        secondaryContainer = colors.neutral,
        onSecondaryContainer = colors.onNeutral,
        tertiary = colors.neutral,
        onTertiary = colors.onNeutral,
        surfaceVariant = colors.neutral,
        onSurfaceVariant = colors.onNeutral,
        outline = colors.neutralBorder,
        outlineVariant = colors.neutralBorder.copy(alpha = 0.55f)
    )
    MaterialTheme(colorScheme = neutralScheme) {
        SettingsScreenContent(
            settings = settings,
            permissions = permissions,
            pairedDevices = pairedDevices,
            calendarBridgeStatus = calendarBridgeStatus,
            onSetThemeMode = onSetThemeMode,
            onSetAutoStartOnBluetooth = onSetAutoStartOnBluetooth,
            onToggleCarDevice = onToggleCarDevice,
            onRefreshStatus = onRefreshStatus,
            onSetGeneralThreshold = onSetGeneralThreshold,
            onSetRadarThreshold = onSetRadarThreshold,
            onSetRadarDistance = onSetRadarDistance,
            onSetEnableOverlay = onSetEnableOverlay,
            onSetAlwaysOnDimmedSignOverlay = onSetAlwaysOnDimmedSignOverlay,
            onSetEnableVibration = onSetEnableVibration,
            onSetEnableSound = onSetEnableSound,
            onSetStage1Sound = onSetStage1Sound,
            onSetStage2Sound = onSetStage2Sound,
            onPreviewSound = onPreviewSound,
            onSetAudioOutput = onSetAudioOutput,
            onTestAudioRouting = onTestAudioRouting,
            onSetCalendarBridgeEnabled = onSetCalendarBridgeEnabled,
            onSetCalendarBridgeAutoDelete = onSetCalendarBridgeAutoDelete,
            onSetDefaultConstructionLength = onSetDefaultConstructionLength,
            onScanCalendarNow = onScanCalendarNow,
            onShowNotice = onShowNotice,
            onSetAutoFetchOsm = onSetAutoFetchOsm,
            onSetAllowOsmSubmissions = onSetAllowOsmSubmissions,
            onSetOsmSignature = onSetOsmSignature,
            onSetShowDemoTab = onSetShowDemoTab,
            onSetRgbModeEnabled = onSetRgbModeEnabled,
            onSetHausmeisterEnabled = onSetHausmeisterEnabled,
            onExitRgbMode = onExitRgbMode,
            onResetThemePalettes = onResetThemePalettes
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreenContent(
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    pairedDevices: List<CarBluetoothDevice>,
    calendarBridgeStatus: CalendarBridgeStatus,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAutoStartOnBluetooth: (Boolean) -> Unit,
    onToggleCarDevice: (CarBluetoothDevice) -> Unit,
    onRefreshStatus: () -> Unit,
    onSetGeneralThreshold: (Double) -> Unit,
    onSetRadarThreshold: (Double) -> Unit,
    onSetRadarDistance: (Double) -> Unit,
    onSetEnableOverlay: (Boolean) -> Unit,
    onSetAlwaysOnDimmedSignOverlay: (Boolean) -> Unit,
    onSetEnableVibration: (Boolean) -> Unit,
    onSetEnableSound: (Boolean) -> Unit,
    onSetStage1Sound: (String) -> Unit,
    onSetStage2Sound: (String) -> Unit,
    onPreviewSound: (String) -> Unit,
    onSetAudioOutput: (AudioOutputMode) -> Unit,
    onTestAudioRouting: () -> Unit,
    onSetCalendarBridgeEnabled: (Boolean) -> Unit,
    onSetCalendarBridgeAutoDelete: (Boolean) -> Unit,
    onSetDefaultConstructionLength: (Double) -> Unit,
    onScanCalendarNow: () -> Unit,
    onShowNotice: (String) -> Unit,
    onSetAutoFetchOsm: (Boolean) -> Unit,
    onSetAllowOsmSubmissions: (Boolean) -> Unit,
    onSetOsmSignature: (String) -> Unit,
    onSetShowDemoTab: (Boolean) -> Unit,
    onSetRgbModeEnabled: (Boolean) -> Unit,
    onSetHausmeisterEnabled: (Boolean) -> Unit,
    onExitRgbMode: () -> Unit,
    onResetThemePalettes: () -> Unit
) {
    val context = LocalContext.current
    val colors = slowSoleColors
    val scroll = rememberScrollState()
    RegisterRgbScroll(scroll)
    var activeDialog by remember { mutableStateOf<SettingsDialog?>(null) }
    var infoDialog by remember { mutableStateOf<InfoContent?>(null) }
    var activeSoundStageTab by remember { mutableIntStateOf(1) }
    var signatureDraft by remember(settings.osmContributorSignature) {
        mutableStateOf(settings.osmContributorSignature)
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { onRefreshStatus() }
    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshStatus() }

    val missingPermissions = listOf(
        permissions.fineLocation,
        permissions.backgroundLocation,
        permissions.bluetoothConnect,
        permissions.overlayPermission,
        permissions.postNotifications
    ).count { !it }

    val themeLabel = when (settings.themeMode) {
        ThemeMode.DARK -> "Dunkel"
        ThemeMode.LIGHT -> "Hell"
        ThemeMode.SYSTEM -> "System"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Optionen",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.Palette,
            title = "Darstellung",
            subtitle = "$themeLabel · Demo-Tab ${if (settings.showDemoTab) "an" else "aus"}",
            onClick = { activeDialog = SettingsDialog.DESIGN },
            info = InfoContent(
                "Darstellung",
                "Dunkles oder helles Design wählen, Systemdesign automatisch übernehmen, den Demo-Tab ein- oder ausblenden und RGB-Farben zurücksetzen."
            ),
            onInfo = { infoDialog = it }
        )
        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.Bluetooth,
            title = "Auto & Bluetooth",
            subtitle = "Autostart ${if (settings.autoStartOnBluetoothEnabled) "an" else "aus"} · ${settings.savedCarDevices.size} Auto(s)",
            onClick = { activeDialog = SettingsDialog.AUTO },
            info = InfoContent(
                "Auto-Start per Bluetooth",
                "SlowSole startet automatisch, sobald ein ausgewähltes Auto-Bluetooth-Gerät verbindet, und stoppt zuverlässig beim Trennen. " +
                    "Die Geräte werden über Name und gespeicherte Bluetooth-Adresse abgeglichen."
            ),
            onInfo = { infoDialog = it }
        )
        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.Speed,
            title = "Warnungen",
            subtitle = "${settings.generalThresholdPercent.roundToInt()} % · ${settings.radarThresholdPercent.roundToInt()} % Radar",
            onClick = { activeDialog = SettingsDialog.WARNINGS },
            info = InfoContent(
                "Warn-Schwellwerte & Kanäle",
                "Stufe 1 warnt ab einer allgemeinen Überschreitung des Tempolimits (Standard > 10 %). " +
                    "Stufe 2 warnt vor Radaren im eingestellten Abstand, sobald die Überschreitung über dem Radar-Schwellwert liegt (Standard > 5 %), " +
                    "und bleibt bei ≤ 5 % ruhig. Zusätzlich lassen sich blinkendes Overlay, Vibration und Ton/Sprachansage einzeln schalten."
            ),
            onInfo = { infoDialog = it }
        )
        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            title = "Töne & Audio",
            subtitle = audioSummary(settings),
            onClick = { activeDialog = SettingsDialog.AUDIO },
            info = InfoContent(
                "Warntöne & Audio-Ausgang",
                buildString {
                    append("Audio-Ausgang: Autoradio (Bluetooth-Medienkanal) oder direkt der Handy-Lautsprecher, auch bei verbundenem Bluetooth.\n\n")
                    append("12 Warntöne & deutsche Sprachansagen, getrennt für Stufe 1 und Stufe 2 wählbar:\n")
                    AlertSoundCatalog.options.forEach { option ->
                        append("• ${option.titleDe} (${option.urgency.shortLabelDe()}): ${option.descriptionDe}\n")
                    }
                }
            ),
            onInfo = { infoDialog = it }
        )
        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.CalendarMonth,
            title = "OK Google & Kalender",
            subtitle = when {
                !settings.calendarBridgeEnabled -> "Ausgeschaltet"
                !permissions.calendarReadWrite -> "Kalender-Freigabe fehlt"
                else -> "Aktiv · Auto-Löschen ${if (settings.calendarBridgeAutoDelete) "an" else "aus"} · ${calendarBridgeStatus.processedCount} verarbeitet"
            },
            onClick = { activeDialog = SettingsDialog.CALENDAR_BRIDGE },
            info = InfoContent(
                "OK Google über Kalender-Zwischenbote",
                "Gemini legt bei „OK Google, Blitzer …“ oder „Baustelle 80 für 2 km“ im lokalen @Samsung Kalender einen stillen Hilfstermin für übermorgen 03:00 Uhr (ohne Erinnerung) mit Titel [SlowSole] … an.\n\n" +
                    "Übermorgen liegt immer im Sync-Fenster und doch > 48 Std. voraus – daher klingelt der Kalender nie und SlowSole erkennt & löscht den Eintrag sofort."
            ),
            onInfo = { infoDialog = it }
        )
        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.Lock,
            title = "Berechtigungen",
            subtitle = if (missingPermissions == 0) "Alle erteilt" else "$missingPermissions von 5 offen",
            onClick = { activeDialog = SettingsDialog.PERMISSIONS },
            info = InfoContent(
                "Berechtigungen",
                "Benötigt werden: Genauer Standort und Standort „Immer zulassen“ für die Fahrt und den Autostart, " +
                    "Bluetooth-Zugriff für die Geräteerkennung, „Über anderen Apps einblenden“ für das Warnschild " +
                    "und Benachrichtigungen für die Statusanzeige."
            ),
            onInfo = { infoDialog = it }
        )
        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.BatteryChargingFull,
            title = "Akku & Standby",
            subtitle = if (permissions.batteryOptimizationIgnored) "Nicht eingeschränkt" else "Optimiert – prüfen",
            onClick = { activeDialog = SettingsDialog.BATTERY },
            info = InfoContent(
                "Akku & „Tiefer Standby“",
                "One UI versetzt ungenutzte Apps in den „Tiefen Standby“ und blockiert dann den Bluetooth-Autostart. " +
                    "SlowSole sollte von der Akku-Optimierung ausgenommen sein. Auf dem S24: Einstellungen → Akku → Hintergrundnutzungslimits → Nie in den Ruhezustand versetzte Apps."
            ),
            onInfo = { infoDialog = it }
        )

        SettingsTile(
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.Map,
            title = "OpenStreetMap",
            subtitle = buildString {
                append(if (settings.autoFetchOsmEnabled) "Kacheln automatisch" else "Kachel-Abruf aus")
                append(" · OSM-Upload ")
                append(if (settings.allowOsmSubmissions) "an" else "aus")
            },
            onClick = { activeDialog = SettingsDialog.OSM },
            info = InfoContent(
                "OpenStreetMap",
                "Lesezugriff: Tempolimits und feste Blitzer werden in ca. 15×15-km-Kacheln über die Overpass API geladen und lokal in Room gespeichert, " +
                    "damit Tunnel und Funklöcher zuverlässig überbrückt werden.\n\n" +
                    "Schreibzugriff (standardmäßig aus): Nur wenn „Feste Blitzer an OpenStreetMap senden“ eingeschaltet ist, " +
                    "werden eigene feste Meldungen als OSM-Hinweis übermittelt; ohne Netz landen sie in der Warteschlange. " +
                    "Bei ausgeschaltetem Upload bleiben alle Meldungen ausschließlich lokal. Die Signatur erscheint an deinen OSM-Beiträgen."
            ),
            onInfo = { infoDialog = it }
        )

        // RGB mode control at the very bottom; stays reachable while everything else is inactive.
        RgbModeCard(
            active = settings.rgbModeEnabled,
            onStart = { onSetRgbModeEnabled(true) },
            onExit = onExitRgbMode,
            onInfo = {
                infoDialog = InfoContent(
                    "RGB-Modus",
                    "Im RGB-Modus sind alle Oberflächen, Texte, Hintergründe, Rahmen und Icons inaktiv. " +
                        "Tippe auf eine Fläche oder ein Element, um deren Farbfeld im RGB-Fenster zu ändern. " +
                        "Tabs bleiben sichtbar und werden per Wischen gewechselt. " +
                        "Jedes Feld ist an einen Hue-Wert gebunden; Rahmen, Hintergrund, Text und Icon unterscheiden sich nur in Sättigung und Helligkeit. " +
                        "Für Buttons gibt es die Presets Primär, Sekundär, Neutral, Inaktiv und ein unabhängiges Custom-Feld. " +
                        "Schilder haben ein eigenes Farbfeld mit frei wählbaren Farben. " +
                        "Beenden und speichern kannst du hier über den Button."
                )
            }
        )
    }

    when (activeDialog) {
        SettingsDialog.DESIGN -> SettingsDialogFrame(
            title = "Darstellung",
            info = InfoContent(
                "Darstellung",
                "Design, Demo-Tab und RGB-Farben. RGB beendet und speichert die Farben weiterhin über die RGB-Karte in den Optionen."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (settings.themeMode == ThemeMode.SYSTEM) "Design (System aktiv)" else "Dunkles Design",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    colors = primarySwitchColors(),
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
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    colors = primaryCheckboxColors(),
                    checked = settings.themeMode == ThemeMode.SYSTEM,
                    onCheckedChange = { useSystem ->
                        onSetThemeMode(if (useSystem) ThemeMode.SYSTEM else ThemeMode.DARK)
                    }
                )
                Text("Systemdesign verwenden", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                InfoIcon {
                    infoDialog = InfoContent(
                        "Systemdesign",
                        "Übernimmt Hell/Dunkel automatisch von den S24-Systemeinstellungen. Die manuelle Dunkel/Hell-Auswahl ist dann deaktiviert."
                    )
                }
            }
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.4f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Demo-Tab anzeigen", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(
                    colors = primarySwitchColors(),
                    checked = settings.showDemoTab,
                    onCheckedChange = onSetShowDemoTab
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hausmeister-Symbol anzeigen", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Switch(
                    colors = primarySwitchColors(),
                    checked = settings.hausmeisterEnabled,
                    onCheckedChange = onSetHausmeisterEnabled
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("RGB-Farben", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = onResetThemePalettes,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Zurücksetzen", maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("RGB-Modus", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Button(
                    onClick = { activeDialog = null; onSetRgbModeEnabled(true) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Starten", maxLines = 1)
                }
            }
        }

        SettingsDialog.AUTO -> SettingsDialogFrame(
            title = "Auto & Bluetooth",
            info = InfoContent(
                "Auto-Start per Bluetooth",
                "SlowSole startet beim Verbinden eines gewählten Autos automatisch und beendet die Überwachung beim Trennen vollständig. " +
                    "Es werden keine dauerhaften WakeLocks gesetzt. Der Abgleich nutzt Name und gespeicherte Adresse."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Autostart bei Bluetooth-Verbindung",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    colors = primarySwitchColors(),
                    checked = settings.autoStartOnBluetoothEnabled,
                    onCheckedChange = onSetAutoStartOnBluetooth
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (settings.savedCarDevices.isEmpty()) {
                    CarDeviceBadge(
                        name = "Auto wählen",
                        active = settings.autoStartOnBluetoothEnabled,
                        onClick = {
                            onRefreshStatus()
                            activeDialog = SettingsDialog.CARS
                        }
                    )
                } else {
                    settings.savedCarDevices.forEach { car ->
                        CarDeviceBadge(
                            name = car.name,
                            active = settings.autoStartOnBluetoothEnabled,
                            onClick = {
                                onRefreshStatus()
                                activeDialog = SettingsDialog.CARS
                            }
                        )
                    }
                }
            }
            if (!permissions.bluetoothConnect) {
                Text(
                    text = "Für die Anzeige gekoppelter Autos wird Bluetooth-Zugriff benötigt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warningText
                )
            }
            OutlinedButton(
                onClick = {
                    onRefreshStatus()
                    activeDialog = SettingsDialog.CARS
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Auto-Bluetooth-Geräte wählen", maxLines = 1)
            }
        }

        SettingsDialog.CARS -> CarsDialog(
            settings = settings,
            permissions = permissions,
            pairedDevices = pairedDevices,
            context = context,
            onToggleCarDevice = onToggleCarDevice,
            onRequestBluetooth = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    singlePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            },
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        )

        SettingsDialog.WARNINGS -> SettingsDialogFrame(
            title = "Warnungen",
            info = InfoContent(
                "Warn-Schwellwerte & Kanäle",
                "Stufe 1: allgemeine Überschreitung über dem Tempolimit. Stufe 2: Radarwarnung innerhalb des Warnabstands und Überschreitung über dem Radar-Schwellwert. " +
                    "Bleibst du innerhalb von ≤ 5 % am Limit, bleibt SlowSole in der Radarzone ruhig. " +
                    "Über anderen Apps erscheint das quadratische Schild nur bei einer Warnung (rot/weiß/schwarz mit ausstrahlendem Effekt). " +
                    "Always-On: Ist das Handy während der Fahrt gesperrt, zeigt der Sperrbildschirm Schild und Tempo stark gedimmt; bei Warnung voll farbig. Antippen oder Ein/Aus-Taste schaltet es bis zur nächsten Warnung ab. " +
                    "Solange SlowSole selbst offen sichtbar ist, wird kein Fenster darüber gelegt – stattdessen warnt direkt das Cockpit."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            CompactSliderSetting(
                title = "Generell über Limit",
                valueText = "${settings.generalThresholdPercent.roundToInt()} %",
                value = settings.generalThresholdPercent.toFloat(),
                range = 0f..30f,
                onChange = { onSetGeneralThreshold(it.roundToInt().toDouble()) }
            )
            CompactSliderSetting(
                title = "Radar über Limit",
                valueText = "${settings.radarThresholdPercent.roundToInt()} %",
                value = settings.radarThresholdPercent.toFloat(),
                range = 0f..20f,
                onChange = { onSetRadarThreshold(it.roundToInt().toDouble()) }
            )
            CompactSliderSetting(
                title = "Radar-Warnabstand",
                valueText = "${settings.radarDistanceMeters.roundToInt()} m",
                value = settings.radarDistanceMeters.toFloat(),
                range = 200f..1500f,
                onChange = { onSetRadarDistance(((it / 50f).roundToInt() * 50).toDouble()) }
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.4f))
            CompactSwitchRow(
                title = "Warn-Overlay über anderen Apps",
                checked = settings.enableOverlay,
                onCheckedChange = onSetEnableOverlay
            )
            CompactSwitchRow(
                title = "Always-On am Sperrbildschirm (gedimmtes Schild)",
                checked = settings.alwaysOnDimmedSignOverlay,
                onCheckedChange = onSetAlwaysOnDimmedSignOverlay
            )
            CompactSwitchRow(
                title = "Vibration",
                checked = settings.enableVibration,
                onCheckedChange = onSetEnableVibration
            )
            CompactSwitchRow(
                title = "Ton / Sprachansage",
                checked = settings.enableSound,
                onCheckedChange = onSetEnableSound
            )
        }

        SettingsDialog.AUDIO -> SettingsDialogFrame(
            title = "Töne & Audio",
            info = InfoContent(
                "Töne & Audio",
                buildString {
                    append("Audio-Ausgang: Autoradio (Bluetooth-Medienkanal) oder Handy-Lautsprecher direkt, auch bei verbundenem Bluetooth.\n\n")
                    append("12 Optionen, getrennt für Stufe 1 und Stufe 2:\n")
                    AlertSoundCatalog.options.forEach { option ->
                        append("• ${option.titleDe} (${option.urgency.shortLabelDe()}): ${option.descriptionDe}\n")
                    }
                }
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            Text("Audio-Ausgang", fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AudioOutputMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.audioOutputMode == mode,
                        onClick = { onSetAudioOutput(mode) },
                        label = {
                            Text(
                                if (mode == AudioOutputMode.BLUETOOTH_MEDIA) "Autoradio" else "Lautsprecher",
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            OutlinedButton(
                onClick = onTestAudioRouting,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Audio-Ausgang jetzt testen", maxLines = 1)
            }
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.4f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = activeSoundStageTab == 1,
                    onClick = { activeSoundStageTab = 1 },
                    label = { Text("Stufe 1 (Allgemein)", maxLines = 1) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = activeSoundStageTab == 2,
                    onClick = { activeSoundStageTab = 2 },
                    label = { Text("Stufe 2 (Radar)", maxLines = 1) },
                    modifier = Modifier.weight(1f)
                )
            }
            val selectedId = if (activeSoundStageTab == 1) settings.stage1SoundId else settings.stage2SoundId
            val onSelect: (String) -> Unit = if (activeSoundStageTab == 1) onSetStage1Sound else onSetStage2Sound
            AlertSoundCatalog.options.forEachIndexed { idx, option ->
                if (idx > 0) HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.2f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(option.id) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedId == option.id,
                        onClick = { onSelect(option.id) }
                    )
                    Text(
                        text = option.titleDe,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = option.urgency.shortLabelDe(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onNeutral,
                        maxLines = 1
                    )
                    IconButton(onClick = { onPreviewSound(option.id) }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Probehören")
                    }
                }
            }
        }

        SettingsDialog.CALENDAR_BRIDGE -> SettingsDialogFrame(
            title = "OK Google & Kalender",
            info = InfoContent(
                "OK Google über Kalender-Zwischenbote",
                "So klappt es am Samsung Galaxy S24 komplett freihändig, lautlos und metergenau trotz Google-Kalender-Sync:\n\n" +
                    "1. Unten „Gemini-Anweisung kopieren“ tippen und in Gemini → Einstellungen → Anweisungen für Gemini (Gemerkte Infos) speichern. Gemini nutzt einfach deinen normalen Google Kalender und legt Hilfstermine auf übermorgen 03:00 Uhr ohne Erinnerung – dadurch klingelt der Kalender nie.\n" +
                    "2. In Gemini → Gemini auf dem Sperrbildschirm → „Ohne Entsperren verwenden“ aktivieren.\n" +
                    "3. Sobald du „OK Google“ sagst, merkt sich SlowSole sekundengenau den Startzeitpunkt deiner Ansage und springt bei Eintreffen des Kalendereintrags automatisch exakt an diesen Punkt deiner GPS-Spur zurück.\n" +
                    "4. Hier Kalender-Zugriff erlauben – SlowSole liest nur [SlowSole]-Termine und löscht sie (samt evtl. Erinnerungen) sofort wieder."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            CompactSwitchRow(
                title = "Kalender-Zwischenbote aktiv",
                checked = settings.calendarBridgeEnabled,
                onCheckedChange = onSetCalendarBridgeEnabled
            )
            CompactSwitchRow(
                title = "[SlowSole]-Termine sofort automatisch löschen",
                checked = settings.calendarBridgeAutoDelete,
                enabled = settings.calendarBridgeEnabled,
                onCheckedChange = onSetCalendarBridgeAutoDelete
            )
            PermissionStepRow(
                title = "Kalender lesen & aufräumen",
                description = "Nur für [SlowSole]-Befehle von Gemini; alle privaten Termine bleiben unberührt.",
                granted = permissions.calendarReadWrite,
                actionLabel = "Erlauben",
                onAction = {
                    runtimePermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        )
                    )
                },
                onInfo = { infoDialog = it }
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.4f))
            CompactSliderSetting(
                title = "Standard-Baustellenlänge",
                valueText = String.format(
                    java.util.Locale.GERMAN,
                    "%.1f km",
                    settings.defaultConstructionLengthMeters / 1000.0
                ),
                value = (settings.defaultConstructionLengthMeters / 1000.0).toFloat(),
                range = 0.5f..5.0f,
                onChange = { km ->
                    val roundedHalfKm = (km * 2f).roundToInt() * 500.0
                    onSetDefaultConstructionLength(roundedHalfKm)
                }
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.4f))
            Text(
                text = "Status: ${calendarBridgeStatus.activeModeLabel}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Verarbeitet: ${calendarBridgeStatus.processedCount} · Auto-gelöscht: ${calendarBridgeStatus.deletedCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val voiceStartLabel = calendarBridgeStatus.lastVoiceStartAtMs?.let { ts ->
                val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.GERMAN)
                val ageSec = ((System.currentTimeMillis() - ts) / 1_000L).coerceAtLeast(0L)
                "${fmt.format(java.util.Date(ts))} (vor ${ageSec} s)"
            } ?: "Noch keiner erkannt – einfach „OK Google“ testen"
            Text(
                text = "Letzter Sprach-Start (Mikro): $voiceStartLabel",
                style = MaterialTheme.typography.bodySmall,
                color = if (calendarBridgeStatus.lastVoiceStartAtMs != null) colors.onNeutral else MaterialTheme.colorScheme.onSurfaceVariant
            )
            calendarBridgeStatus.lastTimeCompensationLabel?.let { comp ->
                Text(
                    text = "GPS-Zeit-Ausgleich: $comp",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onNeutral
                )
            }
            calendarBridgeStatus.lastCommandText?.let { lastCmd ->
                Text(
                    text = "Letzter Befehl: $lastCmd",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onNeutral
                )
            }
            calendarBridgeStatus.lastResultMessage?.let { lastRes ->
                Text(
                    text = "Ergebnis: $lastRes",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            calendarBridgeStatus.lastDiagnostic?.let { diag ->
                Text(
                    text = "Diagnose: $diag",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText(
                            "SlowSole Gemini Anweisung",
                            CalendarCommandParser.GEMINI_INSTRUCTIONS_PROMPT_DE
                        )
                    )
                    onShowNotice("Gemini-Anweisung in Zwischenablage kopiert")
                },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gemini-Anweisung kopieren", maxLines = 1)
            }
            OutlinedButton(
                onClick = onScanCalendarNow,
                enabled = permissions.calendarReadWrite && settings.calendarBridgeEnabled,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Kalender jetzt auf [SlowSole] prüfen", maxLines = 1)
            }
            Text(
                text = "Tipp (klappt beim 1. Mal): „OK Google, Termin: Blitzer 50 vor 50 m“ · „OK Google, Termin: Baustelle 80 für 2 km“ · „OK Google, Termin: Baustelle Ende“",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingsDialog.PERMISSIONS -> SettingsDialogFrame(
            title = "Berechtigungen",
            info = InfoContent(
                "Berechtigungen",
                "1. Genauer Standort: Für Tempo, Tempolimit & Radarwarnung.\n" +
                    "2. Standort immer: Damit SlowSole auch in der Tasche per Auto-Bluetooth startet.\n" +
                    "3. Geräte in der Nähe: Erkennt dein Autoradio.\n" +
                    "4. Über anderen Apps einblenden: Zeigt das Warnschild über Google Maps & Co.\n" +
                    "5. Benachrichtigungen: Dezente Statusanzeige während der Fahrt."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            PermissionStepRow(
                title = "Genauer Standort (GPS)",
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
                },
                onInfo = { infoDialog = it }
            )
            PermissionStepRow(
                title = "Standort „Immer zulassen“",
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
                },
                onInfo = { infoDialog = it }
            )
            PermissionStepRow(
                title = "Geräte in der Nähe (Bluetooth)",
                description = "Erkennt dein Autoradio beim Ein- & Aussteigen.",
                granted = permissions.bluetoothConnect,
                actionLabel = "Erlauben",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        singlePermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                },
                onInfo = { infoDialog = it }
            )
            PermissionStepRow(
                title = "Über anderen Apps einblenden",
                description = "Zeigt das Warnschild über Google Maps & Co.",
                granted = permissions.overlayPermission,
                actionLabel = "Öffnen",
                onAction = { PermissionAndSystemHelper.openOverlaySettings(context) },
                onInfo = { infoDialog = it }
            )
            PermissionStepRow(
                title = "Vollbild-Benachrichtigungen",
                description = "Zeigt die Always-On-Tempoanzeige auf dem Sperrbildschirm.",
                granted = permissions.fullScreenIntent,
                actionLabel = "Öffnen",
                onAction = { PermissionAndSystemHelper.openFullScreenIntentSettings(context) },
                onInfo = { infoDialog = it }
            )
            PermissionStepRow(
                title = "Benachrichtigungen",
                description = "Dezente Statusanzeige während der Fahrt.",
                granted = permissions.postNotifications,
                actionLabel = "Erlauben",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        singlePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onInfo = { infoDialog = it }
            )
            PermissionStepRow(
                title = "Kalender (OK Google-Brücke)",
                description = "Optional: Liest [SlowSole]-Befehle von Gemini aus dem Kalender und löscht sie sofort wieder.",
                granted = permissions.calendarReadWrite,
                actionLabel = "Erlauben",
                onAction = {
                    runtimePermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        )
                    )
                },
                onInfo = { infoDialog = it }
            )
        }

        SettingsDialog.BATTERY -> SettingsDialogFrame(
            title = "Akku & „Tiefer Standby“",
            info = InfoContent(
                "Akku & „Tiefer Standby“",
                "One UI schickt Apps sonst in den „Tiefen Standby“ und blockiert den Bluetooth-Autostart. " +
                    "So gehst du auf dem Galaxy S24 vor: „Akku-Ausnahme aktivieren“ antippen und zulassen. " +
                    "Alternativ App-Info öffnen → Akku → „Nicht eingeschränkt“ wählen."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            Text(
                text = if (permissions.batteryOptimizationIgnored) {
                    "SlowSole ist von der Akku-Optimierung ausgenommen und startet zuverlässig per Bluetooth."
                } else {
                    "SlowSole ist noch optimiert – der Bluetooth-Autostart kann blockiert werden."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (permissions.batteryOptimizationIgnored) colors.onNeutral else MaterialTheme.colorScheme.onSurface
            )
            Button(
                onClick = { PermissionAndSystemHelper.openBatteryOptimizationSettings(context) },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    if (permissions.batteryOptimizationIgnored) "Status prüfen" else "Akku-Ausnahme aktivieren",
                    maxLines = 1
                )
            }
            OutlinedButton(
                onClick = { PermissionAndSystemHelper.openAppDetailsSettings(context) },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("S24 App-Info öffnen", maxLines = 1)
            }
        }

        SettingsDialog.OSM -> SettingsDialogFrame(
            title = "OpenStreetMap",
            info = InfoContent(
                "OpenStreetMap",
                "Tempolimits und feste Blitzer werden über die Overpass API in ca. 15×15-km-Kacheln gelesen und lokal in Room gespeichert. " +
                    "Nachbarkacheln werden vorab geladen, damit Tunnel und Funklöcher überbrückt werden.\n\n" +
                    "Der OSM-Upload ist standardmäßig ausgeschaltet (Testphase): Feste Blitzer werden dann nur lokal aktiviert. " +
                    "Erst mit eingeschaltetem Schalter werden neue feste Meldungen als OSM-Hinweis gesendet; ohne Netz landen sie in der Warteschlange. " +
                    "Die Signatur wird an OSM-Beiträge angehängt."
            ),
            onDismiss = { activeDialog = null },
            onInfo = { infoDialog = it }
        ) {
            CompactSwitchRow(
                title = "Feste Blitzer an OpenStreetMap senden",
                checked = settings.allowOsmSubmissions,
                onCheckedChange = onSetAllowOsmSubmissions
            )
            Text(
                text = if (settings.allowOsmSubmissions) {
                    "Aktiv: Neue feste Blitzer werden als OSM-Hinweis übermittelt (auch offline vorgemerkt)."
                } else {
                    "Aus (Testphase): Alle Meldungen bleiben nur auf diesem Gerät, es wird nichts an OpenStreetMap gesendet."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(color = colors.neutralBorder.copy(alpha = 0.4f))
            CompactSwitchRow(
                title = "Automatischer 15×15-km-Kachel-Abruf",
                checked = settings.autoFetchOsmEnabled,
                onCheckedChange = onSetAutoFetchOsm
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = signatureDraft,
                    onValueChange = { signatureDraft = it },
                    label = { Text("OSM-Signatur") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onSetOsmSignature(signatureDraft) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Speichern", maxLines = 1)
                }
            }
        }

        null -> Unit
    }

    infoDialog?.let { info ->
        AlertDialog(
            onDismissRequest = { infoDialog = null },
            title = { Text(info.title, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = info.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                PrimaryDialogButton(text = "Schließen", onClick = { infoDialog = null })
            }
        )
    }
}

@Composable
private fun RgbModeCard(
    active: Boolean,
    onStart: () -> Unit,
    onExit: () -> Unit,
    onInfo: () -> Unit
) {
    val colors = slowSoleColors
    val neutralBg = colors.palette.color(ThemeField.NEUTRAL, RgbPart.BACKGROUND)
    val neutralBorder = colors.palette.color(ThemeField.NEUTRAL, RgbPart.BORDER)
    val neutralText = colors.palette.color(ThemeField.NEUTRAL, RgbPart.TEXT)
    val neutralIcon = colors.palette.color(ThemeField.NEUTRAL, RgbPart.ICON)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .rgbField(ThemeField.NEUTRAL, RgbPart.BACKGROUND),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = lerp(colors.surface, neutralBg, if (active) 0.26f else 0.12f)
        ),
        border = BorderStroke(1.dp, neutralBorder.copy(alpha = 0.8f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = neutralIcon,
                    modifier = Modifier
                        .size(24.dp)
                        .rgbField(ThemeField.NEUTRAL, RgbPart.ICON)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "RGB-Modus",
                        fontWeight = FontWeight.Bold,
                        color = neutralText,
                        modifier = Modifier.rgbField(ThemeField.NEUTRAL, RgbPart.TEXT)
                    )
                    Text(
                        text = if (active) "Aktiv – Oberflächen sind inaktiv" else "Farben frei anpassen",
                        style = MaterialTheme.typography.bodySmall,
                        color = neutralText.copy(alpha = 0.78f)
                    )
                }
                InfoIcon(onClick = onInfo)
                if (!active) {
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = onStart,
                        modifier = Modifier
                            .height(34.dp)
                            .rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        border = BorderStroke(1.dp, colors.primaryBorder)
                    ) {
                        Text("Starten", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (active) {
                Text(
                    text = "Tippe auf Flächen, Texte, Rahmen oder Icons. Tabs wechselst du durch Wischen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = neutralText
                )
                Button(
                    onClick = onExit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .rgbAction(onClick = onExit),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = neutralBg,
                        contentColor = neutralText
                    )
                ) {
                    Text("RGB beenden & Einstellungen speichern", maxLines = 1, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SettingsTile(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    info: InfoContent,
    onInfo: (InfoContent) -> Unit
) {
    val colors = slowSoleColors
    val field = ThemeField.NEUTRAL
    val fieldBg = colors.palette.color(field, RgbPart.BACKGROUND)
    val fieldBorder = colors.palette.color(field, RgbPart.BORDER)
    val fieldText = colors.palette.color(field, RgbPart.TEXT)
    val fieldIcon = colors.palette.color(field, RgbPart.ICON)
    Card(
        modifier = modifier
            .slowGlass(RoundedCornerShape(18.dp), accent = fieldBorder, elevated = false)
            .rgbField(field, RgbPart.BACKGROUND)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = lerp(colors.surface, fieldBg, 0.12f).copy(alpha = 0.78f)),
        border = BorderStroke(0.8.dp, fieldBorder.copy(alpha = 0.52f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fieldIcon,
                modifier = Modifier
                    .size(22.dp)
                    .rgbField(field, RgbPart.ICON)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = fieldText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.rgbField(field, RgbPart.TEXT)
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = fieldText.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.rgbField(field, RgbPart.TEXT)
                )
            }
            InfoIcon(onClick = { onInfo(info) })
        }
    }
}

@Composable
private fun InfoIcon(onClick: () -> Unit) {
    val iconColor = slowSoleColors.palette.color(ThemeField.NEUTRAL, RgbPart.ICON)
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(30.dp)
            .rgbField(ThemeField.NEUTRAL, RgbPart.ICON)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "Details",
            tint = iconColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingsDialogFrame(
    title: String,
    info: InfoContent,
    onDismiss: () -> Unit,
    onInfo: (InfoContent) -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                InfoIcon(onClick = { onInfo(info) })
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 470.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                content()
            }
        },
        confirmButton = {
            PrimaryDialogButton(text = "Fertig", onClick = onDismiss)
        }
    )
}

@Composable
private fun CompactSliderSetting(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val colors = slowSoleColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(valueText, fontWeight = FontWeight.Bold)
    }
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = colors.neutralIcon,
            activeTrackColor = colors.neutralIcon,
            inactiveTrackColor = colors.onSurface.copy(alpha = 0.24f),
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent
        )
    )
}

@Composable
private fun CompactSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = slowSoleColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) Color.Unspecified else colors.onNeutral.copy(alpha = 0.55f),
            modifier = Modifier.weight(1f)
        )
        Switch(
            colors = primarySwitchColors(),
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun CarsDialog(
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    pairedDevices: List<CarBluetoothDevice>,
    context: android.content.Context,
    onToggleCarDevice: (CarBluetoothDevice) -> Unit,
    onRequestBluetooth: () -> Unit,
    onDismiss: () -> Unit,
    onInfo: (InfoContent) -> Unit
) {
    val colors = slowSoleColors
    SettingsDialogFrame(
        title = "Auto-Bluetooth wählen",
        info = InfoContent(
            "Auto-Bluetooth wählen",
            "Beim Verbinden mit einem angehakten Gerät startet SlowSole automatisch – beim Trennen stoppt es vollständig. " +
                "Die Auswahl erfolgt über den Bluetooth-Namen; die Adresse wird intern für eindeutiges Matching gespeichert."
        ),
        onDismiss = onDismiss,
        onInfo = onInfo
    ) {
        if (!permissions.bluetoothConnect) {
            Text(
                text = "Für die Anzeige gekoppelter Autos wird Bluetooth-Zugriff benötigt.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.warningText
            )
            Button(onClick = onRequestBluetooth, modifier = Modifier.fillMaxWidth()) {
                Text("Bluetooth-Zugriff erlauben", maxLines = 1)
            }
        } else if (pairedDevices.isEmpty()) {
            Text(
                text = "Keine gekoppelten Bluetooth-Geräte gefunden. Kopple dein Auto zuerst in den Android-Bluetooth-Einstellungen.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.warningText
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
                if (idx > 0) HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleCarDevice(device) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(colors = primaryCheckboxColors(), checked = isSelected, onCheckedChange = { onToggleCarDevice(device) })
                    Text(
                        text = device.name,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSelected) {
                        Text("OK", style = MaterialTheme.typography.labelMedium, color = colors.onNeutral)
                    }
                }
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

private fun audioSummary(settings: UserSettings): String {
    val output = if (settings.audioOutputMode == AudioOutputMode.BLUETOOTH_MEDIA) "Radio" else "Lautsprecher"
    val channels = buildList {
        if (settings.enableOverlay) add("Overlay")
        if (settings.enableVibration) add("Vibration")
        if (settings.enableSound) add("Ton")
    }.joinToString(" · ").ifBlank { "alles aus" }
    return "$output · $channels"
}

@Composable
private fun CarDeviceBadge(
    name: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = slowSoleColors
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (active) colors.neutral else colors.inactive,
        contentColor = if (active) colors.onNeutral else colors.onInactive,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) colors.neutralBorder else colors.inactiveBorder
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Bluetooth,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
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
    onAction: () -> Unit,
    onInfo: (InfoContent) -> Unit
) {
    val colors = slowSoleColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (granted) colors.neutralIcon else colors.inactiveIcon,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        InfoIcon { onInfo(InfoContent(title, description)) }
        if (!granted) {
            Button(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 32.dp)
            ) {
                Text(actionLabel, maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        } else {
            Text(
                text = "OK",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onNeutral,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** Toggles in the option dialogs use the "Primär" palette so they are clearly visible. */
@Composable
private fun primarySwitchColors() = slowSoleColors.let { c ->
    SwitchDefaults.colors(
        checkedThumbColor = c.onPrimary,
        checkedTrackColor = c.primary,
        checkedBorderColor = c.primaryBorder,
        checkedIconColor = c.primary,
        uncheckedThumbColor = c.primaryBorder,
        uncheckedTrackColor = c.surface,
        uncheckedBorderColor = c.primaryBorder,
        disabledCheckedThumbColor = c.onPrimary.copy(alpha = 0.5f),
        disabledCheckedTrackColor = c.primary.copy(alpha = 0.35f),
        disabledUncheckedThumbColor = c.primaryBorder.copy(alpha = 0.35f),
        disabledUncheckedTrackColor = c.surface,
        disabledUncheckedBorderColor = c.primaryBorder.copy(alpha = 0.35f)
    )
}

@Composable
private fun primaryCheckboxColors() = slowSoleColors.let { c ->
    CheckboxDefaults.colors(
        checkedColor = c.primary,
        uncheckedColor = c.primaryBorder,
        checkmarkColor = c.onPrimary
    )
}

/** "Fertig" / "Schließen" in dialogs: filled button in the "Primär" palette. */
@Composable
private fun PrimaryDialogButton(text: String, onClick: () -> Unit) {
    val c = slowSoleColors
    Button(
        onClick = onClick,
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = c.primary,
            contentColor = c.onPrimary
        ),
        border = BorderStroke(1.dp, c.primaryBorder)
    ) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

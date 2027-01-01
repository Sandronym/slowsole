package com.slowsole.app.ui.screens

import android.content.Intent
import android.os.Build as AndroidBuild
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.slowsole.app.BuildConfig
import com.slowsole.app.data.repository.OsmCacheStatus
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.service.LiveDrivingState
import com.slowsole.app.tools.CalendarBridgeStatus
import com.slowsole.app.ui.util.S24PermissionChecklist
import java.io.File


private object BackroomIndustrial {
    val Bg = Color(0xFF101317)
    val BgDeep = Color(0xFF0A0C0F)
    val Header = Color(0xFF161A20)
    val Panel = Color(0xFF1B2027)
    val PanelHigh = Color(0xFF232A33)
    val Border = Color(0xFF343E4B)
    val Divider = Color(0xFF28303B)
    val Amber = Color(0xFFF5A623)
    val AmberBright = Color(0xFFFFC14D)
    val AmberBg = Color(0xFF332611)
    val OnAmber = Color(0xFF15120A)
    val Text = Color(0xFFE6ECF2)
    val TextMuted = Color(0xFF93A1B2)
    val LedGreen = Color(0xFF4ADE80)
    val AlertRed = Color(0xFFF87171)
    val SteelBlue = Color(0xFF60A5FA)
}

@Composable
private fun BackroomHazardStripe(height: androidx.compose.ui.unit.Dp) {
    Canvas(Modifier.fillMaxWidth().height(height)) {
        drawRect(BackroomIndustrial.BgDeep)
        val stripeWidth = 14.dp.toPx()
        val skew = size.height * 1.4f
        var x = -skew
        while (x < size.width + stripeWidth) {
            val stripe = Path().apply {
                moveTo(x, size.height)
                lineTo(x + stripeWidth * 0.52f, size.height)
                lineTo(x + stripeWidth * 0.52f + skew, 0f)
                lineTo(x + skew, 0f)
                close()
            }
            drawPath(stripe, BackroomIndustrial.Amber)
            x += stripeWidth
        }
    }
}

private enum class BackroomSection(val label: String) {
    STATUS("STATUS"), SYSTEM("SYSTEM"), WARTUNG("WARTUNG"), DATEN("DATEN")
}

@Composable
fun BackroomScreen(
    settings: UserSettings,
    permissions: S24PermissionChecklist,
    drivingState: LiveDrivingState,
    osmStatus: OsmCacheStatus,
    calendarStatus: CalendarBridgeStatus,
    radarCount: Int,
    zoneCount: Int,
    tileCount: Int,
    noteCount: Int,
    troubleCount: Int,
    onSetHausmeisterEnabled: (Boolean) -> Unit,
    onSetDemoVisible: (Boolean) -> Unit,
    onSetCalendarEnabled: (Boolean) -> Unit,
    onSetOsmFetchEnabled: (Boolean) -> Unit,
    onSetOsmSubmissions: (Boolean) -> Unit,
    onUpdateBackroomPassword: (String) -> Boolean,
    onRefreshPermissions: () -> Unit,
    onScanCalendar: () -> Unit,
    onRefreshOsm: () -> Unit,
    onClearOsmCache: () -> Unit,
    onClearTroubles: () -> Unit,
    onPrepareHausmeisterZip: suspend () -> File,
    onClose: () -> Unit
) {
    var section by remember { mutableStateOf(BackroomSection.STATUS) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var confirmClearTroubles by remember { mutableStateOf(false) }
    var passwordDraft by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val baseScheme = MaterialTheme.colorScheme
    val serviceScheme = baseScheme.copy(
        primary = BackroomIndustrial.Amber,
        onPrimary = BackroomIndustrial.OnAmber,
        secondary = BackroomIndustrial.SteelBlue,
        onSecondary = BackroomIndustrial.BgDeep,
        background = BackroomIndustrial.Bg,
        onBackground = BackroomIndustrial.Text,
        surface = BackroomIndustrial.Panel,
        onSurface = BackroomIndustrial.Text,
        surfaceVariant = BackroomIndustrial.PanelHigh,
        onSurfaceVariant = BackroomIndustrial.TextMuted,
        outline = BackroomIndustrial.Border,
        outlineVariant = BackroomIndustrial.Divider,
        error = BackroomIndustrial.AlertRed,
        onError = BackroomIndustrial.BgDeep
    )

    MaterialTheme(colorScheme = serviceScheme) {
      Column(Modifier.fillMaxSize().background(BackroomIndustrial.Bg).statusBarsPadding().navigationBarsPadding()) {
        BackroomHazardStripe(6.dp)
        Row(
            Modifier.fillMaxWidth().background(BackroomIndustrial.Header).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Backroom schließen", tint = BackroomIndustrial.Amber) }
            Column(Modifier.weight(1f)) {
                Text("BACKROOM // SERVICE", color = BackroomIndustrial.AmberBright, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                Text("${BuildConfig.VERSION_NAME} · ${BuildConfig.APPLICATION_ID}", color = BackroomIndustrial.TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            }
        }
        HorizontalDivider(color = BackroomIndustrial.Divider)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BackroomSection.entries.forEach { item ->
                FilterChip(
                    selected = section == item,
                    onClick = { section = item },
                    label = { Text(item.label, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BackroomIndustrial.AmberBg,
                        selectedLabelColor = BackroomIndustrial.AmberBright,
                        containerColor = BackroomIndustrial.PanelHigh,
                        labelColor = BackroomIndustrial.TextMuted
                    )
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (section) {
                BackroomSection.STATUS -> {
                    BackroomPanel("SYSTEMSTATUS", Icons.Outlined.Build) {
                        DataLine("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        DataLine("Paket", BuildConfig.APPLICATION_ID)
                        DataLine("Gerät", "${AndroidBuild.MANUFACTURER} ${AndroidBuild.MODEL}")
                        DataLine("Android", "${AndroidBuild.VERSION.RELEASE} · API ${AndroidBuild.VERSION.SDK_INT}")
                        DataLine("Fahrt", if (drivingState.isServiceRunning) "Aktiv · ${drivingState.connectedCarName ?: "manuell"}" else "Inaktiv")
                        DataLine("GPS-Modus", drivingState.gpsPowerMode.name)
                        DataLine("Warnstatus", drivingState.warningReason)
                    }
                    BackroomPanel("BERECHTIGUNGEN", Icons.Outlined.LocationOn) {
                        DataLine("Standort", if (permissions.fineLocation || permissions.backgroundLocation) "Erteilt" else "Fehlt", permissions.fineLocation || permissions.backgroundLocation)
                        DataLine("Hintergrund-Standort", if (permissions.backgroundLocation) "Erteilt" else "Fehlt", permissions.backgroundLocation)
                        DataLine("Bluetooth", if (permissions.bluetoothConnect) "Erteilt" else "Fehlt", permissions.bluetoothConnect)
                        DataLine("Overlay", if (permissions.overlayPermission) "Erteilt" else "Fehlt", permissions.overlayPermission)
                        DataLine("Benachrichtigungen", if (permissions.postNotifications) "Erteilt" else "Fehlt", permissions.postNotifications)
                        DataLine("Vollbild-Hinweis", if (permissions.fullScreenIntent) "Erlaubt" else "Gesperrt", permissions.fullScreenIntent)
                        DataLine("Akku-Optimierung", if (permissions.batteryOptimizationIgnored) "Ausgenommen" else "Aktiv", permissions.batteryOptimizationIgnored)
                        DataLine("Kalenderzugriff", if (!settings.calendarBridgeEnabled) "Nicht genutzt" else if (permissions.calendarReadWrite) "Erteilt" else "Fehlt", !settings.calendarBridgeEnabled || permissions.calendarReadWrite)
                        OutlinedButton(onClick = onRefreshPermissions, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Text("Status aktualisieren") }
                    }
                    BackroomPanel("DIENSTE", Icons.Outlined.DirectionsCar) {
                        DataLine("Kalender-Brücke", calendarStatus.lastDiagnostic ?: "Bereit", settings.calendarBridgeEnabled)
                        DataLine(
                            "OSM-Cache",
                            osmStatus.lastSyncMessage,
                            !osmStatus.lastSyncMessage.contains("fehler", ignoreCase = true) &&
                                !osmStatus.lastSyncMessage.contains("fehlgeschlagen", ignoreCase = true)
                        )
                        DataLine("Radare", "$radarCount Blitzer · $zoneCount Tempolimit-Zonen")
                    }
                }
                BackroomSection.SYSTEM -> {
                    BackroomPanel("APP-OBERFLÄCHE", Icons.Outlined.Tune) {
                        SettingLine("Hausmeister-Symbol anzeigen", "Schnellzugriff für Feedback und Screenshots", settings.hausmeisterEnabled, onSetHausmeisterEnabled)
                        SettingLine("Demo-Tab anzeigen", "Virtuelle Teststrecke ohne Auto", settings.showDemoTab, onSetDemoVisible)
                    }
                    BackroomPanel("HINTERGRUNDDIENSTE", Icons.Outlined.DirectionsCar) {
                        SettingLine("Kalender-Brücke", "SlowSole-Befehle aus Kalender-Einträgen verarbeiten", settings.calendarBridgeEnabled, onSetCalendarEnabled)
                        SettingLine("OSM-Liveabruf", "Tempolimits und feste Blitzer laden", settings.autoFetchOsmEnabled, onSetOsmFetchEnabled)
                        SettingLine("OSM-Meldungen senden", "Feste Radar-Meldungen an OpenStreetMap übermitteln", settings.allowOsmSubmissions, onSetOsmSubmissions)
                    }
                    BackroomPanel("BACKROOM-PASSWORT", Icons.Outlined.Build) {
                        OutlinedTextField(
                            value = passwordDraft,
                            onValueChange = { passwordDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Neues Admin-Passwort") },
                            supportingText = { Text("Mindestens vier Zeichen") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
                            singleLine = true
                        )
                        Button(
                            onClick = { if (onUpdateBackroomPassword(passwordDraft)) passwordDraft = "" },
                            enabled = passwordDraft.trim().length >= 4,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = BackroomIndustrial.Amber, contentColor = BackroomIndustrial.OnAmber)
                        ) { Text("Passwort aktualisieren") }
                    }
                }
                BackroomSection.WARTUNG -> {
                    BackroomPanel("SYNCHRONISATION", Icons.Outlined.Storage) {
                        DataLine("Kalender-Brücke", calendarStatus.lastDiagnostic ?: "Kein aktueller Diagnoseeintrag")
                        OutlinedButton(onClick = onScanCalendar, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Sync, null); Text("Kalender jetzt prüfen") }
                        Spacer(Modifier.height(4.dp))
                        DataLine("OpenStreetMap", osmStatus.lastSyncMessage)
                        OutlinedButton(onClick = onRefreshOsm, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Text("OSM-Daten jetzt laden") }
                    }
                    BackroomPanel("LOKALE DIAGNOSE", Icons.Outlined.Build) {
                        DataLine("Hausmeister-Notizen", "$noteCount")
                        DataLine("Troubles-Einträge", "$troubleCount")
                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    runCatching {
                                        val file = onPrepareHausmeisterZip()
                                        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/zip"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            putExtra(Intent.EXTRA_SUBJECT, "SlowSole-Hausmeister-Paket")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Hausmeister-Paket teilen"))
                                    }.onFailure {
                                        android.widget.Toast.makeText(context, "ZIP konnte nicht geteilt werden", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Hausmeister-Paket als ZIP teilen") }
                        OutlinedButton(onClick = { confirmClearTroubles = true }, enabled = troubleCount > 0, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.DeleteSweep, null); Text("Troubles-Log leeren")
                        }
                    }
                    BackroomPanel("CACHE", Icons.Outlined.Storage) {
                        DataLine("Gespeicherte OSM-Kacheln", "$tileCount")
                        OutlinedButton(onClick = { confirmClearCache = true }, enabled = tileCount > 0, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.DeleteSweep, null); Text("OSM-Cache leeren")
                        }
                    }
                }
                BackroomSection.DATEN -> {
                    BackroomPanel("LOKALE DATEN", Icons.Outlined.Storage) {
                        DataLine("Blitzer", "$radarCount")
                        DataLine("Tempolimit-Zonen", "$zoneCount")
                        DataLine("OSM-Kacheln", "$tileCount")
                        DataLine("Hausmeister-Notizen", "$noteCount")
                        DataLine("Troubles", "$troubleCount")
                        Text("Radar- und Einstellungsdaten bleiben in dieser App lokal gespeichert. OSM-Übertragungen folgen den gewählten Optionen.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (confirmClearCache) {
        AlertDialog(
            onDismissRequest = { confirmClearCache = false },
            title = { Text("OSM-Cache leeren?") },
            text = { Text("Gespeicherte Tempolimit- und Radar-Kacheln werden entfernt. Lokale gemeldete Radare bleiben bestehen.") },
            confirmButton = { TextButton(onClick = { confirmClearCache = false; onClearOsmCache() }) { Text("Cache leeren") } },
            dismissButton = { TextButton(onClick = { confirmClearCache = false }) { Text("Abbrechen") } }
        )
    }
    if (confirmClearTroubles) {
        AlertDialog(
            onDismissRequest = { confirmClearTroubles = false },
            title = { Text("Troubles-Log leeren?") },
            text = { Text("Der Diagnoseverlauf wird dauerhaft entfernt.") },
            confirmButton = { TextButton(onClick = { confirmClearTroubles = false; onClearTroubles() }) { Text("Leeren") } },
            dismissButton = { TextButton(onClick = { confirmClearTroubles = false }) { Text("Abbrechen") } }
        )
    }
    }
}

@Composable
fun BackroomLoginDialog(
    onVerify: (String, String) -> Boolean,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit
) {
    var username by rememberSaveable { mutableStateOf("admin") }
    var password by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp).clip(RoundedCornerShape(14.dp))
                .background(BackroomIndustrial.Panel).border(1.dp, BackroomIndustrial.Border, RoundedCornerShape(14.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BackroomHazardStripe(6.dp)
            Text("BACKROOM // SERVICE", color = BackroomIndustrial.AmberBright, fontFamily = FontFamily.Monospace, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Text("ADMIN-ZUGANG · WARTUNGSKONSOLE", color = BackroomIndustrial.TextMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            OutlinedTextField(
                value = username,
                onValueChange = { username = it; error = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Benutzername") },
                singleLine = true
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Passwort") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
                singleLine = true
            )
            if (error) Text("Zugriff verweigert · Zugangsdaten ungültig", color = BackroomIndustrial.AlertRed, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Abbrechen") }
                Button(
                    onClick = { if (onVerify(username, password)) onAuthenticated() else error = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = BackroomIndustrial.Amber, contentColor = BackroomIndustrial.OnAmber)
                ) { Text("Anmelden") }
            }
        }
    }
}

@Composable
private fun BackroomPanel(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BackroomIndustrial.Panel).border(1.dp, BackroomIndustrial.Border, RoundedCornerShape(10.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.Icon(icon, null, tint = BackroomIndustrial.Amber)
            Text(title, color = BackroomIndustrial.Amber, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        }
        content()
    }
}

@Composable
private fun DataLine(label: String, value: String, healthy: Boolean? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = BackroomIndustrial.TextMuted, fontSize = 12.sp, modifier = Modifier.weight(0.85f))
        Text(
            value,
            color = when (healthy) { true -> BackroomIndustrial.LedGreen; false -> BackroomIndustrial.AlertRed; null -> BackroomIndustrial.Text },
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.15f)
        )
    }
}

@Composable
private fun SettingLine(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = BackroomIndustrial.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = BackroomIndustrial.TextMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

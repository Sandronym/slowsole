package com.slowsole.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.slowsole.app.data.db.TileCacheEntity
import com.slowsole.app.data.osm.OsmNoteSubmissionClient
import com.slowsole.app.data.repository.OsmCacheStatus
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.ui.theme.RegisterRgbScroll
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import com.slowsole.app.ui.util.PermissionAndSystemHelper

private enum class RadarFilter(val labelDe: String) {
    ALL("Alle"),
    MOBILE("Mobil (24h)"),
    FIXED("Fest"),
    PENDING_OSM("OSM offen")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RadarListScreen(
    cameras: List<RadarCamera>,
    cachedTiles: List<TileCacheEntity>,
    osmCacheStatus: OsmCacheStatus,
    allowOsmSubmission: Boolean,
    onRefreshOsmNow: () -> Unit,
    onClearOsmCache: () -> Unit,
    onAddManualRadar: (RadarType, Int?, String) -> Unit,
    onRetryOsmSync: (RadarCamera) -> Unit,
    onDeleteCamera: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = slowSoleColors
    val listState = rememberLazyListState()
    RegisterRgbScroll(listState)
    var filter by remember { mutableStateOf(RadarFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(cameras, filter) {
        when (filter) {
            RadarFilter.ALL -> cameras
            RadarFilter.MOBILE -> cameras.filter { it.type == RadarType.MOBILE }
            RadarFilter.FIXED -> cameras.filter { it.type != RadarType.MOBILE }
            RadarFilter.PENDING_OSM -> cameras.filter {
                it.osmSyncStatus == OsmSyncStatus.PENDING || it.osmSyncStatus == OsmSyncStatus.FAILED
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 4.dp)
                ) {
                    Text(
                        text = "Radare & OSM",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onBackground,
                        modifier = Modifier.rgbField(ThemeField.BACKGROUND, RgbPart.TEXT)
                    )
                    Text(
                        text = "${cameras.size} Einträge · ${cachedTiles.size} Kacheln im Cache",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onBackground.copy(alpha = 0.75f)
                    )
                }
                Button(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = colors.palette.color(ThemeField.PRIMARY, RgbPart.ICON),
                        modifier = Modifier
                            .size(18.dp)
                            .rgbField(ThemeField.PRIMARY, RgbPart.ICON)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Melden",
                        maxLines = 1,
                        color = colors.onPrimary,
                        modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.TEXT)
                    )
                }
            }
        }

        // OSM Cache Controls Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "OSM-Kacheln (15×15 km)",
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        modifier = Modifier.rgbField(ThemeField.SURFACE, RgbPart.TEXT)
                    )
                    Text(
                        text = osmCacheStatus.lastSyncMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface.copy(alpha = 0.72f)
                    )
                    if (allowOsmSubmission) {
                        Text(
                            text = "OSM-Upload aktiv: Feste Blitzer werden an OpenStreetMap gemeldet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.infoText
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRefreshOsmNow,
                            enabled = !osmCacheStatus.isFetching,
                            modifier = Modifier
                                .fillMaxWidth()
                                .rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            )
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                tint = colors.palette.color(ThemeField.PRIMARY, RgbPart.ICON),
                                modifier = Modifier
                                    .size(18.dp)
                                    .rgbField(ThemeField.PRIMARY, RgbPart.ICON)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (osmCacheStatus.isFetching) "Lädt…" else "Umgebung aus OSM laden",
                                maxLines = 1,
                                color = colors.onPrimary,
                                modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.TEXT)
                            )
                        }
                        OutlinedButton(
                            onClick = onClearOsmCache,
                            modifier = Modifier
                                .fillMaxWidth()
                                .rgbField(ThemeField.SECONDARY, RgbPart.BACKGROUND),
                            border = BorderStroke(1.dp, colors.secondaryBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.secondary.copy(alpha = 0.10f),
                                contentColor = colors.onSecondary
                            )
                        ) {
                            Text(
                                "Cache leeren",
                                maxLines = 1,
                                color = colors.onSecondary,
                                modifier = Modifier.rgbField(ThemeField.SECONDARY, RgbPart.TEXT)
                            )
                        }
                    }
                }
            }
        }

        // Filter Chips
        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val chipColors = FilterChipDefaults.filterChipColors(
                    containerColor = lerp(colors.surface, colors.secondary, 0.12f),
                    labelColor = colors.onSecondary,
                    selectedContainerColor = colors.secondary,
                    selectedLabelColor = colors.onSecondary
                )
                RadarFilter.entries.forEach { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        modifier = Modifier.rgbField(ThemeField.SECONDARY, RgbPart.BACKGROUND),
                        colors = chipColors,
                        label = {
                            Text(
                                item.labelDe,
                                color = if (filter == item) colors.onSecondary else colors.onSecondary.copy(alpha = 0.82f),
                                modifier = Modifier.rgbField(ThemeField.SECONDARY, RgbPart.TEXT)
                            )
                        }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.Radar,
                            contentDescription = null,
                            modifier = Modifier
                                .size(40.dp)
                                .rgbField(ThemeField.SURFACE, RgbPart.ICON),
                            tint = colors.surfaceIcon
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Keine Einträge in dieser Ansicht",
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.rgbField(ThemeField.SURFACE, RgbPart.TEXT)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Lade oben deine Umgebung aus OpenStreetMap oder melde einen Blitzer per Sprache („Hey Radar“).",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { camera ->
                RadarCameraRow(
                    camera = camera,
                    allowOsmSubmission = allowOsmSubmission,
                    onRetryOsm = { onRetryOsmSync(camera) },
                    onOpenOnOsm = {
                        val url = camera.osmNoteId?.let { "https://www.openstreetmap.org/note/$it" }
                            ?: OsmNoteSubmissionClient.buildOsmMapUrl(camera.latitude, camera.longitude)
                        PermissionAndSystemHelper.openUrlInBrowser(context, url)
                    },
                    onDelete = { onDeleteCamera(camera.id) }
                )
            }
        }
    }

    if (showAddDialog) {
        AddRadarDialog(
            allowOsmSubmission = allowOsmSubmission,
            onDismiss = { showAddDialog = false },
            onConfirm = { type, limit, label ->
                showAddDialog = false
                onAddManualRadar(type, limit, label)
            }
        )
    }
}

@Composable
private fun RadarCameraRow(
    camera: RadarCamera,
    allowOsmSubmission: Boolean,
    onRetryOsm: () -> Unit,
    onOpenOnOsm: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = slowSoleColors
    val now = System.currentTimeMillis()
    val remainingMs = camera.remainingLifetimeMs(now)
    val remainingText = remainingMs?.let {
        val hours = it / (60 * 60 * 1000)
        val mins = (it % (60 * 60 * 1000)) / (60 * 1000)
        "Löscht sich automatisch in ${hours} Std. ${mins} Min."
    }

    val canRetryOsm = allowOsmSubmission && camera.source == RadarSource.USER_FIXED_OSM &&
        (camera.osmSyncStatus == OsmSyncStatus.FAILED || camera.osmSyncStatus == OsmSyncStatus.PENDING)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .rgbField(ThemeField.SURFACE, RgbPart.BACKGROUND),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeedLimitSignBadge(limitKmh = camera.speedLimitKmh, sizeDp = 50)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.label ?: camera.type.displayNameDe,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        modifier = Modifier.rgbField(ThemeField.SURFACE, RgbPart.TEXT)
                    )
                    Text(
                        text = "${camera.type.displayNameDe} · ${camera.source.displayNameDe}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface.copy(alpha = 0.72f)
                    )
                    if (remainingText != null) {
                        Text(
                            text = remainingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warningText
                        )
                    }
                    if (camera.source == RadarSource.USER_FIXED_OSM &&
                        (camera.osmSyncStatus != OsmSyncStatus.NOT_APPLICABLE || !camera.osmSyncMessage.isNullOrBlank())
                    ) {
                        Text(
                            text = camera.osmSyncMessage ?: camera.osmSyncStatus.displayNameDe,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (camera.osmSyncStatus == OsmSyncStatus.SYNCED) colors.okText else colors.infoText
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canRetryOsm) {
                    TextButton(
                        onClick = onRetryOsm,
                        modifier = Modifier.rgbField(ThemeField.INFO, RgbPart.BACKGROUND),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.infoText)
                    ) {
                        Icon(
                            Icons.Default.CloudUpload,
                            contentDescription = null,
                            tint = colors.infoIcon,
                            modifier = Modifier
                                .size(18.dp)
                                .rgbField(ThemeField.INFO, RgbPart.ICON)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Erneut senden",
                            maxLines = 1,
                            color = colors.infoText,
                            modifier = Modifier.rgbField(ThemeField.INFO, RgbPart.TEXT)
                        )
                    }
                }
                IconButton(
                    onClick = onOpenOnOsm,
                    modifier = Modifier.rgbField(ThemeField.INFO, RgbPart.ICON)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Auf OpenStreetMap öffnen",
                        tint = colors.infoIcon
                    )
                }
                if (camera.source != RadarSource.OSM) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.rgbField(ThemeField.ALERT, RgbPart.ICON)
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Löschen",
                            tint = colors.alertIcon
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRadarDialog(
    allowOsmSubmission: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (RadarType, Int?, String) -> Unit
) {
    var selectedType by remember { mutableStateOf(RadarType.MOBILE) }
    var speedText by remember { mutableStateOf("50") }
    var labelText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Blitzer melden") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (allowOsmSubmission) {
                        "Mobil verschwindet nach 24 Std. automatisch. Fest wird sofort lokal aktiv gespeichert und an OpenStreetMap gemeldet."
                    } else {
                        "Mobil verschwindet nach 24 Std. automatisch. Fest wird sofort lokal aktiv gespeichert."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    FilterChip(
                        selected = selectedType == RadarType.MOBILE,
                        onClick = { selectedType = RadarType.MOBILE },
                        label = { Text("Mobil (24h)") }
                    )
                    FilterChip(
                        selected = selectedType == RadarType.FIXED,
                        onClick = { selectedType = RadarType.FIXED },
                        label = { Text("Fest") }
                    )
                    FilterChip(
                        selected = selectedType == RadarType.RED_LIGHT,
                        onClick = { selectedType = RadarType.RED_LIGHT },
                        label = { Text("Ampel") }
                    )
                }
                OutlinedTextField(
                    value = speedText,
                    onValueChange = { speedText = it.filter { ch -> ch.isDigit() }.take(3) },
                    label = { Text("Tempolimit (km/h)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = { Text("Hinweis (optional)") },
                    placeholder = { Text("z. B. Anhänger rechts") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onConfirm(selectedType, speedText.toIntOrNull(), labelText)
            }) {
                Text("Speichern")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Abbrechen")
            }
        }
    )
}

package com.slowsole.app.ui.screens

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import com.slowsole.app.ui.util.PermissionAndSystemHelper

private enum class RadarFilter(val labelDe: String) {
    ALL("Alle"),
    MOBILE("Mobil (24h)"),
    FIXED("Fest (OSM)"),
    PENDING_OSM("OSM offen")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RadarListScreen(
    cameras: List<RadarCamera>,
    cachedTiles: List<TileCacheEntity>,
    osmCacheStatus: OsmCacheStatus,
    onRefreshOsmNow: () -> Unit,
    onClearOsmCache: () -> Unit,
    onAddManualRadar: (RadarType, Int?, String) -> Unit,
    onRetryOsmSync: (RadarCamera) -> Unit,
    onDeleteCamera: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = slowSoleColors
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
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${cameras.size} Einträge · ${cachedTiles.size} Kacheln im Cache",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.rgbField(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Melden", maxLines = 1)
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
                    Text("OSM-Kacheln (15×15 km)", fontWeight = FontWeight.Bold)
                    Text(
                        text = osmCacheStatus.lastSyncMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRefreshOsmNow,
                            enabled = !osmCacheStatus.isFetching,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (osmCacheStatus.isFetching) "Lädt…" else "Umgebung aus OSM laden", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onClearOsmCache,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cache leeren", maxLines = 1)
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
                RadarFilter.entries.forEach { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text(item.labelDe) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Keine Einträge in dieser Ansicht",
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Lade oben deine Umgebung aus OpenStreetMap oder melde einen Blitzer per Sprache („Hey Radar“).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { camera ->
                RadarCameraRow(
                    camera = camera,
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

    val canRetryOsm = camera.source == RadarSource.USER_FIXED_OSM &&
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
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${camera.type.displayNameDe} · ${camera.source.displayNameDe}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (remainingText != null) {
                        Text(
                            text = remainingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warning
                        )
                    }
                    if (camera.source == RadarSource.USER_FIXED_OSM) {
                        Text(
                            text = camera.osmSyncMessage ?: camera.osmSyncStatus.displayNameDe,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (camera.osmSyncStatus == OsmSyncStatus.SYNCED) colors.ok else colors.info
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
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Erneut senden", maxLines = 1)
                    }
                }
                IconButton(onClick = onOpenOnOsm) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Auf OpenStreetMap öffnen")
                }
                if (camera.source != RadarSource.OSM) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Löschen")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRadarDialog(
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
                    text = "Mobil verschwindet nach 24 Std. automatisch. Fest wird sofort lokal aktiv & an OpenStreetMap gemeldet.",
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
                        label = { Text("Fest (OSM)") }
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

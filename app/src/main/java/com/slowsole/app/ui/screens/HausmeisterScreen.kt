package com.slowsole.app.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.material3.Card
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.slowsole.app.BuildConfig
import com.slowsole.app.data.hausmeister.HausmeisterEntry
import com.slowsole.app.data.hausmeister.HausmeisterStore
import com.slowsole.app.ui.theme.slowGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HausmeisterAction(val label: String) {
    CLEAR("Leeren"), PREVIEW("Vorschau"), SAVE("ZIP speichern"), SHARE("ZIP teilen")
}

@Composable
fun HausmeisterScreen(
    originScreen: String,
    entries: List<HausmeisterEntry>,
    troublesText: String,
    troublesCount: Int,
    onAdd: (screen: String, text: String, attachments: List<String>) -> Unit,
    onImportScreenshot: suspend (java.io.InputStream, String) -> String?,
    onUpdate: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onClear: (clearNotes: Boolean, clearScreenshots: Boolean, clearTroubles: Boolean) -> Unit,
    onExport: suspend () -> File,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var draft by rememberSaveable { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<String>>(emptyList()) }
    var menuOpen by remember { mutableStateOf(false) }
    var previewOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<HausmeisterEntry?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var clearNotes by remember { mutableStateOf(true) }
    var clearScreenshots by remember { mutableStateOf(true) }
    var clearTroubles by remember { mutableStateOf(true) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val extension = context.contentResolver.getType(uri)?.substringAfter('/')?.takeIf { it.matches(Regex("[A-Za-z0-9]+")) } ?: "jpg"
            val path = context.contentResolver.openInputStream(uri)?.use { onImportScreenshot(it, extension) }
            if (path != null) pendingAttachments = pendingAttachments + path
        }
    }
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.animateScrollToItem(entries.lastIndex)
    }

    val saveZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val zipFile = onExport()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        zipFile.inputStream().use { it.copyTo(out) }
                    } ?: error("Zieldatei nicht verfügbar")
                }
            }
        }
    }

    fun shareZip() {
        scope.launch {
            runCatching {
                val file = onExport()
                val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "SlowSole-Hausmeister-Paket")
                    putExtra(Intent.EXTRA_TEXT, "${entries.size} Notizen · $troublesCount Troubles · Screenshots")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Hausmeister-Paket teilen"))
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = menuOpen || previewOpen || editing != null || confirmClear) {
        when {
            confirmClear -> confirmClear = false
            editing != null -> editing = null
            previewOpen -> previewOpen = false
            else -> menuOpen = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Default.Handyman, "Zurück", tint = MaterialTheme.colorScheme.primary) }
            Column(Modifier.weight(1f)) {
                Text("Hausmeister", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("Offline · $originScreen · ${entries.size} Notizen · $troublesCount Troubles", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("SLOWSOLE", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Handyman, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Notizen für SlowSole", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(5.dp))
                    Text("Schreibe auf, was hakt oder verbessert werden soll. Screenshots werden zusammen mit dem Diagnose-Log exportiert.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(entries, key = { it.id }) { entry ->
                        Card(Modifier.fillMaxWidth().slowGlass(RoundedCornerShape(19.dp), elevated = false), shape = RoundedCornerShape(19.dp), colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color.Transparent)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.screen, color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text(formatTime(entry.createdAtEpochMs), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(entry.text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                                if (entry.attachments.isNotEmpty()) {
                                    Spacer(Modifier.height(7.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        items(entry.attachments, key = { it }) { path -> HausmeisterAttachmentThumbnail(path) }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    IconButton(onClick = { editing = entry; editDraft = entry.text }, modifier = Modifier.size(32.5.dp)) { Icon(Icons.Default.Edit, "Bearbeiten", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp)) }
                                    IconButton(onClick = { onDelete(entry.id) }, modifier = Modifier.size(32.5.dp)) { Icon(Icons.Default.DeleteOutline, "Löschen", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(17.dp)) }
                                }
                            }
                        }
                    }
                }
            }

            if (menuOpen) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.20f))) {
                    Box(Modifier.fillMaxSize().clickable { menuOpen = false })
                    Column(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        HausmeisterAction.entries.reversed().forEach { action ->
                            OutlinedButton(onClick = {
                                menuOpen = false
                                when (action) {
                                    HausmeisterAction.CLEAR -> confirmClear = true
                                    HausmeisterAction.PREVIEW -> previewOpen = true
                                    HausmeisterAction.SAVE -> saveZipPicker.launch("SlowSole-Hausmeister.zip")
                                    HausmeisterAction.SHARE -> shareZip()
                                }
                            }) { Text(action.label) }
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (pendingAttachments.isNotEmpty()) {
                Text("${pendingAttachments.size} Screenshot(s) werden angehängt", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Notiz oder Feedback") },
                    minLines = 1,
                    maxLines = 4,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
                    shape = RoundedCornerShape(20.dp)
                )
                IconButton(onClick = { importPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.size(46.dp).slowGlass(CircleShape, accent = MaterialTheme.colorScheme.secondary, elevated = true)) {
                    Icon(Icons.Default.AddPhotoAlternate, "Screenshot oder Foto anhängen", tint = MaterialTheme.colorScheme.primary)
                }
                Box(
                    modifier = Modifier.size(46.dp).slowGlass(CircleShape, accent = MaterialTheme.colorScheme.primary, elevated = true)
                        .combinedClickable(
                            enabled = draft.isNotBlank() || pendingAttachments.isNotEmpty(),
                            onClick = {
                                onAdd(originScreen, draft, pendingAttachments)
                                draft = ""
                                pendingAttachments = emptyList()
                            },
                            onLongClick = { menuOpen = true }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Notiz speichern. Lang drücken für Aktionen", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(3.dp))
            Text("Tippe auf Senden, lang drücken für Vorschau, Export und Leeren.", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f), fontSize = 10.sp, modifier = Modifier.padding(start = 8.dp))
        }
    }

    val target = editing
    if (target != null) {
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Notiz bearbeiten") },
            text = { OutlinedTextField(value = editDraft, onValueChange = { editDraft = it }, label = { Text("Notiz") }, minLines = 3) },
            confirmButton = { TextButton(onClick = { onUpdate(target.id, editDraft); editing = null }) { Text("Speichern") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Abbrechen") } }
        )
    }

    if (previewOpen) {
        AlertDialog(
            onDismissRequest = { previewOpen = false },
            title = { Text("Hausmeister-Bericht") },
            text = {
                Column(Modifier.height(420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("SlowSole ${BuildConfig.VERSION_NAME} · ${entries.size} Notizen · $troublesCount Troubles", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    entries.forEach { entry ->
                        Text("${formatTime(entry.createdAtEpochMs)} · ${entry.screen}\n${entry.text}\n${entry.attachments.size} Screenshot(s)", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Troubles-Log", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    SelectionContainer { Text(troublesText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { previewOpen = false; shareZip() }) { Icon(Icons.Default.Share, null); Text("ZIP teilen") } },
            dismissButton = { TextButton(onClick = { previewOpen = false }) { Text("Schließen") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Hausmeister leeren?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Wähle die Daten, die entfernt werden sollen.")
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(clearNotes, { clearNotes = it }); Text("Notizen (${entries.size})") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(clearScreenshots, { clearScreenshots = it }); Text("Bilder & Screenshots (${entries.sumOf { it.attachments.size }})") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(clearTroubles, { clearTroubles = it }); Text("Troubles-Log ($troublesCount)") }
                }
            },
            confirmButton = { TextButton(onClick = { onClear(clearNotes, clearScreenshots, clearTroubles); confirmClear = false }) { Text("Leeren") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Behalten") } }
        )
    }
}

private fun formatTime(epochMs: Long): String = SimpleDateFormat("dd.MM.yy · HH:mm", Locale.GERMANY).format(Date(epochMs))

@Composable
private fun HausmeisterAttachmentThumbnail(path: String) {
    val bitmap by androidx.compose.runtime.produceState<Bitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) { decodeHausmeisterThumbnail(path) }
    }
    if (bitmap == null) {
        Box(Modifier.size(86.dp, 66.dp).clip(RoundedCornerShape(12.dp)).slowGlass(RoundedCornerShape(12.dp)))
    } else {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Angehängter Screenshot",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(86.dp, 66.dp).clip(RoundedCornerShape(12.dp))
        )
    }
}

private fun decodeHausmeisterThumbnail(path: String): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 360 || bounds.outHeight / sampleSize > 360) sampleSize *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
}

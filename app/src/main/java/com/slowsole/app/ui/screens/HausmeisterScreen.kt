package com.slowsole.app.ui.screens

import android.net.Uri
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.slowsole.app.data.hausmeister.HausmeisterEntry
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HausmeisterScreen(
    originScreen: String,
    entries: List<HausmeisterEntry>,
    onAdd: (screen: String, text: String, attachments: List<String>) -> Unit,
    onImportScreenshot: suspend (java.io.InputStream) -> String?,
    onDelete: (Long) -> Unit,
    onExport: () -> File,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<String>>(emptyList()) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val path = context.contentResolver.openInputStream(uri)?.use { onImportScreenshot(it) }
                if (path != null) pendingAttachments = pendingAttachments + path
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Hausmeister") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Zurück") }
        })
        Column(Modifier.padding(16.dp).weight(1f)) {
            Text("Bereich: $originScreen", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3,
                label = { Text("Fehler, Idee oder Feedback") }, supportingText = { Text("${pendingAttachments.size} Screenshot(s) angehängt") })
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Default.AddPhotoAlternate, null); Text("Foto")
                }
                Button(onClick = { onAdd(originScreen, text, pendingAttachments); text = ""; pendingAttachments = emptyList() }) { Text("Speichern") }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(entries.sortedByDescending { it.createdAtEpochMs }, key = { it.id }) { entry ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(entry.screen, style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(4.dp)); Text(entry.text)
                            if (entry.attachments.isNotEmpty()) Text("${entry.attachments.size} Screenshot(s)", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(6.dp)); Button(onClick = { onDelete(entry.id) }) { Text("Löschen") }
                        }
                    }
                }
            }
        }
        Button(onClick = {
            val file = onExport()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"; putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "SlowSole Hausmeister-Paket")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Hausmeister-ZIP teilen"))
        }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Icon(Icons.Default.Archive, null); Text("Notizen, Screenshots & Troubles als ZIP teilen")
        }
    }
}

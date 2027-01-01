package com.slowsole.app.data.hausmeister

import android.content.Context
import com.slowsole.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HausmeisterStore(
    context: Context,
    private val nowProvider: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "hausmeister").apply { mkdirs() }
    val screenshotsDir = File(dir, "screenshots").apply { mkdirs() }
    private val jsonFile = File(dir, "entries.json")
    private val txtFile = File(dir, "hausmeister-notizen.txt")
    private val zipFile = File(dir, "slowsole-hausmeister.zip")
    private val troubleFile = File(dir, "troubles-log.txt")
    private val mutex = Mutex()

    private val _entries = MutableStateFlow<List<HausmeisterEntry>>(emptyList())
    val entries: StateFlow<List<HausmeisterEntry>> = _entries.asStateFlow()

    suspend fun preload() = withContext(Dispatchers.IO) { mutex.withLock { _entries.value = load() } }

    suspend fun add(screen: String, text: String, attachments: List<String> = emptyList()) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val clean = text.trim()
            val cleanAttachments = attachments.filter { it.isNotBlank() }
            if (clean.isEmpty() && cleanAttachments.isEmpty()) return@withContext null
            val current = _entries.value
            val entry = HausmeisterEntry(
                id = (current.maxOfOrNull { it.id } ?: 0L) + 1L,
                createdAtEpochMs = nowProvider(),
                screen = screen.ifBlank { "App" },
                text = clean.ifEmpty { "(Screenshot angehängt)" },
                attachments = cleanAttachments
            )
            persist(current + entry)
            entry
        }
    }

    suspend fun update(id: Long, text: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _entries.value.map { if (it.id == id) it.copy(text = text.trim()) else it }
            persist(updated)
        }
    }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val removed = _entries.value.firstOrNull { it.id == id }
            removed?.attachments?.forEach { runCatching { File(it).delete() } }
            persist(_entries.value.filterNot { it.id == id })
        }
    }

    suspend fun clear(clearNotes: Boolean, clearScreenshots: Boolean, clearTroubles: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (clearScreenshots) screenshotsDir.listFiles()?.forEach { runCatching { it.delete() } }
            val updated = if (clearNotes) emptyList() else _entries.value.map { if (clearScreenshots) it.copy(attachments = emptyList()) else it }
            persist(updated)
            if (clearTroubles) troubleFile.delete()
        }
    }

    fun logTrouble(category: String, detail: String) {
        runCatching {
            val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(nowProvider()).atZone(zoneId))
            troubleFile.appendText("[$stamp] [$category] $detail\n", Charsets.UTF_8)
        }
    }

    fun troublesText(): String = if (troubleFile.exists()) troubleFile.readText(Charsets.UTF_8) else "(Keine Troubles aufgezeichnet)"

    fun exportZip(): File {
        val entries = _entries.value
        val notes = formatNotes(entries)
        txtFile.writeText(notes, Charsets.UTF_8)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            zos.putNextEntry(ZipEntry(txtFile.name)); zos.write(notes.toByteArray(Charsets.UTF_8)); zos.closeEntry()
            val troubles = troublesText()
            zos.putNextEntry(ZipEntry(troubleFile.name)); zos.write(troubles.toByteArray(Charsets.UTF_8)); zos.closeEntry()
            entries.forEachIndexed { ei, entry ->
                entry.attachments.forEachIndexed { ai, path ->
                    val file = File(path)
                    if (file.exists()) {
                        val ext = file.extension.ifBlank { "jpg" }
                        zos.putNextEntry(ZipEntry("screenshots/${ei + 1}_${ai + 1}.${ext.lowercase(Locale.ROOT)}"))
                        file.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }
        return zipFile
    }

    suspend fun importScreenshot(source: java.io.InputStream): String? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(screenshotsDir, "hausmeister_${nowProvider()}.jpg")
            file.outputStream().use { source.copyTo(it) }
            file.absolutePath
        }.getOrNull()
    }

    private fun load(): List<HausmeisterEntry> = runCatching {
        if (!jsonFile.exists()) emptyList() else JSONObject(jsonFile.readText(Charsets.UTF_8)).getJSONArray("entries").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val at = o.optJSONArray("attachments")
                HausmeisterEntry(o.getLong("id"), o.getLong("created"), o.optString("screen", "App"), o.optString("text", ""),
                    (0 until (at?.length() ?: 0)).map { j -> at!!.getString(j) })
            }
        }
    }.getOrElse { emptyList() }

    private fun persist(entries: List<HausmeisterEntry>) {
        val root = JSONObject().apply {
            put("entries", JSONArray().apply {
                entries.forEach { e -> put(JSONObject().apply {
                    put("id", e.id); put("created", e.createdAtEpochMs); put("screen", e.screen); put("text", e.text)
                    put("attachments", JSONArray(e.attachments))
                }) }
            })
        }
        jsonFile.writeText(root.toString(), Charsets.UTF_8)
        txtFile.writeText(formatNotes(entries), Charsets.UTF_8)
        _entries.value = entries
    }

    private fun formatNotes(entries: List<HausmeisterEntry>): String = buildString {
        appendLine("SlowSole – Hausmeister-Notizen")
        appendLine("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Exportiert: ${DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.now().atZone(zoneId))}")
        appendLine()
        if (entries.isEmpty()) appendLine("(Keine Notizen)") else entries.forEach { e ->
            appendLine("[${DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(e.createdAtEpochMs).atZone(zoneId))}] [${e.screen}] ${e.text}")
            e.attachments.forEachIndexed { i, path -> appendLine("  Screenshot ${i + 1}: $path") }
            appendLine()
        }
    }
}

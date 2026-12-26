package com.slowsole.app.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

sealed class VoskModelState {
    data object NotInstalled : VoskModelState()
    data class Downloading(val progressPercent: Int, val downloadedMb: Float) : VoskModelState()
    data object Extracting : VoskModelState()
    data class Ready(val modelDirPath: String) : VoskModelState()
    data class Error(val message: String) : VoskModelState()
}

/**
 * Manages the compact offline German Vosk acoustic model (~46 MB) used for low-power,
 * zero-cloud-traffic "Hey Radar" wake-word standby during driving.
 */
class VoskModelManager(private val context: Context) {

    private val modelRootDir = File(context.filesDir, "vosk-model-de")

    private val _state = MutableStateFlow<VoskModelState>(initialState())
    val state: StateFlow<VoskModelState> = _state.asStateFlow()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    fun getInstalledModelPath(): String? {
        val dir = resolveModelDirectory(modelRootDir)
        return dir?.absolutePath
    }

    fun refreshState() {
        _state.value = initialState()
    }

    private fun initialState(): VoskModelState {
        val path = getInstalledModelPath()
        return if (path != null) VoskModelState.Ready(path) else VoskModelState.NotInstalled
    }

    suspend fun downloadAndInstallGermanModel(): Result<String> = withContext(Dispatchers.IO) {
        val tempZip = File(context.cacheDir, "vosk-model-small-de.zip")
        try {
            _state.value = VoskModelState.Downloading(0, 0f)
            val request = Request.Builder()
                .url(GERMAN_SMALL_MODEL_URL)
                .header("User-Agent", "SlowSole/1.0 (Android)")
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download fehlgeschlagen (HTTP ${response.code})")
                }
                val body = response.body
                val totalBytes = body.contentLength().coerceAtLeast(1L)
                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesReadTotal = 0L
                        var lastReportedPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            bytesReadTotal += read
                            val pct = ((bytesReadTotal * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                _state.value = VoskModelState.Downloading(
                                    progressPercent = pct,
                                    downloadedMb = bytesReadTotal / (1024f * 1024f)
                                )
                            }
                        }
                    }
                }
            }

            _state.value = VoskModelState.Extracting
            if (modelRootDir.exists()) modelRootDir.deleteRecursively()
            modelRootDir.mkdirs()

            extractZipSafely(tempZip, modelRootDir)
            tempZip.delete()

            val resolved = resolveModelDirectory(modelRootDir)
                ?: throw IOException("Entpacktes Sprachmodell unvollständig")

            _state.value = VoskModelState.Ready(resolved.absolutePath)
            Result.success(resolved.absolutePath)
        } catch (t: Throwable) {
            tempZip.delete()
            _state.value = VoskModelState.Error(t.message ?: "Fehler beim Herunterladen")
            Result.failure(t)
        }
    }

    suspend fun deleteModel() = withContext(Dispatchers.IO) {
        modelRootDir.deleteRecursively()
        _state.value = VoskModelState.NotInstalled
    }

    private fun extractZipSafely(zipFile: File, targetDir: File) {
        val canonicalTarget = targetDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                    throw SecurityException("Ungültiger ZIP-Pfad: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val len = zis.read(buffer)
                            if (len <= 0) break
                            fos.write(buffer, 0, len)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun resolveModelDirectory(root: File): File? {
        if (!root.exists() || !root.isDirectory) return null
        if (isValidVoskModelDir(root)) return root
        return root.listFiles()?.firstOrNull { it.isDirectory && isValidVoskModelDir(it) }
    }

    private fun isValidVoskModelDir(dir: File): Boolean =
        File(dir, "am").exists() && File(dir, "conf").exists()

    companion object {
        const val GERMAN_SMALL_MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-de-0.15.zip"
    }
}

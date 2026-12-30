package com.slowsole.app

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.slowsole.app.tools.SlowSoleRadarTools
import com.slowsole.app.voice.VoiceStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unsichtbarer Einstiegspunkt "Neuer Blitzer" für Gemini / OK Google / Bixby / Teilen-Menü / Deep-Links.
 *
 * Unterstützt:
 * - `slowsole://delete?count=1` (oder `count=2`): löscht die letzten eigenen Einträge
 * - `slowsole://report?type=mobile&distance=100&direction=behind&limit=100`
 * - `slowsole://report?text=...` oder Teilen-Menü (`ACTION_SEND`): meldet den Satz sofort
 * - Ohne Parameter (z. B. „Hey Google, öffne Neuer Blitzer“ oder Bixby „Hey Blitzer“):
 *   Start-Ton, danach direkte Sprachaufnahme für einen Satz (Melden oder Löschen).
 */
class ReportRadarActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SlowSoleApplication

        lifecycleScope.launch {
            val data: Uri? = intent?.data

            // 1) Explicit delete deep-link: slowsole://delete?count=1 or ?count=2
            if (data?.scheme == "slowsole" && data.host.equals("delete", ignoreCase = true)) {
                val count = data.getQueryParameter("count")?.toIntOrNull() ?: 1
                val result = SlowSoleRadarTools.deleteRecentRadars(app, count = count, speakConfirmation = true)
                Toast.makeText(this@ReportRadarActivity, result.messageDe, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }

            // 2) Structured report deep-link: slowsole://report?type=...&distance=...&direction=...&limit=...
            if (data?.scheme == "slowsole" && data.host.equals("report", ignoreCase = true)) {
                val textParam = data.getQueryParameter("text")?.takeIf { it.isNotBlank() }
                val distParam = data.getQueryParameter("distance")?.toIntOrNull()
                val limitParam = data.getQueryParameter("limit")?.toIntOrNull()
                val dirParam = data.getQueryParameter("direction")
                val typeParam = data.getQueryParameter("type")
                if (textParam != null || distParam != null || limitParam != null || dirParam != null || typeParam != null) {
                    val result = SlowSoleRadarTools.reportRadar(
                        app = app,
                        radarTypeRaw = typeParam,
                        distanceMeters = distParam,
                        directionRaw = dirParam,
                        speedLimitKmh = limitParam,
                        commandText = textParam,
                        speakConfirmation = true
                    )
                    Toast.makeText(this@ReportRadarActivity, result.messageDe, Toast.LENGTH_LONG).show()
                    finish()
                    return@launch
                }
            }

            // 3) Shared text or search query (e.g. Share from Gemini or Google Assistant)
            val sharedText = extractSharedText(intent)
                ?: withContext(Dispatchers.IO) { readSharedFileText(intent) }
            val text = sharedText?.let { pickCommandText(it) }
            if (text != null) {
                val result = SlowSoleRadarTools.executeNaturalCommand(app, text, speakConfirmation = true)
                Toast.makeText(this@ReportRadarActivity, result.messageDe, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }

            // 4) Interactive one-shot voice capture ("Hey Google, öffne Neuer Blitzer" / Bixby "Hey Blitzer")
            val settings = app.settingsRepository.settingsFlow.first()
            val micOk = ContextCompat.checkSelfPermission(
                this@ReportRadarActivity, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!micOk) {
                Toast.makeText(
                    this@ReportRadarActivity,
                    "Mikrofon-Erlaubnis fehlt – bitte in SlowSole unter „Optionen“ → „Berechtigungen“ erlauben.",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(Intent(this@ReportRadarActivity, MainActivity::class.java))
                finish()
                return@launch
            }

            app.voiceController.triggerManualCommandListening(
                outputMode = settings.audioOutputMode,
                defaultRadarType = settings.defaultReportedRadarType
            ) { parsed ->
                SlowSoleRadarTools.executeParsedCommand(app, parsed, speakConfirmation = false).messageDe
            }

            // Keep invisible foreground window open while speech recognition runs (max 30 s)
            var waited = 0L
            var started = false
            while (waited < 30_000L) {
                delay(250)
                waited += 250
                val stage = app.voiceController.state.value.stage
                val busy = stage == VoiceStage.LISTENING_COMMAND || stage == VoiceStage.PROCESSING
                if (busy) started = true
                if (started && !busy) break
                if (!started && waited > 4_000L) break
            }
            delay(3_000L) // Let TTS confirmation finish cleanly
            finish()
        }
    }

    private fun extractSharedText(intent: Intent?): String? {
        intent ?: return null
        intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { return it }
        intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    /** Reads the first radar-relevant line out of shared Gemini text/markdown. */
    private fun pickCommandText(raw: String): String? {
        val cleaned = raw.replace("\r\n", "\n").replace('`', ' ').trim()
        if (cleaned.isBlank()) return null
        val keyword = Regex(
            """\b(?:blitzer\w*|radar\w*|ampel\w*|stativ\w*|anhänger\w*|anhaenger\w*|streckenradar\w*|section|lösch\w*|entfern\w*)\b""",
            RegexOption.IGNORE_CASE
        )
        val line = cleaned.lines()
            .map { it.trim().trim('"', '\'', '•', '-', '*').trim() }
            .firstOrNull { it.isNotEmpty() && keyword.containsMatchIn(it) }
        return (line ?: cleaned).take(500)
    }

    /** Supports Gemini sharing a .txt/.json file via ACTION_SEND EXTRA_STREAM. */
    private fun readSharedFileText(intent: Intent?): String? {
        intent ?: return null
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri == null) return null
        return runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                while (sb.length < 100_000) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
        }.getOrNull()
    }
}

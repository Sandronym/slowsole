package com.slowsole.app

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.service.LiveRadarReporter
import com.slowsole.app.voice.VoiceStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unsichtbarer Einstiegspunkt "Neuer Blitzer" für Gemini / Google Assistant / Teilen-Menü / Launcher-Kürzel.
 *
 * - Mit Text (Teilen, `slowsole://report?text=...` oder `?distance=200&limit=100&type=mobile`):
 *   wird sofort gemeldet.
 * - Ohne Text: Es ertönt der Bestätigungston, dann hört SlowSole auf den Satz
 *   (z. B. „Neuer Blitzer vor ca. 200 Metern für 100“).
 */
class ReportRadarActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SlowSoleApplication
        val text = extractText(intent)

        lifecycleScope.launch {
            val settings = app.settingsRepository.settingsFlow.first()
            if (text != null) {
                val parsed = GermanRadarCommandParser.parse(text, settings.defaultReportedRadarType)
                val message = withContext(Dispatchers.IO) { LiveRadarReporter.report(app, parsed) }
                app.alertAudioPlayer.speakGerman(message, settings.audioOutputMode)
                Toast.makeText(this@ReportRadarActivity, message, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }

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
            ) { parsed -> LiveRadarReporter.report(app, parsed) }

            // Fenster offen halten, bis der Satz verarbeitet ist (Mikrofon braucht Vordergrund), max. 30 s.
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
            delay(3_000L) // Quittung noch vorlesen lassen
            finish()
        }
    }

    private fun extractText(intent: Intent?): String? {
        intent ?: return null
        intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { return it }
        intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }?.let { return it }
        val data: Uri = intent.data ?: return null
        data.getQueryParameter("text")?.takeIf { it.isNotBlank() }?.let { return it }

        val distance = data.getQueryParameter("distance")?.toIntOrNull()
        val limit = data.getQueryParameter("limit")?.toIntOrNull()
        val direction = data.getQueryParameter("direction")
        val type = data.getQueryParameter("type")
        if (distance == null && limit == null && direction == null && type == null) return null

        return buildString {
            append(
                when (type?.lowercase()) {
                    "fixed", "fest" -> "fester Blitzer"
                    "redlight", "ampel" -> "Ampelblitzer"
                    else -> "mobiler Blitzer"
                }
            )
            when {
                distance != null && direction.equals("ahead", true) -> append(" in $distance Metern")
                distance != null -> append(" vor $distance Metern")
                else -> append(" hier")
            }
            if (limit != null) append(" für $limit km/h")
        }
    }
}

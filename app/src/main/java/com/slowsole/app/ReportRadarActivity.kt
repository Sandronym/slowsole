package com.slowsole.app

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.slowsole.app.tools.SlowSoleRadarTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unsichtbarer Deep-Link- & Teilen-Einstieg für SlowSole (ohne eigene Spracheingabe):
 * - `slowsole://delete?count=1` (oder `count=2`): löscht die letzten eigenen Einträge
 * - `slowsole://report?type=mobile&distance=100&direction=behind&limit=100`
 * - `slowsole://report?text=...` oder Teilen-Menü (`ACTION_SEND`): führt den Befehl sofort aus
 * - Ohne Parameter: öffnet das SlowSole-Cockpit.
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

            // 3) Shared text or search query (e.g. Share from Gemini)
            val sharedText = extractSharedText(intent)
                ?: withContext(Dispatchers.IO) { readSharedFileText(intent) }
            val text = sharedText?.let { pickCommandText(it) }
            if (text != null) {
                val result = SlowSoleRadarTools.executeNaturalCommand(app, text, speakConfirmation = true)
                Toast.makeText(this@ReportRadarActivity, result.messageDe, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }

            // 4) Fallback: open main app
            startActivity(Intent(this@ReportRadarActivity, MainActivity::class.java))
            finish()
        }
    }

    private fun extractSharedText(intent: Intent?): String? {
        intent ?: return null
        intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { return it }
        intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    private fun pickCommandText(raw: String): String? {
        val cleaned = raw.replace("\r\n", "\n").replace('`', ' ').trim()
        if (cleaned.isBlank()) return null
        val keyword = Regex(
            """\b(?:blitzer\w*|radar\w*|ampel\w*|stativ\w*|anhänger\w*|anhaenger\w*|streckenradar\w*|section|baustelle\w*|temporär\w*|temporaer\w*|tempolimit\w*|schild\w*|korrektur\w*|lösch\w*|entfern\w*)\b""",
            RegexOption.IGNORE_CASE
        )
        val line = cleaned.lines()
            .map { it.trim().trim('"', '\'', '•', '-', '*').trim() }
            .firstOrNull { it.isNotEmpty() && keyword.containsMatchIn(it) }
        return (line ?: cleaned).take(500)
    }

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

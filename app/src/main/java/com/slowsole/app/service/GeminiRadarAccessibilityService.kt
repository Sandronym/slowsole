package com.slowsole.app.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.voice.RadarPlacementOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optionale Bedienungshilfe ("Gemini-Automatik"):
 * Liest ausschließlich im Gemini-/Google-Fenster nach Texteingaben, die wie ein
 * Radar-Befehl aussehen ("Neuer Radar ...", "Neuer Blitzer ...", "Hey Radar ...")
 * und meldet diesen automatisch über dieselbe Pipeline wie das Teilen-Menü.
 *
 * Es wird nichts gespeichert und nichts gemeldet, wenn keine Live-Position vorliegt
 * oder der Text keine Distanz/Tempo-Angabe enthält.
 */
class GeminiRadarAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val processing = AtomicBoolean(false)

    private var lastCheckAtMs = 0L
    private var lastSignature: String? = null
    private var lastSignatureAtMs = 0L

    private val triggerRegex = Regex(
        """\b(?:neuer|neuen|neue)\s+(?:radar|blitzer)\b|\bhey\s+radar\b""",
        RegexOption.IGNORE_CASE
    )
    private val hereRegex = Regex("""\b(?:hier|jetzt)\b""", RegexOption.IGNORE_CASE)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg !in WATCHED_PACKAGES) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheckAtMs < MIN_SCAN_INTERVAL_MS) return
        lastCheckAtMs = now

        val root = rootInActiveWindow ?: return
        val texts = ArrayList<String>(32)
        collectTexts(root, texts, depth = 0)
        if (texts.isEmpty()) return

        val candidate = texts.firstOrNull { looksLikeRadarCommand(it) } ?: return
        val parsed = GermanRadarCommandParser.parse(candidate)

        val signature = "${parsed.radarType}|${parsed.placement}|${parsed.speedLimitKmh}"
        if (signature == lastSignature && now - lastSignatureAtMs < DEDUPE_WINDOW_MS) return

        val app = application as? SlowSoleApplication ?: return
        val hasLiveLocation = app.drivingStateHolder.state.value.currentLocation != null ||
            app.liveBreadcrumbBuffer.latest() != null
        if (!hasLiveLocation) return
        if (!processing.compareAndSet(false, true)) return

        lastSignature = signature
        lastSignatureAtMs = now

        scope.launch {
            try {
                val settings = app.settingsRepository.settingsFlow.first()
                val message = withContext(Dispatchers.IO) {
                    LiveRadarReporter.report(app, parsed)
                }
                Toast.makeText(this@GeminiRadarAccessibilityService, message, Toast.LENGTH_LONG).show()
                app.alertAudioPlayer.speakGerman(message, settings.audioOutputMode)
            } finally {
                processing.set(false)
            }
        }
    }

    private fun looksLikeRadarCommand(raw: String): Boolean {
        val text = raw.trim()
        if (text.length !in 8..400) return false
        if (text.endsWith("?")) return false
        if (!triggerRegex.containsMatchIn(text)) return false
        val parsed: ParsedRadarCommand = GermanRadarCommandParser.parse(text)
        if (!parsed.recognizedKeywords) return false
        val hasPlacement = parsed.placement !is RadarPlacementOffset.Here
        val hasSpeed = parsed.speedLimitKmh != null
        val hasHere = hereRegex.containsMatchIn(text)
        return hasPlacement || hasSpeed || hasHere
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 30 || out.size >= 300) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) out.add(text)
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && desc != text) out.add(desc)
        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= 300) break
            collectTexts(node.getChild(i), out, depth + 1)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val WATCHED_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
        private const val MIN_SCAN_INTERVAL_MS = 300L
        private const val DEDUPE_WINDOW_MS = 30_000L
    }
}

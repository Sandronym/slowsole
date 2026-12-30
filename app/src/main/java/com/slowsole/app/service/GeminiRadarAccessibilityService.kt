package com.slowsole.app.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.voice.RadarPlacementOffset
import com.slowsole.app.tools.SlowSoleRadarTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optionale Bedienungshilfe ("Gemini- / Google-Automatik"):
 * Liest ausschließlich im Gemini-/Google-Fenster nach gesprochenen Blitzer-Befehlen
 * (z. B. „Neuer Blitzer vor 100 Metern für 100 km/h“, „Hey Blitzer vor 100 m für 80“,
 * „Blitzer in 200 Metern für 70“ oder „Lösche den letzten Blitzer / die letzten beiden Blitzer“)
 * und führt sie direkt über [SlowSoleRadarTools] aus – während einer Fahrt oder in der Demo-Teststrecke.
 *
 * Es werden keine fremden Texte gespeichert oder gesendet.
 */
class GeminiRadarAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val processing = AtomicBoolean(false)

    private var lastCheckAtMs = 0L
    private var lastSignature: String? = null
    private var lastSignatureAtMs = 0L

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

        val app = application as? SlowSoleApplication ?: return
        if (!SlowSoleRadarTools.canAcceptReport(app)) return

        val root = rootInActiveWindow ?: return
        val texts = ArrayList<String>(32)
        collectTexts(root, texts, depth = 0)
        if (texts.isEmpty()) return

        val matched = texts.firstNotNullOfOrNull { text ->
            matchGeminiCommand(text, RadarType.MOBILE)?.let { text to it }
        } ?: return

        val (rawText, parsed) = matched
        val signature = "${parsed.action}|${parsed.radarType}|${parsed.placement}|${parsed.speedLimitKmh}"
        val dedupeWindow = if (parsed.isDeleteCommand) DELETE_DEDUPE_WINDOW_MS else REPORT_DEDUPE_WINDOW_MS
        if (signature == lastSignature && now - lastSignatureAtMs < dedupeWindow) return
        if (!processing.compareAndSet(false, true)) return

        lastSignature = signature
        lastSignatureAtMs = now

        scope.launch {
            try {
                val settings = app.settingsRepository.settingsFlow.first()
                val finalParsed = GermanRadarCommandParser.parse(rawText, settings.defaultReportedRadarType)
                val result = SlowSoleRadarTools.executeParsedCommand(
                    app = app,
                    parsed = finalParsed,
                    speakConfirmation = true
                )
                Toast.makeText(this@GeminiRadarAccessibilityService, result.messageDe, Toast.LENGTH_LONG).show()
            } finally {
                processing.set(false)
            }
        }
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
        private const val REPORT_DEDUPE_WINDOW_MS = 30_000L
        private const val DELETE_DEDUPE_WINDOW_MS = 4_000L

        private val reportTriggerRegex = Regex(
            """\b(?:neuer|neuen|neue|mobiler|mobilen|fester|festen|stationärer|stationären)\s+(?:radar\w*|blitzer\w*|ampelblitzer\w*|streckenradar\w*)\b|\b(?:hey|ok|okay)\s+(?:radar|blitzer)\b|\b(?:blitzer|ampelblitzer|streckenradar)\s+(?:vor|in|hier|bei|jetzt|zurück|voraus|gerade)\b""",
            RegexOption.IGNORE_CASE
        )
        private val deleteTriggerRegex = Regex(
            """\b(?:lösch\w*|loesch\w*|entfern\w*|vergiss\w*)\b.*\b(?:blitzer\w*|radar\w*|eintrag\w*|einträge|eintraege)\b|\b(?:blitzer\w*|radar\w*|eintrag\w*|einträge|eintraege)\b.*\b(?:lösch\w*|loesch\w*|entfern\w*|vergiss\w*)\b""",
            RegexOption.IGNORE_CASE
        )
        private val assistantRefusalRegex = Regex(
            """\b(?:ich kann (?:leider )?(?:keine|nicht)|leider kann ich|als ki|keinen zugriff auf|nicht direkt (?:eintragen|melden|löschen)|kann ich nicht)\b""",
            RegexOption.IGNORE_CASE
        )
        private val hereRegex = Regex("""\b(?:hier|jetzt)\b""", RegexOption.IGNORE_CASE)

        /**
         * Pure testable matcher for Gemini/Google overlay texts.
         * Accepts natural report and delete commands while ignoring questions and Gemini's own refusal replies.
         */
        internal fun matchGeminiCommand(raw: String, defaultType: RadarType = RadarType.MOBILE): ParsedRadarCommand? {
            val text = raw.trim()
            if (text.length !in 8..320) return null
            if (text.endsWith("?")) return null
            if (assistantRefusalRegex.containsMatchIn(text)) return null

            val isDeleteCandidate = deleteTriggerRegex.containsMatchIn(text)
            val isReportCandidate = reportTriggerRegex.containsMatchIn(text)
            if (!isDeleteCandidate && !isReportCandidate) return null

            val parsed = GermanRadarCommandParser.parse(text, defaultType)
            if (parsed.isDeleteCommand) return parsed
            if (!parsed.isPlausibleRadarReport) return null

            val hasPlacement = parsed.placement !is RadarPlacementOffset.Here
            val hasSpeed = parsed.speedLimitKmh != null
            val hasHere = hereRegex.containsMatchIn(text)
            return if (hasPlacement || hasSpeed || hasHere) parsed else null
        }
    }
}

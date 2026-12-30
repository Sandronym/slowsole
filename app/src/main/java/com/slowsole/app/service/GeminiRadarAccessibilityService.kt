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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optionale Bedienungshilfe ("Gemini- / OK-Google-Automatik"):
 * Liest ausschließlich in den Fenstern von Google / Gemini (inkl. schwebendem „OK Google“-Overlay
 * über anderen Apps!) nach gesprochenen Blitzer-Befehlen oder Geminis formatierter Antwortzeile
 * (z. B. „Neuer mobiler Blitzer vor 100 m für 100 km/h“ oder „Lösche den letzten Blitzer“)
 * und führt sie direkt über [SlowSoleRadarTools] aus – während einer Fahrt oder in der Demo-Teststrecke.
 *
 * Es werden keine fremden Apps gelesen und keine anderen Texte gespeichert oder gesendet.
 */
class GeminiRadarAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val processing = AtomicBoolean(false)

    private var lastScanAtMs = 0L
    private var lastSignature: String? = null
    private var lastSignatureAtMs = 0L
    private var lastExecutedActionAtMs = 0L
    private var pendingDebounceJob: Job? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventType = event?.eventType ?: return
        if (eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        // Ignore events from non-Google apps except TYPE_WINDOWS_CHANGED (whose packageName is often null
        // when the floating "OK Google" / Gemini overlay sheet opens on top of Maps or SlowSole).
        val pkg = event.packageName?.toString()
        if (eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED && pkg != null && pkg !in WATCHED_PACKAGES) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastScanAtMs < MIN_SCAN_INTERVAL_MS) return
        lastScanAtMs = now

        val app = application as? SlowSoleApplication ?: return
        if (!SlowSoleRadarTools.canAcceptReport(app)) return

        val texts = collectGoogleOverlayAndAppTexts(event)
        if (texts.isEmpty()) return

        val matched = pickBestGeminiCommand(texts, RadarType.MOBILE) ?: return
        val (rawText, parsed) = matched

        val signature = "${parsed.action}|${parsed.radarType}|${parsed.placement}|${parsed.speedLimitKmh}"
        val dedupeWindow = if (parsed.isDeleteCommand) DELETE_DEDUPE_WINDOW_MS else REPORT_DEDUPE_WINDOW_MS
        if (signature == lastSignature && now - lastSignatureAtMs < dedupeWindow) return
        if (!parsed.isDeleteCommand && now - lastExecutedActionAtMs < ACTION_COOLDOWN_MS) return

        // Debounce briefly (900 ms) so live-streaming speech in the floating "OK Google" overlay finishes
        // (e.g. "Neuer Blitzer vor 100 m" -> "... für 100 km/h") and Gemini's formatted 1-line reply wins.
        pendingDebounceJob?.cancel()
        pendingDebounceJob = scope.launch {
            delay(STREAMING_DEBOUNCE_MS)
            val execNow = SystemClock.elapsedRealtime()
            val latestTexts = collectGoogleOverlayAndAppTexts(null)
            val finalCandidate = pickBestGeminiCommand(latestTexts, RadarType.MOBILE) ?: (rawText to parsed)
            val (finalRaw, finalQuickParsed) = finalCandidate
            val finalSig = "${finalQuickParsed.action}|${finalQuickParsed.radarType}|${finalQuickParsed.placement}|${finalQuickParsed.speedLimitKmh}"
            val finalDedupe = if (finalQuickParsed.isDeleteCommand) DELETE_DEDUPE_WINDOW_MS else REPORT_DEDUPE_WINDOW_MS
            if (finalSig == lastSignature && execNow - lastSignatureAtMs < finalDedupe) return@launch
            if (!finalQuickParsed.isDeleteCommand && execNow - lastExecutedActionAtMs < ACTION_COOLDOWN_MS) return@launch
            if (!processing.compareAndSet(false, true)) return@launch

            lastSignature = finalSig
            lastSignatureAtMs = execNow
            lastExecutedActionAtMs = execNow

            try {
                val settings = app.settingsRepository.settingsFlow.first()
                val finalParsed = GermanRadarCommandParser.parse(finalRaw, settings.defaultReportedRadarType)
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

    /**
     * Collects text ONLY from Google / Gemini windows — crucially inspecting ALL interactive windows
     * (`windows`) and the event source's window root, NOT just `rootInActiveWindow`!
     * That ensures the floating "OK Google" / Gemini sheet over Google Maps or the lock screen is read immediately.
     */
    private fun collectGoogleOverlayAndAppTexts(event: AccessibilityEvent?): List<String> {
        val texts = ArrayList<String>(48)
        val visitedRoots = ArrayList<AccessibilityNodeInfo>(4)

        fun tryAddRoot(candidate: AccessibilityNodeInfo?) {
            candidate ?: return
            val rootPkg = candidate.packageName?.toString()
            if (rootPkg !in WATCHED_PACKAGES) return
            if (visitedRoots.any { it == candidate }) return
            visitedRoots.add(candidate)
            collectTexts(candidate, texts, depth = 0)
        }

        // 1) All interactive windows (captures floating "OK Google" / Gemini overlay sheets over other apps)
        runCatching {
            windows?.forEach { window ->
                val root = window.root
                if (root != null) {
                    tryAddRoot(root)
                }
            }
        }

        // 2) Active window root (covers full-screen Gemini app)
        runCatching { tryAddRoot(rootInActiveWindow) }

        // 3) Climb from event.source to its root if not already visited
        runCatching {
            var node = event?.source
            var guard = 0
            while (node?.parent != null && guard < 25) {
                node = node.parent
                guard++
            }
            tryAddRoot(node)
        }

        return texts
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 30 || out.size >= 350) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) out.add(text)
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && desc != text) out.add(desc)
        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= 350) break
            collectTexts(node.getChild(i), out, depth + 1)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        pendingDebounceJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val WATCHED_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
        private const val MIN_SCAN_INTERVAL_MS = 250L
        private const val STREAMING_DEBOUNCE_MS = 900L
        private const val REPORT_DEDUPE_WINDOW_MS = 30_000L
        private const val DELETE_DEDUPE_WINDOW_MS = 4_000L
        private const val ACTION_COOLDOWN_MS = 6_000L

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
         * Picks the newest (bottom-most) valid command from a Gemini/Google window's text nodes so
         * older chat history at the top of the screen never shadows the latest spoken command or reply.
         */
        internal fun pickBestGeminiCommand(
            texts: List<String>,
            defaultType: RadarType = RadarType.MOBILE
        ): Pair<String, ParsedRadarCommand>? {
            // Walk backwards from bottom (newest bubble/overlay line) to top.
            for (i in texts.lastIndex downTo 0) {
                val raw = texts[i]
                val parsed = matchGeminiCommand(raw, defaultType)
                if (parsed != null) return raw to parsed
            }
            return null
        }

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

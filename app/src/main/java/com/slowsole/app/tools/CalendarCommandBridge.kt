package com.slowsole.app.tools

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

data class CalendarBridgeStatus(
    val isListening: Boolean = false,
    val activeModeLabel: String = "Standby (nur bei Fahrt/Demo aktiv)",
    val processedCount: Int = 0,
    val deletedCount: Int = 0,
    val lastCommandText: String? = null,
    val lastResultMessage: String? = null,
    val lastDiagnostic: String? = null,
    val lastProcessedAtMs: Long? = null,
    val lastVoiceStartAtMs: Long? = null,
    val lastTimeCompensationLabel: String? = null
)

data class ResolvedVoiceReferenceTime(
    val timestampMs: Long?,
    val offsetSeconds: Int,
    val label: String,
    val fromVoiceDetector: Boolean,
    internal val burstStartMs: Long? = null
)

/**
 * Passively tracks system-wide microphone activation edges (via Android's AudioRecordingCallback)
 * without recording audio or requiring RECORD_AUDIO permission.
 *
 * When a Google Calendar command arrives with cloud sync delay (e.g. 5–30 s later), this provides
 * the exact second-accurate timestamp of when the user *started speaking* ("OK Google, ...") so
 * SlowSole can jump back on its recorded GPS breadcrumb trail to that exact moment.
 */
class SpeechStartTimestampTracker(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxAgeMs: Long = 120_000L,
    private val maxBurstDurationMs: Long = 35_000L,
    private val googleFallbackSyncOffsetMs: Long = 6_000L
) {
    private data class SpeechBurst(
        val startMs: Long,
        var endMs: Long? = null,
        var consumed: Boolean = false
    )

    private val bursts = ArrayDeque<SpeechBurst>()
    private var wasRecording = false

    @Synchronized
    fun syncInitialState(isCurrentlyRecording: Boolean) {
        wasRecording = isCurrentlyRecording
    }

    /**
     * Records a recording state change from Android's [AudioManager.AudioRecordingCallback].
     * Returns the captured speech-start timestamp when a new speech burst begins, or null otherwise.
     */
    @Synchronized
    fun onRecordingStateChanged(
        isRecording: Boolean,
        isPhoneCallActive: Boolean = false
    ): Long? {
        val now = clockMs()
        var startedAtMs: Long? = null
        if (!wasRecording && isRecording && !isPhoneCallActive) {
            bursts.addLast(SpeechBurst(startMs = now))
            while (bursts.size > 10) {
                bursts.removeFirst()
            }
            startedAtMs = now
        } else if (wasRecording && !isRecording) {
            bursts.lastOrNull()?.let { latest ->
                if (latest.endMs == null) {
                    latest.endMs = now
                }
            }
        }
        wasRecording = isRecording
        return startedAtMs
    }

    /**
     * Finds the best retroactive reference timestamp for a calendar command arriving at [nowMs].
     * Does not mark the burst consumed until [markConsumed] is called (so GPS-fix retries keep it).
     */
    @Synchronized
    fun peekForCalendarCommand(
        nowMs: Long = clockMs(),
        isGoogleCloudCalendar: Boolean
    ): ResolvedVoiceReferenceTime {
        for (i in bursts.lastIndex downTo 0) {
            val burst = bursts[i]
            if (burst.consumed) continue
            val ageMs = nowMs - burst.startMs
            if (ageMs < 0L || ageMs > maxAgeMs) continue
            val durationMs = (burst.endMs ?: nowMs) - burst.startMs
            if (durationMs > maxBurstDurationMs) continue
            val offsetSec = (ageMs / 1_000L).toInt().coerceAtLeast(0)
            return ResolvedVoiceReferenceTime(
                timestampMs = burst.startMs,
                offsetSeconds = offsetSec,
                label = "Sprach-Start (-${offsetSec} s)",
                fromVoiceDetector = true,
                burstStartMs = burst.startMs
            )
        }

        return if (isGoogleCloudCalendar) {
            val fallbackSec = (googleFallbackSyncOffsetMs / 1_000L).toInt().coerceAtLeast(0)
            ResolvedVoiceReferenceTime(
                timestampMs = nowMs - googleFallbackSyncOffsetMs,
                offsetSeconds = fallbackSec,
                label = "Google-Fallback (-${fallbackSec} s)",
                fromVoiceDetector = false
            )
        } else {
            ResolvedVoiceReferenceTime(
                timestampMs = null,
                offsetSeconds = 0,
                label = "Sofort (lokal)",
                fromVoiceDetector = false
            )
        }
    }

    @Synchronized
    fun markConsumed(resolved: ResolvedVoiceReferenceTime) {
        val targetStart = resolved.burstStartMs ?: return
        for (i in bursts.lastIndex downTo 0) {
            if (bursts[i].startMs == targetStart) {
                bursts[i].consumed = true
                break
            }
        }
    }
}

data class HardfactsPopupContent(
    val headline: String,
    val detail: String,
    val isError: Boolean = false
)

/**
 * Pure helper functions for SlowSole's Calendar Bridge (JVM unit-testable without Android runtime).
 */
object CalendarCommandParser {

    /** 2030-01-01 00:00:00 UTC in epoch milliseconds. */
    const val TARGET_DAY_EPOCH_UTC_MS: Long = 1_893_456_000_000L

    /** Indexed 1-day search window covering 01.01.2030 in every timezone (UTC-12 .. UTC+14). */
    const val TARGET_DAY_WINDOW_START_MS: Long = TARGET_DAY_EPOCH_UTC_MS - 14L * 3_600_000L
    const val TARGET_DAY_WINDOW_END_MS: Long = TARGET_DAY_EPOCH_UTC_MS + 38L * 3_600_000L

    private val titlePrefixRegex = Regex(
        """^[\s"'„“‚‘•\-*]*?(?:\[\s*slow\s*sole\s*\]|slow\s*sole\s*[:\-–—])\s*(.*)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val inlineTagRegex = Regex(
        """(?:\[\s*slow\s*sole\s*\]|slow\s*sole\s*[:\-–—])\s*(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val looseTitlePrefixRegex = Regex(
        """^[\s"'„“‚‘•\-*]*?slow\s*sole\s+(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val samsungCalendarTagRegex = Regex(
        """^[\s\-–—:•|]*@?samsung\s*kalender[\s\-–—:•|]*""",
        RegexOption.IGNORE_CASE
    )
    private val bareTagOnlyRegex = Regex(
        """^[\s"'„“‚‘•\-*]*?(?:\[\s*slow\s*sole\s*\]|slow\s*sole)[\s"'„“‚‘\-–—]*(?:@?samsung\s*kalender[\s"'„“‚‘\-–—]*)?$""",
        RegexOption.IGNORE_CASE
    )
    private val testPingRegex = Regex(
        """^\s*(?:test\w*|ping|hallo|ok|check)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private fun cleanExtractedPayload(raw: String): String {
        var cleaned = raw.trim().trim('"', '\'', '„', '“', '‚', '‘').trim()
        cleaned = samsungCalendarTagRegex.replace(cleaned, "").trim()
        cleaned = cleaned.trimStart('-', '–', '—', ':', '|', '•').trim()
        return cleaned.take(300)
    }

    /**
     * Extracts the SlowSole command from a calendar event title/description ONLY if explicitly tagged
     * with `[SlowSole]` / `SlowSole:` (with optional `- @Samsung Kalender -` routing tag) or if it is
     * an unambiguous SlowSole radar/speed-zone command. Normal private calendar events always return null.
     */
    fun extractSlowSoleCommand(title: String?, description: String? = null): String? {
        val cleanTitle = title?.trim()?.trim('"', '\'', '„', '“', '‚', '‘')?.trim().orEmpty()
        val cleanDesc = description?.trim().orEmpty()

        if (cleanTitle.isNotEmpty()) {
            titlePrefixRegex.matchEntire(cleanTitle)?.let { match ->
                val payload = cleanExtractedPayload(match.groupValues[1])
                if (payload.isNotEmpty()) return payload
                if (cleanDesc.isNotEmpty()) {
                    val descLine = cleanDesc.lines().firstOrNull { it.isNotBlank() }?.let { cleanExtractedPayload(it) }
                    if (!descLine.isNullOrEmpty()) return descLine
                }
            }
            looseTitlePrefixRegex.matchEntire(cleanTitle)?.let { match ->
                val payload = cleanExtractedPayload(match.groupValues[1])
                if (payload.isNotEmpty()) return payload
            }
            inlineTagRegex.find(cleanTitle)?.let { match ->
                val payload = cleanExtractedPayload(match.groupValues[1])
                if (payload.isNotEmpty()) return payload
            }
            if (bareTagOnlyRegex.matches(cleanTitle) && cleanDesc.isNotEmpty()) {
                val descLine = cleanDesc.lines().firstOrNull { it.isNotBlank() }?.let { cleanExtractedPayload(it) }
                if (!descLine.isNullOrEmpty()) return descLine
            }
        }

        if (cleanDesc.isNotEmpty()) {
            inlineTagRegex.find(cleanDesc)?.let { match ->
                val payload = cleanExtractedPayload(match.groupValues[1])
                if (payload.isNotEmpty()) return payload
            }
        }

        // Safe untagged fallback: if Gemini wrote a clear SlowSole command directly into the calendar
        // title without the [SlowSole] prefix (e.g. "Neuer Blitzer vor 100m für 100kmh" or
        // "Baustelle 80 für 2 km"), still accept it while ignoring all normal private appointments.
        if (cleanTitle.isNotEmpty()) {
            val cleanedFallback = cleanExtractedPayload(cleanTitle)
            val parsed = GermanRadarCommandParser.parse(cleanedFallback)
            if (parsed.isPlausibleRadarReport ||
                (parsed.isSpeedZoneReport && parsed.speedLimitKmh != null && parsed.speedZoneKind != null)
            ) {
                return cleanedFallback
            }
        }
        return null
    }

    fun isTestPingCommand(command: String): Boolean = testPingRegex.matches(command.trim())

    fun isGoogleCloudCalendar(accountType: String?): Boolean =
        accountType.equals("com.google", ignoreCase = true)

    /**
     * Formats concise Hardfacts for the silent confirmation popup (no "24h" / "Gültig für 24 Stunden" fluff).
     */
    fun formatHardfactsPopup(
        result: RadarToolResult,
        timeCompensationSeconds: Int = 0
    ): HardfactsPopupContent {
        if (!result.success) {
            return HardfactsPopupContent(
                headline = "Nicht gespeichert",
                detail = result.messageDe.take(60),
                isError = true
            )
        }
        if (result.deletedCount > 0) {
            val detail = if (result.messageDe.contains("Tempolimit", ignoreCase = true) ||
                result.messageDe.contains("Baustelle", ignoreCase = true)
            ) {
                "Tempolimit beendet"
            } else if (result.deletedCount == 1) {
                "Letzter Blitzer"
            } else {
                "Letzte ${result.deletedCount} Blitzer"
            }
            return HardfactsPopupContent(headline = "Gelöscht", detail = detail)
        }

        val cleanType = (result.radarTypeDe ?: "Blitzer")
            .replace(Regex("""\s*\(\s*24\s*h\s*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(\s*fest\s*\)""", RegexOption.IGNORE_CASE), "")
            .replace("Baustelle / Temporär", "Baustelle")
            .trim()
        val limitPart = result.speedLimitKmh?.let { " · $it km/h" } ?: ""
        val headline = "$cleanType$limitPart"

        val detailParts = ArrayList<String>(3)
        result.zoneLengthMeters?.let { meters ->
            val lenStr = if (meters >= 1000.0) {
                val km = meters / 1000.0
                if (km % 1.0 == 0.0) "${km.toInt()} km" else String.format(Locale.GERMAN, "%.1f km", km)
            } else {
                "${meters.toInt()} m"
            }
            detailParts.add(lenStr)
        }
        result.placementDe?.takeIf { it.isNotBlank() }?.let { pos ->
            val nicePos = if (pos.equals("aktuelle Position", ignoreCase = true)) {
                "Aktuelle Position"
            } else {
                pos
            }
            detailParts.add(nicePos)
        }
        if (timeCompensationSeconds >= 2) {
            detailParts.add("-${timeCompensationSeconds} s")
        }
        val detail = detailParts.joinToString(" · ")
        return HardfactsPopupContent(headline = headline, detail = detail)
    }

    /**
     * Ready-to-copy German instruction prompt for Gemini ("Anweisungen für Gemini" / "Gemerkte Informationen").
     * Uses Google Calendar (Gemini's native default tool -> reliable on Turn 1 without Samsung-vs-Google routing fights)
     * and schedules for overmorrow at 03:00 WITHOUT reminder (> 48 h away so zero notifications today, always inside
     * Android's local sync window). Cloud sync latency is automatically neutralized by SlowSole's GPS time-jump back
     * to the exact speech-start timestamp.
     */
    const val GEMINI_INSTRUCTIONS_PROMPT_DE: String =
        "SLOWSOLE-REGEL FÜR BLITZER & TEMPOLIMITS:\n" +
            "Wenn ich einen Blitzer, Radar, eine Baustelle, ein Tempolimit, eine Schild-Korrektur, „SlowSole“ oder „lösche den letzten Blitzer“ / „Baustelle Ende“ melde:\n" +
            "1. Erstelle SOFORT im ersten Schritt ohne Rückfragen einen normalen Termin in meinem Kalender (Google Kalender).\n" +
            "2. Übersetze meinen gesprochenen Satz (auch umgangssprachlich) in dieses kurze Titel-Format mit [SlowSole] vorne:\n" +
            "   - Mobiler Blitzer (Standard, wenn nicht „fest“/„stationär“/„Ampel“ gesagt wird):\n" +
            "     z. B. „bin gerade vor 50 m an einem 50er Blitzer vorbei“ → [SlowSole] Mobiler Blitzer vor 50 m für 50 km/h\n" +
            "   - Fester Blitzer:\n" +
            "     → [SlowSole] Fester Blitzer hier für 50 km/h\n" +
            "   - Baustelle / temporäres Tempolimit:\n" +
            "     → [SlowSole] Baustelle 80 für 2 km\n" +
            "   - Schild-Korrektur:\n" +
            "     → [SlowSole] Schild 70 beginnt 200 m früher\n" +
            "   - Löschen / Beenden:\n" +
            "     → [SlowSole] Baustelle Ende  oder  [SlowSole] Lösche den letzten Blitzer\n" +
            "3. Datum & Uhrzeit: IMMER übermorgen von 03:00 bis 03:05 Uhr, OHNE Erinnerung (niemals heute).\n" +
            "4. Antworte danach ausschließlich mit: OK\n\n" +
            "Alle anderen normalen Alltagstermine (ohne Blitzer/Baustelle/SlowSole) lege ganz normal wie gewohnt im Google Kalender an."
}

/**
 * High-speed official Android CalendarContract bridge for hands-free "OK Google" / Gemini commands.
 *
 * Speed & accuracy optimizations:
 * - Observes the entire `CalendarContract.CONTENT_URI` tree (`notifyForDescendants = true`) for instant
 *   notifications from Samsung Calendar / Google Calendar.
 * - Hot-path scans ONLY the indexed single target day (`01.01.2030`) every 1 s during active driving/demo
 *   (< 1 ms indexed SQLite range lookup, cached settings with zero DataStore reads per tick), while
 *   the ContentObserver reacts instantaneously on writes.
 * - Secondary fallback sweep every 10 s catches any `[SlowSole]` event if Gemini ignored the fixed date.
 * - Silent confirmation: NO TTS voice message; displays a concise Hardfacts popup (~3 s) instead.
 */
class CalendarCommandBridge(
    private val app: SlowSoleApplication
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanMutex = Mutex()
    private val activeSources = LinkedHashSet<String>()
    private val processedEventIds = LinkedHashSet<Long>()

    private var observerRegistered = false
    private var audioCallbackRegistered = false
    private var fastPollJob: Job? = null
    private var lastFallbackSweepMs = 0L

    private val voiceTracker = SpeechStartTimestampTracker()
    private val audioManager: AudioManager? =
        app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    @Volatile
    private var bridgeEnabledCached: Boolean = true

    @Volatile
    private var autoDeleteCached: Boolean = true

    private val _status = MutableStateFlow(CalendarBridgeStatus())
    val status: StateFlow<CalendarBridgeStatus> = _status.asStateFlow()

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            val mode = runCatching { audioManager?.mode ?: AudioManager.MODE_NORMAL }.getOrDefault(AudioManager.MODE_NORMAL)
            val isCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
            val startedAtMs = voiceTracker.onRecordingStateChanged(
                isRecording = configs.isNotEmpty(),
                isPhoneCallActive = isCall
            )
            if (startedAtMs != null) {
                _status.value = _status.value.copy(lastVoiceStartAtMs = startedAtMs)
            }
        }
    }

    private val calendarObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            triggerScan(includeFallbackSweep = true)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            triggerScan(includeFallbackSweep = true)
        }
    }

    init {
        scope.launch {
            app.settingsRepository.settingsFlow.collect { s ->
                bridgeEnabledCached = s.calendarBridgeEnabled
                autoDeleteCached = s.calendarBridgeAutoDelete
            }
        }
    }

    fun start(sourceTag: String) {
        synchronized(activeSources) {
            activeSources.add(sourceTag)
            refreshObserverLocked()
        }
        triggerScan(includeFallbackSweep = true)
    }

    fun stop(sourceTag: String) {
        synchronized(activeSources) {
            activeSources.remove(sourceTag)
            refreshObserverLocked()
        }
    }

    fun triggerScan(includeFallbackSweep: Boolean = true) {
        scope.launch {
            scanAndConsumePendingEvents(includeFallbackSweep = includeFallbackSweep)
        }
    }

    private fun refreshObserverLocked() {
        val shouldListen = activeSources.isNotEmpty()
        if (shouldListen) {
            if (!observerRegistered && hasCalendarReadPermission(app)) {
                runCatching {
                    app.contentResolver.registerContentObserver(
                        CalendarContract.CONTENT_URI,
                        true,
                        calendarObserver
                    )
                    observerRegistered = true
                }.getOrNull()
            }
            val am = audioManager
            if (!audioCallbackRegistered && am != null) {
                runCatching {
                    val currentlyRecording = am.activeRecordingConfigurations.isNotEmpty()
                    voiceTracker.syncInitialState(currentlyRecording)
                    am.registerAudioRecordingCallback(recordingCallback, mainHandler)
                    audioCallbackRegistered = true
                }.getOrNull()
            }
            if (fastPollJob == null || fastPollJob?.isActive != true) {
                fastPollJob = scope.launch {
                    while (isActive) {
                        delay(FAST_POLL_INTERVAL_MS)
                        val now = System.currentTimeMillis()
                        val doFallback = (now - lastFallbackSweepMs) >= FALLBACK_SWEEP_INTERVAL_MS
                        scanAndConsumePendingEvents(includeFallbackSweep = doFallback)
                    }
                }
            }
            val modeLabel = when {
                "live" in activeSources -> "Aktiv · 1-Sek.-Raster (Live-Fahrt)"
                "demo" in activeSources -> "Aktiv · 1-Sek.-Raster (Demo)"
                "ui" in activeSources -> "Aktiv · 1-Sek.-Raster (App offen)"
                else -> "Aktiv"
            }
            _status.value = _status.value.copy(
                isListening = true,
                activeModeLabel = modeLabel
            )
        } else {
            if (observerRegistered) {
                runCatching { app.contentResolver.unregisterContentObserver(calendarObserver) }.getOrNull()
                observerRegistered = false
            }
            val am = audioManager
            if (audioCallbackRegistered && am != null) {
                runCatching { am.unregisterAudioRecordingCallback(recordingCallback) }.getOrNull()
                audioCallbackRegistered = false
            }
            fastPollJob?.cancel()
            fastPollJob = null
            _status.value = _status.value.copy(
                isListening = false,
                activeModeLabel = "Standby (nur bei Fahrt/Demo aktiv)"
            )
        }
    }

    suspend fun scanAndConsumePendingEvents(
        includeFallbackSweep: Boolean = true,
        manualTrigger: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            if (!bridgeEnabledCached) return@withLock 0
            if (!hasCalendarReadPermission(app)) {
                _status.value = _status.value.copy(lastDiagnostic = "Kalender-Berechtigung fehlt")
                return@withLock 0
            }

            synchronized(activeSources) {
                if (activeSources.isNotEmpty() && !observerRegistered) {
                    refreshObserverLocked()
                }
            }

            // 1) Hot path: indexed near-term lookup (today -6h .. +7 days)
            val (nearCandidates, scannedNear, nearError, sampleTitle) = queryNearTermEvents(app)
            var candidates = nearCandidates

            // 2) Secondary fallback sweep (catches any off-date [SlowSole] event e.g. from older 2030 prompt)
            if (candidates.isEmpty() && (includeFallbackSweep || manualTrigger)) {
                lastFallbackSweepMs = System.currentTimeMillis()
                candidates = queryFallbackSlowSoleEvents(app)
            }

            if (manualTrigger || includeFallbackSweep || candidates.isNotEmpty() || nearError != null) {
                val calCount = countVisibleCalendars(app)
                val diag = when {
                    nearError != null -> "Kalender-Fehler: $nearError"
                    candidates.isNotEmpty() -> "$calCount Kalender · ${candidates.size} [SlowSole] gefunden"
                    !sampleTitle.isNullOrBlank() ->
                        "$calCount Kalender · $scannedNear Termine (7 Tage) · 0 [SlowSole] · letzter: „${sampleTitle.take(26)}“"
                    else ->
                        "$calCount Kalender · $scannedNear Termine (7 Tage) · 0 [SlowSole]"
                }
                _status.value = _status.value.copy(lastDiagnostic = diag)
            }

            if (candidates.isEmpty()) return@withLock 0

            var handled = 0
            val canWrite = hasCalendarWritePermission(app)
            for (event in candidates) {
                if (event.id in processedEventIds) continue

                val popupContent: HardfactsPopupContent
                val shouldKeepForGpsRetry: Boolean
                var resolvedTime: ResolvedVoiceReferenceTime? = null
                if (CalendarCommandParser.isTestPingCommand(event.commandText)) {
                    popupContent = HardfactsPopupContent(
                        headline = "SlowSole OK",
                        detail = "Kalender-Brücke aktiv"
                    )
                    shouldKeepForGpsRetry = false
                } else {
                    val isGoogleCloud = CalendarCommandParser.isGoogleCloudCalendar(event.accountType)
                    val refTime = voiceTracker.peekForCalendarCommand(isGoogleCloudCalendar = isGoogleCloud)
                    resolvedTime = refTime
                    val res = SlowSoleRadarTools.executeNaturalCommand(
                        app = app,
                        rawText = event.commandText,
                        speakConfirmation = false,
                        referenceTimestampMs = refTime.timestampMs
                    )
                    popupContent = CalendarCommandParser.formatHardfactsPopup(
                        result = res,
                        timeCompensationSeconds = if (res.success && res.deletedCount == 0) refTime.offsetSeconds else 0
                    )
                    // If GPS fix isn't ready yet, do NOT permanently drop or delete the event while driving!
                    shouldKeepForGpsRetry = !res.success && res.driveMode == "inactive" && "live" in activeSources
                }

                if (shouldKeepForGpsRetry) {
                    _status.value = _status.value.copy(
                        lastCommandText = event.commandText,
                        lastResultMessage = "Wartet auf GPS-Fix…"
                    )
                    continue
                }

                resolvedTime?.let { voiceTracker.markConsumed(it) }

                processedEventIds.add(event.id)
                if (processedEventIds.size > 200) {
                    val oldest = processedEventIds.firstOrNull()
                    if (oldest != null) processedEventIds.remove(oldest)
                }

                // Show brief Hardfacts popup immediately (silent, no TTS)
                app.overlayManager.showHardfactsPopup(
                    headline = popupContent.headline,
                    detail = popupContent.detail,
                    isError = popupContent.isError
                )

                // Purge reminders & delete helper event immediately
                var deleted = false
                if (autoDeleteCached && canWrite) {
                    deleted = deleteCalendarEvent(app, event.id)
                }

                handled++
                val prev = _status.value
                _status.value = prev.copy(
                    processedCount = prev.processedCount + 1,
                    deletedCount = prev.deletedCount + if (deleted) 1 else 0,
                    lastCommandText = event.commandText,
                    lastResultMessage = "${popupContent.headline}${if (popupContent.detail.isNotBlank()) " · ${popupContent.detail}" else ""}",
                    lastProcessedAtMs = System.currentTimeMillis(),
                    lastTimeCompensationLabel = resolvedTime?.label ?: prev.lastTimeCompensationLabel
                )
            }
            handled
        }
    }

    private data class CalendarCommandEvent(
        val id: Long,
        val commandText: String,
        val dtStartMs: Long,
        val accountType: String? = null
    )

    private data class NearQueryOutcome(
        val events: List<CalendarCommandEvent>,
        val scannedRows: Int,
        val errorMessage: String?,
        val sampleTitle: String? = null
    )

    /**
     * Ultra-fast indexed DTSTART range query covering today (-6 h) through +7 days (includes "übermorgen").
     * Always stays well inside Android's local sync window AND hits Google/Samsung Calendar cleanly.
     */
    private fun queryNearTermEvents(context: Context): NearQueryOutcome {
        val nowMs = System.currentTimeMillis()
        val windowStart = nowMs - 6L * 3_600_000L
        val windowEnd = nowMs + 7L * 24L * 3_600_000L
        val projectionWithAccount = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.ACCOUNT_TYPE
        )
        val projectionPlain = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART
        )
        val selectionWithDeleted =
            "(${CalendarContract.Events.DELETED} IS NULL OR ${CalendarContract.Events.DELETED} != 1) AND " +
                "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
        val selectionArgs = arrayOf(windowStart.toString(), windowEnd.toString())

        val firstTry = runCatching {
            readEventsFromQuery(
                context = context,
                projection = projectionWithAccount,
                selection = selectionWithDeleted,
                selectionArgs = selectionArgs,
                sortOrder = "${CalendarContract.Events._ID} DESC",
                fallbackNowMs = nowMs
            )
        }
        if (firstTry.isSuccess) {
            return firstTry.getOrThrow()
        }

        // Defensive retry without DELETED / ACCOUNT_TYPE in case a manufacturer provider restricts them
        val selectionPlain = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
        val secondTry = runCatching {
            readEventsFromQuery(
                context = context,
                projection = projectionPlain,
                selection = selectionPlain,
                selectionArgs = selectionArgs,
                sortOrder = "${CalendarContract.Events._ID} DESC",
                fallbackNowMs = nowMs
            )
        }
        return secondTry.fold(
            onSuccess = { it },
            onFailure = { err ->
                NearQueryOutcome(
                    events = emptyList(),
                    scannedRows = 0,
                    errorMessage = err.message?.take(80) ?: err.javaClass.simpleName
                )
            }
        )
    }

    private fun countVisibleCalendars(context: Context): Int = runCatching {
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            null,
            null,
            null
        )?.use { it.count } ?: 0
    }.getOrDefault(0)

    /**
     * Secondary fallback sweep for any `[SlowSole]` event Gemini might have placed outside the 7-day window.
     */
    private fun queryFallbackSlowSoleEvents(context: Context): List<CalendarCommandEvent> {
        val nowMs = System.currentTimeMillis()
        val projectionWithAccount = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.ACCOUNT_TYPE
        )
        val projectionPlain = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART
        )
        val targetedSelection =
            "(${CalendarContract.Events.DELETED} IS NULL OR ${CalendarContract.Events.DELETED} != 1) AND (" +
                "${CalendarContract.Events.TITLE} LIKE ? OR ${CalendarContract.Events.TITLE} LIKE ? OR " +
                "${CalendarContract.Events.DESCRIPTION} LIKE ? OR ${CalendarContract.Events.DESCRIPTION} LIKE ?)"
        val targetedArgs = arrayOf("%slowsole%", "%slow sole%", "%slowsole%", "%slow sole%")

        val targeted = runCatching {
            readEventsFromQuery(
                context = context,
                projection = projectionWithAccount,
                selection = targetedSelection,
                selectionArgs = targetedArgs,
                sortOrder = "${CalendarContract.Events._ID} DESC",
                fallbackNowMs = nowMs,
                limit = 20
            ).events
        }
        if (targeted.isSuccess) return targeted.getOrDefault(emptyList())

        // Fallback without DELETED / ACCOUNT_TYPE column
        val plainSelection =
            "${CalendarContract.Events.TITLE} LIKE ? OR ${CalendarContract.Events.TITLE} LIKE ? OR " +
                "${CalendarContract.Events.DESCRIPTION} LIKE ? OR ${CalendarContract.Events.DESCRIPTION} LIKE ?"
        return runCatching {
            readEventsFromQuery(
                context = context,
                projection = projectionPlain,
                selection = plainSelection,
                selectionArgs = targetedArgs,
                sortOrder = "${CalendarContract.Events._ID} DESC",
                fallbackNowMs = nowMs,
                limit = 20
            ).events
        }.getOrDefault(emptyList())
    }

    private fun readEventsFromQuery(
        context: Context,
        projection: Array<String>,
        selection: String,
        selectionArgs: Array<String>?,
        sortOrder: String,
        fallbackNowMs: Long,
        limit: Int = Int.MAX_VALUE
    ): NearQueryOutcome {
        val results = ArrayList<CalendarCommandEvent>()
        var scanned = 0
        var firstTitle: String? = null
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CalendarContract.Events._ID)
            val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
            val descIdx = cursor.getColumnIndex(CalendarContract.Events.DESCRIPTION)
            val startIdx = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
            val accountIdx = cursor.getColumnIndex(CalendarContract.Events.ACCOUNT_TYPE)
            while (cursor.moveToNext() && scanned < limit) {
                scanned++
                if (idIdx < 0) continue
                val id = cursor.getLong(idIdx)
                val title = if (titleIdx >= 0) cursor.getString(titleIdx) else null
                if (firstTitle == null && !title.isNullOrBlank()) firstTitle = title.trim()
                if (id in processedEventIds) continue
                val desc = if (descIdx >= 0) cursor.getString(descIdx) else null
                val cmd = CalendarCommandParser.extractSlowSoleCommand(title, desc) ?: continue
                val dtStart = if (startIdx >= 0) cursor.getLong(startIdx) else fallbackNowMs
                val accountType = if (accountIdx >= 0) cursor.getString(accountIdx) else null
                results.add(
                    CalendarCommandEvent(
                        id = id,
                        commandText = cmd,
                        dtStartMs = dtStart,
                        accountType = accountType
                    )
                )
            }
        }
        return NearQueryOutcome(
            events = results,
            scannedRows = scanned,
            errorMessage = null,
            sampleTitle = firstTitle
        )
    }

    private fun deleteCalendarEvent(context: Context, eventId: Long): Boolean {
        runCatching {
            context.contentResolver.delete(
                CalendarContract.Reminders.CONTENT_URI,
                "${CalendarContract.Reminders.EVENT_ID} = ?",
                arrayOf(eventId.toString())
            )
        }.getOrNull()
        return runCatching {
            val deleteUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            context.contentResolver.delete(deleteUri, null, null) > 0
        }.getOrDefault(false)
    }

    companion object {
        private const val FAST_POLL_INTERVAL_MS = 1_000L
        private const val FALLBACK_SWEEP_INTERVAL_MS = 10_000L

        fun hasCalendarReadPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

        fun hasCalendarWritePermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED
    }
}

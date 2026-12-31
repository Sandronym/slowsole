package com.slowsole.app.tools

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.slowsole.app.SlowSoleApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CalendarBridgeStatus(
    val isListening: Boolean = false,
    val activeModeLabel: String = "Standby (nur bei Fahrt/Demo aktiv)",
    val processedCount: Int = 0,
    val deletedCount: Int = 0,
    val lastCommandText: String? = null,
    val lastResultMessage: String? = null,
    val lastProcessedAtMs: Long? = null
)

/**
 * Pure helper functions for SlowSole's Calendar Bridge (JVM unit-testable without Android runtime).
 */
object CalendarCommandParser {

    private val titlePrefixRegex = Regex(
        """^\s*(?:\[\s*slow\s*sole\s*\]|slow\s*sole\s*[:\-–—])\s*(.*)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val looseTitlePrefixRegex = Regex(
        """^\s*slow\s*sole\s+(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val bareTagOnlyRegex = Regex(
        """^\s*(?:\[\s*slow\s*sole\s*\]|slow\s*sole)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val testPingRegex = Regex(
        """^\s*(?:test\w*|ping|hallo|ok|check)\s*$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts the SlowSole command from a calendar event title/description ONLY if explicitly tagged
     * with `[SlowSole]` or `SlowSole:` / `SlowSole ...`. Normal private calendar events always return null.
     */
    fun extractSlowSoleCommand(title: String?, description: String? = null): String? {
        val cleanTitle = title?.trim().orEmpty()
        val cleanDesc = description?.trim().orEmpty()

        if (cleanTitle.isNotEmpty()) {
            titlePrefixRegex.matchEntire(cleanTitle)?.let { match ->
                val payload = match.groupValues[1].trim()
                if (payload.isNotEmpty()) return payload.take(300)
                if (cleanDesc.isNotEmpty()) return cleanDesc.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(300)
            }
            looseTitlePrefixRegex.matchEntire(cleanTitle)?.let { match ->
                val payload = match.groupValues[1].trim()
                if (payload.isNotEmpty()) return payload.take(300)
            }
            if (bareTagOnlyRegex.matches(cleanTitle) && cleanDesc.isNotEmpty()) {
                return cleanDesc.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(300)
            }
        }

        if (cleanDesc.isNotEmpty()) {
            titlePrefixRegex.matchEntire(cleanDesc)?.let { match ->
                val payload = match.groupValues[1].trim()
                if (payload.isNotEmpty()) return payload.take(300)
            }
        }
        return null
    }

    fun isTestPingCommand(command: String): Boolean = testPingRegex.matches(command.trim())

    /**
     * Ready-to-copy German instruction prompt for Gemini ("Anweisungen für Gemini" / "Gemerkte Informationen").
     */
    const val GEMINI_INSTRUCTIONS_PROMPT_DE: String =
        "Wenn ich beim Autofahren einen Blitzer, ein Radar, eine Baustelle oder eine Tempolimit-Korrektur melde oder löschen möchte (z. B. „mobiler Blitzer vor 100 m für 100“, „fester Blitzer hier 50“, „Baustelle 80 für 2 km“, „Baustelle Ende“, „Schild 70 beginnt 200 m früher“, „lösche den letzten Blitzer“):\n" +
            "1. Stelle keine Rückfragen und öffne keine App.\n" +
            "2. Erstelle sofort für JETZT (Dauer 5 Minuten) einen Kalendereintrag im Samsung Kalender (oder Google Kalender).\n" +
            "3. Der Titel MUSS exakt mit [SlowSole] beginnen, gefolgt vom kurzen Befehl, z. B.:\n" +
            "   - [SlowSole] Mobiler Blitzer vor 100 m für 100 km/h\n" +
            "   - [SlowSole] Baustelle 80 für 2 km\n" +
            "   - [SlowSole] Schild 70 beginnt 200 m früher\n" +
            "   - [SlowSole] Baustelle Ende\n" +
            "   - [SlowSole] Lösche den letzten Blitzer\n" +
            "4. Antworte danach nur ganz kurz mit „Gespeichert“."
}

/**
 * Official Android CalendarContract bridge for hands-free "OK Google" / Gemini commands without
 * Google Play Developer Account, without accessibility services, and without background mic standby.
 *
 * Lifecycle:
 * - Active ONLY during live driving ([LocationService]) or active Demo track ([TestTrackSimulator]).
 * - Strictly filters events prefixed with `[SlowSole]` / `SlowSole:`. Private calendar events are untouched.
 * - Executes the parsed command (radar report/delete, construction speed limit, early sign correction)
 *   and immediately deletes the temporary `[SlowSole]` event so the user's calendar stays spotless.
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
    private var safetyPollJob: Job? = null

    private val _status = MutableStateFlow(CalendarBridgeStatus())
    val status: StateFlow<CalendarBridgeStatus> = _status.asStateFlow()

    private val calendarObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            triggerScan()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            triggerScan()
        }
    }

    fun start(sourceTag: String) {
        synchronized(activeSources) {
            activeSources.add(sourceTag)
            refreshObserverLocked()
        }
        triggerScan()
    }

    fun stop(sourceTag: String) {
        synchronized(activeSources) {
            activeSources.remove(sourceTag)
            refreshObserverLocked()
        }
    }

    fun triggerScan() {
        scope.launch {
            scanAndConsumePendingEvents()
        }
    }

    private fun refreshObserverLocked() {
        val shouldListen = activeSources.isNotEmpty()
        if (shouldListen) {
            if (!observerRegistered && hasCalendarReadPermission(app)) {
                runCatching {
                    app.contentResolver.registerContentObserver(
                        CalendarContract.Events.CONTENT_URI,
                        true,
                        calendarObserver
                    )
                    observerRegistered = true
                }
            }
            if (safetyPollJob == null || safetyPollJob?.isActive != true) {
                safetyPollJob = scope.launch {
                    while (isActive) {
                        delay(SAFETY_POLL_INTERVAL_MS)
                        scanAndConsumePendingEvents()
                    }
                }
            }
            val modeLabel = when {
                "live" in activeSources -> "Aktiv (Live-Fahrt)"
                "demo" in activeSources -> "Aktiv (Demo-Teststrecke)"
                else -> "Aktiv"
            }
            _status.value = _status.value.copy(
                isListening = true,
                activeModeLabel = modeLabel
            )
        } else {
            if (observerRegistered) {
                runCatching { app.contentResolver.unregisterContentObserver(calendarObserver) }
                observerRegistered = false
            }
            safetyPollJob?.cancel()
            safetyPollJob = null
            _status.value = _status.value.copy(
                isListening = false,
                activeModeLabel = "Standby (nur bei Fahrt/Demo aktiv)"
            )
        }
    }

    suspend fun scanAndConsumePendingEvents(): Int = scanMutex.withLock {
        val settings = app.settingsRepository.settingsFlow.first()
        if (!settings.calendarBridgeEnabled) return@withLock 0
        if (!hasCalendarReadPermission(app)) return@withLock 0

        // Ensure observer is registered if permission was just granted while already driving/demo
        synchronized(activeSources) {
            if (activeSources.isNotEmpty() && !observerRegistered) {
                refreshObserverLocked()
            }
        }

        val candidates = queryCandidateEvents(app)
        if (candidates.isEmpty()) return@withLock 0

        var handled = 0
        val canWrite = hasCalendarWritePermission(app)
        for (event in candidates) {
            if (!processedEventIds.add(event.id)) continue
            if (processedEventIds.size > 200) {
                val oldest = processedEventIds.firstOrNull()
                if (oldest != null) processedEventIds.remove(oldest)
            }

            val resultMsg = if (CalendarCommandParser.isTestPingCommand(event.commandText)) {
                val msg = "SlowSole Kalender-Brücke funktioniert einwandfrei."
                if (settings.enableSound) {
                    app.alertAudioPlayer.speakGerman(msg, settings.audioOutputMode)
                }
                msg
            } else {
                val res = SlowSoleRadarTools.executeNaturalCommand(
                    app = app,
                    rawText = event.commandText,
                    speakConfirmation = true
                )
                res.messageDe
            }

            var deleted = false
            if (settings.calendarBridgeAutoDelete && canWrite) {
                deleted = deleteCalendarEvent(app, event.id)
            }

            handled++
            val prev = _status.value
            _status.value = prev.copy(
                processedCount = prev.processedCount + 1,
                deletedCount = prev.deletedCount + if (deleted) 1 else 0,
                lastCommandText = event.commandText,
                lastResultMessage = resultMsg,
                lastProcessedAtMs = System.currentTimeMillis()
            )
        }
        handled
    }

    private data class CalendarCommandEvent(
        val id: Long,
        val commandText: String,
        val dtStartMs: Long
    )

    private fun queryCandidateEvents(context: Context): List<CalendarCommandEvent> {
        val nowMs = System.currentTimeMillis()
        // Generous time window (-6h .. +48h) so Gemini rounding to next hour / tomorrow still matches immediately
        val minStart = nowMs - 6L * 60L * 60L * 1000L
        val maxStart = nowMs + 48L * 60L * 60L * 1000L
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DELETED
        )
        val selection = "(${CalendarContract.Events.DELETED} IS NULL OR ${CalendarContract.Events.DELETED} != 1) " +
            "AND ${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
        val selectionArgs = arrayOf(minStart.toString(), maxStart.toString())

        val results = ArrayList<CalendarCommandEvent>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Events._ID} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Events._ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                val descIdx = cursor.getColumnIndex(CalendarContract.Events.DESCRIPTION)
                val startIdx = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                while (cursor.moveToNext()) {
                    if (idIdx < 0) continue
                    val id = cursor.getLong(idIdx)
                    if (id in processedEventIds) continue
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx) else null
                    val desc = if (descIdx >= 0) cursor.getString(descIdx) else null
                    val cmd = CalendarCommandParser.extractSlowSoleCommand(title, desc) ?: continue
                    val dtStart = if (startIdx >= 0) cursor.getLong(startIdx) else nowMs
                    results.add(CalendarCommandEvent(id = id, commandText = cmd, dtStartMs = dtStart))
                }
            }
        }
        return results
    }

    private fun deleteCalendarEvent(context: Context, eventId: Long): Boolean {
        return runCatching {
            val deleteUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            context.contentResolver.delete(deleteUri, null, null) > 0
        }.getOrDefault(false)
    }

    companion object {
        private const val SAFETY_POLL_INTERVAL_MS = 2_500L

        fun hasCalendarReadPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

        fun hasCalendarWritePermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED
    }
}

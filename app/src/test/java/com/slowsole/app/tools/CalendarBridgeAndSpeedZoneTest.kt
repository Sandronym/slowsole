package com.slowsole.app.tools

import com.slowsole.app.data.db.RadarCameraDao
import com.slowsole.app.data.db.RadarCameraEntity
import com.slowsole.app.data.db.RoadSegmentDao
import com.slowsole.app.data.db.RoadSegmentEntity
import com.slowsole.app.data.db.SpeedLimitZoneDao
import com.slowsole.app.data.db.SpeedLimitZoneEntity
import com.slowsole.app.data.db.TileCacheDao
import com.slowsole.app.data.db.TileCacheEntity
import com.slowsole.app.data.osm.OsmNoteSubmissionClient
import com.slowsole.app.data.osm.OverpassApiClient
import com.slowsole.app.data.repository.RadarRepository
import com.slowsole.app.data.sync.LocalOnlyMobileRadarSyncGateway
import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import com.slowsole.app.domain.model.WarningConfig
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.RadarCommandAction
import com.slowsole.app.domain.voice.RadarPlacementOffset
import com.slowsole.app.domain.warning.SpeedWarningEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarBridgeAndSpeedZoneTest {

    @Test
    fun calendarCommandParser_extractsOnlyTaggedSlowSoleEvents() {
        assertEquals(
            "Mobiler Blitzer vor 100 m für 100 km/h",
            CalendarCommandParser.extractSlowSoleCommand("[SlowSole] Mobiler Blitzer vor 100 m für 100 km/h")
        )
        assertEquals(
            "Baustelle 80 für 2 km",
            CalendarCommandParser.extractSlowSoleCommand("slowsole: Baustelle 80 für 2 km")
        )
        assertEquals(
            "Schild 70 beginnt 200 m früher",
            CalendarCommandParser.extractSlowSoleCommand("SlowSole Schild 70 beginnt 200 m früher")
        )
        assertEquals(
            "Baustelle Ende",
            CalendarCommandParser.extractSlowSoleCommand("[SlowSole]", description = "Baustelle Ende")
        )
        assertTrue(CalendarCommandParser.isTestPingCommand("Test"))

        // Private calendar entries MUST NEVER be touched
        assertNull(CalendarCommandParser.extractSlowSoleCommand("Zahnarzttermin 15:00"))
        assertNull(CalendarCommandParser.extractSlowSoleCommand("Baustelle am Haus besichtigen"))
        assertNull(CalendarCommandParser.extractSlowSoleCommand("Meeting mit Team", "Bitte pünktlich sein"))
        assertNull(CalendarCommandParser.extractSlowSoleCommand("Geburtstag Oma 80"))

        // Untagged fallback: both raw spoken & pre-formatted SlowSole commands work even if Gemini omits [SlowSole]
        assertEquals(
            "Hey Google neuer blitzer vor 100m für 100kmh",
            CalendarCommandParser.extractSlowSoleCommand("Hey Google neuer blitzer vor 100m für 100kmh")
        )
        val rawParsed = GermanRadarCommandParser.parse("Hey Google neuer blitzer vor 100m für 100kmh")
        assertTrue(rawParsed.isPlausibleRadarReport)
        assertEquals(100, rawParsed.speedLimitKmh)
        assertEquals(RadarPlacementOffset.BehindMeters(100.0), rawParsed.placement)

        val formattedParsed = GermanRadarCommandParser.parse("[SlowSole] Mobiler Blitzer vor 50 m für 100 km/h")
        assertTrue(formattedParsed.isPlausibleRadarReport)
        assertEquals(100, formattedParsed.speedLimitKmh)
        assertEquals(RadarPlacementOffset.BehindMeters(50.0), formattedParsed.placement)

        // New [SlowSole] - @Samsung Kalender - <Befehl> format (with or without spaces around dashes)
        assertEquals(
            "Mobiler Blitzer vor 50 m für 100 km/h",
            CalendarCommandParser.extractSlowSoleCommand("[SlowSole] -@Samsung kalender - Mobiler Blitzer vor 50 m für 100 km/h")
        )
        assertEquals(
            "Baustelle Ende",
            CalendarCommandParser.extractSlowSoleCommand("[SlowSole] - @Samsung Kalender - Baustelle Ende")
        )
        val routedParsed = GermanRadarCommandParser.parse("[SlowSole] -@Samsung kalender - Mobiler Blitzer vor 50 m für 100 km/h")
        assertTrue(routedParsed.isPlausibleRadarReport)
        assertEquals(100, routedParsed.speedLimitKmh)
        assertEquals(RadarPlacementOffset.BehindMeters(50.0), routedParsed.placement)

        // Gemini instruction prompt must use Google Calendar cleanly with [SlowSole] translation + overmorrow
        assertTrue(CalendarCommandParser.GEMINI_INSTRUCTIONS_PROMPT_DE.contains("[SlowSole]"))
        assertTrue(CalendarCommandParser.GEMINI_INSTRUCTIONS_PROMPT_DE.contains("Google Kalender"))
        assertTrue(CalendarCommandParser.GEMINI_INSTRUCTIONS_PROMPT_DE.contains("übermorgen"))

        // Hardfacts popup formatting: concise facts only, zero "24h" / "24 Stunden" fluff, plus optional -Xs time jump
        val mobilePopup = CalendarCommandParser.formatHardfactsPopup(
            RadarToolResult(
                success = true,
                messageDe = "Mobiler Blitzer 100 Meter zurück für Tempo 100 gespeichert.",
                radarTypeDe = "Mobiler Blitzer (24h)",
                placementDe = "100 m zurück",
                speedLimitKmh = 100,
                driveMode = "live"
            ),
            timeCompensationSeconds = 12
        )
        assertEquals("Mobiler Blitzer · 100 km/h", mobilePopup.headline)
        assertEquals("100 m zurück · -12 s", mobilePopup.detail)
        assertFalse(mobilePopup.headline.contains("24"))
        assertFalse(mobilePopup.detail.contains("24"))

        val constructionPopup = CalendarCommandParser.formatHardfactsPopup(
            RadarToolResult(
                success = true,
                messageDe = "Baustelle Tempo 80 ab hier für 2 Kilometer aktiviert.",
                radarTypeDe = "Baustelle / Temporär (24h)",
                placementDe = "aktuelle Position",
                speedLimitKmh = 80,
                zoneLengthMeters = 2000.0,
                driveMode = "live"
            )
        )
        assertEquals("Baustelle · 80 km/h", constructionPopup.headline)
        assertEquals("2 km · Aktuelle Position", constructionPopup.detail)
        assertFalse(constructionPopup.headline.contains("24"))
    }

    @Test
    fun parser_recognizesTemporaryConstructionAndEndCommands() {
        val cmd1 = GermanRadarCommandParser.parse("[SlowSole] Baustelle 80 für 2 Kilometer")
        assertEquals(RadarCommandAction.REPORT_SPEED_ZONE, cmd1.action)
        assertEquals(SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION, cmd1.speedZoneKind)
        assertEquals(80, cmd1.speedLimitKmh)
        assertEquals(2000.0, cmd1.zoneLengthMeters ?: 0.0, 1.0)
        assertEquals(RadarPlacementOffset.Here, cmd1.placement)
        assertTrue(cmd1.isExecutableCommand)

        val cmd2 = GermanRadarCommandParser.parse("Baustelle Tempo 60 vor 200 m über 1,5 km")
        assertEquals(RadarCommandAction.REPORT_SPEED_ZONE, cmd2.action)
        assertEquals(SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION, cmd2.speedZoneKind)
        assertEquals(60, cmd2.speedLimitKmh)
        assertTrue(cmd2.placement is RadarPlacementOffset.BehindMeters)
        assertEquals(200.0, (cmd2.placement as RadarPlacementOffset.BehindMeters).meters, 1.0)
        assertEquals(1500.0, cmd2.zoneLengthMeters ?: 0.0, 1.0)

        val endCmd = GermanRadarCommandParser.parse("Baustelle Ende")
        assertEquals(RadarCommandAction.DELETE_SPEED_ZONE, endCmd.action)
        assertTrue(endCmd.isSpeedZoneDelete)
        assertTrue(endCmd.isExecutableCommand)
    }

    @Test
    fun parser_recognizesFixedEarlySignCorrectionAndKeepsConstructionRadarAsRadar() {
        val earlySign = GermanRadarCommandParser.parse("Schild 70 beginnt 200 m früher")
        assertEquals(RadarCommandAction.REPORT_SPEED_ZONE, earlySign.action)
        assertEquals(SpeedLimitZoneKind.FIXED_CORRECTION, earlySign.speedZoneKind)
        assertEquals(70, earlySign.speedLimitKmh)
        assertTrue(earlySign.placement is RadarPlacementOffset.BehindMeters)
        assertEquals(200.0, (earlySign.placement as RadarPlacementOffset.BehindMeters).meters, 1.0)
        assertTrue(earlySign.isExecutableCommand)

        val fixedHere = GermanRadarCommandParser.parse("Fester 50er ab hier")
        assertEquals(RadarCommandAction.REPORT_SPEED_ZONE, fixedHere.action)
        assertEquals(SpeedLimitZoneKind.FIXED_CORRECTION, fixedHere.speedZoneKind)
        assertEquals(50, fixedHere.speedLimitKmh)

        // Regression guard: a speed camera inside a construction zone is still a RADAR report!
        val radarInConstruction = GermanRadarCommandParser.parse("Baustellen-Blitzer 80 vor 100 m")
        assertEquals(RadarCommandAction.REPORT, radarInConstruction.action)
        assertTrue(radarInConstruction.isPlausibleRadarReport)
        assertEquals(80, radarInConstruction.speedLimitKmh)
    }

    @Test
    fun speedZone_overridesOsmSpeedLimitAndExpiresAfter24Hours() = runTest {
        var nowMs = 1_700_000_000_000L
        val zoneDao = InMemorySpeedLimitZoneDao()
        val repo = RadarRepository(
            radarDao = EmptyRadarDao(),
            roadDao = EmptyRoadDao(),
            tileDao = EmptyTileDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            clockMs = { nowMs },
            speedZoneDao = zoneDao
        )

        val buffer = GpsBreadcrumbBuffer()
        val start = GeoPoint(48.1351, 11.5820, bearingDegrees = 0f, speedKmh = 95f, timestampMs = nowMs - 8_000L)
        val (midLat, midLon) = GeoMath.projectPoint(start.latitude, start.longitude, 0.0, 250.0)
        val current = GeoPoint(midLat, midLon, bearingDegrees = 0f, speedKmh = 95f, timestampMs = nowMs)
        buffer.record(start)
        buffer.record(current)

        val cmd = GermanRadarCommandParser.parse("Baustelle 80 für 2 km")
        val reported = repo.reportSpeedLimitZone(
            command = cmd,
            breadcrumbBuffer = buffer,
            fallbackLocation = current,
            contributorSignature = "SlowSoleTest"
        )
        assertEquals(80, reported.zone.speedLimitKmh)
        assertEquals(SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION, reported.zone.kind)
        assertEquals(nowMs + SpeedLimitZone.TEMPORARY_TTL_MS, reported.zone.expiresAtMs)

        // Drive 400 m north inside the 2 km construction zone (OSM limit would be 100 km/h)
        val (insideLat, insideLon) = GeoMath.projectPoint(current.latitude, current.longitude, 0.0, 400.0)
        val match = repo.resolveActiveSpeedLimitZone(insideLat, insideLon, headingDegrees = 0f)
        assertNotNull(match)
        assertEquals(80, match!!.zone.speedLimitKmh)
        assertTrue(match.remainingMeters in 1500.0..1700.0)

        // Warning engine must warn at 92 km/h (>10% over 80) even though OSM road says 100 km/h
        val engine = SpeedWarningEngine()
        val eval = engine.evaluate(
            location = GeoPoint(insideLat, insideLon, bearingDegrees = 0f, speedKmh = 92f, timestampMs = nowMs),
            roadSpeedLimitKmh = 100,
            radars = emptyList(),
            config = WarningConfig(),
            nowMs = nowMs,
            activeSpeedZone = match
        )
        assertEquals(WarningLevel.GENERAL_OVERSPEED, eval.level)
        assertEquals(80, eval.speedLimitKmh)
        assertEquals(SpeedLimitSignExtension.CONSTRUCTION, eval.signExtension)

        // Opposite driving direction must NOT match
        assertNull(repo.resolveActiveSpeedLimitZone(insideLat, insideLon, headingDegrees = 180f))

        // After 24h + 1 min -> automatically expired
        nowMs += SpeedLimitZone.TEMPORARY_TTL_MS + 60_000L
        assertNull(repo.resolveActiveSpeedLimitZone(insideLat, insideLon, headingDegrees = 0f))
    }

    @Test
    fun fixedEarlySignCorrection_backtracksStartAndBuildsOsmNote() = runTest {
        val nowMs = 1_700_000_000_000L
        val zoneDao = InMemorySpeedLimitZoneDao()
        val repo = RadarRepository(
            radarDao = EmptyRadarDao(),
            roadDao = EmptyRoadDao(),
            tileDao = EmptyTileDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            clockMs = { nowMs },
            speedZoneDao = zoneDao
        )

        val buffer = GpsBreadcrumbBuffer()
        val p0 = GeoPoint(48.1351, 11.5820, bearingDegrees = 90f, speedKmh = 80f, timestampMs = nowMs - 10_000L)
        val (lat1, lon1) = GeoMath.projectPoint(p0.latitude, p0.longitude, 90.0, 250.0)
        val p1 = GeoPoint(lat1, lon1, bearingDegrees = 90f, speedKmh = 80f, timestampMs = nowMs)
        buffer.record(p0)
        buffer.record(p1)

        val cmd = GermanRadarCommandParser.parse("Schild 70 beginnt 200 m früher")
        val res = repo.reportSpeedLimitZone(
            command = cmd,
            breadcrumbBuffer = buffer,
            fallbackLocation = p1,
            contributorSignature = "SlowSoleTest",
            allowOsmSubmission = false
        )
        assertFalse(res.zone.isTemporary)
        assertNull(res.zone.expiresAtMs)
        assertEquals(SpeedLimitSignExtension.CORRECTION, res.zone.toSignExtension())

        // 150 m BEFORE p1 (where the user said the sign actually begins) must already match 70 km/h!
        val (earlyLat, earlyLon) = GeoMath.projectPoint(p0.latitude, p0.longitude, 90.0, 100.0)
        val match = repo.resolveActiveSpeedLimitZone(earlyLat, earlyLon, headingDegrees = 90f)
        assertNotNull(match)
        assertEquals(70, match!!.zone.speedLimitKmh)

        val osmNote = OsmNoteSubmissionClient.buildSpeedLimitCorrectionNoteText(res.zone, "SlowSoleTest")
        assertTrue(osmNote.contains("maxspeed=70"))
        assertTrue(osmNote.contains("#maxspeed"))

        // Ending/deleting removes it cleanly
        val deleted = repo.deleteActiveOrRecentSpeedZone(
            currentLocation = GeoPoint(earlyLat, earlyLon, bearingDegrees = 90f),
            preferredKind = SpeedLimitZoneKind.FIXED_CORRECTION
        )
        assertEquals(1, deleted.size)
        assertNull(repo.resolveActiveSpeedLimitZone(earlyLat, earlyLon, headingDegrees = 90f))
    }

    @Test
    fun gpsBreadcrumbBuffer_jumpsBackToExactSpeechStartTimestampAndOffsetsFromThere() {
        val t0 = 1_700_000_000_000L
        val buffer = GpsBreadcrumbBuffer()

        // Simulate driving north at 25 m/s (90 km/h) for 20 s (500 m), then turning east for 10 s (250 m)
        var lat = 48.1351
        var lon = 11.5820
        buffer.record(GeoPoint(lat, lon, bearingDegrees = 0f, speedKmh = 90f, timestampMs = t0))
        val pointsBySec = HashMap<Int, GeoPoint>()
        pointsBySec[0] = GeoPoint(lat, lon, bearingDegrees = 0f, speedKmh = 90f, timestampMs = t0)
        for (sec in 1..20) {
            val (nextLat, nextLon) = GeoMath.projectPoint(lat, lon, 0.0, 25.0)
            lat = nextLat
            lon = nextLon
            val pt = GeoPoint(lat, lon, bearingDegrees = 0f, speedKmh = 90f, timestampMs = t0 + sec * 1_000L)
            buffer.record(pt)
            pointsBySec[sec] = pt
        }
        for (sec in 21..30) {
            val (nextLat, nextLon) = GeoMath.projectPoint(lat, lon, 90.0, 25.0)
            lat = nextLat
            lon = nextLon
            val pt = GeoPoint(lat, lon, bearingDegrees = 90f, speedKmh = 90f, timestampMs = t0 + sec * 1_000L)
            buffer.record(pt)
            pointsBySec[sec] = pt
        }

        // User said "OK Google, Blitzer vor 50 m" at t = 14 s (350 m north), calendar synced at t = 30 s (around the corner!)
        val speechStartMs = t0 + 14_000L
        val atSpeechStart = buffer.pointAtTimestamp(speechStartMs)
        assertNotNull(atSpeechStart)
        val distToT14 = GeoMath.haversineDistanceMeters(
            atSpeechStart!!.latitude, atSpeechStart.longitude,
            pointsBySec[14]!!.latitude, pointsBySec[14]!!.longitude
        )
        assertTrue("Expected exact anchor at t=14s, got ${distToT14}m", distToT14 < 1.0)

        // "vor 50 m" relative to speech start (t=14s = 350m) must land at t=12s (300m north), NOT around the corner!
        val radarPos = buffer.pointMetersBehindFromTimestamp(speechStartMs, 50.0)
        assertNotNull(radarPos)
        val distToT12 = GeoMath.haversineDistanceMeters(
            radarPos!!.latitude, radarPos.longitude,
            pointsBySec[12]!!.latitude, pointsBySec[12]!!.longitude
        )
        assertTrue("Expected 50m behind t=14s to land at t=12s, got ${distToT12}m", distToT12 < 2.0)

        // "in 100 m" relative to speech start (t=14s) must follow the actually driven path to t=18s (450m north)
        val aheadPos = buffer.pointMetersAheadFromTimestamp(speechStartMs, 100.0)
        assertNotNull(aheadPos)
        val distToT18 = GeoMath.haversineDistanceMeters(
            aheadPos!!.latitude, aheadPos.longitude,
            pointsBySec[18]!!.latitude, pointsBySec[18]!!.longitude
        )
        assertTrue("Expected 100m ahead of t=14s to land at t=18s, got ${distToT18}m", distToT18 < 2.0)
    }

    @Test
    fun speechStartTimestampTracker_capturesSpeechStartAndRejectsPhoneCallsAndStaleBursts() {
        var now = 1_700_000_000_000L
        val tracker = SpeechStartTimestampTracker(clockMs = { now })

        // t=0: User says "OK Google..." -> mic turns ON
        val startedAt = tracker.onRecordingStateChanged(isRecording = true, isPhoneCallActive = false)
        assertEquals(now, startedAt)
        val speechStart = now

        // t=4s: User finishes speaking -> mic turns OFF
        now += 4_000L
        assertNull(tracker.onRecordingStateChanged(isRecording = false))

        // t=18s: Google Calendar event syncs in 18s after speech start!
        now += 14_000L
        val resolved = tracker.peekForCalendarCommand(nowMs = now, isGoogleCloudCalendar = true)
        assertTrue(resolved.fromVoiceDetector)
        assertEquals(speechStart, resolved.timestampMs)
        assertEquals(18, resolved.offsetSeconds)
        assertEquals("Sprach-Start (-18 s)", resolved.label)

        // If NOT consumed yet (GPS retry), peeking again still returns the same burst
        val retryPeek = tracker.peekForCalendarCommand(nowMs = now + 1_000L, isGoogleCloudCalendar = true)
        assertEquals(speechStart, retryPeek.timestampMs)

        // Once consumed, a subsequent typed Google Calendar command falls back cleanly (-6s)
        tracker.markConsumed(resolved)
        val fallbackGoogle = tracker.peekForCalendarCommand(nowMs = now + 2_000L, isGoogleCloudCalendar = true)
        assertFalse(fallbackGoogle.fromVoiceDetector)
        assertEquals(6, fallbackGoogle.offsetSeconds)
        assertEquals((now + 2_000L) - 6_000L, fallbackGoogle.timestampMs)

        // Local Samsung calendar without speech burst uses 0s (immediate)
        val fallbackLocal = tracker.peekForCalendarCommand(nowMs = now + 2_000L, isGoogleCloudCalendar = false)
        assertFalse(fallbackLocal.fromVoiceDetector)
        assertNull(fallbackLocal.timestampMs)
        assertEquals(0, fallbackLocal.offsetSeconds)

        // Active phone call must be ignored
        now += 10_000L
        assertNull(tracker.onRecordingStateChanged(isRecording = true, isPhoneCallActive = true))
        now += 5_000L
        tracker.onRecordingStateChanged(isRecording = false, isPhoneCallActive = false)

        // Very long continuous recording (> 35 s) must also be rejected as non-command
        now += 5_000L
        tracker.onRecordingStateChanged(isRecording = true, isPhoneCallActive = false)
        now += 45_000L
        val duringLongCall = tracker.peekForCalendarCommand(nowMs = now, isGoogleCloudCalendar = true)
        assertFalse(duringLongCall.fromVoiceDetector)
    }
}

private class InMemorySpeedLimitZoneDao : SpeedLimitZoneDao {
    private val map = LinkedHashMap<String, SpeedLimitZoneEntity>()
    private val flow = MutableStateFlow<List<SpeedLimitZoneEntity>>(emptyList())

    private fun emit() {
        flow.value = map.values.sortedByDescending { it.createdAtMs }
    }

    override fun observeAllZones(): Flow<List<SpeedLimitZoneEntity>> = flow

    override suspend fun getActiveZonesInTiles(tileKeys: List<String>, nowMs: Long): List<SpeedLimitZoneEntity> =
        map.values.filter { it.tileKey in tileKeys && (it.expiresAtMs == null || it.expiresAtMs > nowMs) }

    override suspend fun getAllActiveZones(nowMs: Long): List<SpeedLimitZoneEntity> =
        map.values.filter { it.expiresAtMs == null || it.expiresAtMs > nowMs }
            .sortedByDescending { it.createdAtMs }

    override suspend fun getPendingOsmZoneSubmissions(): List<SpeedLimitZoneEntity> =
        map.values.filter { it.kind == "FIXED_CORRECTION" && (it.osmSyncStatus == "PENDING" || it.osmSyncStatus == "FAILED") }

    override suspend fun upsert(zone: SpeedLimitZoneEntity) {
        map[zone.id] = zone
        emit()
    }

    override suspend fun deleteExpiredZones(nowMs: Long): Int {
        val before = map.size
        map.entries.removeIf { it.value.expiresAtMs != null && it.value.expiresAtMs!! <= nowMs }
        emit()
        return before - map.size
    }

    override suspend fun deleteById(id: String) {
        map.remove(id)
        emit()
    }

    override suspend fun updateOsmSyncStatus(id: String, status: String, noteId: Long?, message: String?) {
        val existing = map[id] ?: return
        map[id] = existing.copy(osmSyncStatus = status, osmNoteId = noteId, osmSyncMessage = message)
        emit()
    }
}

private class EmptyRadarDao : RadarCameraDao {
    private val flow = MutableStateFlow<List<RadarCameraEntity>>(emptyList())
    override fun observeActiveCameras(nowMs: Long): Flow<List<RadarCameraEntity>> = flow
    override fun observeAllCameras(): Flow<List<RadarCameraEntity>> = flow
    override suspend fun getActiveCamerasInTiles(tileKeys: List<String>, nowMs: Long): List<RadarCameraEntity> = emptyList()
    override suspend fun getAllActiveCameras(nowMs: Long): List<RadarCameraEntity> = emptyList()
    override suspend fun getPendingOsmSubmissions(): List<RadarCameraEntity> = emptyList()
    override suspend fun upsertAll(cameras: List<RadarCameraEntity>) = Unit
    override suspend fun upsert(camera: RadarCameraEntity) = Unit
    override suspend fun deleteOsmCamerasForTile(tileKey: String) = Unit
    override suspend fun deleteAllOsmCameras() = Unit
    override suspend fun deleteExpiredMobileCameras(nowMs: Long): Int = 0
    override suspend fun deleteById(id: String) = Unit
    override suspend fun updateOsmSyncStatus(id: String, status: String, noteId: Long?, message: String?) = Unit
}

private class EmptyRoadDao : RoadSegmentDao {
    override suspend fun getSegmentsForTiles(tileKeys: List<String>): List<RoadSegmentEntity> = emptyList()
    override suspend fun upsertAll(segments: List<RoadSegmentEntity>) = Unit
    override suspend fun deleteForTile(tileKey: String) = Unit
    override suspend fun deleteAll() = Unit
}

private class EmptyTileDao : TileCacheDao {
    private val flow = MutableStateFlow<List<TileCacheEntity>>(emptyList())
    override fun observeCachedTiles(): Flow<List<TileCacheEntity>> = flow
    override suspend fun getTile(tileKey: String): TileCacheEntity? = null
    override suspend fun upsert(tile: TileCacheEntity) = Unit
    override suspend fun deleteAll() = Unit
}

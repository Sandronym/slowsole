package com.slowsole.app.data.repository

import com.slowsole.app.data.db.RadarCameraDao
import com.slowsole.app.data.db.RadarCameraEntity
import com.slowsole.app.data.db.RoadSegmentDao
import com.slowsole.app.data.db.RoadSegmentEntity
import com.slowsole.app.data.db.TileCacheDao
import com.slowsole.app.data.db.TileCacheEntity
import com.slowsole.app.data.osm.OsmNoteSubmissionClient
import com.slowsole.app.data.osm.OverpassApiClient
import com.slowsole.app.data.sync.LocalOnlyMobileRadarSyncGateway
import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarRepositoryTest {

    @Test
    fun mobileRadar_expiresAutomaticallyAfter24Hours() = runTest {
        var nowMs = 1_700_000_000_000L
        val radarDao = InMemoryRadarCameraDao()
        val repo = RadarRepository(
            radarDao = radarDao,
            roadDao = InMemoryRoadSegmentDao(),
            tileDao = InMemoryTileCacheDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            clockMs = { nowMs }
        )

        val buffer = GpsBreadcrumbBuffer()
        val p1 = GeoPoint(48.1351, 11.5820, bearingDegrees = 0f, speedKmh = 100f, timestampMs = nowMs - 4_000L)
        val (lat2, lon2) = GeoMath.projectPoint(p1.latitude, p1.longitude, 0.0, 150.0)
        val p2 = GeoPoint(lat2, lon2, bearingDegrees = 0f, speedKmh = 100f, timestampMs = nowMs)
        buffer.record(p1)
        buffer.record(p2)

        val cmd = GermanRadarCommandParser.parse(
            "hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh"
        )
        val reported = repo.reportRadar(
            command = cmd,
            breadcrumbBuffer = buffer,
            fallbackLocation = p2,
            currentRoadSpeedLimitKmh = 100,
            contributorSignature = "SlowSoleTest",
            isDemoMode = false
        )

        assertEquals(RadarType.MOBILE, reported.camera.type)
        assertEquals(100, reported.camera.speedLimitKmh)
        assertEquals(nowMs + RadarCamera.MOBILE_TTL_MS, reported.camera.expiresAtMs)

        // Immediately active near current location
        val activeBefore = repo.getActiveRadarsNear(lat2, lon2)
        assertEquals(1, activeBefore.size)

        // Still active at 23h 59m
        nowMs += RadarCamera.MOBILE_TTL_MS - 60_000L
        assertEquals(1, repo.getActiveRadarsNear(lat2, lon2).size)

        // Automatically purged at 24h + 1s
        nowMs += 61_000L
        assertEquals(0, repo.getActiveRadarsNear(lat2, lon2).size)
    }

    @Test
    fun fixedRadar_withoutOsmConsent_staysLocalAndIsNotQueued() = runTest {
        val nowMs = 1_700_000_000_000L
        val radarDao = InMemoryRadarCameraDao()
        val repo = RadarRepository(
            radarDao = radarDao,
            roadDao = InMemoryRoadSegmentDao(),
            tileDao = InMemoryTileCacheDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            clockMs = { nowMs }
        )
        val buffer = GpsBreadcrumbBuffer()
        val p = GeoPoint(48.1400, 11.5800, bearingDegrees = 0f, speedKmh = 70f, timestampMs = nowMs)
        buffer.record(p)
        val cmd = GermanRadarCommandParser.parse("Hey Radar fester Blitzer in 100 m für 70 km/h")

        val reported = repo.reportRadar(
            command = cmd,
            breadcrumbBuffer = buffer,
            fallbackLocation = p,
            currentRoadSpeedLimitKmh = 70,
            contributorSignature = "SlowSoleTest",
            allowOsmSubmission = false,
            isDemoMode = false
        )

        assertEquals(RadarType.FIXED, reported.camera.type)
        assertEquals(OsmSyncStatus.NOT_APPLICABLE, reported.camera.osmSyncStatus)
        assertTrue(reported.camera.osmSyncMessage.isNullOrBlank())
        assertFalse(reported.confirmationSpeechDe.contains("OSM"))
        assertFalse(reported.confirmationSpeechDe.contains("übermittelt"))
        assertTrue(radarDao.getPendingOsmSubmissions().isEmpty())
        assertEquals(0, repo.retryPendingOsmSubmissions("SlowSoleTest", allowOsmSubmission = false))
    }

    @Test
    fun discardingOldPendingQueue_preventsAccidentalLaterUpload() = runTest {
        val nowMs = 1_700_000_000_000L
        val radarDao = InMemoryRadarCameraDao()
        val repo = RadarRepository(
            radarDao = radarDao,
            roadDao = InMemoryRoadSegmentDao(),
            tileDao = InMemoryTileCacheDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            clockMs = { nowMs }
        )
        val entity = RadarCameraEntity(
            id = "old_pending",
            latitude = 48.1,
            longitude = 11.5,
            speedLimitKmh = 50,
            type = RadarType.FIXED.name,
            source = com.slowsole.app.domain.model.RadarSource.USER_FIXED_OSM.name,
            directionDegrees = 0f,
            label = "Fester Blitzer",
            tileKey = "0_0",
            createdAtMs = nowMs,
            expiresAtMs = null,
            osmSyncStatus = OsmSyncStatus.PENDING.name,
            osmNoteId = null,
            osmSyncMessage = "Wird an OpenStreetMap gesendet..."
        )
        radarDao.upsert(entity)
        assertEquals(1, radarDao.getPendingOsmSubmissions().size)

        assertEquals(1, repo.discardPendingOsmSubmissions())
        assertTrue(radarDao.getPendingOsmSubmissions().isEmpty())
        assertEquals(OsmSyncStatus.NOT_APPLICABLE.name, radarDao.getAllActiveCameras(nowMs).single().osmSyncStatus)
    }

    @Test
    fun deleteMostRecentUserRadars_removesNewestUserEntriesOnly() = runTest {
        val nowMs = 1_700_000_000_000L
        val radarDao = InMemoryRadarCameraDao()
        val repo = RadarRepository(
            radarDao = radarDao,
            roadDao = InMemoryRoadSegmentDao(),
            tileDao = InMemoryTileCacheDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            clockMs = { nowMs }
        )
        fun entity(id: String, source: String, createdMs: Long) = RadarCameraEntity(
            id = id,
            latitude = 48.1,
            longitude = 11.5,
            speedLimitKmh = 50,
            type = RadarType.MOBILE.name,
            source = source,
            directionDegrees = 0f,
            label = "Test",
            tileKey = "0_0",
            createdAtMs = createdMs,
            expiresAtMs = null,
            osmSyncStatus = OsmSyncStatus.NOT_APPLICABLE.name,
            osmNoteId = null,
            osmSyncMessage = null
        )
        radarDao.upsert(entity("old_user", "USER_MOBILE_24H", nowMs - 30_000L))
        radarDao.upsert(entity("newest_user", "USER_FIXED_OSM", nowMs - 10_000L))
        radarDao.upsert(entity("middle_user", "USER_MOBILE_24H", nowMs - 20_000L))
        radarDao.upsert(entity("osm_cache", "OSM", nowMs - 5_000L))

        val deletedOne = repo.deleteMostRecentUserRadars(1)
        assertEquals(listOf("newest_user"), deletedOne.map { it.id })
        assertTrue(radarDao.getAllActiveCameras(nowMs).none { it.id == "newest_user" })
        assertTrue(radarDao.getAllActiveCameras(nowMs).any { it.id == "osm_cache" })

        val deletedTwo = repo.deleteMostRecentUserRadars(2)
        assertEquals(listOf("middle_user", "old_user"), deletedTwo.map { it.id })
        assertTrue(radarDao.getAllActiveCameras(nowMs).none { it.source != "OSM" })
        assertTrue(radarDao.getAllActiveCameras(nowMs).any { it.id == "osm_cache" })

        assertTrue(repo.deleteMostRecentUserRadars(1).isEmpty())
    }

    @Test
    fun osmNoteText_containsStructuredSpeedCameraTags() {
        val cam = RadarCamera(
            id = "u1",
            latitude = 48.1400,
            longitude = 11.5800,
            speedLimitKmh = 70,
            type = RadarType.FIXED,
            source = com.slowsole.app.domain.model.RadarSource.USER_FIXED_OSM,
            directionDegrees = 90f,
            label = "Säule rechts",
            createdAtMs = 1_000L,
            osmSyncStatus = OsmSyncStatus.PENDING
        )
        val note = OsmNoteSubmissionClient.buildNoteText(cam, "SlowSole")
        assertNotNull(note)
        assertTrue(note.contains("highway=speed_camera"))
        assertTrue(note.contains("maxspeed=70"))
        assertTrue(note.contains("direction=90"))
    }
}

private class InMemoryRadarCameraDao : RadarCameraDao {
    private val map = LinkedHashMap<String, RadarCameraEntity>()
    private val flow = MutableStateFlow<List<RadarCameraEntity>>(emptyList())

    private fun emit() {
        flow.value = map.values.sortedByDescending { it.createdAtMs }
    }

    override fun observeActiveCameras(nowMs: Long): Flow<List<RadarCameraEntity>> =
        flow.map { list -> list.filter { it.expiresAtMs == null || it.expiresAtMs > nowMs } }

    override fun observeAllCameras(): Flow<List<RadarCameraEntity>> = flow

    override suspend fun getActiveCamerasInTiles(tileKeys: List<String>, nowMs: Long): List<RadarCameraEntity> =
        map.values.filter { it.tileKey in tileKeys && (it.expiresAtMs == null || it.expiresAtMs > nowMs) }

    override suspend fun getAllActiveCameras(nowMs: Long): List<RadarCameraEntity> =
        map.values.filter { it.expiresAtMs == null || it.expiresAtMs > nowMs }

    override suspend fun getPendingOsmSubmissions(): List<RadarCameraEntity> =
        map.values.filter { it.source == "USER_FIXED_OSM" && (it.osmSyncStatus == "PENDING" || it.osmSyncStatus == "FAILED") }

    override suspend fun upsertAll(cameras: List<RadarCameraEntity>) {
        cameras.forEach { map[it.id] = it }
        emit()
    }

    override suspend fun upsert(camera: RadarCameraEntity) {
        map[camera.id] = camera
        emit()
    }

    override suspend fun deleteOsmCamerasForTile(tileKey: String) {
        map.entries.removeIf { it.value.tileKey == tileKey && it.value.source == "OSM" }
        emit()
    }

    override suspend fun deleteAllOsmCameras() {
        map.entries.removeIf { it.value.source == "OSM" }
        emit()
    }

    override suspend fun deleteExpiredMobileCameras(nowMs: Long): Int {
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

private class InMemoryRoadSegmentDao : RoadSegmentDao {
    private val map = LinkedHashMap<String, RoadSegmentEntity>()
    override suspend fun getSegmentsForTiles(tileKeys: List<String>): List<RoadSegmentEntity> =
        map.values.filter { it.tileKey in tileKeys }
    override suspend fun upsertAll(segments: List<RoadSegmentEntity>) { segments.forEach { map[it.id] = it } }
    override suspend fun deleteForTile(tileKey: String) { map.entries.removeIf { it.value.tileKey == tileKey } }
    override suspend fun deleteAll() { map.clear() }
}

private class InMemoryTileCacheDao : TileCacheDao {
    private val map = LinkedHashMap<String, TileCacheEntity>()
    private val flow = MutableStateFlow<List<TileCacheEntity>>(emptyList())
    override fun observeCachedTiles(): Flow<List<TileCacheEntity>> = flow
    override suspend fun getTile(tileKey: String): TileCacheEntity? = map[tileKey]
    override suspend fun upsert(tile: TileCacheEntity) {
        map[tile.tileKey] = tile
        flow.value = map.values.sortedByDescending { it.fetchedAtMs }
    }
    override suspend fun deleteAll() {
        map.clear()
        flow.value = emptyList()
    }
}

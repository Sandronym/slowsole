package com.slowsole.app.data.repository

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
import com.slowsole.app.data.sync.MobileRadarSyncGateway
import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.ActiveSpeedLimitMatch
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.RoadSpeedSegment
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import com.slowsole.app.domain.model.TileKey
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.voice.RadarPlacementOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class OsmCacheStatus(
    val isFetching: Boolean = false,
    val cachedTileCount: Int = 0,
    val lastSyncMessage: String = "Bereit (15×15-km-Kachelcache)",
    val lastTileKey: String? = null
)

data class ReportedRadarResult(
    val camera: RadarCamera,
    val confirmationSpeechDe: String
)

data class ReportedSpeedZoneResult(
    val zone: SpeedLimitZone,
    val confirmationSpeechDe: String
)

class RadarRepository(
    private val radarDao: RadarCameraDao,
    private val roadDao: RoadSegmentDao,
    private val tileDao: TileCacheDao,
    private val overpassClient: OverpassApiClient,
    private val osmNoteClient: OsmNoteSubmissionClient,
    private val mobileSyncGateway: MobileRadarSyncGateway,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val speedZoneDao: SpeedLimitZoneDao? = null
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchMutex = Mutex()
    private val inFlightTiles = HashSet<String>()

    private val _cacheStatus = MutableStateFlow(OsmCacheStatus())
    val cacheStatus: StateFlow<OsmCacheStatus> = _cacheStatus.asStateFlow()

    // In-memory LRU-like cache of active tile road segments for fast per-second GPS speed-limit matching
    private val roadCacheLock = Any()
    private val tileRoadsMemory = LinkedHashMap<String, List<RoadSpeedSegment>>()

    val allCamerasFlow: Flow<List<RadarCamera>> = radarDao.observeAllCameras().map { list ->
        val now = clockMs()
        list.map { it.toDomain() }.filterNot { it.isExpired(now) }
    }

    val allSpeedZonesFlow: Flow<List<SpeedLimitZone>> = speedZoneDao?.observeAllZones()?.map { list ->
        val now = clockMs()
        list.map { it.toDomain() }.filterNot { it.isExpired(now) }
    } ?: flowOf(emptyList())

    val cachedTilesFlow: Flow<List<TileCacheEntity>> = tileDao.observeCachedTiles()

    suspend fun purgeExpiredMobileCameras(): Int {
        val now = clockMs()
        val cams = radarDao.deleteExpiredMobileCameras(now)
        val zones = speedZoneDao?.deleteExpiredZones(now) ?: 0
        return cams + zones
    }

    suspend fun resolveActiveSpeedLimitZone(
        lat: Double,
        lon: Double,
        headingDegrees: Float?
    ): ActiveSpeedLimitMatch? {
        val dao = speedZoneDao ?: return null
        val now = clockMs()
        dao.deleteExpiredZones(now)
        val keys = GeoMath.neighborTileKeys(lat, lon).map { it.key }
        val candidates = dao.getActiveZonesInTiles(keys, now).map { it.toDomain() }
        if (candidates.isEmpty()) return null
        return GeoMath.findActiveSpeedLimitZone(
            lat = lat,
            lon = lon,
            headingDegrees = headingDegrees,
            zones = candidates,
            nowMs = now
        )
    }

    suspend fun getActiveRadarsNear(lat: Double, lon: Double): List<RadarCamera> {
        val now = clockMs()
        radarDao.deleteExpiredMobileCameras(now)
        val keys = GeoMath.neighborTileKeys(lat, lon).map { it.key }
        val local = radarDao.getActiveCamerasInTiles(keys, now).map { it.toDomain() }
        return local.filterNot { it.isExpired(now) }
    }

    suspend fun resolveRoadSpeedLimit(
        lat: Double,
        lon: Double,
        headingDegrees: Float?
    ): RoadSpeedSegment? {
        val candidateKeys = GeoMath.tilesWithinMargin(lat, lon, marginMeters = 150.0).map { it.key }
        val segments = loadRoadSegments(candidateKeys)
        if (segments.isEmpty()) return null
        return GeoMath.findBestRoadSpeedLimit(lat, lon, headingDegrees, segments)
    }

    private suspend fun loadRoadSegments(tileKeys: List<String>): List<RoadSpeedSegment> {
        val missingKeys = ArrayList<String>()
        val result = ArrayList<RoadSpeedSegment>()
        synchronized(roadCacheLock) {
            for (k in tileKeys) {
                val cached = tileRoadsMemory[k]
                if (cached != null) {
                    result.addAll(cached)
                } else {
                    missingKeys.add(k)
                }
            }
        }
        if (missingKeys.isNotEmpty()) {
            val fromDb = roadDao.getSegmentsForTiles(missingKeys)
            val grouped = fromDb.groupBy({ it.tileKey }, { it.toDomain() })
            synchronized(roadCacheLock) {
                for (k in missingKeys) {
                    val segs = grouped[k].orEmpty()
                    tileRoadsMemory[k] = segs
                    result.addAll(segs)
                }
                while (tileRoadsMemory.size > 16) {
                    val firstKey = tileRoadsMemory.keys.firstOrNull() ?: break
                    tileRoadsMemory.remove(firstKey)
                }
            }
        }
        return result
    }

    /**
     * Ensures the current 15x15 km tile is cached, fetching from OpenStreetMap Overpass API if stale/missing,
     * and prefetches adjacent tiles gently in the background for tunnel & dead-zone resilience.
     */
    suspend fun ensureTilesCached(
        lat: Double,
        lon: Double,
        headingDegrees: Float? = null,
        maxAgeHours: Int = 72,
        prefetchNeighbors: Boolean = true
    ) {
        val centerTile = GeoMath.tileKeyFor(lat, lon)
        val maxAgeMs = maxAgeHours * 60L * 60L * 1000L

        fetchTileIfNeeded(centerTile, maxAgeMs, isCenter = true)

        if (prefetchNeighbors) {
            val approachingNeighbors = GeoMath.approachingNeighborTileKeys(
                lat = lat,
                lon = lon,
                headingDegrees = headingDegrees,
                edgeMarginMeters = 3_000.0
            )
            if (approachingNeighbors.isNotEmpty()) {
                repoScope.launch {
                    for (neighbor in approachingNeighbors) {
                        fetchTileIfNeeded(neighbor, maxAgeMs, isCenter = false)
                    }
                }
            }
        }
    }

    suspend fun forceRefreshAround(lat: Double, lon: Double): Result<Int> {
        val centerTile = GeoMath.tileKeyFor(lat, lon)
        return fetchTileNow(centerTile)
    }

    private suspend fun fetchTileIfNeeded(tile: TileKey, maxAgeMs: Long, isCenter: Boolean) {
        val existing = tileDao.getTile(tile.key)
        val now = clockMs()
        if (existing != null && (now - existing.fetchedAtMs) < maxAgeMs) {
            if (isCenter) {
                _cacheStatus.value = _cacheStatus.value.copy(
                    lastTileKey = tile.key,
                    lastSyncMessage = "Kachel ${tile.key} im Cache (${existing.cameraCount} Blitzer, ${existing.roadCount} Straßen)"
                )
            }
            return
        }
        fetchTileNow(tile)
    }

    private suspend fun fetchTileNow(tile: TileKey): Result<Int> {
        val shouldProceed = fetchMutex.withLock {
            if (inFlightTiles.contains(tile.key)) {
                false
            } else {
                inFlightTiles.add(tile.key)
                true
            }
        }
        if (!shouldProceed) return Result.success(0)

        _cacheStatus.value = _cacheStatus.value.copy(
            isFetching = true,
            lastTileKey = tile.key,
            lastSyncMessage = "Lade OSM-Kachel ${tile.key} (15×15 km)..."
        )

        return try {
            val bbox = GeoMath.tileBoundingBox(tile)
            val now = clockMs()
            val payloadResult = overpassClient.fetchTile(bbox, now)
            payloadResult.fold(
                onSuccess = { payload ->
                    radarDao.deleteOsmCamerasForTile(tile.key)
                    val cameraEntities = payload.cameras.map { cam ->
                        val camTile = GeoMath.tileKeyFor(cam.latitude, cam.longitude).key
                        RadarCameraEntity.fromDomain(cam, camTile)
                    }
                    if (cameraEntities.isNotEmpty()) {
                        radarDao.upsertAll(cameraEntities)
                    }

                    roadDao.deleteForTile(tile.key)
                    val roadEntities = payload.roadSegments.map { seg ->
                        RoadSegmentEntity.fromDomain(seg, tile.key, now)
                    }
                    if (roadEntities.isNotEmpty()) {
                        roadDao.upsertAll(roadEntities)
                    }
                    synchronized(roadCacheLock) {
                        tileRoadsMemory[tile.key] = payload.roadSegments
                    }

                    tileDao.upsert(
                        TileCacheEntity(
                            tileKey = tile.key,
                            south = bbox.south,
                            west = bbox.west,
                            north = bbox.north,
                            east = bbox.east,
                            fetchedAtMs = now,
                            cameraCount = payload.cameras.size,
                            roadCount = payload.roadSegments.size
                        )
                    )

                    _cacheStatus.value = _cacheStatus.value.copy(
                        isFetching = false,
                        lastTileKey = tile.key,
                        lastSyncMessage = "OSM geladen: ${payload.cameras.size} Blitzer & ${payload.roadSegments.size} Tempolimit-Straßen"
                    )
                    Result.success(payload.cameras.size)
                },
                onFailure = { err ->
                    _cacheStatus.value = _cacheStatus.value.copy(
                        isFetching = false,
                        lastSyncMessage = "Offline/Cache aktiv (${err.message?.take(60) ?: "OSM nicht erreichbar"})"
                    )
                    Result.failure(err)
                }
            )
        } finally {
            fetchMutex.withLock { inFlightTiles.remove(tile.key) }
        }
    }

    /**
     * Reports a radar from a parsed German voice command (or manual form):
     * - Resolves coordinates via breadcrumb backtracking ("vor 100 m") or forward projection ("in 100 m")
     * - Mobile radars are stored locally with 24h TTL and published via [MobileRadarSyncGateway]
     * - Fixed/Red-light/Section cameras are stored locally immediately and submitted to OpenStreetMap Notes API
     */
    suspend fun reportRadar(
        command: ParsedRadarCommand,
        breadcrumbBuffer: GpsBreadcrumbBuffer,
        fallbackLocation: GeoPoint,
        currentRoadSpeedLimitKmh: Int?,
        contributorSignature: String,
        allowOsmSubmission: Boolean = false,
        isDemoMode: Boolean = false,
        referenceTimestampMs: Long? = null
    ): ReportedRadarResult {
        val targetPoint = when (val placement = command.placement) {
            is RadarPlacementOffset.Here ->
                referenceTimestampMs?.let { breadcrumbBuffer.pointAtTimestamp(it) }
                    ?: breadcrumbBuffer.latest()
                    ?: fallbackLocation
            is RadarPlacementOffset.BehindMeters ->
                breadcrumbBuffer.pointMetersBehindFromTimestamp(
                    referenceTimestampMs = referenceTimestampMs,
                    distanceMeters = placement.meters,
                    fallbackBearingDegrees = fallbackLocation.bearingDegrees
                ) ?: fallbackLocation
            is RadarPlacementOffset.AheadMeters ->
                breadcrumbBuffer.pointMetersAheadFromTimestamp(
                    referenceTimestampMs = referenceTimestampMs,
                    distanceMeters = placement.meters,
                    currentHeadingDegrees = fallbackLocation.bearingDegrees
                ) ?: fallbackLocation
        }

        val effectiveLimit = command.speedLimitKmh ?: currentRoadSpeedLimitKmh
        val now = clockMs()
        val isMobile = command.radarType == RadarType.MOBILE
        val expiresAt = if (isMobile) now + RadarCamera.MOBILE_TTL_MS else null
        val source = when {
            isDemoMode -> RadarSource.DEMO
            isMobile -> RadarSource.USER_MOBILE_24H
            else -> RadarSource.USER_FIXED_OSM
        }
        val initialOsmStatus = when {
            isDemoMode || isMobile || !allowOsmSubmission -> OsmSyncStatus.NOT_APPLICABLE
            else -> OsmSyncStatus.PENDING
        }

        val camera = RadarCamera(
            id = "user_${UUID.randomUUID().toString().take(12)}",
            latitude = targetPoint.latitude,
            longitude = targetPoint.longitude,
            speedLimitKmh = effectiveLimit,
            type = command.radarType,
            source = source,
            directionDegrees = targetPoint.bearingDegrees ?: fallbackLocation.bearingDegrees,
            label = if (isDemoMode) "Demo-Meldung (${command.radarType.displayNameDe})" else command.radarType.displayNameDe,
            createdAtMs = now,
            expiresAtMs = expiresAt,
            osmSyncStatus = initialOsmStatus,
            osmSyncMessage = when {
                initialOsmStatus == OsmSyncStatus.PENDING -> "Wird an OpenStreetMap gesendet..."
                else -> null
            }
        )

        if (!isDemoMode) {
            val tileKey = GeoMath.tileKeyFor(camera.latitude, camera.longitude).key
            radarDao.upsert(RadarCameraEntity.fromDomain(camera, tileKey))

            if (isMobile) {
                repoScope.launch { mobileSyncGateway.publishMobileRadar(camera) }
            } else if (allowOsmSubmission) {
                repoScope.launch { submitFixedCameraToOsm(camera, contributorSignature) }
            }
        }

        return ReportedRadarResult(
            camera = camera,
            confirmationSpeechDe = command.buildGermanConfirmation(
                effectiveLimit,
                osmUploadEnabled = !isDemoMode && allowOsmSubmission
            )
        )
    }

    suspend fun reportSpeedLimitZone(
        command: ParsedRadarCommand,
        breadcrumbBuffer: GpsBreadcrumbBuffer,
        fallbackLocation: GeoPoint,
        contributorSignature: String,
        allowOsmSubmission: Boolean = false,
        isDemoMode: Boolean = false,
        defaultConstructionLengthMeters: Double = SpeedLimitZone.DEFAULT_CONSTRUCTION_LENGTH_METERS,
        referenceTimestampMs: Long? = null
    ): ReportedSpeedZoneResult {
        val startPoint = when (val placement = command.placement) {
            is RadarPlacementOffset.Here ->
                referenceTimestampMs?.let { breadcrumbBuffer.pointAtTimestamp(it) }
                    ?: breadcrumbBuffer.latest()
                    ?: fallbackLocation
            is RadarPlacementOffset.BehindMeters ->
                breadcrumbBuffer.pointMetersBehindFromTimestamp(
                    referenceTimestampMs = referenceTimestampMs,
                    distanceMeters = placement.meters,
                    fallbackBearingDegrees = fallbackLocation.bearingDegrees
                ) ?: fallbackLocation
            is RadarPlacementOffset.AheadMeters ->
                breadcrumbBuffer.pointMetersAheadFromTimestamp(
                    referenceTimestampMs = referenceTimestampMs,
                    distanceMeters = placement.meters,
                    currentHeadingDegrees = fallbackLocation.bearingDegrees
                ) ?: fallbackLocation
        }

        val kind = command.speedZoneKind ?: SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
        val limitKmh = (command.speedLimitKmh ?: 80).coerceIn(10, 200)
        val lengthMeters = (command.zoneLengthMeters ?: when (kind) {
            SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION -> defaultConstructionLengthMeters
            SpeedLimitZoneKind.FIXED_CORRECTION -> SpeedLimitZone.DEFAULT_CORRECTION_LENGTH_METERS
        }).coerceIn(50.0, 50_000.0)

        val heading = startPoint.bearingDegrees ?: fallbackLocation.bearingDegrees ?: 0f
        val (endLat, endLon) = GeoMath.projectPoint(
            lat = startPoint.latitude,
            lon = startPoint.longitude,
            bearingDegrees = heading.toDouble(),
            distanceMeters = lengthMeters
        )

        val now = clockMs()
        val isTemp = kind == SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
        val expiresAt = if (isTemp) now + SpeedLimitZone.TEMPORARY_TTL_MS else null
        val source = when {
            isDemoMode -> RadarSource.DEMO
            isTemp -> RadarSource.USER_MOBILE_24H
            else -> RadarSource.USER_FIXED_OSM
        }
        val initialOsmStatus = when {
            isDemoMode || isTemp || !allowOsmSubmission -> OsmSyncStatus.NOT_APPLICABLE
            else -> OsmSyncStatus.PENDING
        }

        val defaultLabel = when (kind) {
            SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION ->
                if (isDemoMode) "Demo-Baustelle ($limitKmh km/h)" else "Baustelle ($limitKmh km/h)"
            SpeedLimitZoneKind.FIXED_CORRECTION ->
                if (isDemoMode) "Demo-Schild-Korrektur ($limitKmh km/h)" else "Schild-Korrektur ($limitKmh km/h)"
        }

        val zone = SpeedLimitZone(
            id = "zone_${UUID.randomUUID().toString().take(12)}",
            startLat = startPoint.latitude,
            startLon = startPoint.longitude,
            endLat = endLat,
            endLon = endLon,
            headingDegrees = startPoint.bearingDegrees ?: fallbackLocation.bearingDegrees,
            lengthMeters = lengthMeters,
            speedLimitKmh = limitKmh,
            kind = kind,
            source = source,
            label = defaultLabel,
            createdAtMs = now,
            expiresAtMs = expiresAt,
            osmSyncStatus = initialOsmStatus,
            osmSyncMessage = if (initialOsmStatus == OsmSyncStatus.PENDING) {
                "Wird an OpenStreetMap gesendet..."
            } else {
                null
            }
        )

        if (!isDemoMode && speedZoneDao != null) {
            val tileKey = GeoMath.tileKeyFor(zone.startLat, zone.startLon).key
            speedZoneDao.upsert(SpeedLimitZoneEntity.fromDomain(zone, tileKey))
            if (!isTemp && allowOsmSubmission) {
                repoScope.launch { submitSpeedZoneToOsm(zone, contributorSignature) }
            }
        }

        return ReportedSpeedZoneResult(
            zone = zone,
            confirmationSpeechDe = command.buildSpeedZoneConfirmation(
                effectiveLimitKmh = limitKmh,
                effectiveLengthMeters = lengthMeters,
                osmUploadEnabled = !isDemoMode && !isTemp && allowOsmSubmission
            )
        )
    }

    suspend fun submitSpeedZoneToOsm(zone: SpeedLimitZone, contributorSignature: String): Result<Long> {
        val result = osmNoteClient.submitSpeedLimitCorrectionNote(zone, contributorSignature)
        return result.fold(
            onSuccess = { note ->
                speedZoneDao?.updateOsmSyncStatus(
                    id = zone.id,
                    status = OsmSyncStatus.SYNCED.name,
                    noteId = note.noteId,
                    message = "OSM-Hinweis #${note.noteId} erstellt"
                )
                Result.success(note.noteId)
            },
            onFailure = { err ->
                speedZoneDao?.updateOsmSyncStatus(
                    id = zone.id,
                    status = OsmSyncStatus.FAILED.name,
                    noteId = null,
                    message = err.message ?: "Übermittlung fehlgeschlagen"
                )
                Result.failure(err)
            }
        )
    }

    suspend fun deleteActiveOrRecentSpeedZone(
        currentLocation: GeoPoint?,
        preferredKind: SpeedLimitZoneKind? = null
    ): List<SpeedLimitZone> {
        val dao = speedZoneDao ?: return emptyList()
        val now = clockMs()
        val all = dao.getAllActiveZones(now).map { it.toDomain() }.filterNot { it.isExpired(now) }
        if (all.isEmpty()) return emptyList()

        // 1) Prefer a currently active zone at the vehicle's location
        val activeAtPos = currentLocation?.let { loc ->
            val pool = if (preferredKind != null) all.filter { it.kind == preferredKind }.ifEmpty { all } else all
            GeoMath.findActiveSpeedLimitZone(
                lat = loc.latitude,
                lon = loc.longitude,
                headingDegrees = loc.bearingDegrees,
                zones = pool,
                nowMs = now
            )?.zone
        }
        val target = activeAtPos
            ?: (if (preferredKind != null) all.firstOrNull { it.kind == preferredKind } else null)
            ?: all.first()
        dao.deleteById(target.id)
        return listOf(target)
    }

    suspend fun deleteSpeedZone(id: String) {
        speedZoneDao?.deleteById(id)
    }

    suspend fun submitFixedCameraToOsm(camera: RadarCamera, contributorSignature: String): Result<Long> {
        val result = osmNoteClient.submitFixedCameraNote(camera, contributorSignature)
        return result.fold(
            onSuccess = { note ->
                radarDao.updateOsmSyncStatus(
                    id = camera.id,
                    status = OsmSyncStatus.SYNCED.name,
                    noteId = note.noteId,
                    message = "OSM-Hinweis #${note.noteId} erstellt"
                )
                Result.success(note.noteId)
            },
            onFailure = { err ->
                radarDao.updateOsmSyncStatus(
                    id = camera.id,
                    status = OsmSyncStatus.FAILED.name,
                    noteId = null,
                    message = err.message ?: "Übermittlung fehlgeschlagen"
                )
                Result.failure(err)
            }
        )
    }

    suspend fun retryPendingOsmSubmissions(
        contributorSignature: String,
        allowOsmSubmission: Boolean = false
    ): Int {
        if (!allowOsmSubmission) return 0
        val pending = radarDao.getPendingOsmSubmissions()
        var succeeded = 0
        for (entity in pending) {
            val res = submitFixedCameraToOsm(entity.toDomain(), contributorSignature)
            if (res.isSuccess) succeeded++
        }
        val pendingZones = speedZoneDao?.getPendingOsmZoneSubmissions().orEmpty()
        for (entity in pendingZones) {
            val res = submitSpeedZoneToOsm(entity.toDomain(), contributorSignature)
            if (res.isSuccess) succeeded++
        }
        return succeeded
    }

    /** Marks old test-phase queue entries as local-only so they can never be uploaded later by accident. */
    suspend fun discardPendingOsmSubmissions(): Int {
        val pending = radarDao.getPendingOsmSubmissions()
        for (entity in pending) {
            radarDao.updateOsmSyncStatus(
                id = entity.id,
                status = OsmSyncStatus.NOT_APPLICABLE.name,
                noteId = null,
                message = null
            )
        }
        val pendingZones = speedZoneDao?.getPendingOsmZoneSubmissions().orEmpty()
        for (entity in pendingZones) {
            speedZoneDao?.updateOsmSyncStatus(
                id = entity.id,
                status = OsmSyncStatus.NOT_APPLICABLE.name,
                noteId = null,
                message = null
            )
        }
        return pending.size + pendingZones.size
    }

    /** Deletes the most recent user-created entries (mobile/fixed), newest first. Never deletes OSM cache data. */
    suspend fun deleteMostRecentUserRadars(count: Int): List<RadarCamera> {
        if (count <= 0) return emptyList()
        val now = clockMs()
        val userSources = setOf(RadarSource.USER_MOBILE_24H, RadarSource.USER_FIXED_OSM)
        val targets = radarDao.getAllActiveCameras(now)
            .map { it.toDomain() }
            .filter { it.source in userSources && !it.isExpired(now) }
            .sortedByDescending { it.createdAtMs }
            .take(count)
        for (camera in targets) {
            radarDao.deleteById(camera.id)
        }
        return targets
    }

    suspend fun deleteCamera(id: String) {
        radarDao.deleteById(id)
    }

    suspend fun clearOsmCache() {
        radarDao.deleteAllOsmCameras()
        roadDao.deleteAll()
        tileDao.deleteAll()
        synchronized(roadCacheLock) {
            tileRoadsMemory.clear()
        }
        _cacheStatus.value = OsmCacheStatus(
            isFetching = false,
            cachedTileCount = 0,
            lastSyncMessage = "OSM-Kachelcache geleert"
        )
    }
}

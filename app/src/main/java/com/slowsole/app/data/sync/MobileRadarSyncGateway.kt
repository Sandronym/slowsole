package com.slowsole.app.data.sync

import com.slowsole.app.domain.model.RadarCamera

/**
 * Clean abstraction for syncing temporary 24h mobile speed cameras.
 * Currently backed by local Room storage on the Samsung S24 without requiring a backend server;
 * can later be swapped to a community backend (e.g. Supabase / OpenBlitzer API) without changing domain or UI.
 */
interface MobileRadarSyncGateway {
    suspend fun publishMobileRadar(camera: RadarCamera): Result<Unit>
    suspend fun fetchNearbyMobileRadars(lat: Double, lon: Double, radiusKm: Double): Result<List<RadarCamera>>
}

class LocalOnlyMobileRadarSyncGateway : MobileRadarSyncGateway {
    override suspend fun publishMobileRadar(camera: RadarCamera): Result<Unit> = Result.success(Unit)
    override suspend fun fetchNearbyMobileRadars(lat: Double, lon: Double, radiusKm: Double): Result<List<RadarCamera>> =
        Result.success(emptyList())
}

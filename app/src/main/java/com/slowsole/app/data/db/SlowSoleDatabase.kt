package com.slowsole.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.RoadSpeedSegment
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "radar_cameras")
data class RadarCameraEntity(
    @PrimaryKey val id: String,
    val latitude: Double,
    val longitude: Double,
    val speedLimitKmh: Int?,
    val type: String,
    val source: String,
    val directionDegrees: Float?,
    val label: String?,
    val tileKey: String,
    val createdAtMs: Long,
    val expiresAtMs: Long?,
    val osmSyncStatus: String,
    val osmNoteId: Long?,
    val osmSyncMessage: String?
) {
    fun toDomain(): RadarCamera = RadarCamera(
        id = id,
        latitude = latitude,
        longitude = longitude,
        speedLimitKmh = speedLimitKmh,
        type = runCatching { RadarType.valueOf(type) }.getOrDefault(RadarType.FIXED),
        source = runCatching { RadarSource.valueOf(source) }.getOrDefault(RadarSource.OSM),
        directionDegrees = directionDegrees,
        label = label,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs,
        osmSyncStatus = runCatching { OsmSyncStatus.valueOf(osmSyncStatus) }.getOrDefault(OsmSyncStatus.NOT_APPLICABLE),
        osmNoteId = osmNoteId,
        osmSyncMessage = osmSyncMessage
    )

    companion object {
        fun fromDomain(camera: RadarCamera, tileKey: String): RadarCameraEntity = RadarCameraEntity(
            id = camera.id,
            latitude = camera.latitude,
            longitude = camera.longitude,
            speedLimitKmh = camera.speedLimitKmh,
            type = camera.type.name,
            source = camera.source.name,
            directionDegrees = camera.directionDegrees,
            label = camera.label,
            tileKey = tileKey,
            createdAtMs = camera.createdAtMs,
            expiresAtMs = camera.expiresAtMs,
            osmSyncStatus = camera.osmSyncStatus.name,
            osmNoteId = camera.osmNoteId,
            osmSyncMessage = camera.osmSyncMessage
        )
    }
}

@Entity(tableName = "road_segments")
data class RoadSegmentEntity(
    @PrimaryKey val id: String,
    val tileKey: String,
    val speedLimitKmh: Int,
    val roadName: String?,
    val maxSpeedRaw: String?,
    val encodedPoints: String,
    val fetchedAtMs: Long
) {
    fun toDomain(): RoadSpeedSegment = RoadSpeedSegment(
        id = id,
        points = decodePoints(encodedPoints),
        speedLimitKmh = speedLimitKmh,
        roadName = roadName,
        maxSpeedRaw = maxSpeedRaw
    )

    companion object {
        fun fromDomain(segment: RoadSpeedSegment, tileKey: String, fetchedAtMs: Long): RoadSegmentEntity =
            RoadSegmentEntity(
                id = segment.id,
                tileKey = tileKey,
                speedLimitKmh = segment.speedLimitKmh,
                roadName = segment.roadName,
                maxSpeedRaw = segment.maxSpeedRaw,
                encodedPoints = encodePoints(segment.points),
                fetchedAtMs = fetchedAtMs
            )

        fun encodePoints(points: List<GeoPoint>): String =
            points.joinToString(";") { "${it.latitude},${it.longitude}" }

        fun decodePoints(encoded: String): List<GeoPoint> {
            if (encoded.isBlank()) return emptyList()
            return encoded.split(";").mapNotNull { token ->
                val parts = token.split(",")
                if (parts.size != 2) return@mapNotNull null
                val lat = parts[0].toDoubleOrNull() ?: return@mapNotNull null
                val lon = parts[1].toDoubleOrNull() ?: return@mapNotNull null
                GeoPoint(lat, lon)
            }
        }
    }
}

@Entity(tableName = "tile_cache")
data class TileCacheEntity(
    @PrimaryKey val tileKey: String,
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
    val fetchedAtMs: Long,
    val cameraCount: Int,
    val roadCount: Int
)

@Dao
interface RadarCameraDao {
    @Query("SELECT * FROM radar_cameras WHERE expiresAtMs IS NULL OR expiresAtMs > :nowMs ORDER BY createdAtMs DESC")
    fun observeActiveCameras(nowMs: Long): Flow<List<RadarCameraEntity>>

    @Query("SELECT * FROM radar_cameras ORDER BY createdAtMs DESC")
    fun observeAllCameras(): Flow<List<RadarCameraEntity>>

    @Query("SELECT * FROM radar_cameras WHERE tileKey IN (:tileKeys) AND (expiresAtMs IS NULL OR expiresAtMs > :nowMs)")
    suspend fun getActiveCamerasInTiles(tileKeys: List<String>, nowMs: Long): List<RadarCameraEntity>

    @Query("SELECT * FROM radar_cameras WHERE expiresAtMs IS NULL OR expiresAtMs > :nowMs")
    suspend fun getAllActiveCameras(nowMs: Long): List<RadarCameraEntity>

    @Query("SELECT * FROM radar_cameras WHERE osmSyncStatus IN ('PENDING', 'FAILED') AND source = 'USER_FIXED_OSM'")
    suspend fun getPendingOsmSubmissions(): List<RadarCameraEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cameras: List<RadarCameraEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(camera: RadarCameraEntity)

    @Query("DELETE FROM radar_cameras WHERE tileKey = :tileKey AND source = 'OSM'")
    suspend fun deleteOsmCamerasForTile(tileKey: String)

    @Query("DELETE FROM radar_cameras WHERE source = 'OSM'")
    suspend fun deleteAllOsmCameras()

    @Query("DELETE FROM radar_cameras WHERE expiresAtMs IS NOT NULL AND expiresAtMs <= :nowMs")
    suspend fun deleteExpiredMobileCameras(nowMs: Long): Int

    @Query("DELETE FROM radar_cameras WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        "UPDATE radar_cameras SET osmSyncStatus = :status, osmNoteId = :noteId, osmSyncMessage = :message WHERE id = :id"
    )
    suspend fun updateOsmSyncStatus(id: String, status: String, noteId: Long?, message: String?)
}

@Dao
interface RoadSegmentDao {
    @Query("SELECT * FROM road_segments WHERE tileKey IN (:tileKeys)")
    suspend fun getSegmentsForTiles(tileKeys: List<String>): List<RoadSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(segments: List<RoadSegmentEntity>)

    @Query("DELETE FROM road_segments WHERE tileKey = :tileKey")
    suspend fun deleteForTile(tileKey: String)

    @Query("DELETE FROM road_segments")
    suspend fun deleteAll()
}

@Dao
interface TileCacheDao {
    @Query("SELECT * FROM tile_cache ORDER BY fetchedAtMs DESC")
    fun observeCachedTiles(): Flow<List<TileCacheEntity>>

    @Query("SELECT * FROM tile_cache WHERE tileKey = :tileKey LIMIT 1")
    suspend fun getTile(tileKey: String): TileCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tile: TileCacheEntity)

    @Query("DELETE FROM tile_cache")
    suspend fun deleteAll()
}

@Database(
    entities = [RadarCameraEntity::class, RoadSegmentEntity::class, TileCacheEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SlowSoleDatabase : RoomDatabase() {
    abstract fun radarCameraDao(): RadarCameraDao
    abstract fun roadSegmentDao(): RoadSegmentDao
    abstract fun tileCacheDao(): TileCacheDao

    companion object {
        fun build(context: Context): SlowSoleDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SlowSoleDatabase::class.java,
                "slowsole_radar.db"
            ).build()
    }
}

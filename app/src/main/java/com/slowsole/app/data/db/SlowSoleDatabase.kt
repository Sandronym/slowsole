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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.RoadSpeedSegment
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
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

@Entity(tableName = "speed_limit_zones")
data class SpeedLimitZoneEntity(
    @PrimaryKey val id: String,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    val headingDegrees: Float?,
    val lengthMeters: Double,
    val speedLimitKmh: Int,
    val kind: String,
    val source: String,
    val label: String?,
    val tileKey: String,
    val createdAtMs: Long,
    val expiresAtMs: Long?,
    val osmSyncStatus: String,
    val osmNoteId: Long?,
    val osmSyncMessage: String?
) {
    fun toDomain(): SpeedLimitZone = SpeedLimitZone(
        id = id,
        startLat = startLat,
        startLon = startLon,
        endLat = endLat,
        endLon = endLon,
        headingDegrees = headingDegrees,
        lengthMeters = lengthMeters,
        speedLimitKmh = speedLimitKmh,
        kind = runCatching { SpeedLimitZoneKind.valueOf(kind) }
            .getOrDefault(SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION),
        source = runCatching { RadarSource.valueOf(source) }.getOrDefault(RadarSource.USER_MOBILE_24H),
        label = label,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs,
        osmSyncStatus = runCatching { OsmSyncStatus.valueOf(osmSyncStatus) }
            .getOrDefault(OsmSyncStatus.NOT_APPLICABLE),
        osmNoteId = osmNoteId,
        osmSyncMessage = osmSyncMessage
    )

    companion object {
        fun fromDomain(zone: SpeedLimitZone, tileKey: String): SpeedLimitZoneEntity =
            SpeedLimitZoneEntity(
                id = zone.id,
                startLat = zone.startLat,
                startLon = zone.startLon,
                endLat = zone.endLat,
                endLon = zone.endLon,
                headingDegrees = zone.headingDegrees,
                lengthMeters = zone.lengthMeters,
                speedLimitKmh = zone.speedLimitKmh,
                kind = zone.kind.name,
                source = zone.source.name,
                label = zone.label,
                tileKey = tileKey,
                createdAtMs = zone.createdAtMs,
                expiresAtMs = zone.expiresAtMs,
                osmSyncStatus = zone.osmSyncStatus.name,
                osmNoteId = zone.osmNoteId,
                osmSyncMessage = zone.osmSyncMessage
            )
    }
}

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

@Dao
interface SpeedLimitZoneDao {
    @Query("SELECT * FROM speed_limit_zones ORDER BY createdAtMs DESC")
    fun observeAllZones(): Flow<List<SpeedLimitZoneEntity>>

    @Query("SELECT * FROM speed_limit_zones WHERE tileKey IN (:tileKeys) AND (expiresAtMs IS NULL OR expiresAtMs > :nowMs)")
    suspend fun getActiveZonesInTiles(tileKeys: List<String>, nowMs: Long): List<SpeedLimitZoneEntity>

    @Query("SELECT * FROM speed_limit_zones WHERE expiresAtMs IS NULL OR expiresAtMs > :nowMs ORDER BY createdAtMs DESC")
    suspend fun getAllActiveZones(nowMs: Long): List<SpeedLimitZoneEntity>

    @Query("SELECT * FROM speed_limit_zones WHERE osmSyncStatus IN ('PENDING', 'FAILED') AND kind = 'FIXED_CORRECTION'")
    suspend fun getPendingOsmZoneSubmissions(): List<SpeedLimitZoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(zone: SpeedLimitZoneEntity)

    @Query("DELETE FROM speed_limit_zones WHERE expiresAtMs IS NOT NULL AND expiresAtMs <= :nowMs")
    suspend fun deleteExpiredZones(nowMs: Long): Int

    @Query("DELETE FROM speed_limit_zones WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        "UPDATE speed_limit_zones SET osmSyncStatus = :status, osmNoteId = :noteId, osmSyncMessage = :message WHERE id = :id"
    )
    suspend fun updateOsmSyncStatus(id: String, status: String, noteId: Long?, message: String?)
}

@Database(
    entities = [
        RadarCameraEntity::class,
        RoadSegmentEntity::class,
        TileCacheEntity::class,
        SpeedLimitZoneEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class SlowSoleDatabase : RoomDatabase() {
    abstract fun radarCameraDao(): RadarCameraDao
    abstract fun roadSegmentDao(): RoadSegmentDao
    abstract fun tileCacheDao(): TileCacheDao
    abstract fun speedLimitZoneDao(): SpeedLimitZoneDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS speed_limit_zones (
                        id TEXT NOT NULL PRIMARY KEY,
                        startLat REAL NOT NULL,
                        startLon REAL NOT NULL,
                        endLat REAL NOT NULL,
                        endLon REAL NOT NULL,
                        headingDegrees REAL,
                        lengthMeters REAL NOT NULL,
                        speedLimitKmh INTEGER NOT NULL,
                        kind TEXT NOT NULL,
                        source TEXT NOT NULL,
                        label TEXT,
                        tileKey TEXT NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        expiresAtMs INTEGER,
                        osmSyncStatus TEXT NOT NULL,
                        osmNoteId INTEGER,
                        osmSyncMessage TEXT
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): SlowSoleDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SlowSoleDatabase::class.java,
                "slowsole_radar.db"
            ).addMigrations(MIGRATION_1_2).build()
    }
}

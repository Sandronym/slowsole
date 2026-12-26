package com.slowsole.app.domain.service

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint

enum class GpsPowerMode(
    val intervalMs: Long,
    val minUpdateIntervalMs: Long,
    val minDistanceMeters: Float,
    val highAccuracy: Boolean,
    val displayNameDe: String
) {
    DRIVING(
        intervalMs = 1_500L,
        minUpdateIntervalMs = 1_000L,
        minDistanceMeters = 2f,
        highAccuracy = true,
        displayNameDe = "Aktiv (Fahrt · 1,5 s)"
    ),
    STATIONARY(
        intervalMs = 6_000L,
        minUpdateIntervalMs = 4_000L,
        minDistanceMeters = 5f,
        highAccuracy = false,
        displayNameDe = "Sparmodus (Stillstand · 6 s)"
    )
}

/**
 * Battery-saving GPS interval policy:
 * - Active driving: 1,500 ms HIGH_ACCURACY
 * - Stationary (< 3 km/h for >= 15 s): throttles down to 6,000 ms BALANCED_POWER_ACCURACY
 * - Instant ramp-up back to DRIVING as soon as speed >= 4 km/h or displacement > 12 m.
 */
class GpsPowerPolicy(
    private val stationarySpeedThresholdKmh: Float = 3.0f,
    private val resumeSpeedThresholdKmh: Float = 4.0f,
    private val stationaryDelayMs: Long = 15_000L,
    private val wakeDisplacementMeters: Double = 12.0
) {
    private var currentMode: GpsPowerMode = GpsPowerMode.DRIVING
    private var stationarySinceMs: Long? = null
    private var stationaryAnchor: GeoPoint? = null

    fun mode(): GpsPowerMode = currentMode

    fun reset() {
        currentMode = GpsPowerMode.DRIVING
        stationarySinceMs = null
        stationaryAnchor = null
    }

    /**
     * Evaluates a new location fix and returns the new [GpsPowerMode] if it changed, or null if unchanged.
     */
    fun onLocationUpdate(point: GeoPoint): GpsPowerMode? {
        val nowMs = point.timestampMs
        return when (currentMode) {
            GpsPowerMode.DRIVING -> {
                if (point.speedKmh < stationarySpeedThresholdKmh) {
                    val since = stationarySinceMs
                    if (since == null) {
                        stationarySinceMs = nowMs
                        stationaryAnchor = point
                        null
                    } else if (nowMs - since >= stationaryDelayMs) {
                        currentMode = GpsPowerMode.STATIONARY
                        currentMode
                    } else {
                        null
                    }
                } else {
                    stationarySinceMs = null
                    stationaryAnchor = null
                    null
                }
            }

            GpsPowerMode.STATIONARY -> {
                val movedEnough = stationaryAnchor?.let { anchor ->
                    GeoMath.haversineDistanceMeters(
                        anchor.latitude, anchor.longitude,
                        point.latitude, point.longitude
                    ) >= wakeDisplacementMeters
                } ?: false

                if (point.speedKmh >= resumeSpeedThresholdKmh || movedEnough) {
                    currentMode = GpsPowerMode.DRIVING
                    stationarySinceMs = null
                    stationaryAnchor = null
                    currentMode
                } else {
                    null
                }
            }
        }
    }
}

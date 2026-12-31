package com.slowsole.app.domain.warning

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.ActiveSpeedLimitMatch
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarMatch
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import com.slowsole.app.domain.model.WarningConfig
import com.slowsole.app.domain.model.WarningEvaluation
import com.slowsole.app.domain.model.WarningLevel
import kotlin.math.sin

/**
 * Two-stage speed & radar warning engine:
 * - Stage 1 (GENERAL_OVERSPEED): > 10% over current road speed limit (default, configurable)
 * - Stage 2 (RADAR_ALERT): within 500 m ahead of an active radar in travel direction AND > 5% over speed limit
 *
 * Includes hysteresis and cooldowns to avoid alert spam near threshold boundaries.
 */
class SpeedWarningEngine {

    private var lastLevel: WarningLevel = WarningLevel.NONE
    private var lastAlertTimestampMs: Long = Long.MIN_VALUE
    private var lastAlertedRadarId: String? = null

    fun reset() {
        lastLevel = WarningLevel.NONE
        lastAlertTimestampMs = Long.MIN_VALUE
        lastAlertedRadarId = null
    }

    fun evaluate(
        location: GeoPoint,
        roadSpeedLimitKmh: Int?,
        radars: List<RadarCamera>,
        config: WarningConfig,
        nowMs: Long = location.timestampMs,
        activeSpeedZone: ActiveSpeedLimitMatch? = null
    ): WarningEvaluation {
        val effectiveRoadLimitKmh = activeSpeedZone?.zone?.speedLimitKmh ?: roadSpeedLimitKmh
        val signExtension = activeSpeedZone?.zone?.toSignExtension() ?: SpeedLimitSignExtension.NONE
        val nearestAheadRadar = findNearestAheadRadar(location, radars, config, nowMs)
        // Temporary construction speed limits take priority over an outdated radar speed limit
        val effectiveLimit = when {
            activeSpeedZone != null && activeSpeedZone.zone.isTemporary -> activeSpeedZone.zone.speedLimitKmh
            else -> nearestAheadRadar?.camera?.speedLimitKmh ?: effectiveRoadLimitKmh
        }
        val overspeedPercent = computeOverspeedPercent(location.speedKmh, effectiveLimit)

        // Check Stage 2: Radar within warning distance AND strictly > radarThresholdPercent
        val radarEnterThreshold = config.radarThresholdPercent
        val radarExitThreshold = (config.radarThresholdPercent - config.hysteresisPercent).coerceAtLeast(0.0)
        val inRadarZone = nearestAheadRadar != null && nearestAheadRadar.distanceMeters <= config.radarDistanceMeters

        val isRadarAlert = if (inRadarZone && effectiveLimit != null && effectiveLimit > 0) {
            if (lastLevel == WarningLevel.RADAR_ALERT && lastAlertedRadarId == nearestAheadRadar.camera.id) {
                overspeedPercent > radarExitThreshold
            } else {
                overspeedPercent > radarEnterThreshold
            }
        } else {
            false
        }

        // Check Stage 1: General overspeed strictly > generalThresholdPercent
        val generalOverspeedPercent = computeOverspeedPercent(location.speedKmh, effectiveRoadLimitKmh)
        val generalEnterThreshold = config.generalThresholdPercent
        val generalExitThreshold = (config.generalThresholdPercent - config.hysteresisPercent).coerceAtLeast(0.0)

        val isGeneralOverspeed = if (!isRadarAlert && effectiveRoadLimitKmh != null && effectiveRoadLimitKmh > 0) {
            if (lastLevel == WarningLevel.GENERAL_OVERSPEED) {
                generalOverspeedPercent > generalExitThreshold
            } else {
                generalOverspeedPercent > generalEnterThreshold
            }
        } else {
            false
        }

        val newLevel = when {
            isRadarAlert -> WarningLevel.RADAR_ALERT
            isGeneralOverspeed -> WarningLevel.GENERAL_OVERSPEED
            else -> WarningLevel.NONE
        }

        val reportedLimit = if (newLevel == WarningLevel.RADAR_ALERT) effectiveLimit else (effectiveRoadLimitKmh ?: effectiveLimit)
        val reportedOverspeed = if (newLevel == WarningLevel.RADAR_ALERT) overspeedPercent else generalOverspeedPercent

        val shouldTrigger = computeShouldTrigger(
            newLevel = newLevel,
            radarId = nearestAheadRadar?.camera?.id,
            config = config,
            nowMs = nowMs
        )

        if (shouldTrigger) {
            lastAlertTimestampMs = nowMs
            lastAlertedRadarId = if (newLevel == WarningLevel.RADAR_ALERT) nearestAheadRadar?.camera?.id else null
        } else if (newLevel == WarningLevel.NONE) {
            lastAlertedRadarId = null
        }
        lastLevel = newLevel

        val reason = when (newLevel) {
            WarningLevel.RADAR_ALERT -> {
                val dist = nearestAheadRadar!!.distanceMeters.toInt()
                "Radar in $dist m (${String.format("%.1f", reportedOverspeed)}% über Limit ${reportedLimit ?: "?"})"
            }
            WarningLevel.GENERAL_OVERSPEED -> {
                val prefix = when (activeSpeedZone?.zone?.kind) {
                    SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION -> "Baustelle überschritten"
                    SpeedLimitZoneKind.FIXED_CORRECTION -> "Korrigiertes Limit überschritten"
                    null -> "Tempolimit überschritten"
                }
                "$prefix (+${String.format("%.1f", reportedOverspeed)}% über ${reportedLimit ?: "?"} km/h)"
            }
            WarningLevel.NONE -> {
                when {
                    inRadarZone ->
                        "Radar in ${nearestAheadRadar.distanceMeters.toInt()} m – Tempo im Rahmen"
                    activeSpeedZone?.zone?.kind == SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION ->
                        "Baustelle (${activeSpeedZone.zone.speedLimitKmh} km/h) – Tempo im Rahmen"
                    activeSpeedZone?.zone?.kind == SpeedLimitZoneKind.FIXED_CORRECTION ->
                        "Schild-Korrektur (${activeSpeedZone.zone.speedLimitKmh} km/h) – Tempo im Rahmen"
                    else -> "Alles im grünen Bereich"
                }
            }
        }

        return WarningEvaluation(
            level = newLevel,
            currentSpeedKmh = location.speedKmh,
            speedLimitKmh = reportedLimit,
            overspeedPercent = reportedOverspeed,
            nearestRadar = nearestAheadRadar,
            shouldTriggerAlert = shouldTrigger,
            reason = reason,
            signExtension = signExtension,
            activeSpeedZone = activeSpeedZone
        )
    }

    private fun computeShouldTrigger(
        newLevel: WarningLevel,
        radarId: String?,
        config: WarningConfig,
        nowMs: Long
    ): Boolean {
        if (newLevel == WarningLevel.NONE) return false

        // Always trigger on escalation (NONE -> GENERAL, NONE -> RADAR, GENERAL -> RADAR)
        if (newLevel.ordinal > lastLevel.ordinal) return true

        // Always trigger when approaching a different radar camera
        if (newLevel == WarningLevel.RADAR_ALERT && radarId != null && radarId != lastAlertedRadarId) {
            return true
        }

        val cooldown = if (newLevel == WarningLevel.RADAR_ALERT) {
            config.radarCooldownMs
        } else {
            config.generalCooldownMs
        }
        return lastAlertTimestampMs == Long.MIN_VALUE || (nowMs - lastAlertTimestampMs) >= cooldown
    }

    private fun findNearestAheadRadar(
        location: GeoPoint,
        radars: List<RadarCamera>,
        config: WarningConfig,
        nowMs: Long
    ): RadarMatch? {
        var best: RadarMatch? = null
        val heading = location.bearingDegrees?.toDouble()
        val hasReliableHeading = heading != null && location.speedKmh >= 4.0f

        for (camera in radars) {
            if (camera.isExpired(nowMs)) continue

            val dist = GeoMath.haversineDistanceMeters(
                location.latitude, location.longitude,
                camera.latitude, camera.longitude
            )
            // Keep tracking up to 1.5x distance for UI preview, warning triggers strictly <= radarDistanceMeters
            if (dist > config.radarDistanceMeters * 1.5) continue

            val bearingToCamera = GeoMath.initialBearingDegrees(
                location.latitude, location.longitude,
                camera.latitude, camera.longitude
            )

            val isAhead: Boolean
            val lateralOffset: Double
            if (hasReliableHeading) {
                val angleDiff = GeoMath.angularDifferenceDegrees(heading, bearingToCamera)
                lateralOffset = dist * sin(Math.toRadians(angleDiff.coerceAtMost(90.0)))
                val withinCone = angleDiff <= config.radarHeadingToleranceDegrees
                val withinCorridor = lateralOffset <= config.radarMaxLateralOffsetMeters || dist <= 30.0
                val matchesCameraDir = camera.directionDegrees == null ||
                    GeoMath.angularDifferenceDegrees(heading, camera.directionDegrees.toDouble()) <=
                    config.radarCameraDirectionToleranceDegrees
                isAhead = withinCone && withinCorridor && matchesCameraDir
            } else {
                lateralOffset = 0.0
                isAhead = true
            }

            if (!isAhead) continue

            if (best == null || dist < best.distanceMeters) {
                best = RadarMatch(
                    camera = camera,
                    distanceMeters = dist,
                    bearingToCameraDegrees = bearingToCamera,
                    lateralOffsetMeters = lateralOffset,
                    isAhead = true
                )
            }
        }
        return best
    }

    companion object {
        fun computeOverspeedPercent(speedKmh: Float, limitKmh: Int?): Double {
            if (limitKmh == null || limitKmh <= 0) return 0.0
            return ((speedKmh.toDouble() - limitKmh.toDouble()) / limitKmh.toDouble()) * 100.0
        }
    }
}

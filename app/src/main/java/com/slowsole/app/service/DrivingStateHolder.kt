package com.slowsole.app.service

import com.slowsole.app.domain.model.ActiveSpeedLimitMatch
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarMatch
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.domain.service.GpsPowerMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LiveDrivingState(
    val isServiceRunning: Boolean = false,
    val connectedCarName: String? = null,
    val currentLocation: GeoPoint? = null,
    val currentSpeedKmh: Float = 0f,
    val currentSpeedLimitKmh: Int? = null,
    val currentRoadName: String? = null,
    val signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE,
    val activeSpeedZone: ActiveSpeedLimitMatch? = null,
    val overspeedPercent: Double = 0.0,
    val warningLevel: WarningLevel = WarningLevel.NONE,
    val warningReason: String = "Wartet auf Fahrtbeginn",
    val nearestRadar: RadarMatch? = null,
    val gpsPowerMode: GpsPowerMode = GpsPowerMode.DRIVING,
    val activeRadarCountNearby: Int = 0,
    val lastSystemNotice: String? = null
)

class DrivingStateHolder {
    private val _state = MutableStateFlow(LiveDrivingState())
    val state: StateFlow<LiveDrivingState> = _state.asStateFlow()

    fun update(transform: (LiveDrivingState) -> LiveDrivingState) {
        _state.value = transform(_state.value)
    }

    fun resetToIdle(notice: String? = null) {
        _state.value = LiveDrivingState(lastSystemNotice = notice)
    }
}

package com.slowsole.app

import android.app.Application
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.slowsole.app.audio.AlertAudioPlayer
import com.slowsole.app.audio.AlertVibrator
import com.slowsole.app.data.db.SlowSoleDatabase
import com.slowsole.app.data.osm.OsmNoteSubmissionClient
import com.slowsole.app.data.osm.OverpassApiClient
import com.slowsole.app.data.repository.RadarRepository
import com.slowsole.app.data.settings.SettingsRepository
import com.slowsole.app.data.sync.LocalOnlyMobileRadarSyncGateway
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.overlay.WarningOverlayManager
import com.slowsole.app.service.DrivingStateHolder
import com.slowsole.app.simulation.TestTrackSimulator
import com.slowsole.app.tools.CalendarCommandBridge
import java.io.File
import kotlin.concurrent.thread

class SlowSoleApplication : Application() {

    lateinit var database: SlowSoleDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var radarRepository: RadarRepository
        private set
    lateinit var alertAudioPlayer: AlertAudioPlayer
        private set
    lateinit var alertVibrator: AlertVibrator
        private set
    lateinit var overlayManager: WarningOverlayManager
        private set
    lateinit var drivingStateHolder: DrivingStateHolder
        private set
    lateinit var liveBreadcrumbBuffer: GpsBreadcrumbBuffer
        private set
    lateinit var testTrackSimulator: TestTrackSimulator
        private set
    lateinit var calendarCommandBridge: CalendarCommandBridge
        private set

    private val _quitRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emitted when the user taps "X Beenden" in the notification: all SlowSole screens close. */
    val quitRequests: SharedFlow<Unit> = _quitRequests.asSharedFlow()

    fun requestQuit() {
        _quitRequests.tryEmit(Unit)
    }

    override fun onCreate() {
        super.onCreate()
        database = SlowSoleDatabase.build(this)
        settingsRepository = SettingsRepository(this)
        radarRepository = RadarRepository(
            radarDao = database.radarCameraDao(),
            roadDao = database.roadSegmentDao(),
            tileDao = database.tileCacheDao(),
            overpassClient = OverpassApiClient(),
            osmNoteClient = OsmNoteSubmissionClient(),
            mobileSyncGateway = LocalOnlyMobileRadarSyncGateway(),
            speedZoneDao = database.speedLimitZoneDao()
        )
        alertAudioPlayer = AlertAudioPlayer(this)
        alertVibrator = AlertVibrator(this)
        overlayManager = WarningOverlayManager(this)
        // Free leftover ~46 MB offline Vosk model from older installs
        thread(isDaemon = true, name = "slowsole-cleanup-vosk") {
            runCatching { File(filesDir, "vosk-model-de").takeIf { it.exists() }?.deleteRecursively() }
        }
        drivingStateHolder = DrivingStateHolder()
        liveBreadcrumbBuffer = GpsBreadcrumbBuffer()
        calendarCommandBridge = CalendarCommandBridge(this)
        testTrackSimulator = TestTrackSimulator(
            radarRepository = radarRepository,
            overlayManager = overlayManager,
            audioPlayer = alertAudioPlayer,
            vibrator = alertVibrator,
            calendarCommandBridge = calendarCommandBridge
        )
    }
}

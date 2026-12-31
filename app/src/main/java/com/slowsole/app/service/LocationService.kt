package com.slowsole.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.slowsole.app.MainActivity
import com.slowsole.app.R
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.domain.service.GpsPowerMode
import com.slowsole.app.domain.service.GpsPowerPolicy
import com.slowsole.app.domain.warning.SpeedWarningEngine
import com.slowsole.app.ui.theme.SignPalette
import com.slowsole.app.ui.theme.hslToArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Foreground driving monitor service:
 * - Runs ONLY while connected to a paired car Bluetooth device (or started manually).
 * - Uses FusedLocationProviderClient with dynamic [GpsPowerPolicy] throttling to save S24 battery.
 * - Evaluates 2-stage warnings (Stage 1: >10% general; Stage 2: <=500m radar ahead & >5%).
 * - Drives Overlay (only visible during active warnings), Audio (12 sounds + speaker/BT routing), Vibration,
 *   15x15 km OSM tile cache, and two-stage "Hey Radar" offline voice standby.
 * - Cleans up 100% of resources on disconnect / stopSelf.
 */
class LocationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: SlowSoleApplication
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var notificationManager: NotificationManager

    private val warningEngine = SpeedWarningEngine()
    private val powerPolicy = GpsPowerPolicy()

    @Volatile
    private var currentSettings: UserSettings = UserSettings()

    @Volatile
    private var connectedCarName: String = "Auto"

    @Volatile
    private var isDrivingActive: Boolean = false

    private var locationUpdatesActive = false
    private var lastNotificationUpdateMs = 0L
    private var lastNotifiedLimit: Int? = null
    private var lastNotifiedLevel: WarningLevel = WarningLevel.NONE
    private var lastNotifiedHadRadar: Boolean = false
    private var lastNotifiedSignExt: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val nowMs = System.currentTimeMillis()
            val speedKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).coerceAtLeast(0f) else 0f
            val bearing = if (loc.hasBearing() && speedKmh >= 4f) loc.bearing else null

            val geoPoint = GeoPoint(
                latitude = loc.latitude,
                longitude = loc.longitude,
                bearingDegrees = bearing,
                speedKmh = speedKmh,
                timestampMs = nowMs
            )
            app.liveBreadcrumbBuffer.record(geoPoint)

            // Dynamic battery-saving GPS throttling when stationary (< 3 km/h for >= 15 s)
            val newPowerMode = powerPolicy.onLocationUpdate(geoPoint)
            if (newPowerMode != null) {
                requestLocationUpdatesForMode(newPowerMode)
            }

            serviceScope.launch(Dispatchers.Default) {
                processLocationFix(geoPoint)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as SlowSoleApplication
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        serviceScope.launch {
            app.settingsRepository.settingsFlow.collect { settings ->
                currentSettings = settings
                app.overlayManager.updateSignPalette(
                    settings.themePalettes?.sign ?: com.slowsole.app.ui.theme.SignPalette.Default
                )
                app.overlayManager.updateSettings(
                    enabled = settings.enableOverlay,
                    alwaysOnDimmed = settings.alwaysOnDimmedSignOverlay
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_QUIT_APP -> {
                // "X" in the notification: shut down SlowSole completely (drive, demo, screens).
                app.testTrackSimulator.pause()
                app.requestQuit()
                stopDrivingAndSelf("SlowSole beendet")
                return START_NOT_STICKY
            }

            ACTION_STOP_DRIVING -> {
                stopDrivingAndSelf("Fahrt beendet (${connectedCarName} getrennt)")
                return START_NOT_STICKY
            }

            ACTION_START_DRIVING, null -> {
                connectedCarName = intent?.getStringExtra(EXTRA_CAR_NAME)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Manuelle Fahrt"
                startDriving()
            }
        }
        return START_NOT_STICKY
    }

    private fun startDriving() {
        serviceScope.launch {
            currentSettings = app.settingsRepository.settingsFlow.first()

            val notification = buildNotification(
                speedKmh = app.drivingStateHolder.state.value.currentSpeedKmh,
                speedLimitKmh = app.drivingStateHolder.state.value.currentSpeedLimitKmh,
                warningLevel = app.drivingStateHolder.state.value.warningLevel,
                radarDistanceMeters = app.drivingStateHolder.state.value.nearestRadar?.distanceMeters?.roundToInt()
            )

            startForegroundLocationOnly(notification)

            if (!hasLocationPermission()) {
                app.drivingStateHolder.resetToIdle("Standort-Berechtigung fehlt – bitte in den Optionen erlauben")
                stopDrivingAndSelf("Standort-Berechtigung fehlt")
                return@launch
            }

            // Start lock-screen always-on session immediately (before waiting for the first GPS fix)
            app.overlayManager.startSession(alwaysOnDimmed = currentSettings.alwaysOnDimmedSignOverlay)

            if (isDrivingActive && locationUpdatesActive) {
                app.drivingStateHolder.update { it.copy(connectedCarName = connectedCarName) }
                return@launch
            }

            isDrivingActive = true
            warningEngine.reset()
            powerPolicy.reset()
            app.liveBreadcrumbBuffer.clear()

            app.drivingStateHolder.update {
                it.copy(
                    isServiceRunning = true,
                    connectedCarName = connectedCarName,
                    gpsPowerMode = GpsPowerMode.DRIVING,
                    warningReason = "Aktiv verbunden mit $connectedCarName",
                    lastSystemNotice = null
                )
            }

            requestLocationUpdatesForMode(GpsPowerMode.DRIVING)
            app.calendarCommandBridge.start("live")

            // Purge expired 24h mobile cameras & only retry OSM queue when uploads are explicitly enabled
            val settingsAtStart = currentSettings
            launch(Dispatchers.IO) {
                app.radarRepository.purgeExpiredMobileCameras()
                if (settingsAtStart.allowOsmSubmissions) {
                    app.radarRepository.retryPendingOsmSubmissions(
                        contributorSignature = settingsAtStart.osmContributorSignature,
                        allowOsmSubmission = true
                    )
                } else {
                    app.radarRepository.discardPendingOsmSubmissions()
                }
            }
        }
    }

    private fun startForegroundLocationOnly(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdatesForMode(mode: GpsPowerMode) {
        if (!hasLocationPermission()) return
        if (locationUpdatesActive) {
            fusedClient.removeLocationUpdates(locationCallback)
        }
        val priority = if (mode.highAccuracy) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        val request = LocationRequest.Builder(priority, mode.intervalMs)
            .setMinUpdateIntervalMillis(mode.minUpdateIntervalMs)
            .setMinUpdateDistanceMeters(mode.minDistanceMeters)
            .setWaitForAccurateLocation(false)
            .build()

        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        locationUpdatesActive = true
    }

    private suspend fun processLocationFix(point: GeoPoint) {
        val settings = currentSettings

        // Auto-load 15x15 km OSM tile asynchronously so live speed & radar alerts never stall on network I/O
        if (settings.autoFetchOsmEnabled) {
            serviceScope.launch(Dispatchers.IO) {
                app.radarRepository.ensureTilesCached(
                    lat = point.latitude,
                    lon = point.longitude,
                    headingDegrees = point.bearingDegrees,
                    maxAgeHours = settings.osmCacheMaxAgeHours,
                    prefetchNeighbors = true
                )
            }
        }

        val roadSegment = app.radarRepository.resolveRoadSpeedLimit(
            lat = point.latitude,
            lon = point.longitude,
            headingDegrees = point.bearingDegrees
        )
        val activeSpeedZone = app.radarRepository.resolveActiveSpeedLimitZone(
            lat = point.latitude,
            lon = point.longitude,
            headingDegrees = point.bearingDegrees
        )
        val nearbyRadars = app.radarRepository.getActiveRadarsNear(point.latitude, point.longitude)

        val evaluation = warningEngine.evaluate(
            location = point,
            roadSpeedLimitKmh = roadSegment?.speedLimitKmh,
            radars = nearbyRadars,
            config = settings.toWarningConfig(),
            nowMs = point.timestampMs,
            activeSpeedZone = activeSpeedZone
        )

        // Floating square overlay over other apps (suppressed while SlowSole is open)
        app.overlayManager.update(
            evaluation = evaluation,
            enabled = settings.enableOverlay,
            alwaysOnDimmed = settings.alwaysOnDimmedSignOverlay
        )

        // Audio & Vibration on trigger
        if (evaluation.shouldTriggerAlert) {
            if (settings.enableVibration) {
                app.alertVibrator.vibrateFor(evaluation.level)
            }
            if (settings.enableSound) {
                val soundId = if (evaluation.level == WarningLevel.RADAR_ALERT) {
                    settings.stage2SoundId
                } else {
                    settings.stage1SoundId
                }
                app.alertAudioPlayer.playAlertSound(
                    soundId = soundId,
                    outputMode = settings.audioOutputMode,
                    speedLimitKmh = evaluation.speedLimitKmh,
                    radarDistanceMeters = evaluation.nearestRadar?.distanceMeters?.roundToInt()
                )
            }
        }

        val currentMode = powerPolicy.mode()
        app.drivingStateHolder.update {
            it.copy(
                isServiceRunning = true,
                connectedCarName = connectedCarName,
                currentLocation = point,
                currentSpeedKmh = point.speedKmh,
                currentSpeedLimitKmh = evaluation.speedLimitKmh,
                currentRoadName = roadSegment?.roadName,
                signExtension = evaluation.signExtension,
                activeSpeedZone = evaluation.activeSpeedZone,
                overspeedPercent = evaluation.overspeedPercent,
                warningLevel = evaluation.level,
                warningReason = evaluation.reason,
                nearestRadar = evaluation.nearestRadar,
                gpsPowerMode = currentMode,
                activeRadarCountNearby = nearbyRadars.size
            )
        }

        val now = System.currentTimeMillis()
        val radarDistM = evaluation.nearestRadar?.distanceMeters?.roundToInt()
        val hasRadar = radarDistM != null
        val significantChange = evaluation.shouldTriggerAlert ||
            evaluation.speedLimitKmh != lastNotifiedLimit ||
            evaluation.level != lastNotifiedLevel ||
            hasRadar != lastNotifiedHadRadar ||
            evaluation.signExtension != lastNotifiedSignExt
        val minIntervalMs = if (hasRadar) 1_500L else 2_000L
        if (now - lastNotificationUpdateMs >= minIntervalMs || significantChange) {
            lastNotificationUpdateMs = now
            lastNotifiedLimit = evaluation.speedLimitKmh
            lastNotifiedLevel = evaluation.level
            lastNotifiedHadRadar = hasRadar
            lastNotifiedSignExt = evaluation.signExtension
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification(
                    speedKmh = point.speedKmh,
                    speedLimitKmh = evaluation.speedLimitKmh,
                    warningLevel = evaluation.level,
                    radarDistanceMeters = radarDistM,
                    signExtension = evaluation.signExtension
                )
            )
        }
    }

    private fun stopDrivingAndSelf(notice: String) {
        cleanupResources()
        app.drivingStateHolder.resetToIdle(notice)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupResources() {
        isDrivingActive = false
        lastNotificationUpdateMs = 0L
        lastNotifiedLimit = null
        lastNotifiedLevel = WarningLevel.NONE
        lastNotifiedHadRadar = false
        lastNotifiedSignExt = SpeedLimitSignExtension.NONE
        app.calendarCommandBridge.stop("live")
        if (locationUpdatesActive) {
            runCatching { fusedClient.removeLocationUpdates(locationCallback) }
            locationUpdatesActive = false
        }
        app.overlayManager.hide()
        app.alertVibrator.cancel()
        warningEngine.reset()
        powerPolicy.reset()
        app.liveBreadcrumbBuffer.clear()
    }

    override fun onDestroy() {
        cleanupResources()
        app.drivingStateHolder.resetToIdle()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_driving_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_driving_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        speedKmh: Float,
        speedLimitKmh: Int?,
        warningLevel: WarningLevel,
        radarDistanceMeters: Int?,
        signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val quitIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, LocationService::class.java).apply { action = ACTION_QUIT_APP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val content = buildDrivingNotificationContent(
            speedKmh = speedKmh,
            speedLimitKmh = speedLimitKmh,
            warningLevel = warningLevel,
            radarDistanceMeters = radarDistanceMeters
        )
        val signBitmap = renderSignBitmap(content.signLabel, content.isWarning, signExtension)
        val collapsedViews = populateNotificationViews(R.layout.notification_driving, content, signBitmap)
        val expandedViews = populateNotificationViews(R.layout.notification_driving_expanded, content, signBitmap)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_radar)
            .setContentTitle(content.speedText)
            .setContentText(content.radarText?.replace("\n", " ") ?: "")
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsedViews)
            .setCustomBigContentView(expandedViews)
            .setShowWhen(false)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "✕  Beenden", quitIntent)
            .build()
    }

    private fun populateNotificationViews(
        layoutResId: Int,
        content: DrivingNotificationContent,
        signBitmap: Bitmap
    ): RemoteViews {
        return RemoteViews(packageName, layoutResId).apply {
            setTextViewText(R.id.notif_speed, content.speedText)
            setImageViewBitmap(R.id.notif_sign, signBitmap)
            if (content.radarText != null) {
                setViewVisibility(R.id.notif_radar, View.VISIBLE)
                setTextViewText(R.id.notif_radar, content.radarText)
                if (content.isRadarAlert) {
                    setTextColor(R.id.notif_radar, Color.parseColor("#FFEF4444"))
                }
            } else {
                setTextViewText(R.id.notif_radar, "")
                setViewVisibility(R.id.notif_radar, View.INVISIBLE)
            }
        }
    }

    /** Round speed-limit sign as notification picture (with optional amber/blue extension badge). */
    private fun renderSignBitmap(
        label: String,
        warning: Boolean,
        signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE
    ): Bitmap {
        val size = (64 * resources.displayMetrics.density).roundToInt().coerceAtLeast(96)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val palette = currentSettings.themePalettes?.sign ?: SignPalette.Default
        val bg = if (warning) Color.WHITE else hslToArgb(palette.background.hue, palette.background.saturation, palette.background.luminance)
        val border = if (warning) Color.parseColor("#FFDC2626") else hslToArgb(palette.border.hue, palette.border.saturation, palette.border.luminance)
        val textColor = if (warning) Color.BLACK else hslToArgb(palette.text.hue, palette.text.saturation, palette.text.luminance)
        val stroke = size * 0.11f
        val radius = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = border
        canvas.drawCircle(radius, radius, radius, paint)
        paint.color = bg
        canvas.drawCircle(radius, radius, radius - stroke, paint)
        paint.color = textColor
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * if (label.length >= 3) 0.34f else 0.42f
        val centerY = if (signExtension != SpeedLimitSignExtension.NONE) radius * 0.90f else radius
        val baseline = centerY - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(label, radius, baseline, paint)

        if (signExtension != SpeedLimitSignExtension.NONE) {
            val pillW = size * 0.86f
            val pillH = size * 0.25f
            val left = (size - pillW) / 2f
            val top = size - pillH - size * 0.02f
            val rect = android.graphics.RectF(left, top, left + pillW, top + pillH)
            paint.color = if (signExtension == SpeedLimitSignExtension.CONSTRUCTION) {
                Color.parseColor("#FFFACC15")
            } else {
                Color.parseColor("#FF2563EB")
            }
            canvas.drawRoundRect(rect, pillH * 0.4f, pillH * 0.4f, paint)
            paint.color = if (signExtension == SpeedLimitSignExtension.CONSTRUCTION) Color.BLACK else Color.WHITE
            paint.textSize = pillH * 0.62f
            val badgeText = if (signExtension == SpeedLimitSignExtension.CONSTRUCTION) "BAUST." else "KORR."
            val bBase = rect.centerY() - (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(badgeText, rect.centerX(), bBase, paint)
        }
        return bitmap
    }

    companion object {
        const val ACTION_START_DRIVING = "com.slowsole.app.action.START_DRIVING"
        const val ACTION_STOP_DRIVING = "com.slowsole.app.action.STOP_DRIVING"
        const val ACTION_QUIT_APP = "com.slowsole.app.action.QUIT_APP"
        const val EXTRA_CAR_NAME = "extra_car_name"
        private const val CHANNEL_ID = "slowsole_driving_service"
        private const val NOTIFICATION_ID = 401
    }
}

internal data class DrivingNotificationContent(
    val speedText: String,
    val signLabel: String,
    val radarText: String?,
    val isWarning: Boolean,
    val isRadarAlert: Boolean
)

internal fun buildDrivingNotificationContent(
    speedKmh: Float,
    speedLimitKmh: Int?,
    warningLevel: WarningLevel,
    radarDistanceMeters: Int?
): DrivingNotificationContent {
    return DrivingNotificationContent(
        speedText = "${speedKmh.roundToInt()} km/h",
        signLabel = speedLimitKmh?.toString() ?: "--",
        radarText = radarDistanceMeters?.let { "Blitzer\nin ${it.coerceAtLeast(0)}\u00A0m" },
        isWarning = warningLevel != WarningLevel.NONE,
        isRadarAlert = warningLevel == WarningLevel.RADAR_ALERT
    )
}

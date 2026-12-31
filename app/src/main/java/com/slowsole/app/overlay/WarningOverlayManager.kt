package com.slowsole.app.overlay

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.WarningEvaluation
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.ui.theme.SignPalette
import com.slowsole.app.ui.theme.hslToArgb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** Display mode computed purely from state so it can be unit-tested on the JVM. */
enum class OverlayDisplayMode {
    HIDDEN,
    ACTIVE_WARNING
}

/**
 * Over other (unlocked) apps the overlay is ONLY shown during an active warning.
 * The dimmed always-on sign lives on the lock screen instead (see [LockScreenSpeedActivity]).
 */
internal fun resolveOverlayDisplayMode(
    enabled: Boolean,
    canDrawOverlays: Boolean,
    isAppVisible: Boolean,
    level: WarningLevel,
    isTemporarilyDismissed: Boolean,
    shouldTriggerAlert: Boolean,
    lockScreenViewHandlesWarning: Boolean = false
): OverlayDisplayMode {
    // Locked phone with Always-On enabled: the dark lock-screen view shows the warning instead.
    if (!enabled || !canDrawOverlays || isAppVisible || lockScreenViewHandlesWarning) {
        return OverlayDisplayMode.HIDDEN
    }
    val hasActiveWarning = level != WarningLevel.NONE
    return if (hasActiveWarning && (!isTemporarilyDismissed || shouldTriggerAlert)) {
        OverlayDisplayMode.ACTIVE_WARNING
    } else {
        OverlayDisplayMode.HIDDEN
    }
}

/**
 * Decides whether the lock-screen always-on view should be (re)launched.
 * - Screen just turned off (user locked the phone) -> show dimmed sign, unless the user switched it off.
 * - Already locked on drive start or after a swallowed screen-off transition -> show dimmed sign via
 *   [attemptOnLockedUpdate], unless the user explicitly dismissed it.
 * - New warning while the phone is locked -> always wake up and show it in full color.
 */
internal fun shouldLaunchLockScreenView(
    alwaysOnEnabled: Boolean,
    sessionActive: Boolean,
    lockViewShowing: Boolean,
    userDismissed: Boolean,
    deviceLocked: Boolean,
    screenJustTurnedOff: Boolean,
    newWarningTriggered: Boolean,
    attemptOnLockedUpdate: Boolean = false
): Boolean {
    if (!alwaysOnEnabled || !sessionActive || lockViewShowing) return false
    if (newWarningTriggered) return deviceLocked
    if (userDismissed) return false
    if (screenJustTurnedOff) return true
    return attemptOnLockedUpdate && deviceLocked
}

/** Snapshot rendered by the lock-screen always-on view. */
data class LockScreenSpeedState(
    val active: Boolean = false,
    val speedKmh: Int = 0,
    val speedLimitKmh: Int? = null,
    val signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE,
    val activeSpeedZoneRemainingMeters: Int? = null,
    val popupHeadline: String? = null,
    val popupDetail: String? = null,
    val popupIsError: Boolean = false,
    val level: WarningLevel = WarningLevel.NONE,
    val overspeedPercent: Int = 0,
    val radarDistanceMeters: Int? = null,
    val signBackground: Int = Color.BLACK,
    val signBorder: Int = Color.RED,
    val signText: Int = Color.WHITE
)

/**
 * Square floating speed-limit & warning overlay shown over OTHER apps (e.g. Google Maps / Spotify).
 * - Never shown while SlowSole itself is open/visible on screen (the Cockpit displays the alert instead).
 * - Over unlocked apps it appears ONLY during an active warning.
 * - Optional Always-On (lock screen): while the phone is locked during a drive, a black, dimmed
 *   lock-screen view shows sign + speed; warnings light it up in full color (see [LockScreenSpeedActivity]).
 * - During an active warning (Stage 1 overspeed or Stage 2 radar alert): lights up at full brightness
 *   with a classic red-bordered white speed sign (black digits) and animated radiating glow rings.
 */
class WarningOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: FrameLayout? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var glowView: SignRadiatingGlowView? = null
    private var cardView: LinearLayout? = null
    private var statusPillView: TextView? = null
    private var signBadgeContainer: FrameLayout? = null
    private var signTextView: TextView? = null
    private var signExtensionBadgeView: TextView? = null
    private var speedTextView: TextView? = null

    private var hardfactsPopupView: View? = null
    private var hideHardfactsRunnable: Runnable? = null

    private var glowAnimator: ValueAnimator? = null
    private var currentRenderedMode: OverlayDisplayMode = OverlayDisplayMode.HIDDEN
    private var currentRenderedLevel: WarningLevel = WarningLevel.NONE
    private var dismissedUntilMs: Long = 0L

    @Volatile
    private var isAppVisible: Boolean = false
    private var lastEvaluation: WarningEvaluation? = null
    private var lastEnabled: Boolean = false
    private var lastAlwaysOnDimmed: Boolean = false

    private var signBgInt: Int = hslToArgb(
        SignPalette.Default.background.hue,
        SignPalette.Default.background.saturation,
        SignPalette.Default.background.luminance
    )
    private var signBorderInt: Int = hslToArgb(
        SignPalette.Default.border.hue,
        SignPalette.Default.border.saturation,
        SignPalette.Default.border.luminance
    )
    private var signTextInt: Int = hslToArgb(
        SignPalette.Default.text.hue,
        SignPalette.Default.text.saturation,
        SignPalette.Default.text.luminance
    )

    fun updateSignPalette(palette: SignPalette) {
        mainHandler.post {
            signBgInt = hslToArgb(
                palette.background.hue,
                palette.background.saturation,
                palette.background.luminance
            )
            signBorderInt = hslToArgb(
                palette.border.hue,
                palette.border.saturation,
                palette.border.luminance
            )
            signTextInt = hslToArgb(
                palette.text.hue,
                palette.text.saturation,
                palette.text.luminance
            )
            renderFromLastState()
        }
    }

    /**
     * Tracks whether SlowSole's MainActivity is currently open and visible.
     * While visible, the floating overlay is suppressed so the Cockpit itself can display the warning.
     */
    fun setAppVisible(visible: Boolean) {
        mainHandler.post {
            if (isAppVisible == visible) return@post
            isAppVisible = visible
            if (visible) {
                // User is actively using SlowSole unlocked -> reset dismiss flag so the next lock shows the dark screen.
                lockViewDismissedByUser = false
                lockedLaunchRetryCount = 0
                hideInternal()
            } else {
                renderFromLastState()
            }
        }
    }

    /**
     * Marks a driving/demo session active IMMEDIATELY (before the first GPS fix arrives),
     * registers the lock/unlock receiver, and launches the dimmed lock-screen view right away
     * if the phone is already locked.
     */
    fun startSession(alwaysOnDimmed: Boolean) {
        mainHandler.post {
            lastAlwaysOnDimmed = alwaysOnDimmed
            if (!alwaysOnDimmed) {
                stopLockScreenSession()
                return@post
            }
            ensureScreenReceiver()
            if (!_lockScreenState.value.active) {
                _lockScreenState.value = _lockScreenState.value.copy(
                    active = true,
                    signBackground = signBgInt,
                    signBorder = signBorderInt,
                    signText = signTextInt
                )
            }
            lockedLaunchRetryCount = 0
            maybeLaunchLockView(attemptOnLockedUpdate = true)
        }
    }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    /**
     * @param alwaysOnDimmed enables the lock-screen always-on view (dimmed sign + speed while the
     *   phone is locked during a drive). It does NOT affect the overlay over unlocked apps.
     */
    fun update(
        evaluation: WarningEvaluation,
        enabled: Boolean,
        alwaysOnDimmed: Boolean = false
    ) {
        mainHandler.post {
            lastEvaluation = evaluation
            lastEnabled = enabled
            lastAlwaysOnDimmed = alwaysOnDimmed
            if (evaluation.shouldTriggerAlert) {
                dismissedUntilMs = 0L
            }
            renderState(evaluation, enabled)
            updateLockScreen(evaluation, alwaysOnDimmed)
        }
    }

    fun updateSettings(enabled: Boolean, alwaysOnDimmed: Boolean) {
        mainHandler.post {
            lastEnabled = enabled
            lastAlwaysOnDimmed = alwaysOnDimmed
            renderFromLastState()
            if (!alwaysOnDimmed) stopLockScreenSession()
        }
    }

    fun hide() {
        mainHandler.post {
            lastEvaluation = null
            hideInternal()
            hideHardfactsPopupInternal()
            stopLockScreenSession()
        }
    }

    /**
     * Shows a brief, silent Hardfacts confirmation pill (auto-dismissed after ~3 s) over any app
     * and on the lock screen — zero TTS audio.
     */
    fun showHardfactsPopup(
        headline: String,
        detail: String,
        isError: Boolean = false,
        durationMs: Long = HARDFACTS_POPUP_DURATION_MS
    ) {
        mainHandler.post {
            hideHardfactsRunnable?.let { mainHandler.removeCallbacks(it) }
            val currentLock = _lockScreenState.value
            if (currentLock.active) {
                _lockScreenState.value = currentLock.copy(
                    popupHeadline = headline,
                    popupDetail = detail,
                    popupIsError = isError
                )
            }

            if (canDrawOverlays() && !(lastAlwaysOnDimmed && lockViewShowing)) {
                showHardfactsOverlayWindow(headline, detail, isError)
            } else if (!lockViewShowing) {
                val toastText = if (detail.isNotBlank()) "$headline · $detail" else headline
                Toast.makeText(context.applicationContext, toastText, Toast.LENGTH_SHORT).show()
            }

            val hideTask = Runnable {
                hideHardfactsPopupInternal()
                val cur = _lockScreenState.value
                if (cur.popupHeadline != null || cur.popupDetail != null) {
                    _lockScreenState.value = cur.copy(
                        popupHeadline = null,
                        popupDetail = null,
                        popupIsError = false
                    )
                }
            }
            hideHardfactsRunnable = hideTask
            mainHandler.postDelayed(hideTask, durationMs)
        }
    }

    private fun showHardfactsOverlayWindow(headline: String, detail: String, isError: Boolean) {
        hideHardfactsPopupInternal()
        val accent = if (isError) Color.parseColor("#FFEF4444") else Color.parseColor("#FF22C55E")
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F20B1220"))
                setStroke(dp(2), accent)
            }
            elevation = dp(12).toFloat()
        }
        val titleTv = TextView(context).apply {
            text = headline
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(titleTv)
        if (detail.isNotBlank()) {
            val detailTv = TextView(context).apply {
                text = detail
                setTextColor(if (isError) Color.parseColor("#FFFCA5A5") else Color.parseColor("#FFCBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }
            card.addView(detailTv)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(96)
        }
        runCatching {
            windowManager.addView(card, params)
            hardfactsPopupView = card
        }
    }

    private fun hideHardfactsPopupInternal() {
        hideHardfactsRunnable?.let { mainHandler.removeCallbacks(it) }
        hideHardfactsRunnable = null
        hardfactsPopupView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        hardfactsPopupView = null
    }

    // ---------------------------------------------------------------------------------------------
    // Lock-screen Always-On view
    // ---------------------------------------------------------------------------------------------

    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    private val _lockScreenState = MutableStateFlow(LockScreenSpeedState())
    val lockScreenState: StateFlow<LockScreenSpeedState> = _lockScreenState.asStateFlow()

    @Volatile
    private var lockViewShowing: Boolean = false
    private var lockViewDismissedByUser: Boolean = false
    private var screenReceiverRegistered = false
    private var lockedLaunchRetryCount = 0
    private var lastLockLaunchAttemptMs = 0L
    private var pendingScreenOffLaunch: Runnable? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                // Wait briefly for One UI's screen-off animation to finish while holding a short partial wake lock
                // so the CPU does not sleep before launching the dimmed lock-screen view.
                Intent.ACTION_SCREEN_OFF -> {
                    val cpuLock = runCatching {
                        powerManager.newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK,
                            "slowsole:screen_off_handoff"
                        ).apply { acquire(SCREEN_OFF_WAKELOCK_MS) }
                    }.getOrNull()
                    pendingScreenOffLaunch?.let { mainHandler.removeCallbacks(it) }
                    val launchTask = Runnable {
                        try {
                            lockedLaunchRetryCount = 0
                            maybeLaunchLockView(screenJustTurnedOff = true)
                        } finally {
                            runCatching { if (cpuLock?.isHeld == true) cpuLock.release() }
                        }
                    }
                    pendingScreenOffLaunch = launchTask
                    mainHandler.postDelayed(launchTask, SCREEN_OFF_LAUNCH_DELAY_MS)
                }
                // Screen turned on while unlocked (e.g. Samsung Smart Lock / Extend Unlock in the car).
                Intent.ACTION_SCREEN_ON -> mainHandler.post {
                    if (!keyguardManager.isKeyguardLocked) {
                        lockViewDismissedByUser = false
                        lockedLaunchRetryCount = 0
                    }
                }
                // Phone unlocked: hand over to the normal overlay; next lock shows the dimmed view again.
                Intent.ACTION_USER_PRESENT -> mainHandler.post {
                    pendingScreenOffLaunch?.let { mainHandler.removeCallbacks(it) }
                    pendingScreenOffLaunch = null
                    lockViewDismissedByUser = false
                    lockedLaunchRetryCount = 0
                    LockScreenSpeedActivity.finishIfShowing()
                    renderFromLastState()
                }
            }
        }
    }

    /** Called by [LockScreenSpeedActivity] on start/stop. */
    internal fun onLockViewVisibilityChanged(showing: Boolean, userTurnedOff: Boolean) {
        mainHandler.post {
            lockViewShowing = showing
            if (showing) {
                lockedLaunchRetryCount = 0
            }
            if (userTurnedOff) lockViewDismissedByUser = true
        }
    }

    private fun updateLockScreen(evaluation: WarningEvaluation, alwaysOnEnabled: Boolean) {
        if (!alwaysOnEnabled) {
            stopLockScreenSession()
            return
        }
        ensureScreenReceiver()
        val prevLock = _lockScreenState.value
        _lockScreenState.value = LockScreenSpeedState(
            active = true,
            speedKmh = evaluation.currentSpeedKmh.roundToInt(),
            speedLimitKmh = evaluation.speedLimitKmh,
            signExtension = evaluation.signExtension,
            activeSpeedZoneRemainingMeters = evaluation.activeSpeedZone?.remainingMeters?.roundToInt(),
            popupHeadline = prevLock.popupHeadline,
            popupDetail = prevLock.popupDetail,
            popupIsError = prevLock.popupIsError,
            level = evaluation.level,
            overspeedPercent = evaluation.overspeedPercent.roundToInt(),
            radarDistanceMeters = evaluation.nearestRadar?.distanceMeters?.roundToInt(),
            signBackground = signBgInt,
            signBorder = signBorderInt,
            signText = signTextInt
        )
        if (evaluation.shouldTriggerAlert) {
            maybeLaunchLockView(newWarningTriggered = true)
        } else {
            val now = System.currentTimeMillis()
            if (lockedLaunchRetryCount < MAX_LOCKED_LAUNCH_RETRIES &&
                now - lastLockLaunchAttemptMs >= LOCKED_RETRY_COOLDOWN_MS
            ) {
                maybeLaunchLockView(attemptOnLockedUpdate = true)
            }
        }
    }

    private fun maybeLaunchLockView(
        screenJustTurnedOff: Boolean = false,
        newWarningTriggered: Boolean = false,
        attemptOnLockedUpdate: Boolean = false
    ) {
        val deviceLocked = keyguardManager.isKeyguardLocked || !powerManager.isInteractive
        val launch = shouldLaunchLockScreenView(
            alwaysOnEnabled = lastAlwaysOnDimmed,
            sessionActive = _lockScreenState.value.active,
            lockViewShowing = lockViewShowing,
            userDismissed = lockViewDismissedByUser,
            deviceLocked = deviceLocked,
            screenJustTurnedOff = screenJustTurnedOff,
            newWarningTriggered = newWarningTriggered,
            attemptOnLockedUpdate = attemptOnLockedUpdate
        )
        if (!launch) return
        lastLockLaunchAttemptMs = System.currentTimeMillis()
        if (attemptOnLockedUpdate) {
            lockedLaunchRetryCount++
        }
        // Brief wake pulse so the display reliably turns on even right after Samsung's screen-off transition.
        if (!powerManager.isInteractive) {
            @Suppress("DEPRECATION")
            runCatching {
                powerManager.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "slowsole:lockscreen_wake"
                ).acquire(WAKE_DISPLAY_TIMEOUT_MS)
            }
        }
        val intent = Intent(context, LockScreenSpeedActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
        )
        // 1) Official lock-screen path: silent full-screen-intent notification (wakes the screen).
        LockScreenSpeedActivity.postFullScreenLaunch(context, intent)
        // 2) Direct start as fallback (allowed in background via the overlay permission).
        runCatching { context.startActivity(intent) }
    }

    private fun ensureScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(context, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
    }

    private fun stopLockScreenSession() {
        pendingScreenOffLaunch?.let { mainHandler.removeCallbacks(it) }
        pendingScreenOffLaunch = null
        if (screenReceiverRegistered) {
            runCatching { context.unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        lockViewDismissedByUser = false
        lockedLaunchRetryCount = 0
        _lockScreenState.value = LockScreenSpeedState(active = false)
        LockScreenSpeedActivity.finishIfShowing()
    }

    private fun renderFromLastState() {
        val eval = lastEvaluation ?: return
        renderState(eval, lastEnabled)
    }

    private fun renderState(
        evaluation: WarningEvaluation,
        enabled: Boolean
    ) {
        val now = System.currentTimeMillis()
        val isDismissed = now < dismissedUntilMs
        val mode = resolveOverlayDisplayMode(
            enabled = enabled,
            canDrawOverlays = canDrawOverlays(),
            isAppVisible = isAppVisible,
            level = evaluation.level,
            isTemporarilyDismissed = isDismissed,
            shouldTriggerAlert = evaluation.shouldTriggerAlert,
            lockScreenViewHandlesWarning = lastAlwaysOnDimmed && keyguardManager.isKeyguardLocked
        )

        if (mode == OverlayDisplayMode.HIDDEN) {
            hideInternal()
            return
        }

        if (rootView == null) {
            createAndAttachView()
        }
        val card = cardView ?: return
        val glow = glowView ?: return
        val isRadar = evaluation.level == WarningLevel.RADAR_ALERT
        val isActive = mode == OverlayDisplayMode.ACTIVE_WARNING
        val ringColor = if (isRadar) Color.parseColor("#FFEF4444") else Color.parseColor("#FFF97316")

        updateTouchableFlag(touchable = isActive)

        // Black rounded-square card matching the LockScreen look (subtle accent rim for contrast over dark apps).
        val cardBg = GradientDrawable().apply {
            cornerRadius = dp(CARD_CORNER_DP).toFloat()
            setColor(Color.parseColor("#F5000000"))
            setStroke(
                dp(2),
                Color.argb(115, Color.red(ringColor), Color.green(ringColor), Color.blue(ringColor))
            )
        }
        card.background = cardBg
        card.alpha = 1.0f
        card.elevation = dp(14).toFloat()

        // Classic red-bordered white speed sign with black digits — identical to LockScreenSpeedActivity.
        val signBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(dp(10), Color.parseColor("#FFDC2626"))
        }
        signBadgeContainer?.background = signBg
        val limitText = evaluation.speedLimitKmh?.toString() ?: "--"
        signTextView?.text = limitText
        signTextView?.setTextColor(Color.BLACK)
        signTextView?.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (limitText.length >= 3) 34f else 40f
        )

        // Warning label above the sign (fixed slot height so the sign stays centered).
        statusPillView?.visibility = View.VISIBLE
        if (isRadar) {
            val distM = evaluation.nearestRadar?.distanceMeters?.roundToInt() ?: 0
            statusPillView?.text = "RADAR · ${distM} m"
            statusPillView?.setTextColor(Color.parseColor("#FFFFE4E6"))
        } else {
            statusPillView?.text = "+${evaluation.overspeedPercent.roundToInt()} %"
            statusPillView?.setTextColor(Color.parseColor("#FFFEF08A"))
        }

        // Sign extension badge (BAUSTELLE / KORREKTUR) directly below the round sign
        val ext = evaluation.signExtension
        if (ext != SpeedLimitSignExtension.NONE) {
            signExtensionBadgeView?.visibility = View.VISIBLE
            signExtensionBadgeView?.text = ext.shortBadgeDe
            val isConstruction = ext == SpeedLimitSignExtension.CONSTRUCTION
            signExtensionBadgeView?.setTextColor(if (isConstruction) Color.BLACK else Color.WHITE)
            signExtensionBadgeView?.background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(if (isConstruction) Color.parseColor("#FFFACC15") else Color.parseColor("#FF2563EB"))
                setStroke(dp(1), if (isConstruction) Color.parseColor("#FF111827") else Color.parseColor("#FF93C5FD"))
            }
        } else {
            signExtensionBadgeView?.visibility = View.GONE
        }

        // Current speed directly beneath the sign in crisp white, matching LockScreenSpeedActivity.
        speedTextView?.text = "${evaluation.currentSpeedKmh.roundToInt()} km/h"
        speedTextView?.setTextColor(Color.WHITE)

        // Circular radiating rings directly around the round speed-limit sign.
        glow.setGlowColor(ringColor)
        glow.setGlowActive(true)
        if (currentRenderedMode != mode || currentRenderedLevel != evaluation.level || glowAnimator == null) {
            startGlowAnimation(glow, urgent = isRadar)
        }

        currentRenderedMode = mode
        currentRenderedLevel = evaluation.level
    }

    private fun updateTouchableFlag(touchable: Boolean) {
        val root = rootView ?: return
        val params = windowParams ?: return
        val currentlyUntouchable = (params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0
        val shouldBeUntouchable = !touchable
        if (currentlyUntouchable == shouldBeUntouchable) return

        params.flags = if (shouldBeUntouchable) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun createAndAttachView() {
        val wrapperSize = dp(WRAPPER_SIZE_DP)
        val cardSize = dp(CARD_SIZE_DP)
        val signFrameSize = dp(SIGN_FRAME_SIZE_DP)
        val signSize = dp(SIGN_SIZE_DP)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = FrameLayout.LayoutParams(cardSize, cardSize, Gravity.CENTER)
            setOnClickListener {
                // Tapping hides the warning for 8 s.
                dismissedUntilMs = System.currentTimeMillis() + 8_000L
                renderFromLastState()
            }
        }

        val statusTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(24)
            )
        }

        val glow = SignRadiatingGlowView(
            context = context,
            signRadiusPx = signSize / 2f
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }

        val signCircle = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(signSize, signSize, Gravity.CENTER)
        }
        val signLabel = TextView(context).apply {
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        signCircle.addView(signLabel)

        val extBadge = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            setPadding(dp(8), dp(2), dp(8), dp(2))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(10)
            }
        }

        val signAndGlowFrame = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(signFrameSize, signFrameSize)
            addView(glow)
            addView(signCircle)
            addView(extBadge)
        }

        val speedTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(30)
            )
        }

        container.addView(statusTv)
        container.addView(signAndGlowFrame)
        container.addView(speedTv)

        val wrapper = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            addView(container)
        }

        val params = WindowManager.LayoutParams(
            wrapperSize,
            wrapperSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(40)
        }

        runCatching {
            windowManager.addView(wrapper, params)
            rootView = wrapper
            windowParams = params
            glowView = glow
            cardView = container
            statusPillView = statusTv
            signBadgeContainer = signCircle
            signTextView = signLabel
            signExtensionBadgeView = extBadge
            speedTextView = speedTv
        }
    }

    private fun startGlowAnimation(view: SignRadiatingGlowView, urgent: Boolean) {
        glowAnimator?.cancel()
        glowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (urgent) 700L else 1100L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                view.setPhase(anim.animatedValue as Float)
            }
            start()
        }
    }

    private fun hideInternal() {
        glowAnimator?.cancel()
        glowAnimator = null
        currentRenderedMode = OverlayDisplayMode.HIDDEN
        currentRenderedLevel = WarningLevel.NONE
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        windowParams = null
        glowView = null
        cardView = null
        statusPillView = null
        signBadgeContainer = null
        signTextView = null
        signExtensionBadgeView = null
        speedTextView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).roundToInt()

    /**
     * Circular radiating glow + dual staggered expanding rings directly around the round speed-limit sign,
     * matching [LockScreenSpeedActivity]'s radiating effect.
     */
    private class SignRadiatingGlowView(
        context: Context,
        private val signRadiusPx: Float
    ) : View(context) {

        private var active: Boolean = false
        private var phase: Float = 0f
        private var glowColor: Int = Color.parseColor("#FFEF4444")

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val maxExpandPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            23f,
            context.resources.displayMetrics
        )
        private val strokePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            4.5f,
            context.resources.displayMetrics
        )

        fun setGlowColor(color: Int) {
            if (glowColor != color) {
                glowColor = color
                invalidate()
            }
        }

        fun setGlowActive(isActive: Boolean) {
            if (active != isActive) {
                active = isActive
                invalidate()
            }
        }

        fun setPhase(value: Float) {
            phase = value.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (!active) return
            val cx = width / 2f
            val cy = height / 2f
            val r = Color.red(glowColor)
            val g = Color.green(glowColor)
            val b = Color.blue(glowColor)

            // Soft circular halo directly around the sign (matching LockScreenSpeedActivity's 0.22f circle)
            haloPaint.color = Color.argb(56, r, g, b)
            canvas.drawCircle(cx, cy, signRadiusPx + maxExpandPx * 0.6f, haloPaint)

            // Two staggered concentric circular rings radiating outward from the sign edge
            drawPulseRing(canvas, cx, cy, phase, r, g, b)
            drawPulseRing(canvas, cx, cy, (phase + 0.5f) % 1f, r, g, b)
        }

        private fun drawPulseRing(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            progress: Float,
            r: Int,
            g: Int,
            b: Int
        ) {
            val eased = 1f - (1f - progress) * (1f - progress)
            val radius = signRadiusPx + eased * maxExpandPx
            val alpha = ((1f - progress) * 217f).roundToInt().coerceIn(0, 255)
            ringPaint.color = Color.argb(alpha, r, g, b)
            ringPaint.strokeWidth = strokePx * (1f - progress * 0.45f)
            canvas.drawCircle(cx, cy, radius, ringPaint)
        }
    }

    companion object {
        private const val HARDFACTS_POPUP_DURATION_MS = 3_000L
        private const val WRAPPER_SIZE_DP = 240
        private const val CARD_SIZE_DP = 224
        private const val SCREEN_OFF_LAUNCH_DELAY_MS = 800L
        private const val SCREEN_OFF_WAKELOCK_MS = 2_500L
        private const val WAKE_DISPLAY_TIMEOUT_MS = 1_500L
        private const val LOCKED_RETRY_COOLDOWN_MS = 4_000L
        private const val MAX_LOCKED_LAUNCH_RETRIES = 2
        private const val CARD_CORNER_DP = 28
        private const val SIGN_FRAME_SIZE_DP = 150
        private const val SIGN_SIZE_DP = 100
    }
}

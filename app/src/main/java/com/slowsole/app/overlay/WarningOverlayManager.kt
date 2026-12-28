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
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
import androidx.core.content.ContextCompat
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
 * - New warning while the phone is locked -> always wake up and show it in full color.
 */
internal fun shouldLaunchLockScreenView(
    alwaysOnEnabled: Boolean,
    sessionActive: Boolean,
    lockViewShowing: Boolean,
    userDismissed: Boolean,
    deviceLocked: Boolean,
    screenJustTurnedOff: Boolean,
    newWarningTriggered: Boolean
): Boolean {
    if (!alwaysOnEnabled || !sessionActive || lockViewShowing) return false
    if (newWarningTriggered) return deviceLocked
    return screenJustTurnedOff && !userDismissed
}

/** Snapshot rendered by the lock-screen always-on view. */
data class LockScreenSpeedState(
    val active: Boolean = false,
    val speedKmh: Int = 0,
    val speedLimitKmh: Int? = null,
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
    private var glowView: RadiatingGlowView? = null
    private var cardView: LinearLayout? = null
    private var statusPillView: TextView? = null
    private var signBadgeContainer: FrameLayout? = null
    private var signTextView: TextView? = null
    private var speedTextView: TextView? = null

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
                hideInternal()
            } else {
                renderFromLastState()
            }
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
            stopLockScreenSession()
        }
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

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                // Short delay so the keyguard is engaged before the lock-screen view starts.
                Intent.ACTION_SCREEN_OFF -> mainHandler.postDelayed(
                    { maybeLaunchLockView(screenJustTurnedOff = true) },
                    SCREEN_OFF_LAUNCH_DELAY_MS
                )
                // Phone unlocked: hand over to the normal overlay; next lock shows the dimmed view again.
                Intent.ACTION_USER_PRESENT -> mainHandler.post {
                    lockViewDismissedByUser = false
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
            if (userTurnedOff) lockViewDismissedByUser = true
        }
    }

    private fun updateLockScreen(evaluation: WarningEvaluation, alwaysOnEnabled: Boolean) {
        if (!alwaysOnEnabled) {
            stopLockScreenSession()
            return
        }
        ensureScreenReceiver()
        _lockScreenState.value = LockScreenSpeedState(
            active = true,
            speedKmh = evaluation.currentSpeedKmh.roundToInt(),
            speedLimitKmh = evaluation.speedLimitKmh,
            level = evaluation.level,
            overspeedPercent = evaluation.overspeedPercent.roundToInt(),
            radarDistanceMeters = evaluation.nearestRadar?.distanceMeters?.roundToInt(),
            signBackground = signBgInt,
            signBorder = signBorderInt,
            signText = signTextInt
        )
        if (evaluation.shouldTriggerAlert) {
            maybeLaunchLockView(newWarningTriggered = true)
        }
    }

    private fun maybeLaunchLockView(
        screenJustTurnedOff: Boolean = false,
        newWarningTriggered: Boolean = false
    ) {
        val launch = shouldLaunchLockScreenView(
            alwaysOnEnabled = lastAlwaysOnDimmed,
            sessionActive = _lockScreenState.value.active,
            lockViewShowing = lockViewShowing,
            userDismissed = lockViewDismissedByUser,
            deviceLocked = keyguardManager.isKeyguardLocked || !powerManager.isInteractive,
            screenJustTurnedOff = screenJustTurnedOff,
            newWarningTriggered = newWarningTriggered
        )
        if (!launch) return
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
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(context, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
    }

    private fun stopLockScreenSession() {
        if (screenReceiverRegistered) {
            runCatching { context.unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        lockViewDismissedByUser = false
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

        // Pass touches straight through when dimmed so Google Maps remains effortless to use.
        updateTouchableFlag(touchable = isActive)

        val cardBg = GradientDrawable().apply {
            cornerRadius = dp(CARD_CORNER_DP).toFloat()
            when {
                isActive && isRadar -> {
                    setColor(Color.parseColor("#EB7F1D1D"))
                    setStroke(dp(3), Color.parseColor("#FFFF4545"))
                }
                isActive -> {
                    setColor(Color.parseColor("#E6991B1B"))
                    setStroke(dp(3), Color.parseColor("#FFEF4444"))
                }
                else -> {
                    setColor(Color.parseColor("#B80F172A"))
                    setStroke(dp(1), Color.parseColor("#6694A3B8"))
                }
            }
        }
        card.background = cardBg
        card.alpha = 1.0f
        card.elevation = if (isActive) dp(14).toFloat() else dp(2).toFloat()

        // Sign colors: bright classic red border + white background + black text during warning;
        // muted user SignPalette while dimmed in normal driving.
        val signBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (isActive) {
                setColor(Color.WHITE)
                setStroke(dp(10), if (isRadar) Color.parseColor("#FFDC2626") else Color.parseColor("#FFEF4444"))
            } else {
                setColor(signBgInt)
                setStroke(dp(8), signBorderInt)
            }
        }
        signBadgeContainer?.background = signBg
        val limitText = evaluation.speedLimitKmh?.toString() ?: "--"
        signTextView?.text = limitText
        signTextView?.setTextColor(if (isActive) Color.BLACK else signTextInt)
        signTextView?.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (limitText.length >= 3) 34f else 40f
        )

        // Status pill only shown during active warnings so dimmed mode stays pure Sign + Speed.
        if (isActive) {
            statusPillView?.visibility = View.VISIBLE
            if (isRadar) {
                val distM = evaluation.nearestRadar?.distanceMeters?.roundToInt() ?: 0
                statusPillView?.text = "RADAR · ${distM} m"
                statusPillView?.setTextColor(Color.parseColor("#FFFFE4E6"))
            } else {
                statusPillView?.text = "+${evaluation.overspeedPercent.roundToInt()} %"
                statusPillView?.setTextColor(Color.parseColor("#FFFEF08A"))
            }
        } else {
            statusPillView?.visibility = View.GONE
        }

        // Speed directly beneath the sign
        speedTextView?.text = "${evaluation.currentSpeedKmh.roundToInt()} km/h"
        speedTextView?.setTextColor(
            when {
                isActive && isRadar -> Color.parseColor("#FFFEF08A")
                isActive -> Color.WHITE
                else -> Color.parseColor("#FFE2E8F0")
            }
        )

        // Radiating glow rings animation ONLY during active warning (0% CPU while dimmed).
        if (isActive) {
            val ringColor = if (isRadar) Color.parseColor("#FFEF4444") else Color.parseColor("#FFF97316")
            glow.setGlowColor(ringColor)
            glow.setGlowActive(true)
            if (currentRenderedMode != mode || currentRenderedLevel != evaluation.level || glowAnimator == null) {
                startGlowAnimation(glow, urgent = isRadar)
            }
        } else {
            stopGlowAnimation(glow)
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
        val signSize = dp(SIGN_SIZE_DP)

        val glow = RadiatingGlowView(
            context = context,
            cardSizePx = cardSize.toFloat(),
            cornerRadiusPx = dp(CARD_CORNER_DP).toFloat()
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = FrameLayout.LayoutParams(cardSize, cardSize, Gravity.CENTER)
            setOnClickListener {
                // Only active warnings are touchable; tapping hides the warning for 8 s.
                dismissedUntilMs = System.currentTimeMillis() + 8_000L
                renderFromLastState()
            }
        }

        val statusTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(4)
            }
        }

        val signCircle = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(signSize, signSize)
        }
        val signLabel = TextView(context).apply {
            setTextColor(signTextInt)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f)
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

        val speedTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }

        container.addView(statusTv)
        container.addView(signCircle)
        container.addView(speedTv)

        val wrapper = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            addView(glow)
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
            speedTextView = speedTv
        }
    }

    private fun startGlowAnimation(view: RadiatingGlowView, urgent: Boolean) {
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

    private fun stopGlowAnimation(view: RadiatingGlowView) {
        glowAnimator?.cancel()
        glowAnimator = null
        view.setGlowActive(false)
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
        speedTextView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).roundToInt()

    /** Lightweight GPU-friendly view that draws radiating pulse rings outside the square warning card. */
    private class RadiatingGlowView(
        context: Context,
        private val cardSizePx: Float,
        private val cornerRadiusPx: Float
    ) : View(context) {

        private var active: Boolean = false
        private var phase: Float = 0f
        private var glowColor: Int = Color.parseColor("#FFEF4444")

        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val rect = RectF()
        private val maxExpandPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            26f,
            context.resources.displayMetrics
        )
        private val strokePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            4f,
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
            val halfCard = cardSizePx / 2f

            // Soft radial backdrop glow
            val r = Color.red(glowColor)
            val g = Color.green(glowColor)
            val b = Color.blue(glowColor)
            val haloAlpha = (70 + (kotlin.math.sin(phase * 2.0 * Math.PI) * 35).roundToInt()).coerceIn(30, 120)
            haloPaint.shader = RadialGradient(
                cx,
                cy,
                halfCard + maxExpandPx,
                intArrayOf(
                    Color.argb(haloAlpha, r, g, b),
                    Color.argb(0, r, g, b)
                ),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, halfCard + maxExpandPx, haloPaint)

            // Two staggered concentric radiating rounded-square rings
            drawPulseRing(canvas, cx, cy, halfCard, phase, r, g, b)
            drawPulseRing(canvas, cx, cy, halfCard, (phase + 0.5f) % 1f, r, g, b)
        }

        private fun drawPulseRing(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            halfCard: Float,
            progress: Float,
            r: Int,
            g: Int,
            b: Int
        ) {
            val eased = 1f - (1f - progress) * (1f - progress)
            val expand = eased * maxExpandPx
            val alpha = ((1f - progress) * 215f).roundToInt().coerceIn(0, 255)
            ringPaint.color = Color.argb(alpha, r, g, b)
            ringPaint.strokeWidth = strokePx * (1f - progress * 0.45f)
            val half = halfCard + expand
            rect.set(cx - half, cy - half, cx + half, cy + half)
            val radius = cornerRadiusPx + expand * 0.7f
            canvas.drawRoundRect(rect, radius, radius, ringPaint)
        }
    }

    companion object {
        private const val WRAPPER_SIZE_DP = 248
        private const val CARD_SIZE_DP = 186
        private const val SCREEN_OFF_LAUNCH_DELAY_MS = 400L
        private const val CARD_CORNER_DP = 30
        private const val SIGN_SIZE_DP = 102
    }
}

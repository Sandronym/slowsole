package com.slowsole.app.overlay

import android.animation.ValueAnimator
import android.content.Context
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
import com.slowsole.app.domain.model.WarningEvaluation
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.ui.theme.SignPalette
import com.slowsole.app.ui.theme.hslToArgb
import kotlin.math.roundToInt

/** Display mode computed purely from state so it can be unit-tested on the JVM. */
enum class OverlayDisplayMode {
    HIDDEN,
    DIMMED_ALWAYS_ON,
    ACTIVE_WARNING
}

internal fun resolveOverlayDisplayMode(
    enabled: Boolean,
    canDrawOverlays: Boolean,
    isAppVisible: Boolean,
    alwaysOnDimmed: Boolean,
    level: WarningLevel,
    isTemporarilyDismissed: Boolean,
    shouldTriggerAlert: Boolean
): OverlayDisplayMode {
    if (!enabled || !canDrawOverlays || isAppVisible) {
        return OverlayDisplayMode.HIDDEN
    }
    val hasActiveWarning = level != WarningLevel.NONE
    if (hasActiveWarning && (!isTemporarilyDismissed || shouldTriggerAlert)) {
        return OverlayDisplayMode.ACTIVE_WARNING
    }
    return if (alwaysOnDimmed) {
        OverlayDisplayMode.DIMMED_ALWAYS_ON
    } else {
        OverlayDisplayMode.HIDDEN
    }
}

/**
 * Square floating speed-limit & warning overlay shown over OTHER apps (e.g. Google Maps / Spotify).
 * - Never shown while SlowSole itself is open/visible on screen (the Cockpit displays the alert instead).
 * - Optional Always-On mode: stays very dimmed showing the current speed limit sign and speed,
 *   letting touches pass through to the navigation app underneath.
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
            renderState(evaluation, enabled, alwaysOnDimmed)
        }
    }

    fun updateSettings(enabled: Boolean, alwaysOnDimmed: Boolean) {
        mainHandler.post {
            lastEnabled = enabled
            lastAlwaysOnDimmed = alwaysOnDimmed
            renderFromLastState()
        }
    }

    fun hide() {
        mainHandler.post {
            lastEvaluation = null
            hideInternal()
        }
    }

    private fun renderFromLastState() {
        val eval = lastEvaluation ?: return
        renderState(eval, lastEnabled, lastAlwaysOnDimmed)
    }

    private fun renderState(
        evaluation: WarningEvaluation,
        enabled: Boolean,
        alwaysOnDimmed: Boolean
    ) {
        val now = System.currentTimeMillis()
        val isDismissed = now < dismissedUntilMs
        val mode = resolveOverlayDisplayMode(
            enabled = enabled,
            canDrawOverlays = canDrawOverlays(),
            isAppVisible = isAppVisible,
            alwaysOnDimmed = alwaysOnDimmed,
            level = evaluation.level,
            isTemporarilyDismissed = isDismissed,
            shouldTriggerAlert = evaluation.shouldTriggerAlert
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
        card.alpha = if (isActive) 1.0f else DIMMED_ALPHA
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
                // Only active warnings are touchable; tapping temporarily dims/hides for 8 s.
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
        private const val CARD_CORNER_DP = 30
        private const val SIGN_SIZE_DP = 102
        private const val DIMMED_ALPHA = 0.28f
    }
}

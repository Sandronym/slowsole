package com.slowsole.app.overlay

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.slowsole.app.domain.model.WarningEvaluation
import com.slowsole.app.domain.model.WarningLevel
import kotlin.math.roundToInt

/**
 * Floating warning overlay over other apps (e.g. Google Maps / Spotify).
 * - Completely invisible during normal driving (removed from WindowManager when level == NONE).
 * - Pops up ONLY during an active Stage 1 (general overspeed) or Stage 2 (radar alert) warning.
 * - Tapping the banner dismisses it temporarily until the next trigger; clearing overspeed hides it automatically.
 */
class WarningOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: LinearLayout? = null
    private var signTextView: TextView? = null
    private var signBadgeContainer: LinearLayout? = null
    private var titleTextView: TextView? = null
    private var subtitleTextView: TextView? = null
    private var speedTextView: TextView? = null
    private var blinkAnimator: ObjectAnimator? = null
    private var currentRenderedLevel: WarningLevel = WarningLevel.NONE
    private var dismissedUntilMs: Long = 0L

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun update(evaluation: WarningEvaluation, enabled: Boolean) {
        mainHandler.post {
            if (!enabled || evaluation.level == WarningLevel.NONE || !canDrawOverlays()) {
                hideInternal()
                return@post
            }
            val now = System.currentTimeMillis()
            if (now < dismissedUntilMs && !evaluation.shouldTriggerAlert) {
                return@post
            }
            if (evaluation.shouldTriggerAlert) {
                dismissedUntilMs = 0L
            }
            showOrUpdateInternal(evaluation)
        }
    }

    fun hide() {
        mainHandler.post { hideInternal() }
    }

    private fun showOrUpdateInternal(evaluation: WarningEvaluation) {
        if (rootView == null) {
            createAndAttachView()
        }
        val root = rootView ?: return
        val isRadar = evaluation.level == WarningLevel.RADAR_ALERT

        // Background card styling
        val cardBg = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(if (isRadar) Color.parseColor("#EE991B1B") else Color.parseColor("#E61E293B"))
            setStroke(
                dp(if (isRadar) 3 else 2),
                if (isRadar) Color.parseColor("#FFEF4444") else Color.parseColor("#FFF59E0B")
            )
        }
        root.background = cardBg

        // Circular EU speed limit sign
        val signBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(dp(5), Color.parseColor("#DC2626"))
        }
        signBadgeContainer?.background = signBg
        signTextView?.text = evaluation.speedLimitKmh?.toString() ?: "!"

        speedTextView?.text = "${evaluation.currentSpeedKmh.roundToInt()} km/h"
        speedTextView?.setTextColor(if (isRadar) Color.parseColor("#FEF08A") else Color.parseColor("#FBBF24"))

        if (isRadar) {
            val radar = evaluation.nearestRadar
            val distM = radar?.distanceMeters?.roundToInt() ?: 0
            val typeLabel = radar?.camera?.type?.displayNameDe ?: "Radar"
            titleTextView?.text = "RADAR • ${distM} m"
            titleTextView?.setTextColor(Color.WHITE)
            subtitleTextView?.text = "$typeLabel (+${evaluation.overspeedPercent.roundToInt()} % über Limit)"
            subtitleTextView?.setTextColor(Color.parseColor("#FEE2E2"))
        } else {
            titleTextView?.text = "TEMPOLIMIT"
            titleTextView?.setTextColor(Color.parseColor("#FDE68A"))
            subtitleTextView?.text = "+${evaluation.overspeedPercent.roundToInt()} % über Limit · Tippen zum Ausblenden"
            subtitleTextView?.setTextColor(Color.parseColor("#E2E8F0"))
        }

        if (currentRenderedLevel != evaluation.level || blinkAnimator == null) {
            currentRenderedLevel = evaluation.level
            startBlinkAnimation(root, isRadar)
        }
    }

    private fun createAndAttachView() {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(18), dp(10))
            elevation = dp(12).toFloat()
            setOnClickListener {
                dismissedUntilMs = System.currentTimeMillis() + 8_000L
                hideInternal()
            }
        }

        val signCircle = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply {
                marginEnd = dp(14)
            }
        }
        val signLabel = TextView(context).apply {
            setTextColor(Color.parseColor("#111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        signCircle.addView(signLabel)

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(14)
            }
        }
        val titleTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        textColumn.addView(titleTv)
        textColumn.addView(subTv)

        val speedTv = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        }

        container.addView(signCircle)
        container.addView(textColumn)
        container.addView(speedTv)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        runCatching {
            windowManager.addView(container, params)
            rootView = container
            signBadgeContainer = signCircle
            signTextView = signLabel
            titleTextView = titleTv
            subtitleTextView = subTv
            speedTextView = speedTv
        }
    }

    private fun startBlinkAnimation(view: View, urgent: Boolean) {
        blinkAnimator?.cancel()
        blinkAnimator = ObjectAnimator.ofFloat(
            view,
            View.ALPHA,
            1.0f,
            if (urgent) 0.42f else 0.78f
        ).apply {
            duration = if (urgent) 360L else 850L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun hideInternal() {
        blinkAnimator?.cancel()
        blinkAnimator = null
        currentRenderedLevel = WarningLevel.NONE
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        signBadgeContainer = null
        signTextView = null
        titleTextView = null
        subtitleTextView = null
        speedTextView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).roundToInt()
}

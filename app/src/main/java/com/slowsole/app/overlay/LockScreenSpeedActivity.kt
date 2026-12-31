package com.slowsole.app.overlay

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.slowsole.app.R
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.WarningLevel
import java.lang.ref.WeakReference

/**
 * Always-On view on the LOCK SCREEN during a drive (or running demo track).
 * - Black background, dimmed sign + current speed, low screen brightness (OLED friendly), always centered.
 * - On overspeed / radar: full brightness, red sign, white background, black digits, radiating glow.
 * - Tap or power button: turns off until the next warning (warnings wake the screen again).
 * - Unlocking the phone closes it; then only the normal warning overlay is used.
 */
class LockScreenSpeedActivity : ComponentActivity() {

    private val app: SlowSoleApplication get() = application as SlowSoleApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        current = WeakReference(this)
        cancelFullScreenLaunch(this)

        setContent {
            val state by app.overlayManager.lockScreenState.collectAsState()
            if (!state.active) {
                LaunchedEffect(Unit) { finish() }
                return@setContent
            }
            val warning = state.level != WarningLevel.NONE
            LaunchedEffect(warning) { applyBrightness(warning) }
            LockScreenSpeedContent(state = state, onTap = { turnOffByUser() })
        }
    }

    private var seenOnSinceMs: Long = 0L

    override fun onStart() {
        super.onStart()
        app.overlayManager.onLockViewVisibilityChanged(showing = true, userTurnedOff = false)
    }

    override fun onResume() {
        super.onResume()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        seenOnSinceMs = if (pm.isInteractive) System.currentTimeMillis() else 0L
    }

    override fun onStop() {
        super.onStop()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        // Only a real power-button press counts as "turn off": the view must have been visible with the
        // screen on for a moment. A start while the screen was still turning off must NOT dismiss it.
        val wasReallyVisible = seenOnSinceMs > 0L &&
            System.currentTimeMillis() - seenOnSinceMs >= MIN_VISIBLE_BEFORE_DISMISS_MS
        val userTurnedOff = !pm.isInteractive && wasReallyVisible
        app.overlayManager.onLockViewVisibilityChanged(showing = false, userTurnedOff = userTurnedOff)
        seenOnSinceMs = 0L
        // Always finish cleanly on stop (unless rotating) so a failed/early screen-off launch never leaves
        // a stopped zombie instance that could block the retry.
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    private fun turnOffByUser() {
        app.overlayManager.onLockViewVisibilityChanged(showing = false, userTurnedOff = true)
        finish()
    }

    private fun applyBrightness(warning: Boolean) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (warning) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                DIMMED_BRIGHTNESS
            }
        }
    }

    companion object {
        private const val DIMMED_BRIGHTNESS = 0.06f
        private const val MIN_VISIBLE_BEFORE_DISMISS_MS = 1_500L
        private const val FSI_CHANNEL_ID = "slowsole_lockscreen_view"
        private const val FSI_NOTIFICATION_ID = 403
        private var current: WeakReference<LockScreenSpeedActivity>? = null

        fun finishIfShowing() {
            current?.get()?.finish()
        }

        /** Silent full-screen-intent notification: Android's official way to show a view on the lock screen. */
        fun postFullScreenLaunch(context: Context, intent: Intent) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !nm.canUseFullScreenIntent()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return
            nm.createNotificationChannel(
                NotificationChannel(FSI_CHANNEL_ID, "Sperrbildschirm-Anzeige", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Startet die Always-On-Tempoanzeige auf dem Sperrbildschirm"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
            )
            val pi = PendingIntent.getActivity(
                context, FSI_NOTIFICATION_ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            // Channel already has sound=null and vibration=false; omit setSilent(true) so One UI/Android 14+
            // does not suppress the full-screen intent launch.
            val notification = NotificationCompat.Builder(context, FSI_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_radar)
                .setContentTitle("SlowSole")
                .setContentText("Tempoanzeige")
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(5_000L)
                .setFullScreenIntent(pi, true)
                .build()
            runCatching { nm.notify(FSI_NOTIFICATION_ID, notification) }
        }

        fun cancelFullScreenLaunch(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(FSI_NOTIFICATION_ID)
        }
    }
}

@Composable
private fun LockScreenSpeedContent(state: LockScreenSpeedState, onTap: () -> Unit) {
    val warning = state.level != WarningLevel.NONE
    val isRadar = state.level == WarningLevel.RADAR_ALERT

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap
            ),
        contentAlignment = Alignment.Center
    ) {
        // Fixed-size column: sign is always exactly centered, warning text never shifts the layout.
        Column(
            modifier = Modifier.alpha(if (warning) 1f else DIMMED_CONTENT_ALPHA),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.height(SLOT_HEIGHT), contentAlignment = Alignment.BottomCenter) {
                if (warning) {
                    Text(
                        text = if (isRadar) "RADAR · ${state.radarDistanceMeters ?: 0} m" else "+${state.overspeedPercent} %",
                        color = if (isRadar) Color(0xFFFFE4E6) else Color(0xFFFEF08A),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(300.dp)) {
                if (warning) RadiatingRings(color = if (isRadar) Color(0xFFEF4444) else Color(0xFFF97316), urgent = isRadar)
                val bg = if (warning) Color.White else Color(state.signBackground)
                val border = if (warning) Color(0xFFDC2626) else Color(state.signBorder)
                val text = if (warning) Color.Black else Color(state.signText)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(210.dp)
                        .background(bg, CircleShape)
                        .border(22.dp, border, CircleShape)
                ) {
                    val limit = state.speedLimitKmh?.toString() ?: "--"
                    Text(
                        text = limit,
                        color = text,
                        fontSize = if (limit.length >= 3) 70.sp else 84.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                }
                if (state.signExtension != SpeedLimitSignExtension.NONE) {
                    val isConstruction = state.signExtension == SpeedLimitSignExtension.CONSTRUCTION
                    val badgeBg = if (isConstruction) Color(0xFFFACC15) else Color(0xFF2563EB)
                    val badgeFg = if (isConstruction) Color.Black else Color.White
                    val badgeBorder = if (isConstruction) Color(0xFF111827) else Color(0xFF93C5FD)
                    val distSuffix = state.activeSpeedZoneRemainingMeters?.takeIf { it >= 50 }?.let { m ->
                        if (m >= 1000) " · ${String.format(java.util.Locale.GERMAN, "%.1f km", m / 1000.0)}"
                        else " · ${m} m"
                    } ?: ""
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp)
                            .background(badgeBg, RoundedCornerShape(8.dp))
                            .border(2.dp, badgeBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${state.signExtension.shortBadgeDe}$distSuffix",
                            color = badgeFg,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
            }
            Box(Modifier.height(SLOT_HEIGHT), contentAlignment = Alignment.TopCenter) {
                Text(
                    text = "${state.speedKmh} km/h",
                    color = if (warning) Color.White else Color(0xFFE2E8F0),
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Brief Hardfacts confirmation pill at the bottom of the lock screen (no TTS)
        state.popupHeadline?.let { headline ->
            val accent = if (state.popupIsError) Color(0xFFEF4444) else Color(0xFF22C55E)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 40.dp)
                    .background(Color(0xF20B1220), RoundedCornerShape(18.dp))
                    .border(2.dp, accent, RoundedCornerShape(18.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = headline,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                state.popupDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(
                        text = detail,
                        color = if (state.popupIsError) Color(0xFFFCA5A5) else Color(0xFFCBD5E1),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private const val DIMMED_CONTENT_ALPHA = 0.6f
private val SLOT_HEIGHT = 72.dp

@Composable
private fun RadiatingRings(color: Color, urgent: Boolean) {
    val transition = rememberInfiniteTransition(label = "lockGlow")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (urgent) 700 else 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lockGlowPhase"
    )
    Box(
        modifier = Modifier
            .size(300.dp)
            .drawBehind {
                val base = 105.dp.toPx()
                val maxExpand = 45.dp.toPx()
                drawCircle(color.copy(alpha = 0.22f), radius = base + maxExpand * 0.6f)
                listOf(phase, (phase + 0.5f) % 1f).forEach { p ->
                    val eased = 1f - (1f - p) * (1f - p)
                    drawCircle(
                        color = color.copy(alpha = (1f - p) * 0.85f),
                        radius = base + eased * maxExpand,
                        style = Stroke(width = 6.dp.toPx() * (1f - p * 0.45f))
                    )
                }
            }
    )
}

package com.slowsole.app.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.slowsole.app.domain.model.WarningLevel

class AlertVibrator(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        mgr?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun vibrateFor(level: WarningLevel) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            when (level) {
                WarningLevel.GENERAL_OVERSPEED -> {
                    // Subtle single pulse for Stage 1
                    vib.vibrate(VibrationEffect.createOneShot(75L, 90))
                }
                WarningLevel.RADAR_ALERT -> {
                    // Unmistakable triple pattern for Stage 2 Radar Alert
                    val timings = longArrayOf(0L, 180L, 90L, 180L, 90L, 260L)
                    val amplitudes = intArrayOf(0, 240, 0, 240, 0, 255)
                    vib.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
                }
                WarningLevel.NONE -> Unit
            }
        }
    }

    fun cancel() {
        runCatching { vibrator?.cancel() }
    }
}

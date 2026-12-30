package com.slowsole.app.tools

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.slowsole.app.SlowSoleApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Open Intent / Broadcast entry point for SlowSole radar tools.
 * Allows external automation tools (Samsung Bixby / Modes & Routines, Tasker, MacroDroid, ADB)
 * to report or delete speed cameras silently without opening SlowSole's UI.
 *
 * Examples:
 * - Action: `com.slowsole.app.action.REPORT_RADAR`
 *   Extras: `type` ("mobile"|"fixed"|"red_light"|"section_control"),
 *           `distance_meters` (Int), `direction` ("behind"|"ahead"|"here"),
 *           `speed_limit_kmh` (Int), `text` (String)
 * - Action: `com.slowsole.app.action.DELETE_RADAR`
 *   Extras: `count` (Int, 1 or 2)
 */
class RadarToolReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_REPORT_RADAR && action != ACTION_DELETE_RADAR) return
        val app = context.applicationContext as? SlowSoleApplication ?: return

        val pendingResult = goAsync()
        val mainHandler = Handler(Looper.getMainLooper())
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val speak = intent.getBooleanExtra(EXTRA_SPEAK, true)
                val result = when (action) {
                    ACTION_DELETE_RADAR -> {
                        val count = intent.getIntExtra(EXTRA_COUNT, 1)
                        SlowSoleRadarTools.deleteRecentRadars(app, count = count, speakConfirmation = speak)
                    }
                    else -> {
                        val dist = if (intent.hasExtra(EXTRA_DISTANCE_METERS)) {
                            intent.getIntExtra(EXTRA_DISTANCE_METERS, 0).takeIf { it > 0 }
                        } else {
                            null
                        }
                        val limit = if (intent.hasExtra(EXTRA_SPEED_LIMIT_KMH)) {
                            intent.getIntExtra(EXTRA_SPEED_LIMIT_KMH, 0).takeIf { it > 0 }
                        } else {
                            null
                        }
                        SlowSoleRadarTools.reportRadar(
                            app = app,
                            radarTypeRaw = intent.getStringExtra(EXTRA_TYPE),
                            distanceMeters = dist,
                            directionRaw = intent.getStringExtra(EXTRA_DIRECTION),
                            speedLimitKmh = limit,
                            commandText = intent.getStringExtra(EXTRA_TEXT),
                            speakConfirmation = speak
                        )
                    }
                }
                mainHandler.post {
                    Toast.makeText(context.applicationContext, result.messageDe, Toast.LENGTH_LONG).show()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REPORT_RADAR = "com.slowsole.app.action.REPORT_RADAR"
        const val ACTION_DELETE_RADAR = "com.slowsole.app.action.DELETE_RADAR"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TYPE = "type"
        const val EXTRA_DISTANCE_METERS = "distance_meters"
        const val EXTRA_DIRECTION = "direction"
        const val EXTRA_SPEED_LIMIT_KMH = "speed_limit_kmh"
        const val EXTRA_COUNT = "count"
        const val EXTRA_SPEAK = "speak"
    }
}

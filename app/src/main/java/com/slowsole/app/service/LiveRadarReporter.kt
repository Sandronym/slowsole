package com.slowsole.app.service

import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.voice.ParsedRadarCommand
import kotlinx.coroutines.flow.first

/**
 * Gemeinsame Stelle für "Blitzer live melden" (Sprache, Gemini-Aufruf, Teilen-Menü).
 * Speichert nur mit echter GPS-Position – nie mit erfundenen Koordinaten.
 */
object LiveRadarReporter {

    const val NO_FIX_MESSAGE =
        "Kein GPS-Signal. Melden geht nur während der Fahrt mit aktiver Positionsbestimmung."

    suspend fun report(app: SlowSoleApplication, parsed: ParsedRadarCommand): String {
        if (parsed.isDeleteCommand) {
            val deleted = app.radarRepository.deleteMostRecentUserRadars(parsed.action.deleteCount)
            return parsed.buildDeleteConfirmation(deleted.size)
        }
        val latest = app.liveBreadcrumbBuffer.latest()
            ?: app.drivingStateHolder.state.value.currentLocation
            ?: return NO_FIX_MESSAGE
        val settings = app.settingsRepository.settingsFlow.first()
        val result = app.radarRepository.reportRadar(
            command = parsed,
            breadcrumbBuffer = app.liveBreadcrumbBuffer,
            fallbackLocation = latest,
            currentRoadSpeedLimitKmh = app.drivingStateHolder.state.value.currentSpeedLimitKmh,
            contributorSignature = settings.osmContributorSignature,
            allowOsmSubmission = settings.allowOsmSubmissions,
            isDemoMode = false
        )
        return result.confirmationSpeechDe
    }
}

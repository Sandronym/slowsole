package com.slowsole.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.slowsole.app.audio.AlertAudioPlayer
import com.slowsole.app.data.settings.AudioOutputMode
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class VoiceStage {
    OFF,
    LISTENING_COMMAND,
    PROCESSING
}

data class VoicePipelineState(
    val stage: VoiceStage = VoiceStage.OFF,
    val statusTextDe: String = "Tippen oder „Hey Google, neuer Blitzer …“",
    val lastHeardTranscript: String? = null,
    val lastConfirmationDe: String? = null
)

/**
 * On-demand voice command controller (zero always-listening microphone drain, zero false triggers).
 * Used when triggered intentionally via:
 * - "Hey Google, öffne Neuer Blitzer" / Samsung Bixby "Hey Blitzer" -> [com.slowsole.app.ReportRadarActivity]
 * - The Cockpit or Demo microphone button
 * - Text command input in Demo mode
 */
class HeyRadarVoiceController(
    private val context: Context,
    private val audioPlayer: AlertAudioPlayer
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(VoicePipelineState())
    val state: StateFlow<VoicePipelineState> = _state.asStateFlow()

    @Volatile
    private var currentOutputMode: AudioOutputMode = AudioOutputMode.BLUETOOTH_MEDIA

    @Volatile
    private var currentDefaultRadarType: RadarType = RadarType.MOBILE

    private var commandHandler: (suspend (ParsedRadarCommand) -> String)? = null
    private val listenEndChimePlayed = AtomicBoolean(false)

    @Volatile
    private var lastHandledSignature: String? = null

    @Volatile
    private var lastHandledAtMs: Long = 0L

    private var androidRecognizer: SpeechRecognizer? = null

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun updateRuntimeSettings(outputMode: AudioOutputMode, defaultRadarType: RadarType) {
        currentOutputMode = outputMode
        currentDefaultRadarType = defaultRadarType
    }

    /** Stops any active one-shot speech recognition and resets state. */
    fun stopSession() {
        mainHandler.post {
            runCatching {
                androidRecognizer?.cancel()
                androidRecognizer?.destroy()
            }
            androidRecognizer = null
        }
        _state.value = _state.value.copy(
            stage = VoiceStage.OFF,
            statusTextDe = DEFAULT_STATUS_DE
        )
    }

    /** Opens one-shot German command capture (Cockpit mic button, Demo mic, or "Neuer Blitzer" launch). */
    fun triggerManualCommandListening(
        outputMode: AudioOutputMode,
        defaultRadarType: RadarType,
        onCommand: suspend (ParsedRadarCommand) -> String
    ) {
        currentOutputMode = outputMode
        currentDefaultRadarType = defaultRadarType
        commandHandler = onCommand

        if (!hasRecordPermission()) {
            _state.value = _state.value.copy(
                stage = VoiceStage.OFF,
                statusTextDe = "Bitte zuerst Mikrofon-Berechtigung in den Optionen erlauben"
            )
            return
        }

        mainHandler.post { beginCommandCapture() }
    }

    /** Submits a typed or simulated German command through the exact same parser & TTS confirmation pipeline. */
    fun submitTextCommand(
        text: String,
        outputMode: AudioOutputMode,
        defaultRadarType: RadarType,
        speakConfirmation: Boolean = true,
        onCommand: suspend (ParsedRadarCommand) -> String
    ) {
        currentOutputMode = outputMode
        currentDefaultRadarType = defaultRadarType
        commandHandler = onCommand
        handleRecognizedCommandText(text, speakConfirmation)
    }

    private fun beginCommandCapture() {
        listenEndChimePlayed.set(false)
        _state.value = _state.value.copy(
            stage = VoiceStage.LISTENING_COMMAND,
            statusTextDe = "Höre zu… z. B. „Mobiler Blitzer vor 100 m für 100 km/h“"
        )
        audioPlayer.playListenStartChime(currentOutputMode)

        // Small pause so the start chime finishes before opening the command mic
        mainHandler.postDelayed({
            if (!hasRecordPermission()) return@postDelayed
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                startAndroidSpeechRecognizer()
            } else {
                _state.value = _state.value.copy(
                    stage = VoiceStage.OFF,
                    statusTextDe = "Kein Android-Spracherkenner verfügbar"
                )
            }
        }, 280L)
    }

    private fun startAndroidSpeechRecognizer() {
        runCatching {
            androidRecognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            androidRecognizer = sr

            sr.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    playListenEndChimeOnce()
                    _state.value = _state.value.copy(
                        stage = VoiceStage.PROCESSING,
                        statusTextDe = "Werte Sprachbefehl aus…"
                    )
                }

                override fun onError(error: Int) {
                    androidRecognizer?.destroy()
                    androidRecognizer = null
                    playListenEndChimeOnce()
                    val errorHint = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Mikrofon-Fehler (evtl. durch Auto-Bluetooth/Telefonat belegt)"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Spracherkennung kurz belegt – bitte erneut versuchen"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon-Berechtigung fehlt"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER -> "Spracherkennung braucht Internetverbindung"
                        else -> "Keine Sprache verstanden – bitte erneut versuchen"
                    }
                    _state.value = _state.value.copy(
                        stage = VoiceStage.OFF,
                        statusTextDe = errorHint
                    )
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull().orEmpty()
                    androidRecognizer?.destroy()
                    androidRecognizer = null
                    playListenEndChimeOnce()
                    if (transcript.isNotBlank()) {
                        handleRecognizedCommandText(transcript, speakConfirmation = true)
                    } else {
                        _state.value = _state.value.copy(
                            stage = VoiceStage.OFF,
                            statusTextDe = DEFAULT_STATUS_DE
                        )
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        _state.value = _state.value.copy(lastHeardTranscript = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMANY.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.GERMANY.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3_500L)
            }
            sr.startListening(intent)
        }.onFailure {
            _state.value = _state.value.copy(
                stage = VoiceStage.OFF,
                statusTextDe = "Spracherkennung konnte nicht gestartet werden"
            )
        }
    }

    private fun handleRecognizedCommandText(transcript: String, speakConfirmation: Boolean) {
        _state.value = _state.value.copy(
            stage = VoiceStage.PROCESSING,
            lastHeardTranscript = transcript,
            statusTextDe = "Verarbeite: „$transcript“"
        )
        scope.launch {
            val parsed = GermanRadarCommandParser.parse(transcript, currentDefaultRadarType)
            if (!parsed.isExecutableCommand) {
                _state.value = _state.value.copy(
                    stage = VoiceStage.OFF,
                    lastHeardTranscript = transcript,
                    statusTextDe = "Kein gültiger Befehl erkannt – nichts geändert"
                )
                return@launch
            }

            val nowMs = System.currentTimeMillis()
            val signature = "${parsed.action}|${parsed.radarType}|${parsed.placement}|${parsed.speedLimitKmh}|" +
                transcript.trim().lowercase(Locale.GERMAN)
            val dedupeWindowMs = if (parsed.isDeleteCommand) 2_000L else 12_000L
            if (signature == lastHandledSignature && nowMs - lastHandledAtMs < dedupeWindowMs) {
                _state.value = _state.value.copy(
                    stage = VoiceStage.OFF,
                    statusTextDe = "Befehl wurde gerade eben schon verarbeitet"
                )
                return@launch
            }
            lastHandledSignature = signature
            lastHandledAtMs = nowMs

            val handler = commandHandler
            val confirmation = if (handler != null) {
                runCatching { handler(parsed) }
                    .getOrElse { "Befehl konnte nicht ausgeführt werden: ${it.message}" }
            } else if (parsed.isDeleteCommand) {
                parsed.buildDeleteConfirmation(parsed.action.deleteCount)
            } else {
                parsed.buildGermanConfirmation(parsed.speedLimitKmh)
            }

            _state.value = _state.value.copy(
                stage = VoiceStage.OFF,
                lastHeardTranscript = transcript,
                lastConfirmationDe = confirmation,
                statusTextDe = confirmation
            )

            if (speakConfirmation) {
                delay(320L)
                audioPlayer.speakGerman(confirmation, currentOutputMode)
            }
        }
    }

    private fun playListenEndChimeOnce() {
        if (listenEndChimePlayed.compareAndSet(false, true)) {
            audioPlayer.playListenEndChime(currentOutputMode)
        }
    }

    companion object {
        const val DEFAULT_STATUS_DE = "Tippen oder „Hey Google, neuer Blitzer …“"
    }
}

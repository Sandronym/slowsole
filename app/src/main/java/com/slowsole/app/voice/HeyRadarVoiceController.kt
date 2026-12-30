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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class VoiceStage {
    OFF,
    STANDBY_OFFLINE_WAKEWORD,
    STANDBY_NEED_MODEL,
    LISTENING_COMMAND,
    PROCESSING
}

data class VoicePipelineState(
    val stage: VoiceStage = VoiceStage.OFF,
    val statusTextDe: String = "Spracheingabe aus (nur aktiv während der Fahrt)",
    val lastHeardTranscript: String? = null,
    val lastConfirmationDe: String? = null
)

/**
 * Two-stage "Hey Radar" voice controller:
 * - Active ONLY during driving (car Bluetooth connected) or in Demo mode (0% battery outside the car).
 * - Stage 1 (Low-power standby): Offline Vosk recognizer with a tiny restricted wake-word grammar
 *   (["hey radar", "hey rada", "ey radar", "he radar", "[unk]"]) — zero cloud traffic.
 * - Stage 2 (Command capture): After detecting "Hey Radar", plays a short wake chime and listens
 *   for the full natural German sentence via Android SpeechRecognizer (with offline Vosk fallback),
 *   parses it with [GermanRadarCommandParser], invokes [onRadarCommand], and speaks confirmation.
 */
class HeyRadarVoiceController(
    private val context: Context,
    private val voskModelManager: VoskModelManager,
    private val audioPlayer: AlertAudioPlayer
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(VoicePipelineState())
    val state: StateFlow<VoicePipelineState> = _state.asStateFlow()

    @Volatile
    private var sessionActive: Boolean = false

    @Volatile
    private var currentOutputMode: AudioOutputMode = AudioOutputMode.BLUETOOTH_MEDIA

    @Volatile
    private var currentDefaultRadarType: RadarType = RadarType.MOBILE

    private var commandHandler: (suspend (ParsedRadarCommand) -> String)? = null

    private val voskMutex = Mutex()
    private val wakeTriggeredLatch = AtomicBoolean(false)
    private val listenEndChimePlayed = AtomicBoolean(false)

    @Volatile
    private var lastHandledSignature: String? = null

    @Volatile
    private var lastHandledAtMs: Long = 0L

    private var wakeInitRetryCount: Int = 0

    private var voskModel: Model? = null
    private var voskWakeService: SpeechService? = null
    private var voskCommandService: SpeechService? = null
    private var androidRecognizer: SpeechRecognizer? = null

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Activates Stage 1 ("Hey Radar" low-power standby) for an active drive or Demo session.
     */
    fun startSession(
        outputMode: AudioOutputMode,
        defaultRadarType: RadarType,
        onCommand: suspend (ParsedRadarCommand) -> String
    ) {
        currentOutputMode = outputMode
        currentDefaultRadarType = defaultRadarType
        commandHandler = onCommand
        sessionActive = true

        if (!hasRecordPermission()) {
            _state.value = _state.value.copy(
                stage = VoiceStage.OFF,
                statusTextDe = "Mikrofon-Berechtigung fehlt (Optionen → Berechtigungen öffnen)"
            )
            return
        }

        startWakeWordStandby()
    }

    fun updateRuntimeSettings(outputMode: AudioOutputMode, defaultRadarType: RadarType) {
        currentOutputMode = outputMode
        currentDefaultRadarType = defaultRadarType
    }

    /**
     * Informs the UI when Android 14+ blocked microphone FGS startup from a background Bluetooth broadcast.
     * As soon as the user briefly opens SlowSole, [LocationService] upgrades to MICROPHONE and calls [startSession].
     */
    fun reportWaitingForForeground() {
        _state.value = _state.value.copy(
            stage = VoiceStage.OFF,
            statusTextDe = "„Hey Radar“ wartet – App kurz öffnen für Mikrofon-Freigabe"
        )
    }

    /**
     * Completely stops all microphone usage and releases Vosk + SpeechRecognizer resources.
     */
    fun stopSession() {
        sessionActive = false
        wakeTriggeredLatch.set(false)
        mainHandler.post {
            runCatching {
                androidRecognizer?.cancel()
                androidRecognizer?.destroy()
            }
            androidRecognizer = null
        }
        scope.launch {
            voskMutex.withLock {
                stopWakeWordOnly()
                stopVoskCommandOnly()
                runCatching { voskModel?.close() }
                voskModel = null
            }
        }
        _state.value = _state.value.copy(
            stage = VoiceStage.OFF,
            statusTextDe = "Spracheingabe aus (0 % Akkuverbrauch)"
        )
    }

    /**
     * Manually jumps directly into Stage 2 (command capture) — e.g. via the Dashboard or Demo mic button.
     */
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
                statusTextDe = "Bitte zuerst Mikrofon-Berechtigung in den Optionen erlauben"
            )
            return
        }

        scope.launch {
            voskMutex.withLock { stopWakeWordOnly() }
            mainHandler.post { beginStage2CommandCapture() }
        }
    }

    /**
     * Submits a typed or simulated German command through the exact same parser & TTS confirmation pipeline.
     */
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

    private fun startWakeWordStandby() {
        val modelPath = voskModelManager.getInstalledModelPath()
        if (modelPath == null) {
            _state.value = _state.value.copy(
                stage = VoiceStage.STANDBY_NEED_MODEL,
                statusTextDe = "Offline-Modell nicht geladen – Tipp-Mikrofon nutzbar oder Modell in Einstellungen laden"
            )
            return
        }

        scope.launch {
            voskMutex.withLock {
                if (!sessionActive) return@withLock
                try {
                    val model = voskModel ?: Model(modelPath).also { voskModel = it }
                    if (!sessionActive) return@withLock

                    stopWakeWordOnly()
                    wakeTriggeredLatch.set(false)
                    // Tiny restricted vocabulary -> minimal CPU & zero cloud traffic in standby
                    val recognizer = Recognizer(model, SAMPLE_RATE, WAKE_GRAMMAR_JSON)
                    val service = SpeechService(recognizer, SAMPLE_RATE)
                    voskWakeService = service

                    val started = service.startListening(object : RecognitionListener {
                        override fun onPartialResult(hypothesis: String?) {
                            checkWakeHypothesis(hypothesis, "partial")
                        }

                        override fun onResult(hypothesis: String?) {
                            checkWakeHypothesis(hypothesis, "text")
                        }

                        override fun onFinalResult(hypothesis: String?) {
                            checkWakeHypothesis(hypothesis, "text")
                        }

                        override fun onError(exception: Exception?) {
                            if (sessionActive && !wakeTriggeredLatch.get()) {
                                scope.launch {
                                    delay(1_500L)
                                    if (sessionActive && !wakeTriggeredLatch.get()) startWakeWordStandby()
                                }
                            }
                        }

                        override fun onTimeout() {
                            if (sessionActive && !wakeTriggeredLatch.get()) startWakeWordStandby()
                        }
                    })

                    if (started) {
                        wakeInitRetryCount = 0
                        _state.value = _state.value.copy(
                            stage = VoiceStage.STANDBY_OFFLINE_WAKEWORD,
                            statusTextDe = "Standby aktiv · Sag „Hey Radar …“"
                        )
                    }
                } catch (t: Throwable) {
                    val attempt = ++wakeInitRetryCount
                    if (sessionActive && attempt <= MAX_WAKE_INIT_RETRIES) {
                        _state.value = _state.value.copy(
                            stage = VoiceStage.STANDBY_OFFLINE_WAKEWORD,
                            statusTextDe = "Mikrofon kurz belegt – erneuter Versuch ($attempt/$MAX_WAKE_INIT_RETRIES)…"
                        )
                        scope.launch {
                            delay(3_000L)
                            if (sessionActive && !wakeTriggeredLatch.get()) {
                                startWakeWordStandby()
                            }
                        }
                    } else {
                        _state.value = _state.value.copy(
                            stage = VoiceStage.STANDBY_NEED_MODEL,
                            statusTextDe = "Wake-Word-Standby pausiert (${t.message?.take(45) ?: "Mikrofon belegt"})"
                        )
                    }
                }
            }
        }
    }

    private fun checkWakeHypothesis(jsonStr: String?, key: String) {
        if (!sessionActive || jsonStr.isNullOrBlank()) return
        val text = runCatching { JSONObject(jsonStr).optString(key) }.getOrNull().orEmpty()
        if (text.isBlank()) return
        if (GermanRadarCommandParser.isExplicitWakePhrase(text) && wakeTriggeredLatch.compareAndSet(false, true)) {
            scope.launch {
                voskMutex.withLock { stopWakeWordOnly() }
                mainHandler.post { beginStage2CommandCapture() }
            }
        }
    }

    private fun beginStage2CommandCapture() {
        listenEndChimePlayed.set(false)
        _state.value = _state.value.copy(
            stage = VoiceStage.LISTENING_COMMAND,
            statusTextDe = "Höre zu… z. B. „Mobiler Blitzer vor 100 m für 100 km/h“"
        )
        audioPlayer.playListenStartChime(currentOutputMode)

        // Small pause so the wake chime finishes before opening the command mic
        mainHandler.postDelayed({
            if (!hasRecordPermission()) return@postDelayed
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                startAndroidSpeechRecognizer()
            } else {
                startOfflineVoskCommandCapture()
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
                    // If offline/network error and Vosk model is installed, fall back seamlessly to offline Vosk
                    if (voskModelManager.getInstalledModelPath() != null &&
                        (error == SpeechRecognizer.ERROR_NETWORK ||
                            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                            error == SpeechRecognizer.ERROR_SERVER ||
                            error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
                    ) {
                        listenEndChimePlayed.set(false)
                        startOfflineVoskCommandCapture()
                    } else {
                        playListenEndChimeOnce()
                        val errorHint = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Mikrofon-Fehler (evtl. durch Auto-Bluetooth/Telefonat belegt)"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Spracherkennung kurz belegt – bitte erneut versuchen"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon-Berechtigung fehlt"
                            else -> "Keine Sprache verstanden – bitte erneut versuchen"
                        }
                        _state.value = _state.value.copy(statusTextDe = errorHint)
                        resumeStandbyIfActive()
                    }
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
                        resumeStandbyIfActive()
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
            startOfflineVoskCommandCapture()
        }
    }

    private fun startOfflineVoskCommandCapture() {
        val modelPath = voskModelManager.getInstalledModelPath()
        if (modelPath == null) {
            _state.value = _state.value.copy(
                statusTextDe = "Spracherkennung offline nicht verfügbar (Vosk-Modell fehlt)"
            )
            resumeStandbyIfActive()
            return
        }
        scope.launch {
            voskMutex.withLock {
                try {
                    val model = voskModel ?: Model(modelPath).also { voskModel = it }
                    stopVoskCommandOnly()
                    val recognizer = Recognizer(model, SAMPLE_RATE)
                    val service = SpeechService(recognizer, SAMPLE_RATE)
                    voskCommandService = service
                    service.startListening(object : RecognitionListener {
                        override fun onPartialResult(hypothesis: String?) {
                            val partial = runCatching { JSONObject(hypothesis ?: "").optString("partial") }.getOrNull()
                            if (!partial.isNullOrBlank()) {
                                _state.value = _state.value.copy(lastHeardTranscript = partial)
                            }
                        }

                        override fun onResult(hypothesis: String?) {
                            val text = runCatching { JSONObject(hypothesis ?: "").optString("text") }.getOrNull().orEmpty()
                            if (text.isNotBlank()) {
                                playListenEndChimeOnce()
                                scope.launch {
                                    voskMutex.withLock { stopVoskCommandOnly() }
                                    handleRecognizedCommandText(text, speakConfirmation = true)
                                }
                            }
                        }

                        override fun onFinalResult(hypothesis: String?) {
                            val text = runCatching { JSONObject(hypothesis ?: "").optString("text") }.getOrNull().orEmpty()
                            playListenEndChimeOnce()
                            scope.launch {
                                voskMutex.withLock { stopVoskCommandOnly() }
                                if (text.isNotBlank()) {
                                    handleRecognizedCommandText(text, speakConfirmation = true)
                                } else {
                                    resumeStandbyIfActive()
                                }
                            }
                        }

                        override fun onError(exception: Exception?) {
                            playListenEndChimeOnce()
                            scope.launch {
                                voskMutex.withLock { stopVoskCommandOnly() }
                                resumeStandbyIfActive()
                            }
                        }

                        override fun onTimeout() {
                            playListenEndChimeOnce()
                            scope.launch {
                                voskMutex.withLock { stopVoskCommandOnly() }
                                resumeStandbyIfActive()
                            }
                        }
                    }, 15_000)
                } catch (_: Throwable) {
                    resumeStandbyIfActive()
                }
            }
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
                    lastHeardTranscript = transcript,
                    statusTextDe = "Kein gültiger Befehl erkannt – nichts geändert"
                )
                delay(900L)
                resumeStandbyIfActive()
                return@launch
            }

            // Guard against duplicate delivery from Vosk result/final callbacks or an echo loop.
            val nowMs = System.currentTimeMillis()
            val signature = "${parsed.action}|${parsed.radarType}|${parsed.placement}|${parsed.speedLimitKmh}|" +
                transcript.trim().lowercase(Locale.GERMAN)
            val dedupeWindowMs = if (parsed.isDeleteCommand) 2_000L else 12_000L
            if (signature == lastHandledSignature && nowMs - lastHandledAtMs < dedupeWindowMs) {
                _state.value = _state.value.copy(
                    statusTextDe = "Befehl wurde gerade eben schon verarbeitet"
                )
                delay(700L)
                resumeStandbyIfActive()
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
                lastHeardTranscript = transcript,
                lastConfirmationDe = confirmation,
                statusTextDe = confirmation
            )

            if (speakConfirmation) {
                // Let the short listen-end chime finish before the TTS confirmation starts.
                delay(320L)
                audioPlayer.speakGerman(confirmation, currentOutputMode)
            }

            delay(2_200L)
            resumeStandbyIfActive()
        }
    }

    private fun playListenEndChimeOnce() {
        if (listenEndChimePlayed.compareAndSet(false, true)) {
            audioPlayer.playListenEndChime(currentOutputMode)
        }
    }

    private fun resumeStandbyIfActive() {
        if (sessionActive) {
            startWakeWordStandby()
        } else {
            _state.value = _state.value.copy(
                stage = VoiceStage.OFF,
                statusTextDe = "Spracheingabe bereit"
            )
        }
    }

    private fun stopWakeWordOnly() {
        runCatching {
            voskWakeService?.stop()
            voskWakeService?.shutdown()
        }
        voskWakeService = null
    }

    private fun stopVoskCommandOnly() {
        runCatching {
            voskCommandService?.stop()
            voskCommandService?.shutdown()
        }
        voskCommandService = null
    }

    companion object {
        private const val SAMPLE_RATE = 16_000.0f
        private const val MAX_WAKE_INIT_RETRIES = 5
        private const val WAKE_GRAMMAR_JSON =
            """["hey radar", "hey rada", "ey radar", "he radar", "okay radar", "ok radar", "[unk]"]"""
    }
}

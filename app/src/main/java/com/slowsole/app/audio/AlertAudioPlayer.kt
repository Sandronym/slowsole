package com.slowsole.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.slowsole.app.data.settings.AudioOutputMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

/**
 * Plays all 12 built-in warning sounds (synthesized PCM + German TTS announcements)
 * and routes audio explicitly either via car Bluetooth media/guidance or directly to
 * the phone's built-in speaker (even while connected to car Bluetooth on Samsung S24).
 */
class AlertAudioPlayer(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ttsReady: Boolean = false

    private val pendingTtsPlaybacks = HashMap<String, Pair<File, AudioOutputMode>>()

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.GERMAN
                    tts?.setSpeechRate(1.06f)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            val entry = synchronized(pendingTtsPlaybacks) {
                                pendingTtsPlaybacks.remove(utteranceId)
                            } ?: return
                            scope.launch {
                                playWavFile(entry.first, entry.second)
                                entry.first.delete()
                            }
                        }

                        @Deprecated("Deprecated in Android API")
                        override fun onError(utteranceId: String?) {
                            val entry = synchronized(pendingTtsPlaybacks) {
                                pendingTtsPlaybacks.remove(utteranceId)
                            }
                            entry?.first?.delete()
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            val entry = synchronized(pendingTtsPlaybacks) {
                                pendingTtsPlaybacks.remove(utteranceId)
                            }
                            entry?.first?.delete()
                        }
                    })
                    ttsReady = true
                }
            }
        }
    }

    fun playListenStartChime(outputMode: AudioOutputMode) {
        scope.launch {
            playPcm(AlertSoundCatalog.synthesizePcm("listen_start"), AlertSoundCatalog.SAMPLE_RATE, outputMode)
        }
    }

    fun playWakeChime(outputMode: AudioOutputMode) = playListenStartChime(outputMode)

    fun playListenEndChime(outputMode: AudioOutputMode) {
        scope.launch {
            playPcm(AlertSoundCatalog.synthesizePcm("listen_end"), AlertSoundCatalog.SAMPLE_RATE, outputMode)
        }
    }

    fun playAlertSound(
        soundId: String,
        outputMode: AudioOutputMode,
        speedLimitKmh: Int? = null,
        radarDistanceMeters: Int? = null
    ) {
        val option = AlertSoundCatalog.findById(soundId)
        if (option.isTts) {
            val text = when (option.id) {
                "tts_radar_alert" -> buildString {
                    append("Achtung, Radar")
                    if (radarDistanceMeters != null && radarDistanceMeters > 0) {
                        append(" in ")
                        append(((radarDistanceMeters + 25) / 50) * 50)
                        append(" Metern")
                    }
                    if (speedLimitKmh != null) {
                        append(", Tempo ")
                        append(speedLimitKmh)
                    }
                }
                else -> if (speedLimitKmh != null) {
                    "Tempolimit $speedLimitKmh überschritten"
                } else {
                    "Achtung, Tempolimit überschritten"
                }
            }
            speakGerman(text, outputMode)
        } else {
            scope.launch {
                val pcm = AlertSoundCatalog.synthesizePcm(option.id)
                playPcm(pcm, AlertSoundCatalog.SAMPLE_RATE, outputMode)
            }
        }
    }

    fun speakGerman(text: String, outputMode: AudioOutputMode) {
        val engine = tts
        if (engine == null || !ttsReady) {
            // Fallback tone if TTS engine isn't initialized yet
            scope.launch {
                playPcm(AlertSoundCatalog.synthesizePcm("cockpit_ding"), AlertSoundCatalog.SAMPLE_RATE, outputMode)
            }
            return
        }

        if (outputMode == AudioOutputMode.PHONE_SPEAKER) {
            // Synthesize to temp WAV and play through AudioTrack pinned to TYPE_BUILTIN_SPEAKER,
            // guaranteeing speaker playback even while Bluetooth A2DP is connected to the car stereo.
            val utteranceId = "slowsole_${UUID.randomUUID()}"
            val outFile = File(context.cacheDir, "$utteranceId.wav")
            synchronized(pendingTtsPlaybacks) {
                pendingTtsPlaybacks[utteranceId] = outFile to outputMode
            }
            val result = engine.synthesizeToFile(text, Bundle(), outFile, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                synchronized(pendingTtsPlaybacks) { pendingTtsPlaybacks.remove(utteranceId) }
                outFile.delete()
                speakDirect(engine, text)
            }
        } else {
            speakDirect(engine, text)
        }
    }

    private fun speakDirect(engine: TextToSpeech, text: String) {
        val focusReq = requestTransientFocus()
        engine.setAudioAttributes(buildAudioAttributes(AudioOutputMode.BLUETOOTH_MEDIA))
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "slowsole_direct_${System.nanoTime()}")
        scope.launch {
            kotlinx.coroutines.delay(3_500L)
            abandonFocus(focusReq)
        }
    }

    private fun playPcm(samples: ShortArray, sampleRate: Int, outputMode: AudioOutputMode) {
        if (samples.isEmpty()) return
        val focusReq = requestTransientFocus()
        var track: AudioTrack? = null
        try {
            val byteSize = samples.size * 2
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(byteSize)

            track = AudioTrack.Builder()
                .setAudioAttributes(buildAudioAttributes(outputMode))
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            if (outputMode == AudioOutputMode.PHONE_SPEAKER) {
                findBuiltinSpeaker()?.let { speaker ->
                    track.preferredDevice = speaker
                }
            }

            track.write(samples, 0, samples.size)
            track.play()
            val durationMs = ((samples.size.toLong() * 1000L) / sampleRate) + 120L
            Thread.sleep(durationMs)
        } catch (_: Throwable) {
            // Audio playback is best-effort and must never crash foreground driving service
        } finally {
            runCatching {
                track?.stop()
                track?.release()
            }
            abandonFocus(focusReq)
        }
    }

    private fun playWavFile(wavFile: File, outputMode: AudioOutputMode) {
        if (!wavFile.exists() || wavFile.length() <= 44L) return
        try {
            RandomAccessFile(wavFile, "r").use { raf ->
                val header = ByteArray(44)
                raf.readFully(header)
                val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val channels = bb.getShort(22).toInt().coerceAtLeast(1)
                val sampleRate = bb.getInt(24).coerceIn(8_000, 48_000)

                val dataLen = (wavFile.length() - 44L).toInt().coerceAtMost(4 * 1024 * 1024)
                val pcmBytes = ByteArray(dataLen)
                raf.readFully(pcmBytes)

                val channelMask = if (channels >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
                val focusReq = requestTransientFocus()
                var track: AudioTrack? = null
                try {
                    val minBuf = AudioTrack.getMinBufferSize(
                        sampleRate,
                        channelMask,
                        AudioFormat.ENCODING_PCM_16BIT
                    ).coerceAtLeast(dataLen)

                    track = AudioTrack.Builder()
                        .setAudioAttributes(buildAudioAttributes(outputMode))
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(sampleRate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(channelMask)
                                .build()
                        )
                        .setBufferSizeInBytes(minBuf)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    if (outputMode == AudioOutputMode.PHONE_SPEAKER) {
                        findBuiltinSpeaker()?.let { track.preferredDevice = it }
                    }
                    track.write(pcmBytes, 0, pcmBytes.size)
                    track.play()
                    val frameBytes = channels * 2
                    val durationMs = ((dataLen.toLong() / frameBytes) * 1000L / sampleRate) + 150L
                    Thread.sleep(durationMs.coerceIn(200L, 12_000L))
                } finally {
                    runCatching {
                        track?.stop()
                        track?.release()
                    }
                    abandonFocus(focusReq)
                }
            }
        } catch (_: Throwable) {
            // Ignore audio playback errors
        }
    }

    private fun findBuiltinSpeaker(): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    private fun buildAudioAttributes(outputMode: AudioOutputMode): AudioAttributes {
        val usage = if (outputMode == AudioOutputMode.PHONE_SPEAKER) {
            AudioAttributes.USAGE_ALARM
        } else {
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    private fun requestTransientFocus(): AudioFocusRequest {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(buildAudioAttributes(AudioOutputMode.BLUETOOTH_MEDIA))
            .build()
        runCatching { audioManager.requestAudioFocus(req) }
        return req
    }

    private fun abandonFocus(req: AudioFocusRequest) {
        runCatching { audioManager.abandonAudioFocusRequest(req) }
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
            tts = null
            ttsReady = false
        }
    }
}

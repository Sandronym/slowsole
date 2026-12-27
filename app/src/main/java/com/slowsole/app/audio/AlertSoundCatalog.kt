package com.slowsole.app.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class SoundUrgency(val displayNameDe: String) {
    SUBTLE("Sehr dezent (Stufe 1)"),
    MODERATE("Klarer Hinweis"),
    URGENT("Deutlicher Radar-Alarm (Stufe 2)"),
    VOICE("Deutsche Sprachansage")
}

data class AlertSoundOption(
    val id: String,
    val titleDe: String,
    val descriptionDe: String,
    val urgency: SoundUrgency,
    val isTts: Boolean = false
)

/**
 * 12 clearly distinct built-in warning sounds & German voice announcements
 * ranging from ultra-subtle clicks (Stage 1) to unmistakable radar alarms (Stage 2).
 */
object AlertSoundCatalog {
    const val SAMPLE_RATE = 22_050

    val options: List<AlertSoundOption> = listOf(
        AlertSoundOption(
            id = "soft_tick",
            titleDe = "1. Sanfter Holzklick",
            descriptionDe = "Ultrakurzer, sehr leiser Impuls – stört weder Musik noch Gespräch",
            urgency = SoundUrgency.SUBTLE
        ),
        AlertSoundOption(
            id = "gentle_drop",
            titleDe = "2. Wassertropfen",
            descriptionDe = "Weich ansteigender Mini-Ton (520 → 680 Hz)",
            urgency = SoundUrgency.SUBTLE
        ),
        AlertSoundOption(
            id = "whisper_chime",
            titleDe = "3. Leiser Glockenklang",
            descriptionDe = "Dezenter warmer Zweiklang mit weichem Ausklang",
            urgency = SoundUrgency.SUBTLE
        ),
        AlertSoundOption(
            id = "soft_double_pip",
            titleDe = "4. Dezenter Doppel-Pip",
            descriptionDe = "Zwei sanfte kurze 740-Hz-Töne",
            urgency = SoundUrgency.SUBTLE
        ),
        AlertSoundOption(
            id = "warm_marimba",
            titleDe = "5. Marimba-Hinweis",
            descriptionDe = "Freundlicher absteigender Dreiklang (C5 → G4)",
            urgency = SoundUrgency.MODERATE
        ),
        AlertSoundOption(
            id = "cockpit_ding",
            titleDe = "6. Cockpit-Gong",
            descriptionDe = "Klassischer Auto-/Flugzeug-Gong (880 Hz mit Oberton)",
            urgency = SoundUrgency.MODERATE
        ),
        AlertSoundOption(
            id = "sonar_ping",
            titleDe = "7. Sonar-Ping",
            descriptionDe = "Prägnanter 1180-Hz-Radar-Ping mit Echo",
            urgency = SoundUrgency.MODERATE
        ),
        AlertSoundOption(
            id = "radar_dual_alarm",
            titleDe = "8. Radar-Doppelalarm",
            descriptionDe = "Deutlicher zweistufiger Hochton-Alarm (1320 / 1760 Hz)",
            urgency = SoundUrgency.URGENT
        ),
        AlertSoundOption(
            id = "urgent_triple_beep",
            titleDe = "9. Dreifach-Warnsignal",
            descriptionDe = "Drei schnelle, klare 1650-Hz-Warnimpulse",
            urgency = SoundUrgency.URGENT
        ),
        AlertSoundOption(
            id = "siren_pulse",
            titleDe = "10. Radar-Sirenenpuls",
            descriptionDe = "Unüberhörbarer modulierter Frequenz-Sweep (900 ↔ 1850 Hz)",
            urgency = SoundUrgency.URGENT
        ),
        AlertSoundOption(
            id = "tts_speed_hint",
            titleDe = "11. Sprache: Tempolimit",
            descriptionDe = "Deutsche Sprachansage: „Tempolimit überschritten“",
            urgency = SoundUrgency.VOICE,
            isTts = true
        ),
        AlertSoundOption(
            id = "tts_radar_alert",
            titleDe = "12. Sprache: Radar-Warnung",
            descriptionDe = "Deutsche Sprachansage mit Entfernung & Tempolimit",
            urgency = SoundUrgency.VOICE,
            isTts = true
        )
    )

    fun findById(id: String): AlertSoundOption =
        options.firstOrNull { it.id == id } ?: options.first()

    /**
     * Synthesizes a short 16-bit mono PCM buffer for any non-TTS sound ID (plus wake chime).
     */
    fun synthesizePcm(soundId: String): ShortArray = when (soundId) {
        "listen_start", "wake_chime" -> concat(
            harmonicChord(doubleArrayOf(523.25, 1046.5), durationMs = 140, volume = 0.24, decay = 9.0),
            silence(25),
            harmonicChord(doubleArrayOf(659.25, 1318.5), durationMs = 240, volume = 0.22, decay = 7.0)
        )
        "listen_end" -> concat(
            harmonicChord(doubleArrayOf(587.33, 1174.66), durationMs = 140, volume = 0.20, decay = 9.0),
            silence(25),
            harmonicChord(doubleArrayOf(440.0, 880.0), durationMs = 240, volume = 0.18, decay = 7.0)
        )
        "soft_tick" -> dampedClick(freqHz = 620.0, durationMs = 75, volume = 0.24)
        "gentle_drop" -> sweep(startHz = 520.0, endHz = 700.0, durationMs = 150, volume = 0.26)
        "whisper_chime" -> harmonicChord(doubleArrayOf(659.25, 987.77), durationMs = 260, volume = 0.24, decay = 7.0)
        "soft_double_pip" -> concat(
            tone(740.0, 70, 0.26),
            silence(65),
            tone(740.0, 70, 0.26)
        )
        "warm_marimba" -> concat(
            harmonicChord(doubleArrayOf(523.25, 1046.5), durationMs = 130, volume = 0.36, decay = 10.0),
            silence(25),
            harmonicChord(doubleArrayOf(392.0, 784.0), durationMs = 180, volume = 0.34, decay = 8.0)
        )
        "cockpit_ding" -> harmonicChord(doubleArrayOf(880.0, 1760.0, 2640.0), durationMs = 420, volume = 0.42, decay = 5.5)
        "sonar_ping" -> concat(
            harmonicChord(doubleArrayOf(1180.0, 2360.0), durationMs = 220, volume = 0.48, decay = 7.0),
            silence(90),
            harmonicChord(doubleArrayOf(1180.0), durationMs = 180, volume = 0.22, decay = 8.0)
        )
        "radar_dual_alarm" -> concat(
            squareBlendedTone(1320.0, 140, 0.72),
            silence(55),
            squareBlendedTone(1760.0, 180, 0.78),
            silence(80),
            squareBlendedTone(1320.0, 140, 0.72),
            silence(55),
            squareBlendedTone(1760.0, 210, 0.80)
        )
        "urgent_triple_beep" -> concat(
            squareBlendedTone(1650.0, 110, 0.76),
            silence(60),
            squareBlendedTone(1650.0, 110, 0.78),
            silence(60),
            squareBlendedTone(1950.0, 200, 0.84)
        )
        "siren_pulse" -> concat(
            sweep(900.0, 1850.0, 220, 0.78),
            sweep(1850.0, 950.0, 200, 0.74),
            sweep(950.0, 1900.0, 240, 0.82)
        )
        else -> tone(880.0, 150, 0.35)
    }

    private fun tone(freqHz: Double, durationMs: Int, volume: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = envelope(i, count)
            val s = sin(2.0 * PI * freqHz * t) * volume * env
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun squareBlendedTone(freqHz: Double, durationMs: Int, volume: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = envelope(i, count)
            val fundamental = sin(2.0 * PI * freqHz * t)
            val thirdHarmonic = 0.30 * sin(2.0 * PI * freqHz * 3.0 * t)
            val s = (fundamental * 0.75 + thirdHarmonic) * volume * env
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun dampedClick(freqHz: Double, durationMs: Int, volume: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val decay = exp(-t * 48.0)
            val attack = (i.toDouble() / 40.0).coerceAtMost(1.0)
            val s = sin(2.0 * PI * freqHz * t) * volume * decay * attack
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun sweep(startHz: Double, endHz: Double, durationMs: Int, volume: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val progress = i.toDouble() / count.coerceAtLeast(1)
            val freq = startHz + (endHz - startHz) * progress
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = envelope(i, count)
            val s = sin(phase) * volume * env
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun harmonicChord(freqs: DoubleArray, durationMs: Int, volume: Double, decay: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        val norm = freqs.size.toDouble().coerceAtLeast(1.0)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for (idx in freqs.indices) {
                val weight = 1.0 / (idx + 1.0)
                sum += sin(2.0 * PI * freqs[idx] * t) * weight
            }
            val env = exp(-t * decay) * (i.toDouble() / 80.0).coerceAtMost(1.0)
            val s = (sum / norm) * volume * env
            out[i] = (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun silence(durationMs: Int): ShortArray = ShortArray((SAMPLE_RATE * durationMs) / 1000)

    private fun envelope(index: Int, total: Int): Double {
        val fadeSamples = (SAMPLE_RATE * 0.008).toInt().coerceAtMost(total / 3).coerceAtLeast(1)
        return when {
            index < fadeSamples -> index.toDouble() / fadeSamples
            index > total - fadeSamples -> (total - index).toDouble().coerceAtLeast(0.0) / fadeSamples
            else -> 1.0
        }
    }

    private fun concat(vararg parts: ShortArray): ShortArray {
        val total = parts.sumOf { it.size }
        val result = ShortArray(total)
        var offset = 0
        for (p in parts) {
            p.copyInto(result, offset)
            offset += p.size
        }
        return result
    }
}

package com.slowsole.app.domain.voice

import com.slowsole.app.domain.model.RadarType
import java.util.Locale

sealed class RadarPlacementOffset {
    data object Here : RadarPlacementOffset()
    data class BehindMeters(val meters: Double) : RadarPlacementOffset()
    data class AheadMeters(val meters: Double) : RadarPlacementOffset()
}

enum class RadarCommandAction(val deleteCount: Int = 0) {
    REPORT(0),
    DELETE_LAST(1),
    DELETE_LAST_TWO(2);

    val isDelete: Boolean get() = deleteCount > 0
}

data class ParsedRadarCommand(
    val rawTranscript: String,
    val radarType: RadarType,
    val placement: RadarPlacementOffset,
    val speedLimitKmh: Int?,
    val recognizedKeywords: Boolean,
    /** True only when the text really contains a radar report with at least one concrete detail. */
    val isPlausibleRadarReport: Boolean = false,
    val action: RadarCommandAction = RadarCommandAction.REPORT
) {
    val isDeleteCommand: Boolean get() = action.isDelete

    /** A command the voice pipeline may execute: either a plausible report or a valid delete command. */
    val isExecutableCommand: Boolean get() = isDeleteCommand || isPlausibleRadarReport

    fun buildDeleteConfirmation(deletedCount: Int): String {
        val requested = action.deleteCount.coerceAtLeast(1)
        return when {
            deletedCount <= 0 ->
                "Kein eigener Blitzer-Eintrag vorhanden – nichts gelöscht."
            deletedCount == 1 && requested == 1 ->
                "Letzter Blitzer-Eintrag gelöscht."
            deletedCount == 1 ->
                "Nur ein eigener Eintrag vorhanden – dieser wurde gelöscht."
            else ->
                "Die letzten $deletedCount Blitzer-Einträge gelöscht."
        }
    }

    fun buildGermanConfirmation(effectiveSpeedLimitKmh: Int?, osmUploadEnabled: Boolean = true): String {
        val typeText = when (radarType) {
            RadarType.MOBILE -> "Mobiler Blitzer"
            RadarType.FIXED -> "Fester Blitzer"
            RadarType.RED_LIGHT -> "Ampelblitzer"
            RadarType.SECTION_CONTROL -> "Streckenradar"
        }
        val posText = when (val p = placement) {
            is RadarPlacementOffset.Here -> "an deiner aktuellen Position"
            is RadarPlacementOffset.BehindMeters -> "${p.meters.toInt()} Meter zurück"
            is RadarPlacementOffset.AheadMeters -> "${p.meters.toInt()} Meter voraus"
        }
        val speedText = effectiveSpeedLimitKmh?.let { " für Tempo $it" } ?: ""
        val ttlText = when {
            radarType == RadarType.MOBILE -> ". Gültig für 24 Stunden."
            osmUploadEnabled -> ". Lokal aktiv und an OpenStreetMap übermittelt."
            else -> "."
        }
        return "$typeText $posText$speedText gespeichert$ttlText"
    }
}

/**
 * Natural German speech-command parser for "Hey Radar ..." radar reports.
 * Handles real-world speech recognition variations such as:
 * "hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh"
 */
object GermanRadarCommandParser {

    private val wakePrefixRegex = Regex(
        """^\s*(?:hey|he|ey|ok|okay|hallo)?\s*(?:radar|rada|rader|radarfalle)\b[,:;.!?\s]*""",
        RegexOption.IGNORE_CASE
    )

    private val approxFillerRegex = Regex(
        """\b(?:ca\.?|circa|zirka|etwa|ungefähr|ungefaehr|rund)\s+(?=\d|ein|zwei|drei|vier|fünf|fuenf|hundert|halben)""",
        RegexOption.IGNORE_CASE
    )
    private val bareNumberRegex = Regex("""(?<![\d.,])(\d{2,3})(?![\d.,])""")

    private val numberWords: List<Pair<Regex, String>> = listOf(
        Regex("""\beinhundertzwanzig\b""") to "120",
        Regex("""\bhundertzwanzig\b""") to "120",
        Regex("""\bhundertdreißig\b|\bhundertdreissig\b""") to "130",
        Regex("""\bhundertzehn\b""") to "110",
        Regex("""\bzweihundertfünfzig\b|\bzweihundertfuenfzig\b""") to "250",
        Regex("""\bdreihundert\b""") to "300",
        Regex("""\bvierhundert\b""") to "400",
        Regex("""\bfünfhundert\b|\bfuenfhundert\b""") to "500",
        Regex("""\bzweihundert\b""") to "200",
        Regex("""\beinhundert\b|\bhundert\b""") to "100",
        Regex("""\bneunzig\b""") to "90",
        Regex("""\bachtzig\b""") to "80",
        Regex("""\bsiebzig\b""") to "70",
        Regex("""\bsechzig\b""") to "60",
        Regex("""\bfünfzig\b|\bfuenfzig\b""") to "50",
        Regex("""\bvierzig\b""") to "40",
        Regex("""\bdreißig\b|\bdreissig\b""") to "30",
        Regex("""\bzwanzig\b""") to "20",
        Regex("""\bzehn\b""") to "10",
        Regex("""\b(?:einem|einen|ein)\s+halben\s+kilometer\b|\bhalber\s+kilometer\b|\bhalben\s+kilometer\b""") to "500 meter",
        Regex("""\b(?:einem|einen|ein)\s+kilometer\b""") to "1000 meter"
    )

    private val behindDistanceRegex = Regex(
        """(?:vor|zurück|hinter\s+mir(?:\s+vor)?|gerade\s+vor)\s*(\d+(?:[.,]\d+)?)\s*(?:m\b|meter[n]?|km\b|kilometer[n]?)""",
        RegexOption.IGNORE_CASE
    )
    private val behindTrailingRegex = Regex(
        """(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)\s*(?:zurück|hinter\s+mir|vorbei|her)""",
        RegexOption.IGNORE_CASE
    )
    private val aheadDistanceRegex = Regex(
        """(?:in|nach|voraus\s+in)\s*(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)""",
        RegexOption.IGNORE_CASE
    )
    private val aheadTrailingRegex = Regex(
        """(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)\s*(?:voraus|vor\s+mir|vor\s+uns|entfernt)""",
        RegexOption.IGNORE_CASE
    )
    private val genericDistanceRegex = Regex(
        """(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)(?!\s*/\s*h)""",
        RegexOption.IGNORE_CASE
    )

    // Speed limit patterns (tolerant to ASR misrecognitions like "kmh", "km h", "gramm aha")
    private val explicitSpeedPatterns = listOf(
        Regex("""(?:für|fuer|bei|tempo|limit|max|erlaubt|zone|mit)\s*(\d{2,3})\s*(?:km\s*/?\s*h|kmh|ka\s*em\s*ha|stundenkilometer|kilometer[n]?\s+pro\s+stunde[n]?|gramm\s*aha|er)?\b""", RegexOption.IGNORE_CASE),
        Regex("""(\d{2,3})\s*(?:km\s*/?\s*h|kmh|ka\s*em\s*ha|stundenkilometer|kilometer[n]?\s+pro\s+stunde[n]?|gramm\s*aha)\b""", RegexOption.IGNORE_CASE),
        Regex("""(\d{2,3})\s*er\s*(?:zone|limit|blitzer|radar|schild)""", RegexOption.IGNORE_CASE)
    )

    private val radarObjectRegex = Regex(
        """\b(?:blitzer\w*|radar\w*|ampel\w*|rotlicht\w*|stativ\w*|anhänger\w*|anhaenger\w*|laser\w*|streckenradar\w*|abschnittskontrolle\w*|section\s*control|säule\w*|saeule\w*|starenkasten\w*|messstelle\w*|messung\w*|kontrolle\w*|kamera\w*|mobil\w*|fest\w*|stationär\w*|stationaer\w*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val explicitTypeRegex = Regex(
        """\b(?:ampel\w*|rotlicht\w*|streckenradar|section\s*control|abschnittskontrolle|mobil\w*|anhänger|anhaenger|stativ\w*|laser|polizei|blitzanhänger|temporär\w*|caddy|fest\w*|stationär\w*|stationaer\w*|säule|saeule|starenkasten|dauerhaft|fix\w*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val hereDetailRegex = Regex(
        """\b(?:hier|jetzt|vorne|vor\s+mir|vor\s+uns|voraus)\b""",
        RegexOption.IGNORE_CASE
    )

    private val passedByRegex = Regex(
        """vorbei\s*gefahren|gerade\s+vorbei|daran\s+vorbei|dran\s+vorbei|passiert|hinter\s+mir|zurück""",
        RegexOption.IGNORE_CASE
    )

    private val deleteVerbRegex = Regex(
        """\b(?:lösch\w*|loesch\w*|entfern\w*|delete\w*|vergiss\w*|vergessen|löschen|entferne)\b""",
        RegexOption.IGNORE_CASE
    )
    private val deleteObjectRegex = Regex(
        """\b(?:radar\w*|rada\w*|rader|blitzer\w*|eintrag\w*|einträge|eintraege|meldung\w*|markierung\w*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val deleteTwoRegex = Regex(
        """\b(?:zwei|zwo|2|beide[n]?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val deleteLastRegex = Regex(
        """\b(?:letzte\w*|vorletzte\w*|zuletzt\w*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val aheadHintRegex = Regex(
        """voraus|vor\s+mir|vor\s+uns|kommt\s+gleich|gleich\s+kommt""",
        RegexOption.IGNORE_CASE
    )

    fun isWakeWordPresent(transcript: String): Boolean {
        val norm = transcript.lowercase(Locale.GERMAN)
        return Regex("""\b(?:hey|he|ey|ok|okay|hallo)?\s*(?:radar|rada|rader)\b""").containsMatchIn(norm)
    }

    /**
     * Strict wake check for the always-listening Vosk standby: requires an explicit wake prefix
     * so ambient speech saying just "Radar" does not start command capture.
     */
    fun isExplicitWakePhrase(transcript: String): Boolean {
        val norm = transcript.lowercase(Locale.GERMAN)
        return Regex("""\b(?:hey|he|ey|ok|okay|hallo)\s+(?:radar|rada|rader)\b""").containsMatchIn(norm)
    }

    fun parse(
        rawTranscript: String,
        defaultType: RadarType = RadarType.MOBILE
    ): ParsedRadarCommand {
        var text = rawTranscript.trim().lowercase(Locale.GERMAN)
        val hasWakeOrRadarWord = isWakeWordPresent(text) ||
            text.contains("blitzer") || text.contains("ampel") || text.contains("stativ") ||
            text.contains("anhänger") || text.contains("anhaenger")

        // Strip leading wake phrase ("hey radar", "hey rada", etc.)
        text = wakePrefixRegex.replace(text, "").trim()

        // Delete commands: "Hey Radar lösche den letzten Radar/Blitzer" or "lösche die letzten beiden Einträge"
        if (deleteVerbRegex.containsMatchIn(text) &&
            (deleteObjectRegex.containsMatchIn(text) || deleteLastRegex.containsMatchIn(text) || deleteTwoRegex.containsMatchIn(text))
        ) {
            val action = if (deleteTwoRegex.containsMatchIn(text)) {
                RadarCommandAction.DELETE_LAST_TWO
            } else {
                RadarCommandAction.DELETE_LAST
            }
            return ParsedRadarCommand(
                rawTranscript = rawTranscript.trim(),
                radarType = defaultType,
                placement = RadarPlacementOffset.Here,
                speedLimitKmh = null,
                recognizedKeywords = true,
                isPlausibleRadarReport = false,
                action = action
            )
        }

        val hasRadarObject = radarObjectRegex.containsMatchIn(text)
        val hasExplicitType = explicitTypeRegex.containsMatchIn(text)
        val hasHereDetail = hereDetailRegex.containsMatchIn(text)

        // Drop filler words before numbers: "vor ca. 200 m" -> "vor 200 m"
        text = approxFillerRegex.replace(text, "")

        // Normalize common German number words
        for ((regex, replacement) in numberWords) {
            text = regex.replace(text, replacement)
        }

        // Normalize "km/h" / "gramm aha" ASR mistakes before extracting distance vs speed
        val radarType = detectRadarType(text, defaultType)
        val (placement, distanceMatchRange) = detectPlacement(text)
        val speedLimit = detectSpeedLimit(text, distanceMatchRange)

        val recognized = hasWakeOrRadarWord ||
            speedLimit != null ||
            placement !is RadarPlacementOffset.Here ||
            text.contains("hier") ||
            text.contains("jetzt")

        val hasConcreteDetail = hasExplicitType ||
            placement !is RadarPlacementOffset.Here ||
            speedLimit != null ||
            hasHereDetail
        val plausible = hasRadarObject && hasConcreteDetail

        return ParsedRadarCommand(
            rawTranscript = rawTranscript.trim(),
            radarType = radarType,
            placement = placement,
            speedLimitKmh = speedLimit,
            recognizedKeywords = recognized,
            isPlausibleRadarReport = plausible
        )
    }

    private fun detectRadarType(text: String, defaultType: RadarType): RadarType {
        return when {
            Regex("""\b(?:ampel|rotlicht|ampelblitzer)\b""").containsMatchIn(text) -> RadarType.RED_LIGHT
            Regex("""\b(?:streckenradar|section\s*control|abschnittskontrolle)\b""").containsMatchIn(text) -> RadarType.SECTION_CONTROL
            Regex("""\b(?:mobil\w*|anhänger|anhaenger|stativ|laser|polizei|blitzanhänger|temporär\w*|caddy|auto)\b""").containsMatchIn(text) -> RadarType.MOBILE
            Regex("""\b(?:fest\w*|stationär\w*|stationaer\w*|säule|saeule|starenkasten|dauerhaft|fix\w*)\b""").containsMatchIn(text) -> RadarType.FIXED
            else -> defaultType
        }
    }

    private fun detectPlacement(text: String): Pair<RadarPlacementOffset, IntRange?> {
        // Explicit "vor 100 m" or "100 m zurück" -> behind
        behindDistanceRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.value)
            return RadarPlacementOffset.BehindMeters(meters) to match.range
        }
        behindTrailingRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2])
            return RadarPlacementOffset.BehindMeters(meters) to match.range
        }

        // Explicit "in 100 m" or "100 m voraus" -> ahead
        aheadDistanceRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2])
            return RadarPlacementOffset.AheadMeters(meters) to match.range
        }
        aheadTrailingRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2])
            return RadarPlacementOffset.AheadMeters(meters) to match.range
        }

        // Generic distance without preposition -> infer direction from context words
        genericDistanceRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2])
            val offset = when {
                passedByRegex.containsMatchIn(text) -> RadarPlacementOffset.BehindMeters(meters)
                aheadHintRegex.containsMatchIn(text) -> RadarPlacementOffset.AheadMeters(meters)
                else -> RadarPlacementOffset.BehindMeters(meters)
            }
            return offset to match.range
        }

        // No explicit distance, check "gerade vorbeigefahren" -> default 50 m behind
        if (passedByRegex.containsMatchIn(text)) {
            return RadarPlacementOffset.BehindMeters(50.0) to null
        }

        return RadarPlacementOffset.Here to null
    }

    private fun parseMeters(valueStr: String, unitHint: String): Double {
        val raw = valueStr.replace(',', '.').toDoubleOrNull() ?: 0.0
        val isKm = Regex("""\bkm\b|kilometer""", RegexOption.IGNORE_CASE).containsMatchIn(unitHint) &&
            !Regex("""km\s*/?\s*h|kmh""", RegexOption.IGNORE_CASE).containsMatchIn(unitHint)
        val meters = if (isKm) raw * 1000.0 else raw
        return meters.coerceIn(5.0, 2_000.0)
    }

    private fun detectSpeedLimit(text: String, distanceMatchRange: IntRange?): Int? {
        // Mask out distance substring so "vor 100 m" isn't accidentally matched as a speed limit
        val cleaned = if (distanceMatchRange != null) {
            buildString {
                append(text.substring(0, distanceMatchRange.first))
                append(" ".repeat(distanceMatchRange.last - distanceMatchRange.first + 1))
                append(text.substring(distanceMatchRange.last + 1))
            }
        } else {
            text
        }

        for (pattern in explicitSpeedPatterns) {
            val match = pattern.find(cleaned)
            if (match != null) {
                val value = match.groupValues[1].toIntOrNull()
                if (value != null && value in 10..200) {
                    return value
                }
            }
        }
        // Bare number fallback ("mobiler Blitzer hier 100"): exactly one leftover number in 10..200
        val bare = bareNumberRegex.findAll(cleaned).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        if (bare.size == 1 && bare[0] in 10..200) return bare[0]
        return null
    }
}

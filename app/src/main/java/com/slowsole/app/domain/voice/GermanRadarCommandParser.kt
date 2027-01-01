package com.slowsole.app.domain.voice

import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import java.util.Locale

sealed class RadarPlacementOffset {
    data object Here : RadarPlacementOffset()
    data class BehindMeters(val meters: Double) : RadarPlacementOffset()
    data class AheadMeters(val meters: Double) : RadarPlacementOffset()
}

enum class RadarCommandAction(val deleteCount: Int = 0) {
    REPORT(0),
    DELETE_LAST(1),
    DELETE_LAST_TWO(2),
    REPORT_SPEED_ZONE(0),
    DELETE_SPEED_ZONE(1);

    val isDelete: Boolean get() = this == DELETE_LAST || this == DELETE_LAST_TWO
    val isSpeedZone: Boolean get() = this == REPORT_SPEED_ZONE || this == DELETE_SPEED_ZONE
}

data class ParsedRadarCommand(
    val rawTranscript: String,
    val radarType: RadarType,
    val placement: RadarPlacementOffset,
    val speedLimitKmh: Int?,
    val recognizedKeywords: Boolean,
    /** True only when the text really contains a radar report with at least one concrete detail. */
    val isPlausibleRadarReport: Boolean = false,
    val action: RadarCommandAction = RadarCommandAction.REPORT,
    val speedZoneKind: SpeedLimitZoneKind? = null,
    val zoneLengthMeters: Double? = null
) {
    val isDeleteCommand: Boolean get() = action.isDelete
    val isSpeedZoneReport: Boolean get() = action == RadarCommandAction.REPORT_SPEED_ZONE
    val isSpeedZoneDelete: Boolean get() = action == RadarCommandAction.DELETE_SPEED_ZONE
    val isSpeedZoneCommand: Boolean get() = action.isSpeedZone

    /** A command the pipeline may execute: radar report/delete or speed-limit zone report/delete. */
    val isExecutableCommand: Boolean
        get() = isDeleteCommand || isPlausibleRadarReport || isSpeedZoneDelete ||
            (isSpeedZoneReport && speedLimitKmh != null && speedZoneKind != null)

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

    fun buildSpeedZoneDeleteConfirmation(deletedCount: Int): String {
        return when {
            deletedCount <= 0 -> "Keine aktive Baustelle oder Schild-Korrektur vorhanden."
            deletedCount == 1 -> "Tempolimit-Eintrag beendet und gelöscht."
            else -> "$deletedCount Tempolimit-Einträge beendet und gelöscht."
        }
    }

    fun buildSpeedZoneConfirmation(
        effectiveLimitKmh: Int,
        effectiveLengthMeters: Double,
        osmUploadEnabled: Boolean = false
    ): String {
        val kind = speedZoneKind ?: SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
        val lengthText = if (effectiveLengthMeters >= 1000.0) {
            val km = effectiveLengthMeters / 1000.0
            val formatted = if (km % 1.0 == 0.0) "${km.toInt()}" else String.format(Locale.GERMAN, "%.1f", km)
            "$formatted Kilometer"
        } else {
            "${effectiveLengthMeters.toInt()} Meter"
        }
        val posText = when (val p = placement) {
            is RadarPlacementOffset.Here -> "ab hier"
            is RadarPlacementOffset.BehindMeters -> "ab ${p.meters.toInt()} Meter früher"
            is RadarPlacementOffset.AheadMeters -> "in ${p.meters.toInt()} Metern"
        }
        return when (kind) {
            SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION ->
                "Baustelle Tempo $effectiveLimitKmh $posText für $lengthText aktiviert."
            SpeedLimitZoneKind.FIXED_CORRECTION -> {
                val osmPart = if (osmUploadEnabled) " und an OpenStreetMap gemeldet." else "."
                "Schild-Korrektur Tempo $effectiveLimitKmh $posText für $lengthText gespeichert$osmPart"
            }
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
        val suffix = when {
            radarType == RadarType.MOBILE -> "."
            osmUploadEnabled -> ". Lokal aktiv und an OpenStreetMap übermittelt."
            else -> "."
        }
        return "$typeText $posText$speedText gespeichert$suffix"
    }
}

/**
 * Natural German command parser for SlowSole (Calendar Bridge, AppFunctions, Demo, Deep-Links).
 * Supports:
 * - Speed cameras (mobile 24h / fixed / red-light / section control) + delete last 1-2
 * - Temporary construction speed limits ("Baustelle 80 für 2 km", "Baustelle Ende")
 * - Permanent speed-sign corrections ("Schild 70 beginnt 200 m früher", "Fester 80er ab hier")
 */
object GermanRadarCommandParser {

    private val slowSolePrefixRegex = Regex(
        """^\s*(?:\[\s*slow\s*sole\s*\]|slow\s*sole\s*[:\-–—]?)\s*""",
        RegexOption.IGNORE_CASE
    )

    private val assistantPrefixRegex = Regex(
        """^\s*(?:hey|he|ey|ok|okay|hallo)\s+(?:google|gemini)\b[,:;.!?\s]*(?:(?:im\s+)?@?samsung\s*kalender\b[,:;.!?\-\s]*)?""",
        RegexOption.IGNORE_CASE
    )

    private val samsungCalendarInlinePrefixRegex = Regex(
        """^[\s\-–—:•|]*@?samsung\s*kalender[\s\-–—:•|]*""",
        RegexOption.IGNORE_CASE
    )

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
        Regex("""\b(?:einem|einen|ein)\s+kilometer\b""") to "1000 meter",
        Regex("""\bzwei\s+kilometer[n]?\b""") to "2 kilometer",
        Regex("""\bdrei\s+kilometer[n]?\b""") to "3 kilometer",
        Regex("""\bvier\s+kilometer[n]?\b""") to "4 kilometer",
        Regex("""\bfünf\s+kilometer[n]?\b|\bfuenf\s+kilometer[n]?\b""") to "5 kilometer"
    )

    private val behindDistanceRegex = Regex(
        """(?:vor|zurück|hinter\s+mir(?:\s+vor)?|gerade\s+vor|schon\s+vor)\s*(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)""",
        RegexOption.IGNORE_CASE
    )
    private val behindTrailingRegex = Regex(
        """(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)\s*(?:zurück|hinter\s+mir|vorbei|her|früher|frueher|eher)""",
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

    // Zone length patterns ("für 2 km", "über 500 m", "auf 1,5 km", "2 km lang", "länge 800 m")
    private val zoneLengthExplicitRegex = Regex(
        """(?:für|fuer|über|ueber|auf|länge|laenge|strecke|distanz)\s*(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)(?!\s*/\s*h)""",
        RegexOption.IGNORE_CASE
    )
    private val zoneLengthTrailingRegex = Regex(
        """(\d+(?:[.,]\d+)?)\s*(m\b|meter[n]?|km\b|kilometer[n]?)\s*(?:lang\w*|strecke|weit)(?!\s*/\s*h)""",
        RegexOption.IGNORE_CASE
    )

    // Speed limit patterns (tolerant to ASR misrecognitions like "kmh", "km h", "gramm aha")
    private val explicitSpeedPatterns = listOf(
        Regex("""(?:für|fuer|bei|tempo|limit|max|erlaubt|zone|mit|auf|schild|baustelle)\s*(\d{2,3})\s*(?:km\s*/?\s*h|kmh|ka\s*em\s*ha|stundenkilometer|kilometer[n]?\s+pro\s+stunde[n]?|gramm\s*aha|er)?\b""", RegexOption.IGNORE_CASE),
        Regex("""(\d{2,3})\s*(?:km\s*/?\s*h|kmh|ka\s*em\s*ha|stundenkilometer|kilometer[n]?\s+pro\s+stunde[n]?|gramm\s*aha)\b""", RegexOption.IGNORE_CASE),
        Regex("""(\d{2,3})\s*er\b""", RegexOption.IGNORE_CASE)
    )

    private val cameraOnlyObjectRegex = Regex(
        """\b(?:blitzer\w*|radar\w*|ampel\w*|rotlicht\w*|stativ\w*|anhänger\w*|anhaenger\w*|laser\w*|streckenradar\w*|abschnittskontrolle\w*|section\s*control|säule\w*|saeule\w*|starenkasten\w*|messstelle\w*|messung\w*|kontrolle\w*|kamera\w*)\b""",
        RegexOption.IGNORE_CASE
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

    private val constructionKeywordRegex = Regex(
        """\b(?:baustelle\w*|tagesbaustelle\w*|wanderbaustelle\w*|temporär\w*|temporaer\w*|vorübergehend\w*|voruebergehend\w*|zeitweise|kurzzeitig)\b""",
        RegexOption.IGNORE_CASE
    )
    private val speedZoneGenericKeywordRegex = Regex(
        """\b(?:schild\w*|tempolimit\w*|geschwindigkeitsbeschränkung\w*|geschwindigkeitsbeschraenkung\w*|beschränkung\w*|beschraenkung\w*|begrenzung\w*|limit|korrektur\w*|korrigier\w*|verbesser\w*|zone)\b""",
        RegexOption.IGNORE_CASE
    )
    private val fixedCorrectionHintRegex = Regex(
        """\b(?:fest\w*|fix\w*|dauerhaft|korrektur\w*|korrigier\w*|verbesser\w*|früher|frueher|eher|beginnt|fängt\s+an|faengt\s+an|schild\w*|osm|permanent\w*|ab\s+hier)\b""",
        RegexOption.IGNORE_CASE
    )
    private val endZoneVerbRegex = Regex(
        """\b(?:ende|beende\w*|aufgehoben|aufheben|vorbei|weg|fertig)\b""",
        RegexOption.IGNORE_CASE
    )

    private val passedByRegex = Regex(
        """vorbei\s*gefahren|gerade\s+vorbei|daran\s+vorbei|dran\s+vorbei|passiert|hinter\s+mir|zurück|früher|frueher""",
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
        return Regex("""\b(?:hey|he|ey|ok|okay|hallo)?\s*(?:radar|rada|rader|blitzer|baustelle|tempolimit|schild)\b""").containsMatchIn(norm)
    }

    /**
     * Explicit wake phrase check (e.g. "Hey Radar ...", "Hey Blitzer ...").
     */
    fun isExplicitWakePhrase(transcript: String): Boolean {
        val norm = transcript.lowercase(Locale.GERMAN)
        return Regex("""\b(?:hey|he|ey|ok|okay|hallo)\s+(?:radar|rada|rader|blitzer)\b""").containsMatchIn(norm)
    }

    fun parse(
        rawTranscript: String,
        defaultType: RadarType = RadarType.MOBILE
    ): ParsedRadarCommand {
        var text = rawTranscript.trim().lowercase(Locale.GERMAN)
        text = slowSolePrefixRegex.replace(text, "").trim()
        text = samsungCalendarInlinePrefixRegex.replace(text, "").trim()
        text = assistantPrefixRegex.replace(text, "").trim()
        text = slowSolePrefixRegex.replace(text, "").trim()
        text = samsungCalendarInlinePrefixRegex.replace(text, "").trim()

        val hasWakeOrRadarWord = isWakeWordPresent(text) ||
            text.contains("blitzer") || text.contains("ampel") || text.contains("stativ") ||
            text.contains("anhänger") || text.contains("anhaenger")

        // Strip leading wake phrase ("hey radar", "hey rada", etc.)
        text = wakePrefixRegex.replace(text, "").trim()

        // Drop filler words before numbers: "vor ca. 200 m" -> "vor 200 m"
        text = approxFillerRegex.replace(text, "")

        // Normalize common German number words
        for ((regex, replacement) in numberWords) {
            text = regex.replace(text, replacement)
        }

        val hasCameraObject = cameraOnlyObjectRegex.containsMatchIn(text)
        val hasConstructionWord = constructionKeywordRegex.containsMatchIn(text)
        val hasSpeedZoneGenericWord = speedZoneGenericKeywordRegex.containsMatchIn(text)
        val hasFixedCorrectionHint = fixedCorrectionHintRegex.containsMatchIn(text)
        val hasErLimit = Regex("""\b\d{2,3}\s*er\b""").containsMatchIn(text)

        // 1) Speed-zone delete / end commands: "Baustelle Ende", "Baustelle löschen", "Schild-Korrektur entfernen"
        if (!hasCameraObject && (hasConstructionWord || hasSpeedZoneGenericWord)) {
            val isExplicitDelete = deleteVerbRegex.containsMatchIn(text)
            val isEndPhrase = endZoneVerbRegex.containsMatchIn(text) && !Regex("""\d{2,3}""").containsMatchIn(text)
            if (isExplicitDelete || isEndPhrase) {
                val kind = if (hasConstructionWord) {
                    SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
                } else {
                    SpeedLimitZoneKind.FIXED_CORRECTION
                }
                return ParsedRadarCommand(
                    rawTranscript = rawTranscript.trim(),
                    radarType = defaultType,
                    placement = RadarPlacementOffset.Here,
                    speedLimitKmh = null,
                    recognizedKeywords = true,
                    isPlausibleRadarReport = false,
                    action = RadarCommandAction.DELETE_SPEED_ZONE,
                    speedZoneKind = kind
                )
            }
        }

        // 2) Radar delete commands: "Hey Radar lösche den letzten Radar/Blitzer" or "lösche die letzten beiden Einträge"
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

        // 3) Temporary construction speed limit OR fixed speed-sign correction (only when NO radar/camera word is present)
        val isSpeedZoneCandidate = !hasCameraObject && (
            hasConstructionWord ||
                hasSpeedZoneGenericWord ||
                (hasErLimit && hasFixedCorrectionHint)
            )
        if (isSpeedZoneCandidate) {
            val (placement, placementRange) = detectSpeedZoneStartOffset(text)
            val (lengthMeters, lengthRange) = detectSpeedZoneLength(text, placementRange)
            val maskedRanges = listOfNotNull(placementRange, lengthRange)
            val speedLimit = detectSpeedLimit(text, maskedRanges)

            if (speedLimit != null) {
                val kind = when {
                    hasConstructionWord -> SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
                    hasFixedCorrectionHint || hasSpeedZoneGenericWord || hasErLimit ->
                        SpeedLimitZoneKind.FIXED_CORRECTION
                    else -> SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
                }
                val resolvedLength = lengthMeters ?: when (kind) {
                    SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION -> SpeedLimitZone.DEFAULT_CONSTRUCTION_LENGTH_METERS
                    SpeedLimitZoneKind.FIXED_CORRECTION -> {
                        val behindM = (placement as? RadarPlacementOffset.BehindMeters)?.meters ?: 0.0
                        maxOf(SpeedLimitZone.DEFAULT_CORRECTION_LENGTH_METERS, behindM + 300.0)
                    }
                }
                return ParsedRadarCommand(
                    rawTranscript = rawTranscript.trim(),
                    radarType = defaultType,
                    placement = placement,
                    speedLimitKmh = speedLimit,
                    recognizedKeywords = true,
                    isPlausibleRadarReport = false,
                    action = RadarCommandAction.REPORT_SPEED_ZONE,
                    speedZoneKind = kind,
                    zoneLengthMeters = resolvedLength
                )
            }
        }

        // 4) Standard radar camera report
        val hasRadarObject = radarObjectRegex.containsMatchIn(text)
        val hasExplicitType = explicitTypeRegex.containsMatchIn(text)
        val hasHereDetail = hereDetailRegex.containsMatchIn(text)

        val radarType = detectRadarType(text, defaultType)
        val (placement, distanceMatchRange) = detectPlacement(text)
        val speedLimit = detectSpeedLimit(text, listOfNotNull(distanceMatchRange))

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

    private fun detectSpeedZoneStartOffset(text: String): Pair<RadarPlacementOffset, IntRange?> {
        behindDistanceRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 5_000.0)
            return RadarPlacementOffset.BehindMeters(meters) to match.range
        }
        behindTrailingRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 5_000.0)
            return RadarPlacementOffset.BehindMeters(meters) to match.range
        }
        aheadDistanceRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 5_000.0)
            return RadarPlacementOffset.AheadMeters(meters) to match.range
        }
        aheadTrailingRegex.find(text)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 5_000.0)
            return RadarPlacementOffset.AheadMeters(meters) to match.range
        }
        return RadarPlacementOffset.Here to null
    }

    private fun detectSpeedZoneLength(
        text: String,
        excludeRange: IntRange?
    ): Pair<Double?, IntRange?> {
        val masked = maskRanges(text, listOfNotNull(excludeRange))
        zoneLengthExplicitRegex.find(masked)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 50_000.0)
            return meters.coerceAtLeast(50.0) to match.range
        }
        zoneLengthTrailingRegex.find(masked)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 50_000.0)
            return meters.coerceAtLeast(50.0) to match.range
        }
        genericDistanceRegex.find(masked)?.let { match ->
            val meters = parseMeters(match.groupValues[1], match.groupValues[2], maxMeters = 50_000.0)
            return meters.coerceAtLeast(50.0) to match.range
        }
        return null to null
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
            val meters = parseMeters(match.groupValues[1], match.groupValues[2])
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

    private fun parseMeters(valueStr: String, unitHint: String, maxMeters: Double = 2_000.0): Double {
        val raw = valueStr.replace(',', '.').toDoubleOrNull() ?: 0.0
        val isKm = Regex("""\bkm\b|kilometer""", RegexOption.IGNORE_CASE).containsMatchIn(unitHint) &&
            !Regex("""km\s*/?\s*h|kmh""", RegexOption.IGNORE_CASE).containsMatchIn(unitHint)
        val meters = if (isKm) raw * 1000.0 else raw
        return meters.coerceIn(5.0, maxMeters)
    }

    private fun maskRanges(text: String, ranges: List<IntRange>): String {
        if (ranges.isEmpty()) return text
        val chars = text.toCharArray()
        for (r in ranges) {
            for (i in r.first.coerceAtLeast(0)..r.last.coerceAtMost(chars.lastIndex)) {
                chars[i] = ' '
            }
        }
        return String(chars)
    }

    private fun detectSpeedLimit(text: String, maskedRanges: List<IntRange>): Int? {
        val cleaned = maskRanges(text, maskedRanges)

        for (pattern in explicitSpeedPatterns) {
            val match = pattern.find(cleaned)
            if (match != null) {
                val value = match.groupValues[1].toIntOrNull()
                if (value != null && value in 10..200) {
                    return value
                }
            }
        }
        // Bare number fallback ("mobiler Blitzer hier 100" / "baustelle 80"): exactly one leftover number in 10..200
        val bare = bareNumberRegex.findAll(cleaned).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        if (bare.size == 1 && bare[0] in 10..200) return bare[0]
        return null
    }
}

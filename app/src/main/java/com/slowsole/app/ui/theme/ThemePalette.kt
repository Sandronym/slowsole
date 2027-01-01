package com.slowsole.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** Editable UI fields. Every field keeps one hue and lets its parts differ only in saturation/luminance. */
enum class ThemeField(val displayNameDe: String, val detailDe: String) {
    BACKGROUND("Hintergrund", "App-Hintergrund, Grundtexte und Statusleiste."),
    SURFACE("Flächen & Karten", "Karten, Dialoge, Panels und Listen."),
    PRIMARY("Primär", "Hauptbuttons, aktive Tabs und wichtige Aktionen."),
    SECONDARY("Sekundär", "Zusatzbuttons, Chips und Hinweise."),
    NEUTRAL("Neutral", "Neutrale Flächen, Symbole und Rahmen."),
    INACTIVE("Inaktiv", "Deaktivierte Buttons, GPS aus und Standby."),
    OK("Status OK", "Aktive Fahrt, GPS und Erfolgsmeldungen."),
    WARNING("Warnung", "Stufe 1 – allgemeine Geschwindigkeitsüberschreitung."),
    ALERT("Radar / Alarm", "Stufe 2 – Radaralarm und Fahrt stoppen."),
    INFO("Info", "Hinweise, Links und OSM-Status."),
    SIGN("Schilder", "Tempolimit-Schilder – mit frei definierbaren Farben.")
}

enum class RgbPart(val displayNameDe: String) {
    BACKGROUND("Hintergrund"),
    BORDER("Rahmen"),
    TEXT("Text"),
    ICON("Icon")
}

/** Saturation and luminance for one part of a field. The hue is fixed by the field. */
@Immutable
data class PartTone(
    val saturation: Float = 0.5f,
    val luminance: Float = 0.5f
) {
    fun coerced(): PartTone = PartTone(
        saturation = saturation.coerceIn(0f, 1f),
        luminance = luminance.coerceIn(0f, 1f)
    )
}

@Immutable
data class HuePalette(
    val hue: Float,
    val background: PartTone,
    val border: PartTone,
    val text: PartTone,
    val icon: PartTone
) {
    fun tone(part: RgbPart): PartTone = when (part) {
        RgbPart.BACKGROUND -> background
        RgbPart.BORDER -> border
        RgbPart.TEXT -> text
        RgbPart.ICON -> icon
    }

    fun withTone(part: RgbPart, tone: PartTone): HuePalette = when (part) {
        RgbPart.BACKGROUND -> copy(background = tone.coerced())
        RgbPart.BORDER -> copy(border = tone.coerced())
        RgbPart.TEXT -> copy(text = tone.coerced())
        RgbPart.ICON -> copy(icon = tone.coerced())
    }

    fun withHue(value: Float): HuePalette = copy(hue = normalizeHue(value))

    fun color(part: RgbPart): Color {
        val t = tone(part).coerced()
        return Color(hslToArgb(hue, t.saturation, t.luminance))
    }
}

@Immutable
data class SignPartColor(
    val hue: Float,
    val saturation: Float,
    val luminance: Float
) {
    fun color(): Color = Color(hslToArgb(hue, saturation.coerceIn(0f, 1f), luminance.coerceIn(0f, 1f)))
}

@Immutable
data class SignPalette(
    val background: SignPartColor,
    val border: SignPartColor,
    val text: SignPartColor
) {
    companion object {
        val Default = SignPalette(
            background = SignPartColor(hue = 220f, saturation = 0.08f, luminance = 0.04f),
            border = SignPartColor(hue = 0f, saturation = 0.73f, luminance = 0.47f),
            text = SignPartColor(hue = 0f, saturation = 0f, luminance = 0.98f)
        )
    }
}

enum class ButtonPreset(val displayNameDe: String) {
    PRIMARY("Primär"),
    SECONDARY("Sekundär"),
    NEUTRAL("Neutral"),
    INACTIVE("Inaktiv"),
    CUSTOM("Custom")
}

@Immutable
data class ThemePaletteConfig(
    val fields: Map<ThemeField, HuePalette>,
    val sign: SignPalette = SignPalette.Default,
    /** Fields linked to a shared button group (Primär/Sekundär/Neutral/Inaktiv). */
    val assignments: Map<ThemeField, ButtonPreset> = emptyMap()
) {
    /** Fixed groups are always owned by their canonical button field. */
    fun canonicalGroup(field: ThemeField): ButtonPreset? = when (field) {
        ThemeField.PRIMARY -> ButtonPreset.PRIMARY
        ThemeField.SECONDARY -> ButtonPreset.SECONDARY
        ThemeField.NEUTRAL -> ButtonPreset.NEUTRAL
        ThemeField.INACTIVE -> ButtonPreset.INACTIVE
        else -> null
    }

    fun presetFor(field: ThemeField): ButtonPreset {
        if (field == ThemeField.SIGN) return ButtonPreset.CUSTOM
        canonicalGroup(field)?.let { return it }
        val assigned = assignments[field] ?: ButtonPreset.CUSTOM
        return if (assigned == ButtonPreset.CUSTOM) ButtonPreset.CUSTOM else assigned
    }

    private fun storageField(field: ThemeField): ThemeField =
        when (presetFor(field)) {
            ButtonPreset.PRIMARY -> ThemeField.PRIMARY
            ButtonPreset.SECONDARY -> ThemeField.SECONDARY
            ButtonPreset.NEUTRAL -> ThemeField.NEUTRAL
            ButtonPreset.INACTIVE -> ThemeField.INACTIVE
            ButtonPreset.CUSTOM -> field
        }

    fun palette(field: ThemeField): HuePalette {
        val storage = storageField(field)
        return fields[storage] ?: storage.defaultPalette(dark = true)
    }

    fun color(field: ThemeField, part: RgbPart): Color = palette(field).color(part)

    /** Edits the shared palette when the field belongs to a button group, otherwise its own palette. */
    fun updateField(field: ThemeField, transform: (HuePalette) -> HuePalette): ThemePaletteConfig {
        if (field == ThemeField.SIGN) return this
        val target = storageField(field)
        val current = fields[target] ?: target.defaultPalette(dark = true)
        return copy(fields = fields + (target to transform(current)))
    }

    /**
     * Links a field to a shared button group (Primär/Sekundär/Neutral/Inaktiv) or detaches it as an
     * independent Custom field while keeping its current colours.
     */
    fun applyPreset(target: ThemeField, preset: ButtonPreset, dark: Boolean): ThemePaletteConfig {
        if (target == ThemeField.SIGN) return this
        // Canonical group fields stay in their group; editing them always updates all members.
        if (canonicalGroup(target) != null) return this
        if (preset == ButtonPreset.CUSTOM) {
            val current = palette(target)
            return copy(
                fields = fields + (target to current),
                assignments = assignments + (target to ButtonPreset.CUSTOM)
            )
        }
        return copy(assignments = assignments + (target to preset))
    }

    fun detectPreset(field: ThemeField, @Suppress("UNUSED_PARAMETER") dark: Boolean): ButtonPreset =
        presetFor(field)

    /**
     * Adjusts text & icon luminance of [field] for guaranteed crisp contrast against its background
     * while keeping the field's fixed hue and background untouched.
     */
    fun autoContrast(field: ThemeField): ThemePaletteConfig {
        if (field == ThemeField.SIGN) {
            val bgLum = sign.background.luminance
            val textLum = if (bgLum < 0.5f) 0.96f else 0.08f
            return copy(sign = sign.copy(text = sign.text.copy(saturation = 0.02f, luminance = textLum)))
        }
        return updateField(field) { p ->
            val bgLum = p.background.luminance
            val highContrastLum = if (bgLum < 0.52f) 0.94f else 0.10f
            val borderLum = if (bgLum < 0.52f) (bgLum + 0.20f).coerceAtMost(0.85f) else (bgLum - 0.18f).coerceAtLeast(0.15f)
            val textSat = p.text.saturation.coerceAtMost(0.35f)
            val iconSat = p.icon.saturation.coerceAtMost(0.55f)
            p.copy(
                border = p.border.copy(luminance = borderLum),
                text = PartTone(saturation = textSat, luminance = highContrastLum),
                icon = PartTone(saturation = iconSat, luminance = highContrastLum)
            )
        }
    }

    /** Resets only [field] (or its canonical group) back to the default palette for [dark]. */
    fun resetField(field: ThemeField, dark: Boolean): ThemePaletteConfig {
        if (field == ThemeField.SIGN) return copy(sign = SignPalette.Default)
        val target = storageField(field)
        return copy(fields = fields + (target to target.defaultPalette(dark)))
    }

    fun toJson(): String {
        val fieldsJson = JSONObject()
        fields.forEach { (field, palette) ->
            fieldsJson.put(field.name, palette.toJson())
        }
        val assignmentsJson = JSONObject()
        assignments.forEach { (field, preset) ->
            if (canonicalGroup(field) == null && preset != ButtonPreset.CUSTOM) {
                assignmentsJson.put(field.name, preset.name)
            }
        }
        val signJson = JSONObject().apply {
            put("background", sign.background.toJson())
            put("border", sign.border.toJson())
            put("text", sign.text.toJson())
        }
        return JSONObject().apply {
            put("version", 2)
            put("fields", fieldsJson)
            put("assignments", assignmentsJson)
            put("sign", signJson)
        }.toString()
    }

    companion object {
        fun defaultFor(dark: Boolean): ThemePaletteConfig {
            val fields = ThemeField.entries
                .filter { it != ThemeField.SIGN }
                .associateWith { it.defaultPalette(dark) }
            return ThemePaletteConfig(fields = fields, sign = SignPalette.Default)
        }

        /** Curated harmonious starter themes users can pick with 1 tap and then fine-tune per field. */
        fun curatedThemes(dark: Boolean): List<CuratedRgbTheme> = listOf(
            CuratedRgbTheme(
                id = "default",
                nameDe = "Standard",
                previewColor = Color(hslToArgb(43f, 0.55f, 0.66f)),
                config = defaultFor(dark)
            ),
            CuratedRgbTheme(
                id = "night_red",
                nameDe = "Nacht-Rot",
                previewColor = Color(hslToArgb(4f, 0.85f, 0.48f)),
                config = defaultFor(dark = true)
                    .updateField(ThemeField.BACKGROUND) { hue(0f, .25f to .035f, .35f to .20f, .18f to .92f, .30f to .78f) }
                    .updateField(ThemeField.SURFACE) { hue(2f, .32f to .075f, .42f to .24f, .18f to .92f, .35f to .76f) }
                    .updateField(ThemeField.PRIMARY) { hue(4f, .86f to .46f, .90f to .58f, .15f to .96f, .15f to .96f) }
                    .updateField(ThemeField.SECONDARY) { hue(22f, .82f to .44f, .85f to .56f, .15f to .96f, .15f to .96f) }
                    .updateField(ThemeField.NEUTRAL) { hue(4f, .22f to .14f, .28f to .28f, .16f to .86f, .22f to .76f) }
            ),
            CuratedRgbTheme(
                id = "cyber_cyan",
                nameDe = "Cyber Cyan",
                previewColor = Color(hslToArgb(192f, 0.92f, 0.52f)),
                config = defaultFor(dark)
                    .updateField(ThemeField.BACKGROUND) {
                        if (dark) hue(212f, .42f to .05f, .45f to .22f, .28f to .94f, .40f to .82f)
                        else hue(200f, .35f to .96f, .30f to .78f, .40f to .12f, .45f to .30f)
                    }
                    .updateField(ThemeField.SURFACE) {
                        if (dark) hue(210f, .44f to .09f, .50f to .26f, .24f to .94f, .45f to .80f)
                        else hue(200f, .25f to .99f, .32f to .82f, .36f to .12f, .42f to .32f)
                    }
                    .updateField(ThemeField.PRIMARY) { hue(192f, .92f to .50f, .92f to .64f, .50f to .07f, .50f to .07f) }
                    .updateField(ThemeField.SECONDARY) { hue(276f, .78f to .58f, .82f to .68f, .15f to .97f, .15f to .97f) }
            ),
            CuratedRgbTheme(
                id = "racing_green",
                nameDe = "Motorsport",
                previewColor = Color(hslToArgb(148f, 0.80f, 0.44f)),
                config = defaultFor(dark)
                    .updateField(ThemeField.BACKGROUND) {
                        if (dark) hue(155f, .24f to .045f, .30f to .20f, .18f to .94f, .28f to .78f)
                        else hue(148f, .25f to .96f, .22f to .78f, .32f to .12f, .35f to .28f)
                    }
                    .updateField(ThemeField.SURFACE) {
                        if (dark) hue(155f, .28f to .085f, .34f to .24f, .18f to .94f, .30f to .76f)
                        else hue(148f, .18f to .99f, .24f to .82f, .28f to .12f, .32f to .30f)
                    }
                    .updateField(ThemeField.PRIMARY) { hue(148f, .80f to .44f, .82f to .56f, .45f to .07f, .45f to .07f) }
                    .updateField(ThemeField.SECONDARY) { hue(48f, .92f to .52f, .90f to .62f, .45f to .08f, .45f to .08f) }
            ),
            CuratedRgbTheme(
                id = "amoled_pure",
                nameDe = "AMOLED Pur",
                previewColor = Color(hslToArgb(220f, 0.10f, 0.14f)),
                config = defaultFor(dark = true)
                    .updateField(ThemeField.BACKGROUND) { hue(220f, .0f to .0f, .12f to .22f, .0f to .96f, .0f to .84f) }
                    .updateField(ThemeField.SURFACE) { hue(220f, .06f to .05f, .14f to .22f, .0f to .96f, .0f to .80f) }
                    .updateField(ThemeField.NEUTRAL) { hue(220f, .08f to .11f, .12f to .26f, .0f to .90f, .0f to .78f) }
            )
        )

        fun decode(raw: String?, dark: Boolean): ThemePaletteConfig {
            val fallback = defaultFor(dark)
            if (raw.isNullOrBlank()) return fallback
            return runCatching {
                val root = JSONObject(raw)
                val fieldsJson = root.optJSONObject("fields") ?: JSONObject()
                val decoded = ThemeField.entries
                    .filter { it != ThemeField.SIGN }
                    .associateWith { field ->
                        fieldsJson.optJSONObject(field.name)?.let { parseHuePalette(it) }
                            ?: field.defaultPalette(dark)
                    }
                val assignments = mutableMapOf<ThemeField, ButtonPreset>()
                root.optJSONObject("assignments")?.let { obj ->
                    obj.keys().forEach { name ->
                        val field = ThemeField.entries.firstOrNull { it.name == name } ?: return@forEach
                        val preset = ButtonPreset.entries.firstOrNull { it.name == obj.optString(name) } ?: return@forEach
                        if (field != ThemeField.SIGN && field != ThemeField.PRIMARY &&
                            field != ThemeField.SECONDARY && field != ThemeField.NEUTRAL &&
                            field != ThemeField.INACTIVE && preset != ButtonPreset.CUSTOM
                        ) {
                            assignments[field] = preset
                        }
                    }
                }
                val signJson = root.optJSONObject("sign")
                val sign = if (signJson != null) {
                    SignPalette(
                        background = parseSignColor(signJson.optJSONObject("background"))
                            ?: SignPalette.Default.background,
                        border = parseSignColor(signJson.optJSONObject("border"))
                            ?: SignPalette.Default.border,
                        text = parseSignColor(signJson.optJSONObject("text"))
                            ?: SignPalette.Default.text
                    )
                } else {
                    SignPalette.Default
                }
                ThemePaletteConfig(fields = decoded, sign = sign, assignments = assignments)
            }.getOrDefault(fallback)
        }

        private fun parseHuePalette(obj: JSONObject): HuePalette? = runCatching {
            HuePalette(
                hue = normalizeHue(obj.optDouble("hue", 220.0).toFloat()),
                background = parseTone(obj.optJSONObject("background")),
                border = parseTone(obj.optJSONObject("border")),
                text = parseTone(obj.optJSONObject("text")),
                icon = parseTone(obj.optJSONObject("icon"))
            )
        }.getOrNull()

        private fun parseTone(obj: JSONObject?): PartTone = if (obj == null) {
            PartTone()
        } else {
            PartTone(
                saturation = obj.optDouble("saturation", 0.5).toFloat().coerceIn(0f, 1f),
                luminance = obj.optDouble("luminance", 0.5).toFloat().coerceIn(0f, 1f)
            )
        }

        private fun parseSignColor(obj: JSONObject?): SignPartColor? {
            obj ?: return null
            return runCatching {
                SignPartColor(
                    hue = normalizeHue(obj.optDouble("hue", 0.0).toFloat()),
                    saturation = obj.optDouble("saturation", 0.5).toFloat().coerceIn(0f, 1f),
                    luminance = obj.optDouble("luminance", 0.5).toFloat().coerceIn(0f, 1f)
                )
            }.getOrNull()
        }
    }
}

private fun HuePalette.toJson(): JSONObject = JSONObject().apply {
    put("hue", hue.toDouble())
    put("background", background.toJson())
    put("border", border.toJson())
    put("text", text.toJson())
    put("icon", icon.toJson())
}

private fun PartTone.toJson(): JSONObject = JSONObject().apply {
    put("saturation", saturation.toDouble())
    put("luminance", luminance.toDouble())
}

private fun SignPartColor.toJson(): JSONObject = JSONObject().apply {
    put("hue", hue.toDouble())
    put("saturation", saturation.toDouble())
    put("luminance", luminance.toDouble())
}

/** Fixed hue defaults for dark mode; each part only changes sat/lumi. */
fun ThemeField.defaultPalette(dark: Boolean): HuePalette {
    if (dark) {
        return when (this) {
            ThemeField.BACKGROUND -> hue(145f, bg = .22f to .055f, border = .18f to .23f, text = .12f to .94f, icon = .20f to .78f)
            ThemeField.SURFACE -> hue(145f, bg = .26f to .095f, border = .20f to .27f, text = .14f to .94f, icon = .22f to .75f)
            ThemeField.PRIMARY -> hue(43f, bg = .55f to .66f, border = .58f to .76f, text = .32f to .12f, icon = .30f to .12f)
            ThemeField.SECONDARY -> hue(145f, bg = .30f to .39f, border = .32f to .53f, text = .18f to .95f, icon = .24f to .91f)
            ThemeField.NEUTRAL -> hue(145f, bg = .24f to .17f, border = .22f to .32f, text = .18f to .89f, icon = .22f to .78f)
            ThemeField.INACTIVE -> hue(145f, bg = .12f to .15f, border = .14f to .25f, text = .10f to .58f, icon = .12f to .53f)
            ThemeField.OK -> hue(143f, bg = .36f to .39f, border = .35f to .50f, text = .18f to .94f, icon = .24f to .86f)
            ThemeField.WARNING -> hue(38f, bg = .93f to .50f, border = .90f to .58f, text = .60f to .82f, icon = .65f to .78f)
            ThemeField.ALERT -> hue(0f, bg = .84f to .58f, border = .80f to .65f, text = .60f to .86f, icon = .60f to .84f)
            ThemeField.INFO -> hue(199f, bg = .92f to .58f, border = .85f to .68f, text = .60f to .86f, icon = .60f to .82f)
            ThemeField.SIGN -> hue(220f, bg = .08f to .04f, border = .73f to .47f, text = .0f to .98f, icon = .0f to .98f)
        }
    }
    return when (this) {
        ThemeField.BACKGROUND -> hue(145f, bg = .18f to .965f, border = .22f to .79f, text = .20f to .12f, icon = .22f to .30f)
        ThemeField.SURFACE -> hue(145f, bg = .12f to .985f, border = .20f to .85f, text = .18f to .10f, icon = .20f to .30f)
        ThemeField.PRIMARY -> hue(43f, bg = .52f to .42f, border = .50f to .38f, text = .20f to .98f, icon = .18f to .98f)
        ThemeField.SECONDARY -> hue(145f, bg = .32f to .38f, border = .36f to .34f, text = .18f to .98f, icon = .20f to .94f)
        ThemeField.NEUTRAL -> hue(145f, bg = .15f to .91f, border = .19f to .79f, text = .20f to .20f, icon = .22f to .30f)
        ThemeField.INACTIVE -> hue(145f, bg = .08f to .86f, border = .12f to .74f, text = .10f to .47f, icon = .12f to .45f)
        ThemeField.OK -> hue(143f, bg = .42f to .37f, border = .38f to .42f, text = .28f to .22f, icon = .28f to .26f)
        ThemeField.WARNING -> hue(38f, bg = .95f to .42f, border = .85f to .45f, text = .60f to .35f, icon = .60f to .40f)
        ThemeField.ALERT -> hue(0f, bg = .78f to .47f, border = .75f to .50f, text = .70f to .35f, icon = .70f to .40f)
        ThemeField.INFO -> hue(199f, bg = .90f to .42f, border = .80f to .45f, text = .60f to .30f, icon = .60f to .35f)
        ThemeField.SIGN -> hue(220f, bg = .08f to .04f, border = .73f to .47f, text = .0f to .98f, icon = .0f to .98f)
    }
}

private fun hue(
    hue: Float,
    bg: Pair<Float, Float>,
    border: Pair<Float, Float>,
    text: Pair<Float, Float>,
    icon: Pair<Float, Float>
): HuePalette = HuePalette(
    hue = normalizeHue(hue),
    background = PartTone(bg.first, bg.second),
    border = PartTone(border.first, border.second),
    text = PartTone(text.first, text.second),
    icon = PartTone(icon.first, icon.second)
)

fun normalizeHue(value: Float): Float = ((value % 360f) + 360f) % 360f

/** Pure HSL -> ARGB conversion so theme colors can be unit-tested on the JVM. */
fun hslToArgb(hue: Float, saturation: Float, lightness: Float): Int {
    val h = normalizeHue(hue)
    val s = saturation.coerceIn(0f, 1f)
    val l = lightness.coerceIn(0f, 1f)
    val c = (1f - abs(2f * l - 1f)) * s
    val hp = h / 60f
    val x = c * (1f - abs((hp % 2f) - 1f))
    val (r1, g1, b1) = when {
        hp < 1f -> Triple(c, x, 0f)
        hp < 2f -> Triple(x, c, 0f)
        hp < 3f -> Triple(0f, c, x)
        hp < 4f -> Triple(0f, x, c)
        hp < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = l - c / 2f
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

@Immutable
data class CuratedRgbTheme(
    val id: String,
    val nameDe: String,
    val previewColor: Color,
    val config: ThemePaletteConfig
)

@Immutable
data class SlowSoleColors(
    val palette: ThemePaletteConfig,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceBorder: Color,
    val surfaceIcon: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryBorder: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryBorder: Color,
    val secondaryIcon: Color,
    val neutral: Color,
    val onNeutral: Color,
    val neutralBorder: Color,
    val neutralIcon: Color,
    val inactive: Color,
    val onInactive: Color,
    val inactiveBorder: Color,
    val inactiveIcon: Color,
    val ok: Color,
    val okText: Color,
    val okBorder: Color,
    val okIcon: Color,
    val warning: Color,
    val warningText: Color,
    val warningBorder: Color,
    val warningIcon: Color,
    val alert: Color,
    val alertText: Color,
    val alertBorder: Color,
    val alertIcon: Color,
    val info: Color,
    val infoText: Color,
    val infoBorder: Color,
    val infoIcon: Color,
    val signBackground: Color,
    val signBorder: Color,
    val signText: Color
)

fun resolveSlowSoleColors(config: ThemePaletteConfig): SlowSoleColors = SlowSoleColors(
    palette = config,
    background = config.color(ThemeField.BACKGROUND, RgbPart.BACKGROUND),
    onBackground = config.color(ThemeField.BACKGROUND, RgbPart.TEXT),
    surface = config.color(ThemeField.SURFACE, RgbPart.BACKGROUND),
    onSurface = config.color(ThemeField.SURFACE, RgbPart.TEXT),
    surfaceBorder = config.color(ThemeField.SURFACE, RgbPart.BORDER),
    surfaceIcon = config.color(ThemeField.SURFACE, RgbPart.ICON),
    primary = config.color(ThemeField.PRIMARY, RgbPart.BACKGROUND),
    onPrimary = config.color(ThemeField.PRIMARY, RgbPart.TEXT),
    primaryBorder = config.color(ThemeField.PRIMARY, RgbPart.BORDER),
    secondary = config.color(ThemeField.SECONDARY, RgbPart.BACKGROUND),
    onSecondary = config.color(ThemeField.SECONDARY, RgbPart.TEXT),
    secondaryBorder = config.color(ThemeField.SECONDARY, RgbPart.BORDER),
    secondaryIcon = config.color(ThemeField.SECONDARY, RgbPart.ICON),
    neutral = config.color(ThemeField.NEUTRAL, RgbPart.BACKGROUND),
    onNeutral = config.color(ThemeField.NEUTRAL, RgbPart.TEXT),
    neutralBorder = config.color(ThemeField.NEUTRAL, RgbPart.BORDER),
    neutralIcon = config.color(ThemeField.NEUTRAL, RgbPart.ICON),
    inactive = config.color(ThemeField.INACTIVE, RgbPart.BACKGROUND),
    onInactive = config.color(ThemeField.INACTIVE, RgbPart.TEXT),
    inactiveBorder = config.color(ThemeField.INACTIVE, RgbPart.BORDER),
    inactiveIcon = config.color(ThemeField.INACTIVE, RgbPart.ICON),
    ok = config.color(ThemeField.OK, RgbPart.BACKGROUND),
    okText = config.color(ThemeField.OK, RgbPart.TEXT),
    okBorder = config.color(ThemeField.OK, RgbPart.BORDER),
    okIcon = config.color(ThemeField.OK, RgbPart.ICON),
    warning = config.color(ThemeField.WARNING, RgbPart.BACKGROUND),
    warningText = config.color(ThemeField.WARNING, RgbPart.TEXT),
    warningBorder = config.color(ThemeField.WARNING, RgbPart.BORDER),
    warningIcon = config.color(ThemeField.WARNING, RgbPart.ICON),
    alert = config.color(ThemeField.ALERT, RgbPart.BACKGROUND),
    alertText = config.color(ThemeField.ALERT, RgbPart.TEXT),
    alertBorder = config.color(ThemeField.ALERT, RgbPart.BORDER),
    alertIcon = config.color(ThemeField.ALERT, RgbPart.ICON),
    info = config.color(ThemeField.INFO, RgbPart.BACKGROUND),
    infoText = config.color(ThemeField.INFO, RgbPart.TEXT),
    infoBorder = config.color(ThemeField.INFO, RgbPart.BORDER),
    infoIcon = config.color(ThemeField.INFO, RgbPart.ICON),
    signBackground = config.sign.background.color(),
    signBorder = config.sign.border.color(),
    signText = config.sign.text.color()
)

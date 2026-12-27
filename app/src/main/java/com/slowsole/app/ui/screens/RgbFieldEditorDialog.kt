package com.slowsole.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.ui.theme.ButtonPreset
import com.slowsole.app.ui.theme.HuePalette
import com.slowsole.app.ui.theme.PartTone
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.SignPalette
import com.slowsole.app.ui.theme.SignPartColor
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.ThemePaletteConfig
import com.slowsole.app.ui.theme.hslToArgb
import kotlin.math.roundToInt

/**
 * Compact RGB editor: fixed high-contrast chrome so sliders stay visible regardless of the
 * palette being edited. Normal fields show one Hue slider followed by saturation/luminance for
 * background, border, text and icons. Sign colours stay independently definable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RgbFieldEditorDialog(
    field: ThemeField,
    initialPart: RgbPart,
    config: ThemePaletteConfig,
    themeMode: ThemeMode,
    darkTheme: Boolean,
    onSave: (ThemePaletteConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var working by remember(field) { mutableStateOf(config) }
    val latestWorking by rememberUpdatedState(working)
    var selectedSignPart by remember(field) {
        mutableStateOf(
            if (field == ThemeField.SIGN && initialPart == RgbPart.ICON) RgbPart.BACKGROUND else initialPart
        )
    }

    val isSign = field == ThemeField.SIGN
    val editorBg = if (darkTheme) Color(0xFF15181F) else Color(0xFFFFFFFF)
    val editorText = if (darkTheme) Color(0xFFF3F4F6) else Color(0xFF111827)
    val editorMuted = editorText.copy(alpha = 0.62f)
    val editorAccent = Color(0xFF38BDF8)
    val editorTrack = editorText.copy(alpha = 0.22f)

    fun update(newConfig: ThemePaletteConfig, saveNow: Boolean = false) {
        working = newConfig
        if (saveNow) onSave(newConfig)
    }

    fun closeAndSave() {
        onSave(latestWorking)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = { closeAndSave() },
        containerColor = editorBg,
        titleContentColor = editorText,
        textContentColor = editorText,
        title = {
            Column {
                Text("RGB · ${field.displayNameDe}", fontWeight = FontWeight.Bold)
                Text(
                    text = when {
                        isSign -> "Eigene Farben für das Tempolimit-Schild."
                        config.canonicalGroup(field) != null -> {
                            val group = working.presetFor(field).displayNameDe
                            "Gruppe: $group – Änderungen wirken auf alle $group-Elemente."
                        }
                        else -> "Alle Bereiche teilen sich den Hue; nur Sättigung und Helligkeit variieren."
                    },
                    fontSize = 12.sp,
                    color = editorMuted
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSign) {
                    SignEditor(
                        working = working,
                        selectedPart = selectedSignPart,
                        onSelectPart = { selectedSignPart = it },
                        editorText = editorText,
                        editorMuted = editorMuted,
                        editorAccent = editorAccent,
                        editorTrack = editorTrack,
                        onChange = { newSign ->
                            update(working.copy(sign = newSign))
                        },
                        onFinished = { onSave(latestWorking) }
                    )
                } else {
                    if (working.canonicalGroup(field) == null) {
                        GroupSelector(
                            selected = working.presetFor(field),
                            editorText = editorText,
                            editorAccent = editorAccent,
                            editorMuted = editorMuted,
                            onSelect = { preset ->
                                update(working.applyPreset(field, preset, darkTheme), saveNow = true)
                            }
                        )
                    }

                    val palette = working.palette(field)

                    // 1. Shared hue slider at the top.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hue",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = editorText
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${palette.hue.roundToInt()}°",
                            fontSize = 12.sp,
                            color = editorMuted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                Brush.horizontalGradient(
                                    (0..6).map { Color(hslToArgb(it * 60f, 0.85f, 0.5f)) }
                                )
                            )
                    )
                    CompactRgbSlider(
                        value = palette.hue,
                        valueRange = 0f..359f,
                        editorAccent = editorAccent,
                        editorTrack = editorTrack,
                        onValueChange = { value ->
                            update(working.updateField(field) { p: HuePalette -> p.withHue(value) })
                        },
                        onFinished = { onSave(latestWorking) }
                    )

                    // 2. Background, border, text and icons: saturation + luminance each.
                    RgbPart.entries.forEach { part ->
                        val tone = palette.tone(part)
                        PartToneRow(
                            part = part,
                            color = palette.color(part),
                            tone = tone,
                            editorText = editorText,
                            editorMuted = editorMuted,
                            editorAccent = editorAccent,
                            editorTrack = editorTrack,
                            onChange = { newTone ->
                                update(
                                    working.updateField(field) { p ->
                                        p.withTone(part, newTone)
                                    }
                                )
                            },
                            onFinished = { onSave(latestWorking) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { closeAndSave() },
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = editorAccent)
            ) {
                Text("Fertig")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupSelector(
    selected: ButtonPreset,
    editorText: Color,
    editorAccent: Color,
    editorMuted: Color,
    onSelect: (ButtonPreset) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Button-Gruppe / Preset",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = editorText
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ButtonPreset.entries.forEach { preset ->
                EditorChip(
                    label = preset.displayNameDe,
                    selected = selected == preset,
                    accent = editorAccent,
                    textColor = editorText,
                    borderColor = editorMuted,
                    onClick = { onSelect(preset) }
                )
            }
        }
    }
}

@Composable
private fun SignEditor(
    working: ThemePaletteConfig,
    selectedPart: RgbPart,
    onSelectPart: (RgbPart) -> Unit,
    editorText: Color,
    editorMuted: Color,
    editorAccent: Color,
    editorTrack: Color,
    onChange: (SignPalette) -> Unit,
    onFinished: () -> Unit
) {
    val parts = listOf(RgbPart.BACKGROUND, RgbPart.BORDER, RgbPart.TEXT)
    val color = working.sign.partFor(selectedPart)

    // Preview of the whole sign with its three independent colours.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(working.sign.background.color())
                .border(6.dp, working.sign.border.color(), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "50",
                color = working.sign.text.color(),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        parts.forEach { part ->
            EditorChip(
                label = part.displayNameDe,
                selected = selectedPart == part,
                accent = editorAccent,
                textColor = editorText,
                borderColor = editorMuted,
                onClick = { onSelectPart(part) }
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Farbton", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = editorText)
        Spacer(Modifier.weight(1f))
        Text("${color.hue.roundToInt()}°", fontSize = 12.sp, color = editorMuted)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(
                Brush.horizontalGradient(
                    (0..6).map { Color(hslToArgb(it * 60f, 0.85f, 0.5f)) }
                )
            )
    )
    CompactRgbSlider(
        value = color.hue,
        valueRange = 0f..359f,
        editorAccent = editorAccent,
        editorTrack = editorTrack,
        onValueChange = { newHue ->
            onChange(working.sign.withColor(selectedPart, color.copy(hue = newHue)))
        },
        onFinished = onFinished
    )

    val tone = PartTone(color.saturation, color.luminance)
    PartToneSliders(
        label = selectedPart.displayNameDe,
        swatch = color.color(),
        tone = tone,
        editorText = editorText,
        editorMuted = editorMuted,
        editorAccent = editorAccent,
        editorTrack = editorTrack,
        onChange = { newTone ->
            onChange(
                working.sign.withColor(
                    selectedPart,
                    color.copy(saturation = newTone.saturation, luminance = newTone.luminance)
                )
            )
        },
        onFinished = onFinished
    )
}

@Composable
private fun PartToneRow(
    part: RgbPart,
    color: Color,
    tone: PartTone,
    editorText: Color,
    editorMuted: Color,
    editorAccent: Color,
    editorTrack: Color,
    onChange: (PartTone) -> Unit,
    onFinished: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
                .border(1.dp, editorMuted.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = part.displayNameDe,
            modifier = Modifier.width(74.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = editorText,
            maxLines = 1
        )
        PartToneSliders(
            label = "",
            swatch = null,
            tone = tone,
            editorText = editorText,
            editorMuted = editorMuted,
            editorAccent = editorAccent,
            editorTrack = editorTrack,
            onChange = onChange,
            onFinished = onFinished,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PartToneSliders(
    label: String,
    swatch: Color?,
    tone: PartTone,
    editorText: Color,
    editorMuted: Color,
    editorAccent: Color,
    editorTrack: Color,
    onChange: (PartTone) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        if (label.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (swatch != null) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(swatch)
                            .border(1.dp, editorMuted.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = editorText)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Sättigung ${(tone.saturation * 100).roundToInt()} %",
                    fontSize = 10.sp,
                    color = editorMuted,
                    maxLines = 1
                )
                CompactRgbSlider(
                    value = tone.saturation,
                    valueRange = 0f..1f,
                    editorAccent = editorAccent,
                    editorTrack = editorTrack,
                    onValueChange = { onChange(tone.copy(saturation = it)) },
                    onFinished = onFinished
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Helligkeit ${(tone.luminance * 100).roundToInt()} %",
                    fontSize = 10.sp,
                    color = editorMuted,
                    maxLines = 1
                )
                CompactRgbSlider(
                    value = tone.luminance,
                    valueRange = 0f..1f,
                    editorAccent = editorAccent,
                    editorTrack = editorTrack,
                    onValueChange = { onChange(tone.copy(luminance = it)) },
                    onFinished = onFinished
                )
            }
        }
    }
}

@Composable
private fun CompactRgbSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    editorAccent: Color,
    editorTrack: Color,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        onValueChangeFinished = onFinished,
        valueRange = valueRange,
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp),
        colors = SliderDefaults.colors(
            thumbColor = editorAccent,
            activeTrackColor = editorAccent,
            inactiveTrackColor = editorTrack,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent
        )
    )
}

@Composable
private fun EditorChip(
    label: String,
    selected: Boolean,
    accent: Color,
    textColor: Color,
    borderColor: Color,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, if (selected) accent else borderColor.copy(alpha = 0.55f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else textColor,
            maxLines = 1
        )
    }
}

private fun SignPalette.partFor(part: RgbPart): SignPartColor = when (part) {
    RgbPart.BACKGROUND -> background
    RgbPart.BORDER -> border
    RgbPart.TEXT, RgbPart.ICON -> text
}

private fun SignPalette.withColor(part: RgbPart, color: SignPartColor): SignPalette = when (part) {
    RgbPart.BACKGROUND -> copy(background = color)
    RgbPart.BORDER -> copy(border = color)
    RgbPart.TEXT, RgbPart.ICON -> copy(text = color)
}

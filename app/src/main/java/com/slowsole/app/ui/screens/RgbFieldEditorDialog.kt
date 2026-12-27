package com.slowsole.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.ui.theme.ButtonPreset
import com.slowsole.app.ui.theme.HuePalette
import com.slowsole.app.ui.theme.PartTone
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.SignPartColor
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.ThemePaletteConfig
import com.slowsole.app.ui.theme.hslToArgb
import kotlin.math.roundToInt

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
    var selectedPart by remember(field) {
        mutableStateOf(
            if (field == ThemeField.SIGN && initialPart == RgbPart.ICON) RgbPart.BACKGROUND else initialPart
        )
    }
    val latestWorking by rememberUpdatedState(working)
    val isSign = field == ThemeField.SIGN
    val palette = working.palette(field)
    val selectedPreset = working.detectPreset(field, darkTheme)

    fun update(configUpdate: ThemePaletteConfig, saveNow: Boolean = false) {
        working = configUpdate
        if (saveNow) onSave(configUpdate)
    }

    fun closeAndSave() {
        onSave(working)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = { closeAndSave() },
        title = {
            Column {
                Text("RGB · ${field.displayNameDe}", fontWeight = FontWeight.Bold)
                Text(
                    text = field.detailDe,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live preview swatches for every part of this field.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val parts = if (isSign) {
                        listOf(RgbPart.BACKGROUND, RgbPart.BORDER, RgbPart.TEXT)
                    } else {
                        RgbPart.entries
                    }
                    parts.forEach { part ->
                        val color = if (isSign) {
                            working.sign.colorFor(part)
                        } else {
                            palette.color(part)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { selectedPart = part }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .background(color, RoundedCornerShape(12.dp))
                                    .border(
                                        width = if (selectedPart == part) 3.dp else 1.dp,
                                        color = if (selectedPart == part) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {}
                            Text(
                                text = part.displayNameDe,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (!isSign) {
                    Text(
                        text = "Button-Gruppe / Preset",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ButtonPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = {
                                    update(working.applyPreset(field, preset, darkTheme), saveNow = true)
                                },
                                label = { Text(preset.displayNameDe, maxLines = 1) }
                            )
                        }
                    }
                    Text(
                        text = "Alle Bereiche teilen sich den Hue-Wert. Nur Sättigung und Helligkeit werden je Bereich geändert.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "Schilder sind ein eigenes Feld mit frei wählbaren Farben für Hintergrund, Rahmen und Text.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val parts = if (isSign) {
                        listOf(RgbPart.BACKGROUND, RgbPart.BORDER, RgbPart.TEXT)
                    } else {
                        RgbPart.entries
                    }
                    parts.forEach { part ->
                        FilterChip(
                            selected = selectedPart == part,
                            onClick = { selectedPart = part },
                            label = { Text(part.displayNameDe, maxLines = 1) }
                        )
                    }
                }

                if (isSign) {
                    val current = working.sign.partFor(selectedPart)
                    SignColorSliders(
                        color = current,
                        onChange = { newColor ->
                            update(working.copy(sign = working.sign.withColor(selectedPart, newColor)))
                        },
                        onFinished = { onSave(latestWorking) }
                    )
                } else {
                    // Shared hue of the field.
                    Text(
                        text = "Hue · ${palette.hue.roundToInt()}°",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(
                                Brush.horizontalGradient(
                                    (0..6).map { Color(hslToArgb(it * 60f, 0.85f, 0.5f)) }
                                ),
                                RoundedCornerShape(4.dp)
                            )
                    )
                    Slider(
                        value = palette.hue,
                        onValueChange = { value ->
                            update(
                                working.updateField(field) { p: HuePalette -> p.withHue(value) }
                            )
                        },
                        onValueChangeFinished = { onSave(working) },
                        valueRange = 0f..359f
                    )

                    val tone = palette.tone(selectedPart)
                    ToneSliders(
                        label = selectedPart.displayNameDe,
                        hue = palette.hue,
                        tone = tone,
                        onChange = { newTone ->
                            update(
                                working.updateField(field) { p ->
                                    p.withTone(selectedPart, newTone)
                                }
                            )
                        },
                        onFinished = { onSave(latestWorking) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { closeAndSave() }) {
                Text("Fertig")
            }
        }
    )
}

@Composable
private fun ToneSliders(
    label: String,
    hue: Float,
    tone: PartTone,
    onChange: (PartTone) -> Unit,
    onFinished: () -> Unit
) {
    Text(
        text = "$label · Sättigung ${(tone.saturation * 100).roundToInt()} %",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color(hslToArgb(hue, 0f, tone.luminance)),
                        Color(hslToArgb(hue, 1f, tone.luminance))
                    )
                ),
                RoundedCornerShape(3.dp)
            )
    )
    Slider(
        value = tone.saturation,
        onValueChange = { onChange(tone.copy(saturation = it)) },
        onValueChangeFinished = onFinished,
        valueRange = 0f..1f
    )

    Text(
        text = "$label · Helligkeit ${(tone.luminance * 100).roundToInt()} %",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color(hslToArgb(hue, tone.saturation, 0f)),
                        Color(hslToArgb(hue, tone.saturation, 0.5f)),
                        Color(hslToArgb(hue, tone.saturation, 1f))
                    )
                ),
                RoundedCornerShape(3.dp)
            )
    )
    Slider(
        value = tone.luminance,
        onValueChange = { onChange(tone.copy(luminance = it)) },
        onValueChangeFinished = onFinished,
        valueRange = 0f..1f
    )
}

@Composable
private fun SignColorSliders(
    color: SignPartColor,
    onChange: (SignPartColor) -> Unit,
    onFinished: () -> Unit
) {
    Text(
        text = "Farbton ${color.hue.roundToInt()}°",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(
                Brush.horizontalGradient(
                    (0..6).map { Color(hslToArgb(it * 60f, 0.85f, 0.5f)) }
                ),
                RoundedCornerShape(4.dp)
            )
    )
    Slider(
        value = color.hue,
        onValueChange = { onChange(color.copy(hue = it)) },
        onValueChangeFinished = onFinished,
        valueRange = 0f..359f
    )
    ToneSliders(
        label = "Farbe",
        hue = color.hue,
        tone = PartTone(color.saturation, color.luminance),
        onChange = { onChange(color.copy(saturation = it.saturation, luminance = it.luminance)) },
        onFinished = onFinished
    )
}

private fun com.slowsole.app.ui.theme.SignPalette.partFor(part: RgbPart): SignPartColor = when (part) {
    RgbPart.BACKGROUND -> background
    RgbPart.BORDER -> border
    RgbPart.TEXT, RgbPart.ICON -> text
}

private fun com.slowsole.app.ui.theme.SignPalette.colorFor(part: RgbPart): Color = partFor(part).color()

private fun com.slowsole.app.ui.theme.SignPalette.withColor(
    part: RgbPart,
    color: SignPartColor
): com.slowsole.app.ui.theme.SignPalette = when (part) {
    RgbPart.BACKGROUND -> copy(background = color)
    RgbPart.BORDER -> copy(border = color)
    RgbPart.TEXT, RgbPart.ICON -> copy(text = color)
}

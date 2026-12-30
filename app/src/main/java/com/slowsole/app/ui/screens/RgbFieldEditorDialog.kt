package com.slowsole.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

private val StudioBgDark = Color(0xF511141C)
private val StudioBgLight = Color(0xF7FFFFFF)
private val StudioBorderDark = Color(0xFF2D3648)
private val StudioBorderLight = Color(0xFFCBD5E1)
private val StudioAccent = Color(0xFF38BDF8)

/**
 * Floating top RGB Studio bar shown on every tab while RGB mode is active.
 * Gives 1-tap access to All Fields & Starter Palettes, Undo, and Save & Exit without hunting.
 */
@Composable
fun RgbStudioTopBar(
    activeField: ThemeField?,
    canUndo: Boolean,
    darkTheme: Boolean,
    onOpenPicker: () -> Unit,
    onUndo: () -> Unit,
    onExitAndSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (darkTheme) StudioBgDark else StudioBgLight
    val border = if (darkTheme) StudioBorderDark else StudioBorderLight
    val text = if (darkTheme) Color(0xFFF3F4F6) else Color(0xFF0F172A)
    val muted = text.copy(alpha = 0.65f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = bg,
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.2.dp, border, RoundedCornerShape(50))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(
                                    Color(0xFFEF4444),
                                    Color(0xFFEAB308),
                                    Color(0xFF22C55E),
                                    Color(0xFF38BDF8),
                                    Color(0xFFA855F7),
                                    Color(0xFFEF4444)
                                )
                            )
                        )
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeField?.displayNameDe ?: "RGB-Modus",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Tippen = Farbe · Wischen = Tab",
                        fontSize = 10.sp,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // All fields & starter themes picker
                StudioPillButton(
                    icon = Icons.Default.Palette,
                    label = "Felder",
                    background = StudioAccent.copy(alpha = 0.16f),
                    contentColor = StudioAccent,
                    onClick = onOpenPicker
                )

                // 1-tap Undo
                StudioIconButton(
                    icon = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Rückgängig",
                    enabled = canUndo,
                    tint = if (canUndo) text else muted.copy(alpha = 0.35f),
                    onClick = onUndo
                )

                // Save & exit RGB mode
                StudioPillButton(
                    icon = Icons.Default.Check,
                    label = "Fertig",
                    background = Color(0xFF16A34A),
                    contentColor = Color.White,
                    onClick = onExitAndSave
                )
            }
        }
    }
}

/**
 * Docked, scrim-free live RGB editor panel.
 * - Keeps 65% of the app brightly visible and updating live at 60 fps on every slider pixel!
 * - Auto-docks to TOP when the user taps an element in the bottom half (e.g. NavigationBar),
 *   or BOTTOM otherwise; can be flipped manually with 1 tap.
 * - Zero scrolling required: Hue rainbow on top + Sat/Light gradient sliders for Background, Border, Text, Icon.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RgbFieldEditorDialog(
    field: ThemeField,
    initialPart: RgbPart,
    config: ThemePaletteConfig,
    @Suppress("UNUSED_PARAMETER") themeMode: ThemeMode,
    darkTheme: Boolean,
    dockAtTop: Boolean,
    onToggleDock: () -> Unit,
    onBeginEdit: () -> Unit,
    onLiveChange: (ThemePaletteConfig) -> Unit,
    onCommit: (ThemePaletteConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val latestConfig by rememberUpdatedState(config)
    var selectedSignPart by remember(field, initialPart) {
        mutableStateOf(
            if (field == ThemeField.SIGN && initialPart == RgbPart.ICON) RgbPart.BACKGROUND else initialPart
        )
    }

    val isSign = field == ThemeField.SIGN
    val editorBg = if (darkTheme) StudioBgDark else StudioBgLight
    val editorBorder = if (darkTheme) StudioBorderDark else StudioBorderLight
    val editorText = if (darkTheme) Color(0xFFF3F4F6) else Color(0xFF0F172A)
    val editorMuted = editorText.copy(alpha = 0.62f)
    val sheetShape = if (dockAtTop) {
        RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
    } else {
        RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    }

    val swatchColor = if (isSign) {
        config.sign.border.color()
    } else {
        config.palette(field).color(RgbPart.BACKGROUND)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = if (dockAtTop) Alignment.TopCenter else Alignment.BottomCenter
    ) {
        Surface(
            shape = sheetShape,
            color = editorBg,
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (dockAtTop) Modifier.statusBarsPadding() else Modifier.navigationBarsPadding())
                .border(1.2.dp, editorBorder, sheetShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Header row: field badge + group subtitle + Auto-Contrast / Reset / Flip / Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = field.displayNameDe,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = editorText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when {
                            isSign -> "Freie Farben für Schild-Fläche, Rand & Text"
                            config.canonicalGroup(field) != null -> "Gruppe ${config.presetFor(field).displayNameDe} · wirkt auf alle"
                            config.presetFor(field) != ButtonPreset.CUSTOM -> "Verknüpft mit Gruppe ${config.presetFor(field).displayNameDe}"
                            else -> "Eigenes Feld (Custom) · 1 Hue"
                        }
                        Text(
                            text = subtitle,
                            fontSize = 10.sp,
                            color = editorMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    StudioIconButton(
                        icon = Icons.Default.Contrast,
                        contentDescription = "Auto-Kontrast",
                        tint = StudioAccent,
                        onClick = {
                            onBeginEdit()
                            val fixed = latestConfig.autoContrast(field)
                            onLiveChange(fixed)
                            onCommit(fixed)
                        }
                    )
                    StudioIconButton(
                        icon = Icons.Default.RestartAlt,
                        contentDescription = "Feld zurücksetzen",
                        tint = editorMuted,
                        onClick = {
                            onBeginEdit()
                            val reset = latestConfig.resetField(field, darkTheme)
                            onLiveChange(reset)
                            onCommit(reset)
                        }
                    )
                    StudioIconButton(
                        icon = Icons.Default.SwapVert,
                        contentDescription = if (dockAtTop) "Nach unten legen" else "Nach oben legen",
                        tint = editorMuted,
                        onClick = onToggleDock
                    )
                    StudioIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Panel schließen",
                        tint = editorText,
                        onClick = onDismiss
                    )
                }

                if (isSign) {
                    SignEditorContent(
                        config = config,
                        selectedPart = selectedSignPart,
                        onSelectPart = { selectedSignPart = it },
                        editorText = editorText,
                        editorMuted = editorMuted,
                        onBeginEdit = onBeginEdit,
                        onLiveChange = { newSign -> onLiveChange(latestConfig.copy(sign = newSign)) },
                        onCommit = { onCommit(latestConfig) }
                    )
                } else {
                    if (config.canonicalGroup(field) == null) {
                        GroupSelectorRow(
                            selected = config.presetFor(field),
                            editorText = editorText,
                            editorMuted = editorMuted,
                            onSelect = { preset ->
                                onBeginEdit()
                                val updated = latestConfig.applyPreset(field, preset, darkTheme)
                                onLiveChange(updated)
                                onCommit(updated)
                            }
                        )
                    }

                    val palette = config.palette(field)

                    // 1. Full-width rainbow Hue slider directly on the gradient bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Hue",
                            modifier = Modifier.width(68.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = editorText
                        )
                        GradientTrackSlider(
                            value = palette.hue,
                            valueRange = 0f..359f,
                            trackColors = RAINBOW_COLORS,
                            thumbColor = Color(hslToArgb(palette.hue, 0.90f, 0.50f)),
                            onDragStart = onBeginEdit,
                            onValueChange = { newHue ->
                                onLiveChange(latestConfig.updateField(field) { p: HuePalette -> p.withHue(newHue) })
                            },
                            onDragEnd = { onCommit(latestConfig) },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${palette.hue.roundToInt()}°",
                            modifier = Modifier.width(32.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = editorMuted
                        )
                    }

                    // 2. Background, Border, Text, Icons: live-gradient Saturation + Luminance sliders
                    RgbPart.entries.forEach { part ->
                        val tone = palette.tone(part)
                        val resultingColor = palette.color(part)
                        val isHighlightedPart = part == initialPart
                        PartGradientRow(
                            part = part,
                            hue = palette.hue,
                            tone = tone,
                            resultingColor = resultingColor,
                            highlighted = isHighlightedPart,
                            editorText = editorText,
                            editorMuted = editorMuted,
                            onDragStart = onBeginEdit,
                            onChange = { newTone ->
                                onLiveChange(latestConfig.updateField(field) { p -> p.withTone(part, newTone) })
                            },
                            onDragEnd = { onCommit(latestConfig) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact picker sheet for jumping directly to ANY ThemeField (even off-screen/alert states)
 * or applying a curated 1-tap starter palette.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RgbFieldPickerSheet(
    config: ThemePaletteConfig,
    darkTheme: Boolean,
    onSelectField: (ThemeField) -> Unit,
    onApplyTheme: (ThemePaletteConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val bg = if (darkTheme) StudioBgDark else StudioBgLight
    val border = if (darkTheme) StudioBorderDark else StudioBorderLight
    val text = if (darkTheme) Color(0xFFF3F4F6) else Color(0xFF0F172A)
    val muted = text.copy(alpha = 0.62f)
    val curated = remember(darkTheme) { ThemePaletteConfig.curatedThemes(darkTheme) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        Surface(
            shape = shape,
            color = bg,
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .border(1.2.dp, border, shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Felder & Schnell-Vorlagen",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = text,
                        modifier = Modifier.weight(1f)
                    )
                    StudioIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Schließen",
                        tint = text,
                        onClick = onDismiss
                    )
                }

                // 1-tap starter palettes
                Text("Schnell-Vorlagen (1 Tipp)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = muted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    curated.forEach { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(text.copy(alpha = 0.08f))
                                .border(1.dp, border, RoundedCornerShape(50))
                                .clickable {
                                    onApplyTheme(preset.config)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(preset.previewColor)
                                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                            )
                            Text(preset.nameDe, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = text)
                        }
                    }
                }

                // Direct jump to every field
                Text("Alle Farbfelder direkt bearbeiten", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = muted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ThemeField.entries.forEach { field ->
                        val swatch = if (field == ThemeField.SIGN) {
                            config.sign.border.color()
                        } else {
                            config.palette(field).color(RgbPart.BACKGROUND)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(text.copy(alpha = 0.07f))
                                .border(1.dp, border, RoundedCornerShape(10.dp))
                                .clickable { onSelectField(field) }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(swatch)
                                    .border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(3.dp))
                            )
                            Text(field.displayNameDe, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = text)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupSelectorRow(
    selected: ButtonPreset,
    editorText: Color,
    editorMuted: Color,
    onSelect: (ButtonPreset) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ButtonPreset.entries.forEach { preset ->
            EditorChip(
                label = preset.displayNameDe,
                selected = selected == preset,
                accent = StudioAccent,
                textColor = editorText,
                borderColor = editorMuted,
                onClick = { onSelect(preset) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignEditorContent(
    config: ThemePaletteConfig,
    selectedPart: RgbPart,
    onSelectPart: (RgbPart) -> Unit,
    editorText: Color,
    editorMuted: Color,
    onBeginEdit: () -> Unit,
    onLiveChange: (SignPalette) -> Unit,
    onCommit: () -> Unit
) {
    val parts = listOf(RgbPart.BACKGROUND, RgbPart.BORDER, RgbPart.TEXT)
    val color = config.sign.partFor(selectedPart)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact live sign preview (complements the giant live sign visible in Cockpit!)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(config.sign.background.color())
                .border(5.dp, config.sign.border.color(), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "80",
                color = config.sign.text.color(),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                parts.forEach { part ->
                    EditorChip(
                        label = part.displayNameDe,
                        selected = selectedPart == part,
                        accent = StudioAccent,
                        textColor = editorText,
                        borderColor = editorMuted,
                        onClick = { onSelectPart(part) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EditorChip(
                    label = "Nacht",
                    selected = false,
                    accent = editorMuted,
                    textColor = editorMuted,
                    borderColor = editorMuted,
                    onClick = {
                        onBeginEdit()
                        onLiveChange(SignPalette.Default)
                        onCommit()
                    }
                )
                EditorChip(
                    label = "Klassisch",
                    selected = false,
                    accent = editorMuted,
                    textColor = editorMuted,
                    borderColor = editorMuted,
                    onClick = {
                        onBeginEdit()
                        onLiveChange(
                            SignPalette(
                                background = SignPartColor(0f, 0f, 1f),
                                border = SignPartColor(0f, 0.78f, 0.50f),
                                text = SignPartColor(0f, 0f, 0.04f)
                            )
                        )
                        onCommit()
                    }
                )
            }
        }
    }

    // Hue
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Farbton", modifier = Modifier.width(68.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = editorText)
        GradientTrackSlider(
            value = color.hue,
            valueRange = 0f..359f,
            trackColors = RAINBOW_COLORS,
            thumbColor = Color(hslToArgb(color.hue, 0.90f, 0.50f)),
            onDragStart = onBeginEdit,
            onValueChange = { newHue ->
                onLiveChange(config.sign.withColor(selectedPart, color.copy(hue = newHue)))
            },
            onDragEnd = onCommit,
            modifier = Modifier.weight(1f)
        )
        Text("${color.hue.roundToInt()}°", modifier = Modifier.width(34.dp), fontSize = 11.sp, color = editorMuted)
    }

    // Saturation
    val previewLum = color.luminance.coerceIn(0.18f, 0.82f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Sättigung", modifier = Modifier.width(68.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = editorText)
        GradientTrackSlider(
            value = color.saturation,
            valueRange = 0f..1f,
            trackColors = listOf(
                Color(hslToArgb(color.hue, 0f, previewLum)),
                Color(hslToArgb(color.hue, 1f, previewLum))
            ),
            thumbColor = color.color(),
            onDragStart = onBeginEdit,
            onValueChange = { newSat ->
                onLiveChange(config.sign.withColor(selectedPart, color.copy(saturation = newSat)))
            },
            onDragEnd = onCommit,
            modifier = Modifier.weight(1f)
        )
        Text("${(color.saturation * 100).roundToInt()}%", modifier = Modifier.width(34.dp), fontSize = 11.sp, color = editorMuted)
    }

    // Luminance
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Helligkeit", modifier = Modifier.width(68.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = editorText)
        GradientTrackSlider(
            value = color.luminance,
            valueRange = 0f..1f,
            trackColors = listOf(
                Color.Black,
                Color(hslToArgb(color.hue, color.saturation, 0.5f)),
                Color.White
            ),
            thumbColor = color.color(),
            onDragStart = onBeginEdit,
            onValueChange = { newLum ->
                onLiveChange(config.sign.withColor(selectedPart, color.copy(luminance = newLum)))
            },
            onDragEnd = onCommit,
            modifier = Modifier.weight(1f)
        )
        Text("${(color.luminance * 100).roundToInt()}%", modifier = Modifier.width(34.dp), fontSize = 11.sp, color = editorMuted)
    }
}

@Composable
private fun PartGradientRow(
    part: RgbPart,
    hue: Float,
    tone: PartTone,
    resultingColor: Color,
    highlighted: Boolean,
    editorText: Color,
    editorMuted: Color,
    onDragStart: () -> Unit,
    onChange: (PartTone) -> Unit,
    onDragEnd: () -> Unit
) {
    val satPreviewLum = tone.luminance.coerceIn(0.20f, 0.80f)
    val satTrack = remember(hue, satPreviewLum) {
        listOf(
            Color(hslToArgb(hue, 0f, satPreviewLum)),
            Color(hslToArgb(hue, 1f, satPreviewLum))
        )
    }
    val lumTrack = remember(hue, tone.saturation) {
        listOf(
            Color.Black,
            Color(hslToArgb(hue, tone.saturation, 0.5f)),
            Color.White
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.width(78.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(resultingColor)
                    .border(
                        width = if (highlighted) 1.5.dp else 1.dp,
                        color = if (highlighted) StudioAccent else editorMuted.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(3.dp)
                    )
            )
            Text(
                text = part.displayNameDe,
                fontSize = 11.sp,
                fontWeight = if (highlighted) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (highlighted) StudioAccent else editorText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Saturation gradient slider
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Sat ${(tone.saturation * 100).roundToInt()}%",
                fontSize = 9.sp,
                color = editorMuted,
                maxLines = 1
            )
            GradientTrackSlider(
                value = tone.saturation,
                valueRange = 0f..1f,
                trackColors = satTrack,
                thumbColor = resultingColor,
                onDragStart = onDragStart,
                onValueChange = { onChange(tone.copy(saturation = it)) },
                onDragEnd = onDragEnd
            )
        }

        // Luminance gradient slider
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Hell ${(tone.luminance * 100).roundToInt()}%",
                fontSize = 9.sp,
                color = editorMuted,
                maxLines = 1
            )
            GradientTrackSlider(
                value = tone.luminance,
                valueRange = 0f..1f,
                trackColors = lumTrack,
                thumbColor = resultingColor,
                onDragStart = onDragStart,
                onValueChange = { onChange(tone.copy(luminance = it)) },
                onDragEnd = onDragEnd
            )
        }
    }
}

/**
 * Silky-smooth touch-accurate color gradient slider (tap anywhere to jump OR drag cleanly).
 * Renders the thumb directly on the live color gradient track — zero wasted Material padding
 * and always 100% visible regardless of the edited color.
 */
@Composable
private fun GradientTrackSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    trackColors: List<Color>,
    thumbColor: Color,
    onDragStart: () -> Unit,
    onValueChange: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestOnStart by rememberUpdatedState(onDragStart)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnEnd by rememberUpdatedState(onDragEnd)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    fun mapXToValue(x: Float, widthPx: Float): Float {
        val pad = 10f
        val usable = (widthPx - pad * 2f).coerceAtLeast(1f)
        val frac = ((x - pad) / usable).coerceIn(0f, 1f)
        return valueRange.start + frac * span
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(valueRange) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val w = size.width.toFloat()
                    latestOnStart()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnChange(mapXToValue(down.position.x, w))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        latestOnChange(mapXToValue(change.position.x, w))
                    }
                    latestOnEnd()
                }
            }
    ) {
        val thumbRadius = 8.5.dp.toPx()
        val trackHeight = 10.dp.toPx()
        val trackLeft = thumbRadius
        val trackWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
        val trackTop = (size.height - trackHeight) / 2f
        val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        // Live color gradient pill track
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = trackColors,
                startX = trackLeft,
                endX = trackLeft + trackWidth
            ),
            topLeft = Offset(trackLeft, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = corner
        )

        // Subtle crisp outline so white/black ends remain defined
        drawRoundRect(
            color = Color.White.copy(alpha = 0.28f),
            topLeft = Offset(trackLeft, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = corner,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
        )

        val thumbCx = trackLeft + fraction * trackWidth
        val thumbCy = size.height / 2f

        // Soft shadow under thumb
        drawCircle(
            color = Color.Black.copy(alpha = 0.45f),
            radius = thumbRadius + 1.5.dp.toPx(),
            center = Offset(thumbCx, thumbCy + 1.dp.toPx())
        )
        // High-contrast white ring
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = Offset(thumbCx, thumbCy)
        )
        // Resulting color fill inside thumb
        drawCircle(
            color = thumbColor,
            radius = thumbRadius - 2.3.dp.toPx(),
            center = Offset(thumbCx, thumbCy)
        )
    }
}

@Composable
private fun StudioPillButton(
    icon: ImageVector,
    label: String,
    background: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(14.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = contentColor, maxLines = 1)
    }
}

@Composable
private fun StudioIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(18.dp))
    }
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
            .border(1.dp, if (selected) accent else borderColor.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else textColor,
            maxLines = 1
        )
    }
}

private val RAINBOW_COLORS = (0..6).map { Color(hslToArgb(it * 60f, 0.90f, 0.50f)) }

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

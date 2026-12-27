package com.slowsole.app.ui.theme

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.abs

data class RgbTargetHit(val field: ThemeField, val part: RgbPart)

private data class FieldTarget(
    val bounds: Rect,
    val field: ThemeField,
    val part: RgbPart
)

private data class ActionTarget(
    val bounds: Rect,
    val onClick: () -> Unit
)

/** Tracks currently laid-out UI regions so a tap in RGB mode can resolve what was touched. */
class RgbFieldRegistry {
    private val fieldTargets = mutableStateMapOf<Any, FieldTarget>()
    private val actionTargets = mutableStateMapOf<Any, ActionTarget>()

    fun registerField(key: Any, bounds: Rect, field: ThemeField, part: RgbPart) {
        if (bounds.width <= 0f || bounds.height <= 0f) return
        fieldTargets[key] = FieldTarget(bounds, field, part)
    }

    fun registerAction(key: Any, bounds: Rect, onClick: () -> Unit) {
        if (bounds.width <= 0f || bounds.height <= 0f) return
        actionTargets[key] = ActionTarget(bounds, onClick)
    }

    fun unregister(key: Any) {
        fieldTargets.remove(key)
        actionTargets.remove(key)
    }

    fun hitAction(x: Float, y: Float): (() -> Unit)? {
        val point = Offset(x, y)
        return actionTargets.values
            .filter { it.bounds.contains(point) }
            .minByOrNull { it.bounds.width * it.bounds.height }
            ?.onClick
    }

    fun hitField(x: Float, y: Float): RgbTargetHit? {
        val point = Offset(x, y)
        val hit = fieldTargets.values
            .filter { it.bounds.contains(point) }
            .minByOrNull { it.bounds.width * it.bounds.height }
            ?: return null
        return RgbTargetHit(hit.field, hit.part)
    }
}

val LocalRgbRegistry = compositionLocalOf<RgbFieldRegistry?> { null }

/** Marks a composable as an RGB-editable field/part. Inactive until RGB mode is enabled. */
@Composable
fun Modifier.rgbField(field: ThemeField, part: RgbPart = RgbPart.BACKGROUND): Modifier {
    val registry = LocalRgbRegistry.current ?: return this
    val key = remember { Any() }
    DisposableEffect(key, registry) {
        onDispose { registry.unregister(key) }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            registry.registerField(key, coords.boundsInRoot(), field, part)
        }
    }
}

/** Makes a control (e.g. "RGB beenden & speichern") clickable even while RGB mode blocks the rest of the UI. */
@Composable
fun Modifier.rgbAction(onClick: () -> Unit): Modifier {
    val registry = LocalRgbRegistry.current ?: return this
    val key = remember { Any() }
    val latestClick by rememberUpdatedState(onClick)
    DisposableEffect(key, registry) {
        onDispose { registry.unregister(key) }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            registry.registerAction(key, coords.boundsInRoot()) { latestClick() }
        }
    }
}

/**
 * Transparent touch catcher used while RGB mode is active.
 * Taps open the colour editor for the tapped field; horizontal swipes still switch tabs.
 */
@Composable
fun RgbTouchOverlay(
    enabled: Boolean,
    onFieldTap: (ThemeField, RgbPart) -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
) {
    if (!enabled) return
    val registry = LocalRgbRegistry.current ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(enabled, registry) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    var lastX = start.x
                    var dragged = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!dragged) {
                                val action = registry.hitAction(start.x, start.y)
                                if (action != null) {
                                    action()
                                } else {
                                    registry.hitField(start.x, start.y)?.let { hit ->
                                        onFieldTap(hit.field, hit.part)
                                    }
                                }
                            } else {
                                val dx = lastX - start.x
                                if (dx < -64f) onSwipeLeft() else if (dx > 64f) onSwipeRight()
                            }
                            change.consume()
                            break
                        }
                        lastX = change.position.x
                        if (!dragged && abs(lastX - start.x) > viewConfiguration.touchSlop) {
                            dragged = true
                        }
                        change.consume()
                    }
                }
            }
    )
}

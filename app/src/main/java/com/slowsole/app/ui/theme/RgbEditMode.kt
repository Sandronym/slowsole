package com.slowsole.app.ui.theme

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.abs
import kotlin.math.hypot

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

    private val scrollHandlers = LinkedHashMap<Any, (Float) -> Unit>()

    fun registerScroll(key: Any, handler: (Float) -> Unit) {
        scrollHandlers[key] = handler
    }

    fun unregisterScroll(key: Any) {
        scrollHandlers.remove(key)
    }

    /** Scrolls the currently visible page while RGB mode is intercepting touches. */
    fun scrollBy(delta: Float) {
        scrollHandlers.values.lastOrNull()?.invoke(delta)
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

/** Lets the RGB touch overlay vertically scroll the page underneath it. */
@Composable
fun RegisterRgbScroll(scrollableState: ScrollableState) {
    val registry = LocalRgbRegistry.current ?: return
    val key = remember { Any() }
    val latestState by rememberUpdatedState(scrollableState)
    DisposableEffect(key, registry) {
        registry.registerScroll(key) { delta ->
            // Finger moves up (negative dy) -> content scrolls down (positive scroll delta).
            latestState.dispatchRawDelta(-delta)
        }
        onDispose { registry.unregisterScroll(key) }
    }
}

val LocalRgbRegistry = compositionLocalOf<RgbFieldRegistry?> { null }

/** Marks a composable as an RGB-editable field/part. Inactive until RGB mode is enabled. */
@Composable
fun Modifier.rgbField(field: ThemeField, part: RgbPart = RgbPart.BACKGROUND): Modifier {
    val registry = LocalRgbRegistry.current ?: return this
    val key = remember { Any() }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val latestField by rememberUpdatedState(field)
    val latestPart by rememberUpdatedState(part)
    DisposableEffect(key, registry) {
        onDispose {
            bounds = null
            registry.unregister(key)
        }
    }
    // Re-register whenever the semantic field/part changes even if layout bounds stay identical.
    SideEffect {
        bounds?.let { registry.registerField(key, it, field, part) }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rect = coords.boundsInRoot()
            bounds = rect
            registry.registerField(key, rect, latestField, latestPart)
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
    var bounds by remember { mutableStateOf<Rect?>(null) }
    SideEffect {
        bounds?.let { registry.registerAction(key, it) { latestClick() } }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rect = coords.boundsInRoot()
            bounds = rect
            registry.registerAction(key, rect) { latestClick() }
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
                    var mode = 0 // 0 = tap, 1 = horizontal swipe, 2 = vertical scroll
                    var lastX = start.x
                    var lastY = start.y
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (mode == 0) {
                                val action = registry.hitAction(start.x, start.y)
                                if (action != null) {
                                    action()
                                } else {
                                    registry.hitField(start.x, start.y)?.let { hit ->
                                        onFieldTap(hit.field, hit.part)
                                    }
                                }
                            } else if (mode == 1) {
                                val dx = lastX - start.x
                                if (dx < -64f) onSwipeLeft() else if (dx > 64f) onSwipeRight()
                            }
                            change.consume()
                            break
                        }
                        val x = change.position.x
                        val y = change.position.y
                        if (mode == 0) {
                            val dx = x - start.x
                            val dy = y - start.y
                            if (hypot(dx, dy) > viewConfiguration.touchSlop) {
                                mode = if (abs(dx) > abs(dy)) 1 else 2
                            }
                        }
                        if (mode == 2) {
                            registry.scrollBy(y - lastY)
                        } else {
                            lastX = x
                        }
                        lastY = y
                        change.consume()
                    }
                }
            }
    )
}

package com.slowsole.app.ui.theme

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot

data class RgbTargetHit(
    val field: ThemeField,
    val part: RgbPart,
    val tapYFraction: Float
)

private data class FieldTarget(
    val pageKey: Any?,
    val bounds: Rect,
    val field: ThemeField,
    val part: RgbPart
)

private data class ActionTarget(
    val pageKey: Any?,
    val bounds: Rect,
    val onClick: () -> Unit
)

private data class ScrollEntry(
    val pageKey: Any?,
    val handler: (Float) -> Unit
)

/**
 * Page-aware registry of laid-out UI regions so RGB mode hit-testing and vertical scrolling
 * ALWAYS target the currently visible pager tab (never off-screen HorizontalPager pages).
 */
class RgbFieldRegistry {
    private val fieldTargets = mutableStateMapOf<Any, FieldTarget>()
    private val actionTargets = mutableStateMapOf<Any, ActionTarget>()
    private val scrollHandlers = LinkedHashMap<Any, ScrollEntry>()

    var activePageKey: Any? by mutableStateOf(null)

    fun registerField(key: Any, pageKey: Any?, bounds: Rect, field: ThemeField, part: RgbPart) {
        if (bounds.width <= 0f || bounds.height <= 0f) return
        fieldTargets[key] = FieldTarget(pageKey, bounds, field, part)
    }

    fun registerAction(key: Any, pageKey: Any?, bounds: Rect, onClick: () -> Unit) {
        if (bounds.width <= 0f || bounds.height <= 0f) return
        actionTargets[key] = ActionTarget(pageKey, bounds, onClick)
    }

    fun unregister(key: Any) {
        fieldTargets.remove(key)
        actionTargets.remove(key)
    }

    fun registerScroll(key: Any, pageKey: Any?, handler: (Float) -> Unit) {
        scrollHandlers[key] = ScrollEntry(pageKey, handler)
    }

    fun unregisterScroll(key: Any) {
        scrollHandlers.remove(key)
    }

    /** Scrolls ONLY the currently visible page while RGB mode is intercepting touches. */
    fun scrollBy(delta: Float) {
        val active = activePageKey
        val matching = scrollHandlers.values.lastOrNull { it.pageKey == active }
            ?: scrollHandlers.values.lastOrNull { it.pageKey == null }
        matching?.handler?.invoke(delta)
    }

    private fun isVisibleOnCurrentPage(pageKey: Any?, bounds: Rect, viewportWidth: Float, viewportHeight: Float): Boolean {
        if (pageKey != null && activePageKey != null && pageKey != activePageKey) return false
        if (viewportWidth > 0f && (bounds.right <= 0f || bounds.left >= viewportWidth)) return false
        if (viewportHeight > 0f && (bounds.bottom <= 0f || bounds.top >= viewportHeight)) return false
        return true
    }

    fun hitAction(x: Float, y: Float, viewportWidth: Float, viewportHeight: Float): (() -> Unit)? {
        val point = Offset(x, y)
        return actionTargets.values
            .filter { isVisibleOnCurrentPage(it.pageKey, it.bounds, viewportWidth, viewportHeight) && it.bounds.contains(point) }
            .minByOrNull { it.bounds.width * it.bounds.height }
            ?.onClick
    }

    fun hitField(x: Float, y: Float, viewportWidth: Float, viewportHeight: Float): RgbTargetHit? {
        val point = Offset(x, y)
        val hit = fieldTargets.values
            .filter { isVisibleOnCurrentPage(it.pageKey, it.bounds, viewportWidth, viewportHeight) && it.bounds.contains(point) }
            .minByOrNull { it.bounds.width * it.bounds.height }
            ?: return null
        val yFraction = if (viewportHeight > 0f) (y / viewportHeight).coerceIn(0f, 1f) else 0.5f
        return RgbTargetHit(hit.field, hit.part, yFraction)
    }

    /** Returns visible bounds for all elements belonging to [field] (or sharing its button group). */
    fun highlightBoundsFor(
        field: ThemeField,
        config: ThemePaletteConfig,
        viewportWidth: Float,
        viewportHeight: Float
    ): List<Rect> {
        val targetPreset = config.presetFor(field)
        val matchesGroup = field != ThemeField.SIGN && targetPreset != ButtonPreset.CUSTOM
        return fieldTargets.values
            .filter { target ->
                if (!isVisibleOnCurrentPage(target.pageKey, target.bounds, viewportWidth, viewportHeight)) {
                    return@filter false
                }
                if (target.field == field) return@filter true
                matchesGroup && target.field != ThemeField.SIGN && config.presetFor(target.field) == targetPreset
            }
            // Prefer container/background bounds to keep highlights crisp rather than noisy per-letter boxes
            .let { matched ->
                val containers = matched.filter { it.part == RgbPart.BACKGROUND }
                (containers.ifEmpty { matched }).map { it.bounds }
            }
            .filter { it.width < viewportWidth * 0.99f || it.height < viewportHeight * 0.95f || field == ThemeField.BACKGROUND }
    }
}

/** Identifies which pager page a composable lives on (`null` = persistent global chrome such as bottom bar). */
val LocalRgbPageKey = compositionLocalOf<Any?> { null }

val LocalRgbRegistry = compositionLocalOf<RgbFieldRegistry?> { null }

/** Lets the RGB touch overlay vertically scroll the currently visible page underneath it. */
@Composable
fun RegisterRgbScroll(scrollableState: ScrollableState) {
    val registry = LocalRgbRegistry.current ?: return
    val pageKey = LocalRgbPageKey.current
    val key = remember { Any() }
    val latestState by rememberUpdatedState(scrollableState)
    DisposableEffect(key, registry, pageKey) {
        registry.registerScroll(key, pageKey) { delta ->
            latestState.dispatchRawDelta(-delta)
        }
        onDispose { registry.unregisterScroll(key) }
    }
}

/** Marks a composable as an RGB-editable field/part. Inactive until RGB mode is enabled. */
@Composable
fun Modifier.rgbField(field: ThemeField, part: RgbPart = RgbPart.BACKGROUND): Modifier {
    val registry = LocalRgbRegistry.current ?: return this
    val pageKey = LocalRgbPageKey.current
    val key = remember { Any() }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val latestField by rememberUpdatedState(field)
    val latestPart by rememberUpdatedState(part)
    val latestPageKey by rememberUpdatedState(pageKey)
    DisposableEffect(key, registry) {
        onDispose {
            bounds = null
            registry.unregister(key)
        }
    }
    SideEffect {
        bounds?.let { registry.registerField(key, pageKey, it, field, part) }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rect = coords.boundsInRoot()
            bounds = rect
            registry.registerField(key, latestPageKey, rect, latestField, latestPart)
        }
    }
}

/** Makes a control (e.g. "RGB beenden & speichern") clickable even while RGB mode blocks the rest of the UI. */
@Composable
fun Modifier.rgbAction(onClick: () -> Unit): Modifier {
    val registry = LocalRgbRegistry.current ?: return this
    val pageKey = LocalRgbPageKey.current
    val key = remember { Any() }
    val latestClick by rememberUpdatedState(onClick)
    val latestPageKey by rememberUpdatedState(pageKey)
    DisposableEffect(key, registry) {
        onDispose { registry.unregister(key) }
    }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    SideEffect {
        bounds?.let { registry.registerAction(key, pageKey, it) { latestClick() } }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rect = coords.boundsInRoot()
            bounds = rect
            registry.registerAction(key, latestPageKey, rect) { latestClick() }
        }
    }
}

/**
 * Transparent touch catcher active throughout RGB mode (even when the docked RGB editor sheet is open:
 * the editor sits ABOVE this layer, so taps on the visible app half switch immediately to the newly tapped element!).
 */
@Composable
fun RgbTouchOverlay(
    enabled: Boolean,
    onFieldTap: (RgbTargetHit) -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
) {
    if (!enabled) return
    val registry = LocalRgbRegistry.current ?: return
    val latestOnTap by rememberUpdatedState(onFieldTap)
    val latestLeft by rememberUpdatedState(onSwipeLeft)
    val latestRight by rememberUpdatedState(onSwipeRight)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(enabled, registry) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    val vpW = size.width.toFloat()
                    val vpH = size.height.toFloat()
                    var mode = 0 // 0 = tap, 1 = horizontal swipe, 2 = vertical scroll
                    var lastX = start.x
                    var lastY = start.y
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (mode == 0) {
                                val action = registry.hitAction(start.x, start.y, vpW, vpH)
                                if (action != null) {
                                    action()
                                } else {
                                    registry.hitField(start.x, start.y, vpW, vpH)?.let { hit ->
                                        latestOnTap(hit)
                                    }
                                }
                            } else if (mode == 1) {
                                val dx = lastX - start.x
                                if (dx < -64f) latestLeft() else if (dx > 64f) latestRight()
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

/**
 * Draws a crisp pulsing selection outline around all visible elements belonging to the currently edited
 * field/group so the user always sees unambiguously what is changing live.
 */
@Composable
fun RgbHighlightOverlay(
    selectedField: ThemeField?,
    config: ThemePaletteConfig
) {
    if (selectedField == null) return
    val registry = LocalRgbRegistry.current ?: return
    val transition = rememberInfiniteTransition(label = "rgb_highlight")
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rgb_highlight_alpha"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val rects = registry.highlightBoundsFor(selectedField, config, size.width, size.height)
        val strokePx = 2.5.dp.toPx()
        val cornerPx = 12.dp.toPx()
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
        rects.forEach { rect ->
            val inset = if (selectedField == ThemeField.BACKGROUND) 3.dp.toPx() else 0f
            val topLeft = Offset(rect.left + inset, rect.top + inset)
            val boxSize = Size(
                (rect.width - inset * 2f).coerceAtLeast(4f),
                (rect.height - inset * 2f).coerceAtLeast(4f)
            )
            // Dark outer halo for readability on light themes
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.45f * pulse),
                topLeft = topLeft,
                size = boxSize,
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(width = strokePx + 2.dp.toPx())
            )
            // Crisp cyan pulsing outline
            drawRoundRect(
                color = Color(0xFF38BDF8).copy(alpha = pulse),
                topLeft = topLeft,
                size = boxSize,
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(width = strokePx, pathEffect = dash)
            )
        }
    }
}

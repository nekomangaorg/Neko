package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal const val ZOOM_INTERACTION_THRESHOLD = 1.01f

/**
 * State holder managing scale, horizontal pan offset, and animations for the continuous Webtoon
 * viewer.
 */
@Stable
class WebtoonZoomState(
    initialScale: Float = 1f,
    initialOffsetX: Float = 0f,
) {
    var scale by mutableFloatStateOf(initialScale)
    var offsetX by mutableFloatStateOf(initialOffsetX)

    internal val scrollConnection: NestedScrollConnection = WebtoonZoomScrollConnection(this)

    private var flingJob: Job? = null

    fun cancelFling() {
        flingJob?.cancel()
        flingJob = null
    }

    suspend fun reset() {
        cancelFling()
        scale = 1f
        offsetX = 0f
    }

    /**
     * Moves the page sideways by [deltaX], a pointer movement as seen inside the zoomed layer, and
     * keeps it within the page edges for [viewportWidth]. The layer reports movement divided by
     * [scale] while [offsetX] is in screen pixels, so [deltaX] is multiplied by [scale] to keep the
     * page under the finger.
     */
    fun panBy(deltaX: Float, viewportWidth: Float) {
        val maxOffsetX = maxHorizontalOffset(viewportWidth, scale)
        offsetX = (offsetX + deltaX * scale).coerceIn(-maxOffsetX, maxOffsetX)
    }

    /**
     * Applies one event from a two-finger pinch gesture. Scales the page by [zoomChange] within
     * [minScale]..[maxScale]. Multiplies [panX] by the pre-event layer scale so the page tracks the
     * fingers in screen pixels.
     */
    fun pinchBy(
        zoomChange: Float,
        panX: Float,
        viewportWidth: Float,
        minScale: Float,
        maxScale: Float,
    ) {
        val layerScale = scale
        scale = (scale * zoomChange).coerceIn(minScale, maxScale)
        offsetX =
            if (scale > 1f) {
                val maxOffsetX = maxHorizontalOffset(viewportWidth, scale)
                (offsetX + panX * layerScale).coerceIn(-maxOffsetX, maxOffsetX)
            } else {
                0f
            }
    }

    /**
     * Moves the page sideways after a lift at [velocityX] screen pixels per second. [decay] sets
     * how the page slows down. [offsetX] stays between -[maxOffsetX] and [maxOffsetX]. The page
     * stops at its edge, and the rest of the velocity is dropped.
     */
    fun flingHorizontal(
        coroutineScope: CoroutineScope,
        velocityX: Float,
        maxOffsetX: Float,
        decay: DecayAnimationSpec<Float>,
    ) {
        cancelFling()
        flingJob = coroutineScope.launch {
            val animX = Animatable(offsetX)
            animX.updateBounds(-maxOffsetX, maxOffsetX)
            animX.animateDecay(velocityX, decay) { offsetX = value }
        }
    }

    suspend fun toggleDoubleTapZoom(
        tapPos: Offset,
        viewportWidth: Float,
        animDuration: Int = 300,
    ) {
        cancelFling()
        val duration = animDuration.coerceAtLeast(100)
        if (scale > ZOOM_INTERACTION_THRESHOLD || scale < 0.95f) {
            coroutineScope {
                val animScale = Animatable(scale)
                val animX = Animatable(offsetX)
                launch { animScale.animateTo(1f, tween(duration)) { scale = value } }
                launch { animX.animateTo(0f, tween(duration)) { offsetX = value } }
            }
        } else {
            val targetScale = 2.5f
            val targetX = ((viewportWidth / 2f) - tapPos.x) * (targetScale - 1f)
            val maxOffsetX = maxHorizontalOffset(viewportWidth, targetScale)
            val boundedX = targetX.coerceIn(-maxOffsetX, maxOffsetX)

            coroutineScope {
                val animScale = Animatable(scale)
                val animX = Animatable(offsetX)
                launch { animScale.animateTo(targetScale, tween(duration)) { scale = value } }
                launch { animX.animateTo(boundedX, tween(duration)) { offsetX = value } }
            }
        }
    }
}

@Composable fun rememberWebtoonZoomState(): WebtoonZoomState = remember { WebtoonZoomState() }

/**
 * Modifier extracting multi-touch pinch-to-zoom, horizontal panning, velocity tracking, and fling
 * deceleration physics.
 */
fun Modifier.webtoonZoomable(
    state: WebtoonZoomState,
    enableZoomOut: Boolean = false,
    coroutineScope: CoroutineScope,
): Modifier =
    this.graphicsLayer {
            scaleX = state.scale
            scaleY = state.scale
            translationX = state.offsetX
            translationY = 0f
        }
        .nestedScroll(state.scrollConnection)
        .pointerInput(enableZoomOut) {
            val velocityTracker = VelocityTracker()
            val decay = splineBasedDecay<Float>(this)
            awaitEachGesture {
                val minScale = if (enableZoomOut) 0.5f else 1f
                val maxScale = 3f

                val down = awaitFirstDown(requireUnconsumed = false)
                state.cancelFling()
                // The positions in this layer are divided by the scale and move with the page.
                // addPointerInputChange tracks the event's screen position, so the fling velocity
                // is in screen pixels like offsetX.
                velocityTracker.resetTracking()
                velocityTracker.addPointerInputChange(down)

                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val activePointers = event.changes.filter { it.pressed }

                    if (activePointers.size >= 2) {
                        state.pinchBy(
                            zoomChange = event.calculateZoom(),
                            panX = event.calculatePan().x,
                            viewportWidth = size.width.toFloat(),
                            minScale = minScale,
                            maxScale = maxScale,
                        )

                        event.changes.forEach {
                            if (it.positionChanged()) {
                                it.consume()
                            }
                        }
                    } else if (activePointers.size == 1) {
                        val change = activePointers.first()
                        velocityTracker.addPointerInputChange(change)

                        if (state.scale > ZOOM_INTERACTION_THRESHOLD) {
                            val panX = change.position.x - change.previousPosition.x
                            if (panX != 0f) {
                                state.panBy(panX, size.width.toFloat())
                            }
                        }
                    } else {
                        // The tracker resets on a lift that comes over 40 ms after the
                        // last move, so a finger that stopped before lifting does not fling.
                        event.changes.forEach {
                            if (it.changedToUpIgnoreConsumed()) {
                                velocityTracker.addPointerInputChange(it)
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })

                if (state.scale < 1f && !enableZoomOut) {
                    coroutineScope.launch {
                        val animScale = Animatable(state.scale)
                        val animX = Animatable(state.offsetX)
                        launch { animScale.animateTo(1f, tween(200)) { state.scale = value } }
                        launch { animX.animateTo(0f, tween(200)) { state.offsetX = value } }
                    }
                } else if (state.scale > ZOOM_INTERACTION_THRESHOLD) {
                    val maxVelocity = viewConfiguration.maximumFlingVelocity
                    val velocity =
                        velocityTracker.calculateVelocity(Velocity(maxVelocity, maxVelocity))
                    val velocityX = velocity.x
                    if (abs(velocityX) > 100f) {
                        val maxOffsetX = maxHorizontalOffset(size.width.toFloat(), state.scale)
                        state.flingHorizontal(coroutineScope, velocityX, maxOffsetX, decay)
                    }
                }
            }
        }

/**
 * NestedScrollConnection that scales vertical fling velocities by (1 / scale) when zoomed in. The
 * LazyColumn sits inside the zoom layer, so a drag reaches it already divided by the scale and
 * tracks the finger 1:1 on screen, like horizontal panning. Its fling velocity is tracked from
 * screen positions, so only the fling needs scaling.
 */
internal class WebtoonZoomScrollConnection(
    private val state: WebtoonZoomState,
) : NestedScrollConnection {

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (state.scale > ZOOM_INTERACTION_THRESHOLD) {
            val consumedY = calculateZoomScrollConsumption(available.y, state.scale)
            return Velocity(0f, consumedY)
        }
        return Velocity.Zero
    }
}

/**
 * Calculates the amount of fling velocity to consume before passing to LazyColumn so that when
 * LazyColumn is rendered with [scale], the fling starts at the finger's speed on screen (rather
 * than [scale] times faster).
 */
internal fun calculateZoomScrollConsumption(availableDelta: Float, scale: Float): Float =
    if (scale > ZOOM_INTERACTION_THRESHOLD) availableDelta * (1f - 1f / scale) else 0f

/**
 * Returns how far, in screen pixels, a page at [scale] can move sideways from the center of a view
 * [viewportWidth] wide before one of its edges comes into view. Returns 0 at 1x and below.
 */
private fun maxHorizontalOffset(viewportWidth: Float, scale: Float): Float =
    ((viewportWidth * (scale - 1f)) / 2f).coerceAtLeast(0f)

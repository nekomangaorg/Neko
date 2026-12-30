package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WebtoonZoomableModifierTest {

    private class TestFrameClock(private val afterFrame: () -> Unit = {}) : MonotonicFrameClock {
        override val key: CoroutineContext.Key<*> = MonotonicFrameClock
        private var timeNanos = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            timeNanos += 16_000_000L
            return onFrame(timeNanos).also { afterFrame() }
        }
    }

    @Test
    fun `calculateZoomScrollConsumption returns zero when scale is 1 or at threshold`() {
        assertEquals(0f, calculateZoomScrollConsumption(100f, 1f), 0.001f)
        assertEquals(0f, calculateZoomScrollConsumption(100f, ZOOM_INTERACTION_THRESHOLD), 0.001f)
    }

    @Test
    fun `calculateZoomScrollConsumption returns zero when scale is less than threshold`() {
        assertEquals(0f, calculateZoomScrollConsumption(100f, 1.005f), 0.001f)
        assertEquals(0f, calculateZoomScrollConsumption(100f, 0.5f), 0.001f)
        assertEquals(0f, calculateZoomScrollConsumption(100f, 0f), 0.001f)
        assertEquals(0f, calculateZoomScrollConsumption(100f, -1f), 0.001f)
    }

    @Test
    fun `calculateZoomScrollConsumption consumes half the delta when scale is 2`() {
        // At scale 2, LazyColumn should receive delta / 2 = 50f so that visually 50f * 2 = 100f.
        // Therefore, consumed should be 100f - 50f = 50f.
        assertEquals(50f, calculateZoomScrollConsumption(100f, 2f), 0.001f)
        assertEquals(-50f, calculateZoomScrollConsumption(-100f, 2f), 0.001f)
    }

    @Test
    fun `calculateZoomScrollConsumption consumes sixty percent of delta when scale is 2_5`() {
        // At scale 2.5, LazyColumn should receive delta / 2.5 = 40f so that visually 40f * 2.5 =
        // 100f.
        // Therefore, consumed should be 100f - 40f = 60f.
        assertEquals(60f, calculateZoomScrollConsumption(100f, 2.5f), 0.001f)
        assertEquals(-60f, calculateZoomScrollConsumption(-100f, 2.5f), 0.001f)
    }

    @Test
    fun `WebtoonZoomScrollConnection leaves a zoomed drag to the LazyColumn`() {
        // The LazyColumn sits inside the zoom layer, so a drag reaches it already divided by the
        // scale and moves the page as far as the finger
        val state = WebtoonZoomState(initialScale = 2.5f)

        val consumed =
            state.scrollConnection.onPreScroll(
                Offset(x = 25f, y = 100f),
                NestedScrollSource.UserInput,
            )

        assertEquals(Offset.Zero, consumed)
    }

    @Test
    fun `WebtoonZoomScrollConnection onPreFling scales vertical velocity when zoomed in`() =
        runTest {
            val state = WebtoonZoomState(initialScale = 2f)
            val connection = state.scrollConnection

            val available = Velocity(x = 500f, y = 1000f)
            val consumed = connection.onPreFling(available)

            assertEquals(0f, consumed.x, 0.001f)
            assertEquals(500f, consumed.y, 0.001f)
        }

    @Test
    fun `WebtoonZoomScrollConnection onPreFling does not consume when scale is 1`() = runTest {
        val state = WebtoonZoomState(initialScale = 1f)
        val connection = state.scrollConnection

        val available = Velocity(x = 500f, y = 1000f)
        val consumed = connection.onPreFling(available)

        assertEquals(Velocity.Zero, consumed)
    }

    @Test
    fun `WebtoonZoomState reset restores scale and offset`() = runTest {
        val state = WebtoonZoomState(initialScale = 2.5f, initialOffsetX = 100f)
        state.reset()

        assertEquals(1f, state.scale, 0.001f)
        assertEquals(0f, state.offsetX, 0.001f)
    }

    @Test
    fun `panBy moves the page as far as the finger moved on screen`() {
        // At 2.5x a finger that moves 250 px on screen reports 100 px inside the zoomed layer
        val state = WebtoonZoomState(initialScale = 2.5f)

        state.panBy(deltaX = -100f, viewportWidth = 1080f)

        assertEquals(-250f, state.offsetX, 0.001f)
    }

    @Test
    fun `panBy stops at the page edge`() {
        // 2.5x on a 1080 px viewport leaves 1080 * 1.5 / 2 = 810 px to each side
        val state = WebtoonZoomState(initialScale = 2.5f, initialOffsetX = 800f)

        state.panBy(deltaX = 100f, viewportWidth = 1080f)

        assertEquals(810f, state.offsetX, 0.001f)
    }

    @Test
    fun `panBy leaves the page centered when the scale is below 1x`() {
        // Below 1x the page is narrower than the view, so it has no room to move sideways
        val state = WebtoonZoomState(initialScale = 0.6f)

        state.panBy(deltaX = 100f, viewportWidth = 1080f)

        assertEquals(0f, state.offsetX, 0.001f)
    }

    @Test
    fun `pinchBy moves the page as far as the fingers moved on screen`() {
        // At 2.5x fingers that move 250 px on screen report 100 px inside the zoomed layer
        val state = WebtoonZoomState(initialScale = 2.5f)

        state.pinchBy(
            zoomChange = 1f,
            panX = -100f,
            viewportWidth = 1080f,
            minScale = 1f,
            maxScale = 3f,
        )

        assertEquals(-250f, state.offsetX, 0.001f)
    }

    @Test
    fun `pinchBy takes the pan at the scale the event was measured in`() {
        // The layer was at 2x when it measured this event, so 50 px inside it is 100 px on screen.
        // The same event zooms to 2.4x.
        val state = WebtoonZoomState(initialScale = 2f)

        state.pinchBy(
            zoomChange = 1.2f,
            panX = 50f,
            viewportWidth = 1080f,
            minScale = 1f,
            maxScale = 3f,
        )

        assertEquals(2.4f, state.scale, 0.001f)
        assertEquals(100f, state.offsetX, 0.001f)
    }

    @Test
    fun `pinchBy stops at the page edge for the new scale`() {
        // Zooming out from 2.5x to 2x leaves 1080 * 1 / 2 = 540 px to each side
        val state = WebtoonZoomState(initialScale = 2.5f, initialOffsetX = 800f)

        state.pinchBy(
            zoomChange = 0.8f,
            panX = 0f,
            viewportWidth = 1080f,
            minScale = 1f,
            maxScale = 3f,
        )

        assertEquals(540f, state.offsetX, 0.001f)
    }

    @Test
    fun `pinchBy centers the page when it zooms out to 1x or below`() {
        val atOneState = WebtoonZoomState(initialScale = 1.2f, initialOffsetX = 50f)
        atOneState.pinchBy(
            zoomChange = 0.5f,
            panX = 20f,
            viewportWidth = 1080f,
            minScale = 1f,
            maxScale = 3f,
        )
        assertEquals(1f, atOneState.scale, 0.001f)
        assertEquals(0f, atOneState.offsetX, 0.001f)

        val belowOneState = WebtoonZoomState(initialScale = 1.2f, initialOffsetX = 50f)
        belowOneState.pinchBy(
            zoomChange = 0.5f,
            panX = 20f,
            viewportWidth = 1080f,
            minScale = 0.5f,
            maxScale = 3f,
        )
        assertEquals(0.6f, belowOneState.scale, 0.001f)
        assertEquals(0f, belowOneState.offsetX, 0.001f)
    }

    @Test
    fun `pinchBy keeps the scale between minScale and maxScale`() {
        val state = WebtoonZoomState(initialScale = 2.8f)

        state.pinchBy(
            zoomChange = 1.5f,
            panX = 0f,
            viewportWidth = 1080f,
            minScale = 1f,
            maxScale = 3f,
        )
        assertEquals(3f, state.scale, 0.001f)

        state.pinchBy(
            zoomChange = 0.2f,
            panX = 0f,
            viewportWidth = 1080f,
            minScale = 1f,
            maxScale = 3f,
        )
        assertEquals(1f, state.scale, 0.001f)
    }

    @Test
    fun `WebtoonZoomState flingHorizontal animates offset and cancelFling arrests animation`() =
        runTest {
            withContext(TestFrameClock()) {
                val state = WebtoonZoomState(initialScale = 2f, initialOffsetX = 0f)
                state.flingHorizontal(
                    coroutineScope = this,
                    velocityX = 1000f,
                    maxOffsetX = 500f,
                    decay = exponentialDecay(),
                )

                advanceTimeBy(150)
                assertTrue(state.offsetX > 0f)

                state.cancelFling()
                val offsetAfterCancel = state.offsetX

                advanceTimeBy(300)
                // Offset should not advance further after fling is cancelled
                assertEquals(offsetAfterCancel, state.offsetX, 0.001f)
            }
        }

    @Test
    fun `WebtoonZoomState successive flingHorizontal calls supersede previous fling cleanly`() =
        runTest {
            withContext(TestFrameClock()) {
                val state = WebtoonZoomState(initialScale = 2f, initialOffsetX = 0f)
                state.flingHorizontal(
                    coroutineScope = this,
                    velocityX = 1000f,
                    maxOffsetX = 500f,
                    decay = exponentialDecay(),
                )

                advanceTimeBy(100)
                val intermediateOffset = state.offsetX

                // Reverse fling
                state.flingHorizontal(
                    coroutineScope = this,
                    velocityX = -2000f,
                    maxOffsetX = 500f,
                    decay = exponentialDecay(),
                )

                advanceTimeBy(300)
                // Must have reversed direction past the intermediate offset
                assertTrue(state.offsetX < intermediateOffset)
            }
        }

    @Test
    fun `flingHorizontal moves the page as far as the decay goes`() = runTest {
        // splineBasedDecay reads the platform scroll friction, which a JVM test cannot load, so
        // the test gives an exponential decay
        val decay = exponentialDecay<Float>(frictionMultiplier = 4f)
        val state = WebtoonZoomState(initialScale = 2.5f, initialOffsetX = 0f)
        withContext(TestFrameClock()) {
            state.flingHorizontal(
                coroutineScope = this,
                velocityX = 276f,
                maxOffsetX = 810f,
                decay = decay,
            )

            advanceUntilIdle()
        }

        assertEquals(decay.calculateTargetValue(0f, 276f), state.offsetX, 0.5f)
    }

    @Test
    fun `flingHorizontal stops the page at its edge`() = runTest {
        // 2.5x on a 1080 px viewport leaves 810 px to each side
        val state = WebtoonZoomState(initialScale = 2.5f, initialOffsetX = 700f)
        val offsets = mutableListOf<Float>()
        withContext(TestFrameClock { offsets += state.offsetX }) {
            state.flingHorizontal(
                coroutineScope = this,
                velocityX = 5000f,
                maxOffsetX = 810f,
                decay = exponentialDecay(),
            )

            advanceUntilIdle()
        }

        assertEquals(810f, state.offsetX, 0.001f)
        assertTrue(offsets.all { it <= 810f })
    }
}

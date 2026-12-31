package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ZoomedViewConfigurationTest {

    private val base =
        object : ViewConfiguration {
            override val longPressTimeoutMillis = 400L
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = 21f
            override val handwritingSlop = 5f
            override val minimumTouchTargetSize = DpSize(40.dp, 44.dp)
            override val maximumFlingVelocity = 8000f
            override val minimumFlingVelocity = 50f
            override val handwritingGestureLineMargin = 12f
        }

    @Test
    fun `touchSlop is the base touch slop divided by the scale`() {
        val config = ZoomedViewConfiguration(base) { 2.5f }

        assertEquals(8.4f, config.touchSlop, 0.001f)
    }

    @Test
    fun `touchSlop follows a change of the scale`() {
        var scale = 2.5f
        val config = ZoomedViewConfiguration(base) { scale }

        scale = 0.5f

        assertEquals(42f, config.touchSlop, 0.001f)
    }

    @Test
    fun `values other than touchSlop come from the base configuration`() {
        val config = ZoomedViewConfiguration(base) { 2.5f }

        assertEquals(400L, config.longPressTimeoutMillis)
        assertEquals(300L, config.doubleTapTimeoutMillis)
        assertEquals(40L, config.doubleTapMinTimeMillis)
        assertEquals(5f, config.handwritingSlop, 0f)
        assertEquals(DpSize(40.dp, 44.dp), config.minimumTouchTargetSize)
        assertEquals(8000f, config.maximumFlingVelocity, 0f)
        assertEquals(50f, config.minimumFlingVelocity, 0f)
        assertEquals(12f, config.handwritingGestureLineMargin, 0f)
    }
}

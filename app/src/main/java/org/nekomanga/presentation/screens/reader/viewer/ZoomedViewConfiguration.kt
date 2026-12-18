package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.ui.platform.ViewConfiguration

/**
 * The [ViewConfiguration] for the content of the zoomed webtoon layer. In the layer, pointer
 * movement is the screen movement divided by the zoom scale. Thus [touchSlop] is the [base] touch
 * slop divided by [scale], and a drag starts after the same finger travel at all zoom levels. All
 * other values come from [base]. Fling velocities are measured from screen positions, so they stay
 * the same.
 */
internal class ZoomedViewConfiguration(
    private val base: ViewConfiguration,
    private val scale: () -> Float,
) : ViewConfiguration by base {
    override val touchSlop: Float
        get() = base.touchSlop / scale()
}

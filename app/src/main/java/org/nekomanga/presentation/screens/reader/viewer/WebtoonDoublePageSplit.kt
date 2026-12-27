package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

/**
 * How the webtoon viewer splits a double page. The two halves are one above the other.
 *
 * @param rightHalfOnTop Whether the right half is above the left half.
 * @param gap Space between the two halves.
 */
@Immutable data class DoublePageSplit(val rightHalfOnTop: Boolean, val gap: Dp)

/** Where the two halves of a double page are in the list item, in pixels. */
internal data class StackedHalves(val halfHeight: Int, val leftHalfY: Int, val rightHalfY: Int) {
    val height: Int
        get() = maxOf(leftHalfY, rightHalfY) + halfHeight
}

/** Returns true if a page with this width to height [ratio] is a double page. */
internal fun isDoublePage(ratio: Float): Boolean = ratio > 1f

/** Stacks the halves of a page with this width to height [ratio]. Each half is [width] wide. */
internal fun stackHalves(
    width: Int,
    ratio: Float,
    gap: Int,
    rightHalfOnTop: Boolean,
): StackedHalves {
    val halfHeight = (width * 2 / ratio).roundToInt()
    val lowerHalfY = halfHeight + gap
    return StackedHalves(
        halfHeight = halfHeight,
        leftHalfY = if (rightHalfOnTop) lowerHalfY else 0,
        rightHalfY = if (rightHalfOnTop) 0 else lowerHalfY,
    )
}

/**
 * Shows a double page as two halves, one above the other. The page gets two times the width and is
 * drawn two times, so the halves use the same image.
 *
 * @param ratio Width to height ratio of the full page.
 */
internal fun Modifier.stackedHalves(ratio: Float, split: DoublePageSplit): Modifier =
    drawWithContent {
        val width = size.width.roundToInt()
        val halves = stackHalves(width, ratio, split.gap.roundToPx(), split.rightHalfOnTop)
        drawHalf(pageX = 0, y = halves.leftHalfY, height = halves.halfHeight)
        drawHalf(pageX = -width, y = halves.rightHalfY, height = halves.halfHeight)
    }
    .layout { measurable, constraints ->
        val width = constraints.maxWidth
        val halves = stackHalves(width, ratio, split.gap.roundToPx(), split.rightHalfOnTop)
        val page = measurable.measure(Constraints.fixed(width * 2, halves.halfHeight))
        layout(width, halves.height) { page.place(0, 0) }
    }

/** Draws the half that is visible when the full page starts at [pageX]. */
private fun ContentDrawScope.drawHalf(pageX: Int, y: Int, height: Int) {
    clipRect(top = y.toFloat(), bottom = (y + height).toFloat()) {
        translate(left = pageX.toFloat(), top = y.toFloat()) { this@drawHalf.drawContent() }
    }
}

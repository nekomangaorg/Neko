package org.nekomanga.presentation.screens.reader.viewer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WebtoonDoublePageSplitTest {

    @Test
    fun `isDoublePage is true only for a page that is wider than tall`() {
        assertTrue(isDoublePage(ratio = 1600f / 1100f))
        assertTrue(isDoublePage(ratio = 1001f / 1000f))
        assertFalse(isDoublePage(ratio = 1f))
        assertFalse(isDoublePage(ratio = 800f / 1200f))
    }

    @Test
    fun `isDoublePage is false while the size of the page is not known`() {
        assertFalse(isDoublePage(ratio = 0f))
    }

    // A half of a 1600 x 1100 page is 800 x 1100, which is 1080 x 1485 at the width of the screen

    @Test
    fun `stackHalves gives each half the full width and puts the left half on top`() {
        val halves =
            stackHalves(width = 1080, ratio = 1600f / 1100f, gap = 0, rightHalfOnTop = false)

        assertEquals(1485, halves.halfHeight)
        assertEquals(0, halves.leftHalfY)
        assertEquals(1485, halves.rightHalfY)
        assertEquals(2970, halves.height)
    }

    @Test
    fun `stackHalves puts the right half on top when the halves are inverted`() {
        val halves =
            stackHalves(width = 1080, ratio = 1600f / 1100f, gap = 0, rightHalfOnTop = true)

        assertEquals(0, halves.rightHalfY)
        assertEquals(1485, halves.leftHalfY)
        assertEquals(2970, halves.height)
    }

    @Test
    fun `stackHalves leaves the gap between the halves and not around them`() {
        val halves =
            stackHalves(width = 1080, ratio = 1600f / 1100f, gap = 42, rightHalfOnTop = false)

        assertEquals(1485, halves.halfHeight)
        assertEquals(0, halves.leftHalfY)
        assertEquals(1527, halves.rightHalfY)
        assertEquals(3012, halves.height)
    }
}

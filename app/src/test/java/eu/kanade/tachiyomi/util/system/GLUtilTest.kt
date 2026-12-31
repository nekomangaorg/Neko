package eu.kanade.tachiyomi.util.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GLUtilTest {

    @Test
    fun `MAX_CANVAS_BITMAP_BYTES is exactly 100 MB`() {
        assertEquals(104857600L, GLUtil.MAX_CANVAS_BITMAP_BYTES)
    }

    @Test
    fun `canvas byte count pads the row like a hardware bitmap`() {
        // The Android 11 crash: a 5368x4881 page drawn with a 5376 pixel row.
        assertEquals(104_961_024L, GLUtil.canvasBitmapBytes(5368, 4881))
        assertEquals(104_857_600L, GLUtil.canvasBitmapBytes(5120, 5120))
        assertEquals(2L * 128 * 10 * 8, GLUtil.canvasBitmapBytes(129, 10, 8))
    }

    @Test
    fun `SAFE_CANVAS_BITMAP_DIMENSION is 4096`() {
        assertEquals(4096, GLUtil.SAFE_CANVAS_BITMAP_DIMENSION)
    }

    @Test
    fun `maxCanvasTextureSize does not exceed SAFE_CANVAS_BITMAP_DIMENSION and is at least minimum default`() {
        assertTrue(GLUtil.maxCanvasTextureSize <= GLUtil.SAFE_CANVAS_BITMAP_DIMENSION)
        assertTrue(GLUtil.maxCanvasTextureSize >= 2048)
    }

    @Test
    fun `square ARGB_8888 bitmap at maxCanvasTextureSize does not exceed MAX_CANVAS_BITMAP_BYTES`() {
        val maxDim = GLUtil.maxCanvasTextureSize.toLong()
        val maxBytes = maxDim * maxDim * 4L
        assertTrue(
            maxBytes <= GLUtil.MAX_CANVAS_BITMAP_BYTES,
            "Max canvas bitmap bytes ($maxBytes) must not exceed MAX_CANVAS_BITMAP_BYTES (${GLUtil.MAX_CANVAS_BITMAP_BYTES})",
        )
    }
}

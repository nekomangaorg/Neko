package eu.kanade.tachiyomi.ui.reader.coil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderPageSplitFetcherTest {

    private val heapSizes = listOf(192L, 256L, 512L, 576L, 1024L, 2048L).map { it * MIB }

    @Test
    fun `full decode of a tall page fits in the fallback bitmap cache`() {
        val pages =
            listOf(720 to 8_000, 800 to 16_000, 1080 to 20_000, 1440 to 40_000, 4000 to 60_000)
        for (maxMemory in heapSizes) {
            val cacheMax = fallbackBitmapCacheMaxBytes(maxMemory)
            for ((width, height) in pages) {
                val sampleSize = fallbackDecodeSampleSize(width, height, maxMemory)
                val bytes = roundedUp(width, sampleSize) * roundedUp(height, sampleSize) * 4
                assertTrue(
                    bytes <= cacheMax,
                    "${width}x$height at sample size $sampleSize is $bytes bytes, " +
                        "cache max $cacheMax at a ${maxMemory / MIB} MiB heap",
                )
            }
        }
    }

    @Test
    fun `page under the decode budget keeps full resolution`() {
        // 86.4 MB and 64.8 MB as ARGB_8888. A budget of maxMemory / 8 would decode both at
        // sample size 2.
        assertEquals(1, fallbackDecodeSampleSize(1080, 20_000, 576L * MIB))
        assertEquals(1, fallbackDecodeSampleSize(1080, 15_000, 256L * MIB))
    }

    @Test
    fun `decode budget is a quarter of a small heap`() {
        assertEquals(32 * MIB, fallbackBitmapCacheMaxBytes(128L * MIB).toLong())
        assertEquals(48 * MIB, fallbackBitmapCacheMaxBytes(192L * MIB).toLong())
    }

    @Test
    fun `decode byte count rounds sampled dimensions up`() {
        // 2305x65535 at sample size 4 is at most 577x16384.
        assertEquals(577L * 16_384 * 4, fallbackDecodeBytes(2305, 65_535, 4))
    }

    @Test
    fun `sample size allows for sampled dimensions rounding up`() {
        // BitmapFactory decoded a 2305x65535 GIF at sample size 2 to 1153x32768, 151126016 bytes,
        // over the 150994944 byte budget of a 576 MiB heap. Rounded down it would fit.
        assertEquals(4, fallbackDecodeSampleSize(2305, 65_535, 576L * MIB))
    }

    @Test
    fun `sample size math does not overflow at Int max dimensions`() {
        assertEquals(64, fallbackDecodeSampleSize(Int.MAX_VALUE, 1, 576L * MIB))
        assertEquals(524_288, fallbackDecodeSampleSize(Int.MAX_VALUE, Int.MAX_VALUE, 576L * MIB))
    }

    @Test
    fun `native decode that succeeds is not retried`() {
        val events = mutableListOf<String>()

        val result =
            decodeOrRetrySmaller(
                sampleSize = 2,
                beforeRetry = { events += "retry" },
                decode = { sampleSize ->
                    "bitmap at $sampleSize".also { events += "decode $sampleSize" }
                },
            )

        assertEquals("bitmap at 2", result)
        assertEquals(listOf("decode 2"), events)
    }

    @Test
    fun `native decode that returns null is retried at double sample size`() {
        val events = mutableListOf<String>()

        val result =
            decodeOrRetrySmaller(
                sampleSize = 2,
                beforeRetry = { events += "retry $it" },
                decode = { sampleSize ->
                    events += "decode $sampleSize"
                    if (sampleSize == 4) "bitmap at 4" else null
                },
            )

        assertEquals("bitmap at 4", result)
        assertEquals(listOf("decode 2", "retry null", "decode 4"), events)
    }

    @Test
    fun `native decode that returns null twice gives null`() {
        val events = mutableListOf<String>()

        val result =
            decodeOrRetrySmaller<String>(
                sampleSize = 1,
                beforeRetry = { events += "retry $it" },
                decode = { sampleSize ->
                    events += "decode $sampleSize"
                    null
                },
            )

        assertNull(result)
        assertEquals(listOf("decode 1", "retry null", "decode 2"), events)
    }

    @Test
    fun `native decode that runs out of memory is retried at double sample size`() {
        val events = mutableListOf<String>()
        val error = OutOfMemoryError("at 2")
        var passed: OutOfMemoryError? = null

        val result =
            decodeOrRetrySmaller(
                sampleSize = 2,
                beforeRetry = {
                    passed = it
                    events += "retry"
                },
                decode = { sampleSize ->
                    events += "decode $sampleSize"
                    if (sampleSize == 2) throw error
                    "bitmap at $sampleSize"
                },
            )

        assertEquals("bitmap at 4", result)
        assertEquals(listOf("decode 2", "retry", "decode 4"), events)
        assertSame(error, passed)
    }

    @Test
    fun `native decode that runs out of memory twice throws the second error`() {
        val events = mutableListOf<String>()

        val thrown =
            assertThrows(OutOfMemoryError::class.java) {
                decodeOrRetrySmaller<String>(
                    sampleSize = 2,
                    beforeRetry = { events += "retry" },
                    decode = { sampleSize ->
                        events += "decode $sampleSize"
                        throw OutOfMemoryError("at $sampleSize")
                    },
                )
            }

        assertEquals("at 4", thrown.message)
        assertEquals(listOf("decode 2", "retry", "decode 4"), events)
    }

    @Test
    fun `native decode that throws something other than out of memory is not retried`() {
        val events = mutableListOf<String>()

        assertThrows(IllegalStateException::class.java) {
            decodeOrRetrySmaller<String>(
                sampleSize = 2,
                beforeRetry = { events += "retry" },
                decode = { sampleSize ->
                    events += "decode $sampleSize"
                    throw IllegalStateException("Requested region is invalid")
                },
            )
        }

        assertEquals(listOf("decode 2"), events)
    }

    @Test
    fun `calculateRegionSampleSize returns 1 for dimensions and byte size within limits`() {
        val sampleSize = calculateRegionSampleSize(1080, 2000, maxDim = 4096, maxBytes = 100L * MIB)
        assertEquals(1, sampleSize)
    }

    @Test
    fun `calculateRegionSampleSize doubles sample size when dimension exceeds maxDim`() {
        val sampleSizeHeight =
            calculateRegionSampleSize(1080, 5000, maxDim = 4096, maxBytes = 100L * MIB)
        assertEquals(2, sampleSizeHeight)

        val sampleSizeWidth =
            calculateRegionSampleSize(10000, 1000, maxDim = 4096, maxBytes = 100L * MIB)
        assertEquals(4, sampleSizeWidth)
    }

    @Test
    fun `calculateRegionSampleSize doubles sample size when byte size exceeds maxBytes`() {
        val sampleSize = calculateRegionSampleSize(6000, 5000, maxDim = 8192, maxBytes = 100L * MIB)
        assertEquals(2, sampleSize)
    }

    @Test
    fun `calculateFallbackSliceScale returns 1f for slice within limits`() {
        val scale =
            calculateFallbackSliceScale(
                1080,
                2000,
                bytesPerPixel = 4L,
                maxDim = 4096,
                maxBytes = 100L * MIB,
            )
        assertEquals(1f, scale, 0.0001f)
    }

    @Test
    fun `calculateFallbackSliceScale downscales when dimension exceeds maxDim`() {
        val scale =
            calculateFallbackSliceScale(
                5000,
                1000,
                bytesPerPixel = 4L,
                maxDim = 4096,
                maxBytes = 100L * MIB,
            )
        assertEquals(4096f / 5000f, scale, 0.0001f)
    }

    @Test
    fun `calculateFallbackSliceScale downscales when byte count exceeds maxBytes`() {
        val scale =
            calculateFallbackSliceScale(
                6000,
                5000,
                bytesPerPixel = 4L,
                maxDim = 8192,
                maxBytes = 100L * MIB,
            )
        val expected = kotlin.math.sqrt((100.0 * MIB) / (6000L * 5000L * 4L)).toFloat()
        assertEquals(expected, scale, 0.0001f)
        assertTrue(scale < 1f)
    }

    @Test
    fun `calculateFallbackSliceScale respects bytesPerPixel for RGB_565 vs ARGB_8888`() {
        val scaleArgb =
            calculateFallbackSliceScale(
                6000,
                5000,
                bytesPerPixel = 4L,
                maxDim = 8192,
                maxBytes = 100L * MIB,
            )
        assertTrue(scaleArgb < 1f)

        val scaleRgb565 =
            calculateFallbackSliceScale(
                6000,
                5000,
                bytesPerPixel = 2L,
                maxDim = 8192,
                maxBytes = 100L * MIB,
            )
        assertEquals(1f, scaleRgb565, 0.0001f)
    }

    @Test
    fun `calculateFallbackSliceScale allows deep downscaling for extreme narrow aspect ratios`() {
        val scale =
            calculateFallbackSliceScale(
                10000,
                1,
                bytesPerPixel = 4L,
                maxDim = 4096,
                maxBytes = 100L * MIB,
            )
        assertEquals(4096f / 10000f, scale, 0.0001f)
    }

    private fun roundedUp(size: Int, sampleSize: Int): Long =
        (size.toLong() + sampleSize - 1) / sampleSize

    private companion object {
        const val MIB = 1024L * 1024
    }
}

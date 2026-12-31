package org.nekomanga.usecases.preferences

import io.mockk.every
import io.mockk.mockk
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.BuildConfig

class GetFormattedBuildTimeUseCaseTest {

    @Test
    fun `invoke with valid build time returns formatted date`() {
        val getDateFormatUseCase = mockk<GetDateFormatUseCase>()
        val outputDf = SimpleDateFormat("MMM d, yyyy", Locale.US)
        outputDf.timeZone = TimeZone.getTimeZone("UTC")
        every { getDateFormatUseCase() } returns outputDf

        val useCase = GetFormattedBuildTimeUseCase(getDateFormatUseCase)

        val buildTime = "2023-05-15T10:30:00.000"

        val result = useCase(buildTime)

        // Output format check based on dateExtensions toTimestampString format
        // The expected result combines outputDf format +
        // DateFormat.getTimeInstance(DateFormat.SHORT).format(this)
        // Ensure it doesn't return the raw build time
        assertNotEquals(buildTime, result)
    }

    @Test
    fun `given static debug placeholder build time when invoked then returns formatted epoch date`() {
        // Given
        val getDateFormatUseCase = mockk<GetDateFormatUseCase>()
        val outputDf = SimpleDateFormat("MMM d, yyyy", Locale.US)
        outputDf.timeZone = TimeZone.getTimeZone("UTC")
        every { getDateFormatUseCase() } returns outputDf
        val useCase = GetFormattedBuildTimeUseCase(getDateFormatUseCase)
        val buildTime = "1970-01-01T00:00:00.000"

        // When
        val result = useCase(buildTime)

        // Then
        assertNotEquals(buildTime, result)
        assertTrue(result.startsWith("Jan 1, 1970 "))
    }

    @Test
    fun `given BuildConfig BUILD_TIME when invoked then formats without raw ISO fallback`() {
        // Given
        val getDateFormatUseCase = mockk<GetDateFormatUseCase>()
        val outputDf = SimpleDateFormat("MMM d, yyyy", Locale.US)
        outputDf.timeZone = TimeZone.getTimeZone("UTC")
        every { getDateFormatUseCase() } returns outputDf
        val useCase = GetFormattedBuildTimeUseCase(getDateFormatUseCase)
        val buildTime = BuildConfig.BUILD_TIME

        // When
        val result = useCase(buildTime)

        // Then
        assertNotEquals(buildTime, result)
        if (BuildConfig.DEBUG) {
            assertEquals("1970-01-01T00:00:00.000", buildTime)
            assertTrue(result.startsWith("Jan 1, 1970 "))
        }
    }

    @Test
    fun `invoke with invalid build time returns raw string`() {
        val getDateFormatUseCase = mockk<GetDateFormatUseCase>()
        val useCase = GetFormattedBuildTimeUseCase(getDateFormatUseCase)

        val buildTime = "Invalid Date String"

        val result = useCase(buildTime)

        assertEquals(buildTime, result)
    }
}

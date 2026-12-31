package org.nekomanga.domain.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReadingModeTypeTest {

    @Test
    fun `given ReadingModeType entries when checking flagValue and MASK then bitmasks match prefValue`() {
        // Given / When / Then
        assertEquals(7, ReadingModeType.MASK)
        ReadingModeType.entries.forEach { mode ->
            assertEquals(mode.prefValue, mode.flagValue)
            assertEquals(mode.flagValue, mode.flagValue and ReadingModeType.MASK)
        }
    }

    @Test
    fun `given preference values when calling ReadingModeType fromPreference then resolves expected entry or DEFAULT`() {
        // Given / When / Then
        ReadingModeType.entries.forEach { mode ->
            assertEquals(mode, ReadingModeType.fromPreference(mode.flagValue))
        }
        assertEquals(ReadingModeType.DEFAULT, ReadingModeType.fromPreference(-1))
        assertEquals(ReadingModeType.DEFAULT, ReadingModeType.fromPreference(99))
    }

    @Test
    fun `given spinner positions when calling ReadingModeType fromSpinner then resolves expected entry or DEFAULT`() {
        // Given / When / Then
        ReadingModeType.entries.forEach { mode ->
            assertEquals(mode, ReadingModeType.fromSpinner(mode.prefValue))
        }
        assertEquals(ReadingModeType.DEFAULT, ReadingModeType.fromSpinner(null))
        assertEquals(ReadingModeType.DEFAULT, ReadingModeType.fromSpinner(42))
    }

    @Test
    fun `given ReadingModeType preferences when calling getNextReadingMode then advances and wraps around`() {
        // Given / When / Then
        assertEquals(
            ReadingModeType.LEFT_TO_RIGHT,
            ReadingModeType.getNextReadingMode(ReadingModeType.DEFAULT.flagValue),
        )
        assertEquals(
            ReadingModeType.RIGHT_TO_LEFT,
            ReadingModeType.getNextReadingMode(ReadingModeType.LEFT_TO_RIGHT.flagValue),
        )
        assertEquals(
            ReadingModeType.VERTICAL,
            ReadingModeType.getNextReadingMode(ReadingModeType.RIGHT_TO_LEFT.flagValue),
        )
        assertEquals(
            ReadingModeType.WEBTOON,
            ReadingModeType.getNextReadingMode(ReadingModeType.VERTICAL.flagValue),
        )
        assertEquals(
            ReadingModeType.DEFAULT,
            ReadingModeType.getNextReadingMode(ReadingModeType.WEBTOON.flagValue),
        )
        assertEquals(ReadingModeType.LEFT_TO_RIGHT, ReadingModeType.getNextReadingMode(-1))
    }

    @Test
    fun `given ReadingModeType preferences when checking isPagerType and isWebtoonType then classifies accurately`() {
        // Given
        val pagerModes =
            listOf(
                ReadingModeType.LEFT_TO_RIGHT,
                ReadingModeType.RIGHT_TO_LEFT,
                ReadingModeType.VERTICAL,
            )

        // When / Then
        pagerModes.forEach { mode ->
            assertTrue(ReadingModeType.isPagerType(mode.flagValue))
            assertFalse(ReadingModeType.isWebtoonType(mode.flagValue))
        }

        assertFalse(ReadingModeType.isPagerType(ReadingModeType.DEFAULT.flagValue))
        assertFalse(ReadingModeType.isWebtoonType(ReadingModeType.DEFAULT.flagValue))

        assertFalse(ReadingModeType.isPagerType(ReadingModeType.WEBTOON.flagValue))
        assertTrue(ReadingModeType.isWebtoonType(ReadingModeType.WEBTOON.flagValue))
    }

    @Test
    fun `given OrientationType entries when checking flagValue and MASK then shifts prefValue by 3 bits`() {
        // Given / When / Then
        assertEquals(7 shl 3, OrientationType.MASK)
        OrientationType.entries.forEach { orientation ->
            assertEquals(orientation.prefValue shl 3, orientation.flagValue)
            assertEquals(orientation.flagValue, orientation.flagValue and OrientationType.MASK)
        }
    }

    @Test
    fun `given preference values when calling OrientationType fromPreference then resolves expected entry or FREE`() {
        // Given / When / Then
        OrientationType.entries.forEach { orientation ->
            assertEquals(orientation, OrientationType.fromPreference(orientation.flagValue))
        }
        assertEquals(OrientationType.FREE, OrientationType.fromPreference(-1))
        assertEquals(OrientationType.FREE, OrientationType.fromPreference(999))
    }

    @Test
    fun `given spinner positions when calling OrientationType fromSpinner then resolves expected entry or DEFAULT`() {
        // Given / When / Then
        OrientationType.entries.forEach { orientation ->
            assertEquals(orientation, OrientationType.fromSpinner(orientation.prefValue))
        }
        assertEquals(OrientationType.DEFAULT, OrientationType.fromSpinner(null))
        assertEquals(OrientationType.DEFAULT, OrientationType.fromSpinner(99))
    }
}

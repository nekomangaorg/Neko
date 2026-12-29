package eu.kanade.tachiyomi.ui.reader.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nekomanga.domain.reader.ReadingModeType
import org.nekomanga.presentation.components.icons.ReaderDefault
import org.nekomanga.presentation.components.icons.ReaderLtr
import org.nekomanga.presentation.components.icons.ReaderRtl
import org.nekomanga.presentation.components.icons.ReaderVertical
import org.nekomanga.presentation.components.icons.ReaderWebtoon
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

class ReadingModeTypeTest {

    @Test
    fun `given every ReadingModeType entry when accessing icon then returns expected ReaderButtonIcon Vector`() {
        // Given
        val expectedIcons =
            mapOf(
                ReadingModeType.DEFAULT to ReaderButtonIcon.Vector(ReaderDefault),
                ReadingModeType.LEFT_TO_RIGHT to ReaderButtonIcon.Vector(ReaderLtr),
                ReadingModeType.RIGHT_TO_LEFT to ReaderButtonIcon.Vector(ReaderRtl),
                ReadingModeType.VERTICAL to ReaderButtonIcon.Vector(ReaderVertical),
                ReadingModeType.WEBTOON to ReaderButtonIcon.Vector(ReaderWebtoon),
            )

        // When / Then
        assertEquals(ReadingModeType.entries.size, expectedIcons.size)
        ReadingModeType.entries.forEach { mode ->
            val icon = mode.icon
            assertTrue("Expected Vector icon for $mode", icon is ReaderButtonIcon.Vector)
            assertEquals("Unexpected icon for $mode", expectedIcons[mode], icon)
        }
    }
}

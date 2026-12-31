package eu.kanade.tachiyomi.ui.reader.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.nekomanga.domain.reader.ReadingModeType
import org.nekomanga.presentation.components.icons.ReaderDefault
import org.nekomanga.presentation.components.icons.ReaderLtr
import org.nekomanga.presentation.components.icons.ReaderRtl
import org.nekomanga.presentation.components.icons.ReaderVertical
import org.nekomanga.presentation.components.icons.ReaderWebtoon
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

class ReadingModeTypeTest {

    private val expectedIcons =
        mapOf(
            ReadingModeType.DEFAULT to ReaderButtonIcon.Vector(ReaderDefault),
            ReadingModeType.LEFT_TO_RIGHT to ReaderButtonIcon.Vector(ReaderLtr),
            ReadingModeType.RIGHT_TO_LEFT to ReaderButtonIcon.Vector(ReaderRtl),
            ReadingModeType.VERTICAL to ReaderButtonIcon.Vector(ReaderVertical),
            ReadingModeType.WEBTOON to ReaderButtonIcon.Vector(ReaderWebtoon),
        )

    @ParameterizedTest
    @EnumSource(ReadingModeType::class)
    fun `given every ReadingModeType entry when accessing icon then returns expected ReaderButtonIcon Vector`(
        mode: ReadingModeType,
    ) {
        // When
        val icon = mode.icon

        // Then
        assertTrue(icon is ReaderButtonIcon.Vector, "Expected Vector icon for $mode")
        assertEquals(expectedIcons[mode], icon, "Unexpected icon for $mode")
    }
}

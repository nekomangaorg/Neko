package eu.kanade.tachiyomi.ui.reader.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.nekomanga.domain.reader.OrientationType
import org.nekomanga.presentation.components.icons.ScreenLockLandscape
import org.nekomanga.presentation.components.icons.ScreenLockPortrait
import org.nekomanga.presentation.components.icons.ScreenRotation
import org.nekomanga.presentation.components.icons.StayCurrentLandscape
import org.nekomanga.presentation.components.icons.StayCurrentPortrait
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

class OrientationTypeTest {

    private val expectedIcons =
        mapOf(
            OrientationType.DEFAULT to ReaderButtonIcon.Vector(ScreenRotation),
            OrientationType.FREE to ReaderButtonIcon.Vector(ScreenRotation),
            OrientationType.PORTRAIT to ReaderButtonIcon.Vector(StayCurrentPortrait),
            OrientationType.LANDSCAPE to ReaderButtonIcon.Vector(StayCurrentLandscape),
            OrientationType.LOCKED_PORTRAIT to ReaderButtonIcon.Vector(ScreenLockPortrait),
            OrientationType.LOCKED_LANDSCAPE to ReaderButtonIcon.Vector(ScreenLockLandscape),
        )

    @ParameterizedTest
    @EnumSource(OrientationType::class)
    fun `given every OrientationType entry when accessing icon then returns expected ReaderButtonIcon Vector`(
        orientation: OrientationType,
    ) {
        // When
        val icon = orientation.icon

        // Then
        assertTrue(icon is ReaderButtonIcon.Vector, "Expected Vector icon for $orientation")
        assertEquals(expectedIcons[orientation], icon, "Unexpected icon for $orientation")
    }
}

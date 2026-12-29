package eu.kanade.tachiyomi.ui.reader.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nekomanga.domain.reader.OrientationType
import org.nekomanga.presentation.components.icons.ScreenLockLandscape
import org.nekomanga.presentation.components.icons.ScreenLockPortrait
import org.nekomanga.presentation.components.icons.ScreenRotation
import org.nekomanga.presentation.components.icons.StayCurrentLandscape
import org.nekomanga.presentation.components.icons.StayCurrentPortrait
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

class OrientationTypeTest {

    @Test
    fun `given every OrientationType entry when accessing icon then returns expected ReaderButtonIcon Vector`() {
        // Given
        val expectedIcons =
            mapOf(
                OrientationType.DEFAULT to ReaderButtonIcon.Vector(ScreenRotation),
                OrientationType.FREE to ReaderButtonIcon.Vector(ScreenRotation),
                OrientationType.PORTRAIT to ReaderButtonIcon.Vector(StayCurrentPortrait),
                OrientationType.LANDSCAPE to ReaderButtonIcon.Vector(StayCurrentLandscape),
                OrientationType.LOCKED_PORTRAIT to ReaderButtonIcon.Vector(ScreenLockPortrait),
                OrientationType.LOCKED_LANDSCAPE to ReaderButtonIcon.Vector(ScreenLockLandscape),
            )

        // When / Then
        assertEquals(OrientationType.entries.size, expectedIcons.size)
        OrientationType.entries.forEach { orientation ->
            val icon = orientation.icon
            assertTrue("Expected Vector icon for $orientation", icon is ReaderButtonIcon.Vector)
            assertEquals("Unexpected icon for $orientation", expectedIcons[orientation], icon)
        }
    }
}

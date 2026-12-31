package org.nekomanga.domain.snackbar

import androidx.compose.material3.SnackbarDuration as MaterialSnackbarDuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.nekomanga.presentation.components.snackbar.toMaterialDuration

class SnackbarMappingTest {

    @Test
    fun `given all SnackbarDuration entries when calling toMaterialDuration then maps to expected Material3 duration`() {
        // Given
        val expectedMappings =
            mapOf(
                SnackbarDuration.Short to MaterialSnackbarDuration.Short,
                SnackbarDuration.Long to MaterialSnackbarDuration.Long,
                SnackbarDuration.Indefinite to MaterialSnackbarDuration.Indefinite,
            )

        // When / Then
        assertEquals(SnackbarDuration.entries.size, expectedMappings.size)
        SnackbarDuration.entries.forEach { duration ->
            assertEquals(expectedMappings.getValue(duration), duration.toMaterialDuration())
        }
    }

    @Test
    fun `given ARGB Int colors in SnackbarColor when round-tripping through Compose Color then preserves alpha and RGB`() {
        // Given
        val actionArgb = 0x80123456.toInt()
        val containerArgb = 0xFFABCDEF.toInt()
        val contentArgb = 0x00000000

        val snackbarColor =
            SnackbarColor(
                actionColor = actionArgb,
                containerColor = containerArgb,
                contentColor = contentArgb,
            )

        // When
        val roundTripped =
            SnackbarColor(
                actionColor = Color(snackbarColor.actionColor).toArgb(),
                containerColor = Color(snackbarColor.containerColor).toArgb(),
                contentColor = Color(snackbarColor.contentColor).toArgb(),
            )

        // Then
        assertEquals(actionArgb, roundTripped.actionColor)
        assertEquals(containerArgb, roundTripped.containerColor)
        assertEquals(contentArgb, roundTripped.contentColor)
        assertEquals(snackbarColor, roundTripped)
    }
}

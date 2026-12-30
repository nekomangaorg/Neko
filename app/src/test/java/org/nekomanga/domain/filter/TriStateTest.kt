package org.nekomanga.domain.filter

import androidx.compose.ui.state.ToggleableState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.nekomanga.presentation.components.toToggleableState
import org.nekomanga.presentation.components.toTriState

class TriStateTest {

    private val json = Json { ignoreUnknownKeys = true }

    @ParameterizedTest
    @CsvSource(
        "\"Off\", OFF",
        "\"On\", ON",
        "\"Indeterminate\", INDETERMINATE",
    )
    fun `given legacy TriState JSON strings when deserializing and re-serializing then round-trips accurately`(
        rawJson: String,
        expectedState: TriState,
    ) {
        // When
        val decoded = json.decodeFromString<TriState>(rawJson)

        // Then
        assertEquals(expectedState, decoded)
        assertEquals(rawJson, json.encodeToString(decoded))
    }

    @Test
    fun `given legacy DexFilters JSON with TriState tag values when deserializing and round-tripping then preserves all TriState values`() {
        // Given
        val legacyDexFiltersJson =
            """
            {
              "contentRatings": [],
              "tags": [
                {"tag": "ACTION", "state": "On"},
                {"tag": "COMEDY", "state": "Indeterminate"},
                {"tag": "DRAMA", "state": "Off"}
              ]
            }
            """
                .trimIndent()

        // When
        val decoded = json.decodeFromString<DexFilters>(legacyDexFiltersJson)
        val reEncoded = json.encodeToString(decoded)
        val reDecoded = json.decodeFromString<DexFilters>(reEncoded)

        // Then
        assertEquals(3, decoded.tags.size)
        assertEquals(TriState.ON, decoded.tags[0].state)
        assertEquals(TriState.INDETERMINATE, decoded.tags[1].state)
        assertEquals(TriState.OFF, decoded.tags[2].state)
        assertEquals(decoded, reDecoded)
    }

    @ParameterizedTest
    @EnumSource(TriState::class)
    fun `given all TriState values when mapping to ToggleableState and back then round-trips accurately`(
        triState: TriState,
    ) {
        // Given
        val expectedToggleable =
            when (triState) {
                TriState.OFF -> ToggleableState.Off
                TriState.ON -> ToggleableState.On
                TriState.INDETERMINATE -> ToggleableState.Indeterminate
            }

        // When / Then
        assertEquals(expectedToggleable, triState.toToggleableState())
        assertEquals(triState, expectedToggleable.toTriState())
        assertEquals(triState, triState.toToggleableState().toTriState())
    }
}

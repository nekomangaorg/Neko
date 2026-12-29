package org.nekomanga.domain.filter

import androidx.compose.ui.state.ToggleableState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.nekomanga.presentation.components.toToggleableState
import org.nekomanga.presentation.components.toTriState

class TriStateTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `given legacy TriState JSON strings when deserializing and re-serializing then round-trips accurately`() {
        // Given
        val expectedMappings =
            listOf(
                """"Off"""" to TriState.OFF,
                """"On"""" to TriState.ON,
                """"Indeterminate"""" to TriState.INDETERMINATE,
            )

        // When / Then
        expectedMappings.forEach { (rawJson, expectedState) ->
            val decoded = json.decodeFromString<TriState>(rawJson)
            assertEquals(expectedState, decoded)
            assertEquals(rawJson, json.encodeToString(decoded))
        }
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

    @Test
    fun `given all TriState values when mapping to ToggleableState and back then round-trips accurately`() {
        // Given
        val mappings =
            listOf(
                TriState.OFF to ToggleableState.Off,
                TriState.ON to ToggleableState.On,
                TriState.INDETERMINATE to ToggleableState.Indeterminate,
            )

        // When / Then
        mappings.forEach { (triState, toggleableState) ->
            assertEquals(toggleableState, triState.toToggleableState())
            assertEquals(triState, toggleableState.toTriState())
            assertEquals(triState, triState.toToggleableState().toTriState())
        }
    }
}

package org.nekomanga.domain.details

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.nekomanga.constants.MdConstants

class MangaDetailsOptionsTest {

    @Test
    fun `given BackdropSize entries when checking name then matches persisted preference strings`() {
        // Given
        val expectedNames = listOf("Small", "Default", "Large")

        // When
        val actualNames = BackdropSize.entries.map { it.name }

        // Then
        assertEquals(expectedNames, actualNames)
    }

    @Test
    fun `given ChapterSwipeAction entries when checking name then matches persisted preference strings`() {
        // Given
        val expectedNames = listOf("ToggleRead", "ToggleBookmark", "Download", "Disabled")

        // When
        val actualNames = ChapterSwipeAction.entries.map { it.name }

        // Then
        assertEquals(expectedNames, actualNames)
    }

    @Test
    fun `given SortState entries when checking key then matches MdConstants Sort constants`() {
        // Given / When / Then
        assertEquals(MdConstants.Sort.ascending, SortState.Ascending.key)
        assertEquals(MdConstants.Sort.descending, SortState.Descending.key)
        assertEquals("", SortState.None.key)
    }
}

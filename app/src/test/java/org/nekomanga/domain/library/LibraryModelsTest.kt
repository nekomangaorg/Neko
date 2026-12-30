package org.nekomanga.domain.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.domain.navigation.SideNavAlignment
import org.nekomanga.domain.navigation.SideNavMode

class LibraryModelsTest {

    @Test
    fun `given LibrarySort entries when mapping mainValue and category chars then round-trips accurately`() {
        // Given / When / Then
        LibrarySort.entries.forEach { sort ->
            assertEquals(sort, LibrarySort.valueOf(sort.mainValue))
            assertEquals(sort, LibrarySort.valueOf(sort.categoryValue))
            assertEquals(sort, LibrarySort.valueOf(sort.categoryValueDescending))
        }

        assertEquals('D', LibrarySort.DragAndDrop.categoryValue)
        assertEquals('D', LibrarySort.DragAndDrop.categoryValueDescending)
        assertEquals(LibrarySort.Title, LibrarySort.valueOf(-1))
        assertEquals(LibrarySort.Title, LibrarySort.valueOf(null))
        assertEquals(LibrarySort.Title, LibrarySort.valueOf('z'))
    }

    @Test
    fun `given LibrarySort filteredEntries when mapping values then excludes DragAndDrop`() {
        // Given
        val filtered = LibrarySort.filteredEntries()

        // When / Then
        assertFalse(LibrarySort.DragAndDrop in filtered)
        filtered.forEach { sort ->
            assertEquals(sort, LibrarySort.filteredValueOf(sort.mainValue))
            assertEquals(sort, LibrarySort.filteredValueOf(sort.categoryValue))
            assertEquals(sort, LibrarySort.filteredValueOf(sort.categoryValueDescending))
        }
        assertEquals(
            LibrarySort.Title,
            LibrarySort.filteredValueOf(LibrarySort.DragAndDrop.mainValue),
        )
        assertEquals(LibrarySort.Title, LibrarySort.filteredValueOf('D'))
        assertEquals(LibrarySort.Title, LibrarySort.filteredValueOf(null))
    }

    @Test
    fun `given LibraryDisplayMode entries when round-tripping toInt and fromInt then preserves mode`() {
        // Given / When / Then
        LibraryDisplayMode.entries().forEach { mode ->
            assertEquals(mode, LibraryDisplayMode.fromInt(mode.toInt()))
        }
        assertEquals(0, LibraryDisplayMode.List.toInt())
        assertEquals(1, LibraryDisplayMode.CompactGrid.toInt())
        assertEquals(2, LibraryDisplayMode.ComfortableGrid.toInt())
        assertEquals(LibraryDisplayMode.ComfortableGrid, LibraryDisplayMode.fromInt(99))
    }

    @Test
    fun `given LibraryGroup entries when calling fromInt then resolves expected group or ByCategory`() {
        // Given / When / Then
        LibraryGroup.entries.forEach { group ->
            assertEquals(group, LibraryGroup.fromInt(group.type))
        }
        assertEquals(LibraryGroup.ByCategory, LibraryGroup.fromInt(2))
        assertEquals(LibraryGroup.ByCategory, LibraryGroup.fromInt(-1))
    }

    @Test
    fun `given LibraryGroup ByTrackStatus and ByContent when comparing keys then orders per domain rules`() {
        // Given
        val trackKeys = listOf("unfollowed", "completed", "reading", "re reading")
        val contentKeys = listOf("pornographic", "safe", "erotica", "suggestive")

        // When
        val sortedTrack = trackKeys.sortedWith(LibraryGroup.ByTrackStatus.keyComparator)
        val sortedContent = contentKeys.sortedWith(LibraryGroup.ByContent.keyComparator)

        // Then
        assertEquals(listOf("reading", "re reading", "completed", "unfollowed"), sortedTrack)
        assertEquals(listOf("safe", "suggestive", "erotica", "pornographic"), sortedContent)
        assertTrue(LibraryGroup.ByCategory.keyComparator.compare("a", "B") < 0)
    }

    @Test
    fun `given SideNavMode entries when round-tripping toInt and fromInt then preserves mode`() {
        // Given
        val modes = listOf(SideNavMode.Default, SideNavMode.Never, SideNavMode.Always)

        // When / Then
        modes.forEach { mode -> assertEquals(mode, SideNavMode.fromInt(mode.toInt())) }
        assertEquals(SideNavMode.Default, SideNavMode.fromInt(99))
    }

    @Test
    fun `given SideNavAlignment entries when round-tripping toInt and fromInt then preserves alignment`() {
        // Given
        val alignments =
            listOf(SideNavAlignment.Top, SideNavAlignment.Center, SideNavAlignment.Bottom)

        // When / Then
        alignments.forEach { alignment ->
            assertEquals(alignment, SideNavAlignment.fromInt(alignment.toInt()))
        }
        assertEquals(SideNavAlignment.Center, SideNavAlignment.fromInt(99))
    }
}

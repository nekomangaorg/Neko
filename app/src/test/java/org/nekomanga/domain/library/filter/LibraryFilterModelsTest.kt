package org.nekomanga.domain.library.filter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem

class LibraryFilterModelsTest {

    private fun createMangaItem(
        unreadCount: Int = 0,
        readCount: Int = 0,
        bookmarkCount: Int = 0,
        unavailableCount: Int = 0,
        downloadCount: Int = 0,
        trackCount: Int = 0,
        isMerged: Boolean = false,
        hasMissingChapters: Boolean = false,
        status: List<String> = emptyList(),
        seriesType: FilterMangaType = FilterMangaType.Manga,
    ): LibraryMangaItem {
        return LibraryMangaItem(
            displayManga =
                DisplayManga(
                    mangaId = 1L,
                    inLibrary = true,
                    currentArtwork = Artwork(mangaId = 1L),
                    url = "/title/1",
                    originalTitle = "Test Manga",
                    userTitle = "",
                ),
            userCover = null,
            dynamicCover = null,
            unreadCount = unreadCount,
            readCount = readCount,
            bookmarkCount = bookmarkCount,
            unavailableCount = unavailableCount,
            downloadCount = downloadCount,
            trackCount = trackCount,
            isMerged = isMerged,
            hasMissingChapters = hasMissingChapters,
            status = status,
            seriesType = seriesType,
        )
    }

    @Test
    fun `given all LibraryFilterType models when round-tripping toInt fromInt and toggling then behaves consistently`() {
        // Given
        val filterGroups =
            listOf(
                Triple(
                    listOf(
                        FilterBookmarked.Inactive,
                        FilterBookmarked.Bookmarked,
                        FilterBookmarked.NotBookmarked,
                    ),
                    FilterBookmarked::fromInt,
                    FilterBookmarked.Inactive,
                ),
                Triple(
                    listOf(
                        FilterCompleted.Inactive,
                        FilterCompleted.Completed,
                        FilterCompleted.Ongoing,
                    ),
                    FilterCompleted::fromInt,
                    FilterCompleted.Inactive,
                ),
                Triple(
                    listOf(
                        FilterDownloaded.Inactive,
                        FilterDownloaded.Downloaded,
                        FilterDownloaded.NotDownloaded,
                    ),
                    FilterDownloaded::fromInt,
                    FilterDownloaded.Inactive,
                ),
                Triple(
                    listOf(
                        FilterMangaType.Inactive,
                        FilterMangaType.Manga,
                        FilterMangaType.Manhwa,
                        FilterMangaType.Manhua,
                    ),
                    FilterMangaType::fromInt,
                    FilterMangaType.Inactive,
                ),
                Triple(
                    listOf(FilterMerged.Inactive, FilterMerged.Merged, FilterMerged.NotMerged),
                    FilterMerged::fromInt,
                    FilterMerged.Inactive,
                ),
                Triple(
                    listOf(
                        FilterMissingChapters.Inactive,
                        FilterMissingChapters.MissingChapter,
                        FilterMissingChapters.NoMissingChapters,
                    ),
                    FilterMissingChapters::fromInt,
                    FilterMissingChapters.Inactive,
                ),
                Triple(
                    listOf(FilterTracked.Inactive, FilterTracked.Tracked, FilterTracked.NotTracked),
                    FilterTracked::fromInt,
                    FilterTracked.Inactive,
                ),
                Triple(
                    listOf(
                        FilterUnavailable.Inactive,
                        FilterUnavailable.Unavailable,
                        FilterUnavailable.NoUnavailable,
                    ),
                    FilterUnavailable::fromInt,
                    FilterUnavailable.Inactive,
                ),
                Triple(
                    listOf(
                        FilterUnread.Inactive,
                        FilterUnread.Unread,
                        FilterUnread.Read,
                        FilterUnread.NotStarted,
                        FilterUnread.InProgress,
                    ),
                    FilterUnread::fromInt,
                    FilterUnread.Inactive,
                ),
            )

        // When / Then
        filterGroups.forEach { (variants, fromInt, inactive) ->
            variants.forEach { filter ->
                assertEquals(filter, fromInt(filter.toInt()))
                assertEquals(filter, filter.toggle(enabling = true))
                assertEquals(inactive, filter.toggle(enabling = false))
            }
            assertEquals(inactive, fromInt(-1))
            assertEquals(inactive, fromInt(999))
        }
    }

    @Test
    fun `given FilterUnread variants when matching LibraryMangaItem then evaluates unreadCount and hasStarted`() {
        // Given
        val allRead = createMangaItem(unreadCount = 0, readCount = 5)
        val notStarted = createMangaItem(unreadCount = 3, readCount = 0)
        val inProgress = createMangaItem(unreadCount = 2, readCount = 4)

        // When / Then
        assertTrue(FilterUnread.Inactive.matches(allRead))
        assertTrue(FilterUnread.Read.matches(allRead))
        assertFalse(FilterUnread.Unread.matches(allRead))

        assertTrue(FilterUnread.Unread.matches(notStarted))
        assertTrue(FilterUnread.NotStarted.matches(notStarted))
        assertFalse(FilterUnread.InProgress.matches(notStarted))

        assertTrue(FilterUnread.Unread.matches(inProgress))
        assertTrue(FilterUnread.InProgress.matches(inProgress))
        assertFalse(FilterUnread.NotStarted.matches(inProgress))
    }

    @Test
    fun `given remaining Filter variants when matching LibraryMangaItem then evaluates domain predicates accurately`() {
        // Given
        val matchingItem =
            createMangaItem(
                bookmarkCount = 1,
                downloadCount = 2,
                trackCount = 1,
                unavailableCount = 1,
                isMerged = true,
                hasMissingChapters = true,
                status = listOf("Completed"),
                seriesType = FilterMangaType.Manhwa,
            )
        val nonMatchingItem =
            createMangaItem(
                bookmarkCount = 0,
                downloadCount = 0,
                trackCount = 0,
                unavailableCount = 0,
                isMerged = false,
                hasMissingChapters = false,
                status = listOf("Ongoing"),
                seriesType = FilterMangaType.Manga,
            )

        // When / Then
        assertTrue(FilterBookmarked.Bookmarked.matches(matchingItem))
        assertFalse(FilterBookmarked.NotBookmarked.matches(matchingItem))
        assertTrue(FilterBookmarked.NotBookmarked.matches(nonMatchingItem))

        assertTrue(FilterCompleted.Completed.matches(matchingItem))
        assertFalse(FilterCompleted.Ongoing.matches(matchingItem))
        assertTrue(FilterCompleted.Ongoing.matches(nonMatchingItem))

        assertTrue(FilterDownloaded.Downloaded.matches(matchingItem))
        assertTrue(FilterDownloaded.NotDownloaded.matches(nonMatchingItem))

        assertTrue(FilterMangaType.Manhwa.matches(matchingItem))
        assertFalse(FilterMangaType.Manga.matches(matchingItem))
        assertTrue(FilterMangaType.Manga.matches(nonMatchingItem))

        assertTrue(FilterMerged.Merged.matches(matchingItem))
        assertTrue(FilterMerged.NotMerged.matches(nonMatchingItem))

        assertTrue(FilterMissingChapters.MissingChapter.matches(matchingItem))
        assertTrue(FilterMissingChapters.NoMissingChapters.matches(nonMatchingItem))

        assertTrue(FilterTracked.Tracked.matches(matchingItem))
        assertTrue(FilterTracked.NotTracked.matches(nonMatchingItem))

        assertTrue(FilterUnavailable.Unavailable.matches(matchingItem))
        assertTrue(FilterUnavailable.NoUnavailable.matches(nonMatchingItem))
    }

    @Test
    fun `given LibraryFilters when checking hasActiveFilter then returns true only when at least one filter is active`() {
        // Given
        val defaultFilters = LibraryFilters()

        // When / Then
        assertFalse(defaultFilters.hasActiveFilter())
        assertTrue(
            defaultFilters.copy(filterBookmarked = FilterBookmarked.Bookmarked).hasActiveFilter(),
        )
        assertTrue(
            defaultFilters.copy(filterCompleted = FilterCompleted.Completed).hasActiveFilter(),
        )
        assertTrue(
            defaultFilters.copy(filterDownloaded = FilterDownloaded.Downloaded).hasActiveFilter(),
        )
        assertTrue(defaultFilters.copy(filterMangaType = FilterMangaType.Manhua).hasActiveFilter())
        assertTrue(defaultFilters.copy(filterMerged = FilterMerged.Merged).hasActiveFilter())
        assertTrue(
            defaultFilters
                .copy(filterMissingChapters = FilterMissingChapters.MissingChapter)
                .hasActiveFilter(),
        )
        assertTrue(defaultFilters.copy(filterTracked = FilterTracked.Tracked).hasActiveFilter())
        assertTrue(
            defaultFilters
                .copy(filterUnavailable = FilterUnavailable.Unavailable)
                .hasActiveFilter(),
        )
        assertTrue(defaultFilters.copy(filterUnread = FilterUnread.InProgress).hasActiveFilter())
    }
}

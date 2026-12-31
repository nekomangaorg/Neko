package org.nekomanga.data.database.mapper

import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.entity.MangaEntity
import org.nekomanga.data.database.model.LibraryMangaRaw
import org.nekomanga.domain.library.ScanlatorFilterOption

class LibraryMangaMappersTest {

    @Test
    fun `given MangaDex filtered with ALL option when mapping Weeb Central Komga and Toonily with empty uploader then unread and read counts are preserved`() {
        // Given
        val raw =
            createLibraryMangaRaw(
                unread =
                    "Weeb Central [;]  [-] 4 [.] Komga [;]  [-] 2 [.] Toonily [;]  [-] 3 [.] Group A [;] User1 [-] 10",
                hasRead =
                    "Weeb Central [;]  [-] 5 [.] Komga [;]  [-] 1 [.] Toonily [;]  [-] 2 [.] Group A [;] User1 [-] 7",
                filteredScanlators = "MangaDex",
                isMerged = true,
            )

        // When
        val result =
            raw.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        result.unread shouldBe 9
        result.read shouldBe 8
    }

    @Test
    fun `given MangaDex filtered with ALL option when mapping Weeb Central Komga and Toonily with legacy N_A uploader then unread and read counts are preserved`() {
        // Given
        val raw =
            createLibraryMangaRaw(
                unread =
                    "Weeb Central [;] N/A [-] 4 [.] Komga [;] N/A [-] 2 [.] Toonily [;] N/A [-] 3",
                hasRead =
                    "Weeb Central [;] N/A [-] 6 [.] Komga [;] N/A [-] 1 [.] Toonily [;] N/A [-] 2",
                filteredScanlators = "MangaDex",
                isMerged = true,
            )

        // When
        val result =
            raw.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        result.unread shouldBe 9
        result.read shouldBe 9
    }

    @Test
    fun `given Weeb Central source filter active when mapping chapters then Weeb Central chapters are excluded`() {
        // Given
        val raw =
            createLibraryMangaRaw(
                unread = "Weeb Central [;]  [-] 5 [.] Komga [;]  [-] 3",
                hasRead = "Weeb Central [;] N/A [-] 4 [.] Group A [;] User1 [-] 2",
                filteredScanlators = "Weeb Central",
                isMerged = true,
            )

        // When
        val result =
            raw.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        result.unread shouldBe 3
        result.read shouldBe 2
    }

    @Test
    fun `given Local source chapters when MangaDex is filtered vs Local is filtered then Local chapters are included then excluded`() {
        // Given
        val rawMangaDexFiltered =
            createLibraryMangaRaw(
                unread = "Local [;]  [-] 4 [.] Group A [;] User1 [-] 6",
                hasRead = "Local [;]  [-] 2",
                filteredScanlators = "MangaDex",
            )
        val rawLocalFiltered =
            createLibraryMangaRaw(
                unread = "Local [;]  [-] 4 [.] Group A [;] User1 [-] 6",
                hasRead = "Local [;]  [-] 2",
                filteredScanlators = "Local",
            )

        // When
        val includedResult =
            rawMangaDexFiltered.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )
        val excludedResult =
            rawLocalFiltered.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        includedResult.unread shouldBe 4
        includedResult.read shouldBe 2
        excludedResult.unread shouldBe 6
        excludedResult.read shouldBe 0
    }

    @Test
    fun `given merged chapter with scanlator group when MangaDex is filtered vs Group A is filtered then chapter is included then excluded`() {
        // Given
        val rawMangaDexFiltered =
            createLibraryMangaRaw(
                unread = "Project Suki & Group A [;]  [-] 6",
                hasRead = "Project Suki & Group A [;] N/A [-] 2",
                filteredScanlators = "MangaDex",
                isMerged = true,
            )
        val rawGroupAFiltered =
            createLibraryMangaRaw(
                unread = "Project Suki & Group A [;]  [-] 6",
                hasRead = "Project Suki & Group A [;] N/A [-] 2",
                filteredScanlators = "Group A",
                isMerged = true,
            )

        // When
        val includedResult =
            rawMangaDexFiltered.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )
        val excludedAllResult =
            rawGroupAFiltered.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )
        val excludedAnyResult =
            rawGroupAFiltered.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ANY,
            )

        // Then
        includedResult.unread shouldBe 6
        includedResult.read shouldBe 2
        excludedAllResult.unread shouldBe 0
        excludedAllResult.read shouldBe 0
        excludedAnyResult.unread shouldBe 0
        excludedAnyResult.read shouldBe 0
    }

    @Test
    fun `given concatenated chapter string with empty uploader when parsing separators then total count is summed accurately`() {
        // Given
        val raw =
            createLibraryMangaRaw(
                unread = "Weeb Central [;]  [-] 5 [.] Group A [;] User1 [-] 3",
                hasRead = "",
                filteredScanlators = null,
                isMerged = true,
            )

        // When
        val result =
            raw.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        result.unread shouldBe 8
        result.read shouldBe 0
    }

    @Test
    fun `given blockedUploaders contains empty string when mapping chapters with empty uploader then empty uploader chapters are not blocked`() {
        // Given
        val raw =
            createLibraryMangaRaw(
                unread =
                    "Weeb Central [;]  [-] 5 [.] No Group [;]  [-] 3 [.] No Group [;] BlockedUser [-] 2",
                hasRead = "Komga [;]  [-] 4 [.] No Group [;] BlockedUser [-] 1",
                filteredScanlators = null,
                isMerged = true,
            )

        // When
        val result =
            raw.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = setOf("", "BlockedUser"),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        result.unread shouldBe 8
        result.read shouldBe 4
    }

    @Test
    fun `given a blocked uploader when mapping then only their chapters without a group are left out`() {
        // Given
        val raw =
            createLibraryMangaRaw(
                unread = "Group A [;] BlockedUser [-] 4 [.] No Group [;] BlockedUser [-] 2",
                hasRead = "Group A [;] BlockedUser [-] 3 [.] No Group [;] BlockedUser [-] 1",
            )

        // When
        val result =
            raw.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = setOf("BlockedUser"),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        result.unread shouldBe 4
        result.read shouldBe 3
    }

    @Test
    fun `given LibraryMangaRaw with year and null year when mapped to LibraryManga then year is preserved`() {
        // Given
        val rawWithYear = createLibraryMangaRaw(unread = "", hasRead = "", year = 2019)
        val rawWithoutYear = createLibraryMangaRaw(unread = "", hasRead = "", year = null)

        // When
        val mappedWithYear =
            rawWithYear.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )
        val mappedWithoutYear =
            rawWithoutYear.toLibraryManga(
                blockedGroups = emptySet(),
                blockedUploaders = emptySet(),
                scanlatorFilterOption = ScanlatorFilterOption.ALL,
            )

        // Then
        mappedWithYear.year shouldBe 2019
        mappedWithoutYear.year shouldBe null
    }

    private fun createLibraryMangaRaw(
        unread: String,
        hasRead: String,
        filteredScanlators: String? = null,
        isMerged: Boolean = false,
        year: Int? = null,
    ): LibraryMangaRaw {
        val mangaEntity =
            MangaEntity(
                id = 1L,
                source = 1L,
                url = "/manga/test-id",
                artist = "Test Artist",
                author = "Test Author",
                description = "Test Description",
                genre = "Action",
                title = "Test Manga",
                status = 1,
                thumbnailUrl = null,
                favorite = true,
                lastUpdate = 0L,
                nextUpdate = 0L,
                dateAdded = 0L,
                initialized = true,
                viewerFlags = 0,
                chapterFlags = 0,
                langFlag = "en",
                followStatus = FollowStatus.UNFOLLOWED,
                anilistId = null,
                kitsuId = null,
                myAnimeListId = null,
                mangaUpdatesId = null,
                animePlanetId = null,
                otherUrls = null,
                filteredScanlators = filteredScanlators,
                missingChapters = null,
                rating = null,
                users = null,
                threadId = null,
                repliesCount = null,
                mergeMangaUrl = null,
                lastVolumeNumber = null,
                lastChapterNumber = null,
                year = year,
                mergeMangaImageUrl = null,
                altTitles = null,
                userCover = null,
                userTitle = null,
                filteredLanguage = null,
                dynamicCover = null,
            )
        return LibraryMangaRaw(
            manga = mangaEntity,
            unread = unread,
            hasRead = hasRead,
            bookmarkCount = 0,
            unavailableCount = 0,
            category = 0,
            isMerged = isMerged,
        )
    }
}

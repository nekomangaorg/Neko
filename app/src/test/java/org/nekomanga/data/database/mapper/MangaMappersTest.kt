package org.nekomanga.data.database.mapper

import eu.kanade.tachiyomi.data.database.models.MangaImpl
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.data.database.entity.MangaEntity
import org.nekomanga.domain.manga.toManga
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class MangaMappersTest {

    @BeforeEach
    fun setUp() {
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given MangaEntity with year when round-tripped through MangaImpl and MangaItem then year is preserved`() {
        // Given
        val entity = createMangaEntity(year = 2019)

        // When
        val mangaImpl: MangaImpl = entity.toManga()
        val mangaItem = mangaImpl.toMangaItem()
        val roundTrippedManga = mangaItem.toManga()
        val roundTrippedEntity = roundTrippedManga.toEntity()

        // Then
        mangaImpl.year shouldBe 2019
        mangaItem.year shouldBe 2019
        roundTrippedManga.year shouldBe 2019
        roundTrippedEntity.year shouldBe 2019
    }

    @Test
    fun `given MangaEntity with null year when round-tripped through MangaImpl and MangaItem then year remains null`() {
        // Given
        val entity = createMangaEntity(year = null)

        // When
        val mangaImpl: MangaImpl = entity.toManga()
        val mangaItem = mangaImpl.toMangaItem()
        val roundTrippedManga = mangaItem.toManga()
        val roundTrippedEntity = roundTrippedManga.toEntity()

        // Then
        mangaImpl.year.shouldBeNull()
        mangaItem.year.shouldBeNull()
        roundTrippedManga.year.shouldBeNull()
        roundTrippedEntity.year.shouldBeNull()
    }

    private fun createMangaEntity(year: Int?): MangaEntity {
        return MangaEntity(
            id = 1L,
            source = 1L,
            url = "/title/test-id",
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
            filteredScanlators = null,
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
    }
}

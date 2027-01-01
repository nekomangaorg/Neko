package org.nekomanga.data.database.dao

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.entity.MangaEntity
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MangaDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: MangaDao

    @Before
    fun setup() {
        db =
            Room.inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    AppDatabase::class.java,
                )
                .build()
        dao = db.mangaDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `new details replace the stored ones and leave the rest of the row alone`() = runTest {
        val stored = row(1)
        val fetched = row(2)
        dao.insertManga(stored)

        dao.updateMangaDetails(fetched)

        dao.getMangaById(MANGA_ID) shouldBe
            fetched.copy(
                source = stored.source,
                url = stored.url,
                favorite = stored.favorite,
                dateAdded = stored.dateAdded,
                lastUpdate = stored.lastUpdate,
                nextUpdate = stored.nextUpdate,
                viewerFlags = stored.viewerFlags,
                chapterFlags = stored.chapterFlags,
                filteredScanlators = stored.filteredScanlators,
                filteredLanguage = stored.filteredLanguage,
                followStatus = stored.followStatus,
                userCover = stored.userCover,
                userTitle = stored.userTitle,
                dynamicCover = stored.dynamicCover,
                mergeMangaUrl = stored.mergeMangaUrl,
                mergeMangaImageUrl = stored.mergeMangaImageUrl,
            )
    }

    @Test
    fun `new details of a title that is gone do not bring it back`() = runTest {
        dao.updateMangaDetails(row(1))

        dao.getMangaList().shouldBeEmpty()
    }

    /** Every column depends on [number], so two rows have only the id in common. */
    private fun row(number: Int) =
        MangaEntity(
            id = MANGA_ID,
            source = number.toLong(),
            url = "url $number",
            artist = "artist $number",
            author = "author $number",
            description = "description $number",
            genre = "genre $number",
            title = "title $number",
            status = number,
            thumbnailUrl = "thumbnail $number",
            favorite = number == 1,
            lastUpdate = number.toLong(),
            nextUpdate = number.toLong(),
            dateAdded = number.toLong(),
            initialized = number == 2,
            viewerFlags = number,
            chapterFlags = number,
            langFlag = "language $number",
            followStatus = FollowStatus.fromInt(number),
            anilistId = "anilist $number",
            kitsuId = "kitsu $number",
            myAnimeListId = "myanimelist $number",
            mangaUpdatesId = "mangaupdates $number",
            animePlanetId = "animeplanet $number",
            otherUrls = "other urls $number",
            filteredScanlators = "scanlators $number",
            missingChapters = "missing $number",
            rating = "rating $number",
            users = "users $number",
            threadId = "thread $number",
            repliesCount = "replies $number",
            mergeMangaUrl = "merge url $number",
            lastVolumeNumber = number,
            lastChapterNumber = number,
            year = number,
            mergeMangaImageUrl = "merge image $number",
            altTitles = "alternative titles $number",
            userCover = "user cover $number",
            userTitle = "user title $number",
            filteredLanguage = "languages $number",
            dynamicCover = "dynamic cover $number",
        )

    private companion object {
        const val MANGA_ID = 1L
    }
}

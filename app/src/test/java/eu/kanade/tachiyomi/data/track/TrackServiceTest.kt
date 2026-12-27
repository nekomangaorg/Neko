package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.SManga
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaReadDateBounds
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.data.database.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class TrackServiceTest {

    private lateinit var chapterRepository: ChapterRepository
    private lateinit var mangaRepository: MangaRepository
    private lateinit var historyRepository: HistoryRepository
    private lateinit var readingHistoryStatRepository: ReadingHistoryStatRepository
    private lateinit var preferences: PreferencesHelper
    private lateinit var networkService: NetworkHelper
    private lateinit var trackRepository: TrackRepository
    private lateinit var testService: TestTrackService

    private class TestTrackService(id: Int = 1) : TrackService(id) {
        override val supportsReadingDates = true

        override fun nameRes(): Int = 0

        override fun getLogo(): Int = 0

        override fun getLogoColor(): Int = 0

        override fun getStatusList(): List<Int> = listOf(1, 2, 3)

        override fun isCompletedStatus(index: Int): Boolean = index == 1

        override fun completedStatus(): Int = 2

        override fun readingStatus(): Int = 1

        override fun planningStatus(): Int = 3

        override fun getStatus(status: Int): String = status.toString()

        override fun getGlobalStatus(status: Int): String = status.toString()

        override fun getScoreList(): List<String> = emptyList()

        override fun displayScore(track: Track): String = ""

        override suspend fun add(track: Track): Track = track

        override suspend fun update(
            track: Track,
            setToRead: Boolean,
            manga: Manga?,
            chapters: List<Chapter>?,
        ): Track {
            updateTrackStatus(
                track,
                setToRead,
                mustReadToComplete = true,
                manga = manga,
                chapters = chapters,
            )
            return track
        }

        override suspend fun bind(track: Track): Track = track

        override suspend fun search(
            query: String,
            manga: Manga,
            wasPreviouslyTracked: Boolean,
        ): List<TrackSearch> = emptyList()

        override suspend fun refresh(track: Track): Track = track

        override suspend fun login(username: String, password: String): Boolean = true
    }

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        chapterRepository = mockk(relaxed = true)
        mangaRepository = mockk(relaxed = true)
        historyRepository = mockk(relaxed = true)
        readingHistoryStatRepository = mockk(relaxed = true)
        preferences = mockk(relaxed = true)
        networkService = mockk(relaxed = true)
        trackRepository = mockk(relaxed = true)

        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(historyRepository)
        Injekt.addSingleton(readingHistoryStatRepository)
        Injekt.addSingleton(preferences)
        Injekt.addSingleton(networkService)
        Injekt.addSingleton(trackRepository)

        testService = TestTrackService()
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given track when total chapters match last chapter read then status is completed and dates set`() =
        runTest {
            val track =
                Track.create(1).apply {
                    manga_id = 10L
                    status = testService.readingStatus()
                    last_chapter_read = 12f
                    total_chapters = 12
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            assertEquals(testService.completedStatus(), track.status)
            assertTrue(track.finished_reading_date > 0L)
            assertTrue(track.started_reading_date > 0L)
        }

    @Test
    fun `given track with zero total chapters when manga completed and all chapters read then status is completed`() =
        runTest {
            val mangaId = 20L
            val track =
                Track.create(1).apply {
                    manga_id = mangaId
                    status = testService.readingStatus()
                    last_chapter_read = 10f
                    total_chapters = 0
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            val mockManga =
                mockk<Manga>(relaxed = true) {
                    coEvery { isOneShotOrCompleted(chapterRepository, any()) } returns true
                    every { last_chapter_number } returns 10
                }
            val mockChapters =
                (1..10).map { num ->
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns num.toFloat()
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                        every { name } returns "Chapter $num"
                    }
                }

            coEvery { mangaRepository.getMangaById(mangaId) } returns mockManga
            coEvery { chapterRepository.getChaptersForManga(mangaId) } returns mockChapters

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            assertEquals(testService.completedStatus(), track.status)
            assertEquals(10, track.total_chapters)
            assertTrue(track.finished_reading_date > 0L)
            assertTrue(track.started_reading_date > 0L)
        }

    @Test
    fun `given track with zero total chapters when chapter with END tag is read then status is completed`() =
        runTest {
            val mangaId = 30L
            val track =
                Track.create(1).apply {
                    manga_id = mangaId
                    status = testService.readingStatus()
                    last_chapter_read = 5f
                    total_chapters = 0
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            val mockManga =
                mockk<Manga>(relaxed = true) {
                    every { status } returns SManga.COMPLETED
                    every { last_chapter_number } returns 5
                }
            val mockChapters =
                (1..5).map { num ->
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns num.toFloat()
                        every { read } returns (num == 5)
                        every { isRecognizedNumber } returns true
                        every { name } returns if (num == 5) "Chapter 5 [END]" else "Chapter $num"
                    }
                }

            coEvery { mangaRepository.getMangaById(mangaId) } returns mockManga
            coEvery { chapterRepository.getChaptersForManga(mangaId) } returns mockChapters

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            assertEquals(testService.completedStatus(), track.status)
            assertEquals(5, track.total_chapters)
            assertTrue(track.finished_reading_date > 0L)
            assertTrue(track.started_reading_date > 0L)
        }

    @Test
    fun `given planning status and chapter read higher than 0 when updateTrackStatus then status is reading and started date set`() =
        runTest {
            val track =
                Track.create(1).apply {
                    manga_id = 40L
                    status = testService.planningStatus()
                    last_chapter_read = 1f
                    total_chapters = 20
                    started_reading_date = 0L
                    finished_reading_date = 0L
                }

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            assertEquals(testService.readingStatus(), track.status)
            assertTrue(track.started_reading_date > 0L)
            assertEquals(0L, track.finished_reading_date)
        }

    @Test
    fun `given track when last chapter read is decimal greater than or equal to total chapters then status is completed`() =
        runTest {
            val track =
                Track.create(1).apply {
                    manga_id = 50L
                    status = testService.readingStatus()
                    last_chapter_read = 12.5f
                    total_chapters = 12
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            assertEquals(testService.completedStatus(), track.status)
            assertTrue(track.finished_reading_date > 0L)
            assertTrue(track.started_reading_date > 0L)
        }

    @Test
    fun `given pre-fetched manga and chapters when updateTrackStatus called then repositories are not queried`() =
        runTest {
            val mangaId = 60L
            val track =
                Track.create(1).apply {
                    manga_id = mangaId
                    status = testService.readingStatus()
                    last_chapter_read = 10f
                    total_chapters = 0
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            val mockManga =
                mockk<Manga>(relaxed = true) {
                    coEvery { isOneShotOrCompleted(chapterRepository, any()) } returns true
                    every { status } returns SManga.COMPLETED
                    every { last_chapter_number } returns 10
                    every { url } returns "/manga/60"
                }
            val mockChapters =
                (1..10).map { num ->
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns num.toFloat()
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                        every { name } returns "Chapter $num"
                    }
                }

            testService.updateTrackStatus(
                track,
                setToReadStatus = true,
                mustReadToComplete = true,
                manga = mockManga,
                chapters = mockChapters,
            )

            assertEquals(testService.completedStatus(), track.status)
            assertEquals(10, track.total_chapters)
            coVerify(exactly = 0) { mangaRepository.getMangaById(any()) }
            coVerify(exactly = 0) { chapterRepository.getChaptersForManga(any()) }
        }

    @Test
    fun `given completed track needing dates when updateTrackStatus called then historyRepository is queried only once`() =
        runTest {
            val mangaId = 70L
            val track =
                Track.create(1).apply {
                    manga_id = mangaId
                    status = testService.readingStatus()
                    last_chapter_read = 10f
                    total_chapters = 10
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            coVerify(exactly = 1) { historyRepository.getHistoryByMangaId(mangaId) }
        }

    @Test
    fun `given decimal last chapter matching chapter number when updateTrackStatus then status is completed`() =
        runTest {
            val mangaId = 80L
            val track =
                Track.create(1).apply {
                    manga_id = mangaId
                    status = testService.readingStatus()
                    last_chapter_read = 10.5f
                    total_chapters = 0
                    finished_reading_date = 0L
                    started_reading_date = 0L
                }

            val mockManga =
                mockk<Manga>(relaxed = true) {
                    coEvery { isOneShotOrCompleted(chapterRepository, any()) } returns true
                    every { status } returns SManga.COMPLETED
                    every { last_chapter_number } returns null
                }
            val mockChapters =
                listOf(
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns 10.5f
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                        every { name } returns "Chapter 10.5"
                    },
                )

            coEvery { mangaRepository.getMangaById(mangaId) } returns mockManga
            coEvery { chapterRepository.getChaptersForManga(mangaId) } returns mockChapters

            testService.updateTrackStatus(track, setToReadStatus = true, mustReadToComplete = true)

            assertEquals(testService.completedStatus(), track.status)
            assertEquals(11, track.total_chapters)
        }

    @Test
    fun `given read chapters when getLastChapterRead called then returns highest read chapter number`() =
        runTest {
            val track = Track.create(1).apply { manga_id = 90L }

            val chapters =
                listOf(
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns 1f
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                    },
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns 2f
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                    },
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns -1f
                        every { read } returns true
                        every { isRecognizedNumber } returns false
                    },
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns 3f
                        every { read } returns false
                        every { isRecognizedNumber } returns true
                    },
                )

            val lastRead = testService.getLastChapterRead(track, chapters)
            assertEquals(2f, lastRead)
        }

    @Test
    fun `given early chapters deleted leaving recent live history when getStartDate then returns earlier stat date`() =
        runTest {
            // Given
            val mangaId = 100L
            val mangaUrl = "/manga/100"
            val track = Track.create(1).apply { manga_id = mangaId }
            val recentLiveHistory =
                History.create(
                        Chapter.create().apply { id = 2L },
                    )
                    .apply { last_read = 200_000L }
            coEvery { chapterRepository.getChaptersForManga(mangaId) } returns
                listOf(
                    Chapter.create().apply {
                        id = 2L
                        read = true
                    },
                )
            coEvery { mangaRepository.getMangaById(mangaId) } returns
                Manga.create(mangaUrl, "Title").apply { id = mangaId }
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns
                listOf(recentLiveHistory)
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns
                MangaReadDateBounds(
                    earliestReadAt = 50_000L,
                    latestReadAt = 200_000L,
                    hasCompletedChapter = true,
                )

            // When
            val startDate = testService.getStartDate(track)

            // Then
            assertEquals(50_000L, startDate)
        }

    @Test
    fun `given latest chapter deleted leaving older live history when getCompletedDate then returns later stat date`() =
        runTest {
            // Given
            val mangaId = 101L
            val mangaUrl = "/manga/101"
            val track = Track.create(1).apply { manga_id = mangaId }
            val olderLiveHistory =
                History.create(
                        Chapter.create().apply { id = 1L },
                    )
                    .apply { last_read = 100_000L }
            coEvery { mangaRepository.getMangaById(mangaId) } returns
                Manga.create(mangaUrl, "Title").apply { id = mangaId }
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns
                listOf(olderLiveHistory)
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns
                MangaReadDateBounds(
                    earliestReadAt = 100_000L,
                    latestReadAt = 350_000L,
                    hasCompletedChapter = true,
                )

            // When
            val completedDate = testService.getCompletedDate(track, allRead = true)

            // Then
            assertEquals(350_000L, completedDate)
        }

    @Test
    fun `given all live read chapters deleted when getStartDate then falls back to readingHistoryStatRepository`() =
        runTest {
            // Given
            val mangaId = 102L
            val mangaUrl = "/manga/102"
            val track = Track.create(1).apply { manga_id = mangaId }
            coEvery { mangaRepository.getMangaById(mangaId) } returns
                Manga.create(mangaUrl, "Title").apply { id = mangaId }
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns emptyList()
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns
                MangaReadDateBounds(
                    earliestReadAt = 75_000L,
                    latestReadAt = 150_000L,
                    hasCompletedChapter = true,
                )

            // When
            val startDate = testService.getStartDate(track, hasReadChapters = false)

            // Then
            assertEquals(75_000L, startDate)
        }

    @Test
    fun `given peeked chapter with no completed chapters when getStartDate and updateNewTrackInfo then returns 0L and sets planning status`() =
        runTest {
            // Given
            val mangaId = 103L
            val mangaUrl = "/manga/103"
            val track = Track.create(1).apply { manga_id = mangaId }
            val unreadChapter =
                mockk<Chapter>(relaxed = true) {
                    every { id } returns 1L
                    every { chapter_number } returns 1f
                    every { read } returns false
                    every { isRecognizedNumber } returns true
                }
            val mockManga =
                mockk<Manga>(relaxed = true) {
                    every { id } returns mangaId
                    every { url } returns mangaUrl
                    every { title } returns "Peeked Manga"
                    coEvery { isOneShotOrCompleted(chapterRepository, any()) } returns false
                }
            coEvery { mangaRepository.getMangaById(mangaId) } returns mockManga
            coEvery { chapterRepository.getChaptersForManga(mangaId) } returns listOf(unreadChapter)
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns emptyList()
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns
                MangaReadDateBounds(
                    earliestReadAt = 60_000L,
                    latestReadAt = 60_000L,
                    hasCompletedChapter = false,
                )

            // When
            val startDate = testService.getStartDate(track, hasReadChapters = false)
            testService.updateNewTrackInfo(track, planningStatus = testService.planningStatus())

            // Then
            assertEquals(0L, startDate)
            assertEquals(testService.planningStatus(), track.status)
            assertEquals(0L, track.started_reading_date)
        }

    @Test
    fun `given deleted completed chapter when getStartDate then returns earliestReadAt`() =
        runTest {
            // Given
            val mangaId = 104L
            val mangaUrl = "/manga/104"
            val track = Track.create(1).apply { manga_id = mangaId }
            coEvery { mangaRepository.getMangaById(mangaId) } returns
                Manga.create(mangaUrl, "Deleted Completed").apply { id = mangaId }
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns emptyList()
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns
                MangaReadDateBounds(
                    earliestReadAt = 42_000L,
                    latestReadAt = 84_000L,
                    hasCompletedChapter = true,
                )

            // When
            val startDate = testService.getStartDate(track, hasReadChapters = false)

            // Then
            assertEquals(42_000L, startDate)
        }

    @Test
    fun `given null date bounds when updateTrackStatus then readingHistoryStatRepository is queried at most once`() =
        runTest {
            // Given
            val mangaId = 105L
            val mangaUrl = "/manga/105"
            val track =
                Track.create(1).apply {
                    manga_id = mangaId
                    status = testService.readingStatus()
                    last_chapter_read = 10f
                    total_chapters = 10
                    started_reading_date = 0L
                    finished_reading_date = 0L
                }
            val manga =
                mockk<Manga>(relaxed = true) {
                    every { id } returns mangaId
                    every { url } returns mangaUrl
                    every { title } returns "Manga 105"
                }
            val chapters =
                listOf(
                    mockk<Chapter>(relaxed = true) {
                        every { id } returns 1L
                        every { chapter_number } returns 10f
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                    },
                )
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns emptyList()
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns null

            // When
            testService.updateTrackStatus(
                track,
                setToReadStatus = true,
                mustReadToComplete = true,
                manga = manga,
                chapters = chapters,
            )

            // Then
            coVerify(exactly = 1) {
                readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl)
            }
        }

    @Test
    fun `given null date bounds when updateNewTrackInfo then readingHistoryStatRepository is queried at most once`() =
        runTest {
            // Given
            val mangaId = 106L
            val mangaUrl = "/manga/106"
            val track = Track.create(1).apply { manga_id = mangaId }
            val manga =
                mockk<Manga>(relaxed = true) {
                    every { id } returns mangaId
                    every { url } returns mangaUrl
                    every { last_chapter_number } returns 1
                    coEvery { isOneShotOrCompleted(chapterRepository, any()) } returns true
                }
            val chapters =
                listOf(
                    mockk<Chapter>(relaxed = true) {
                        every { chapter_number } returns 1f
                        every { read } returns true
                        every { isRecognizedNumber } returns true
                    },
                )
            coEvery { mangaRepository.getMangaById(mangaId) } returns manga
            coEvery { chapterRepository.getChaptersForManga(mangaId) } returns chapters
            coEvery { historyRepository.getHistoryByMangaId(mangaId) } returns emptyList()
            coEvery { readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl) } returns null

            // When
            testService.updateNewTrackInfo(track, planningStatus = testService.planningStatus())

            // Then
            coVerify(exactly = 1) {
                readingHistoryStatRepository.getDateBoundsForMangaUrl(mangaUrl)
            }
        }
}

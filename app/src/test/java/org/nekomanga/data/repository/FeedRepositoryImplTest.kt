package org.nekomanga.data.repository

import androidx.room.withTransaction
import com.github.michaelbull.result.get
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MangaChapter
import eu.kanade.tachiyomi.data.database.models.MangaChapterHistory
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStat
import org.nekomanga.data.database.repository.ReadingHistoryStatFeedItem
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.domain.chapter.toChapterItem
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.usecases.chapters.ChapterUseCases
import tachiyomi.core.preference.InMemoryPreference
import tachiyomi.core.preference.Preference

class FeedRepositoryImplTest {

    private val chapterRepository: ChapterRepository = mockk()
    private val historyRepository: HistoryRepository = mockk()
    private val mangaRepository: MangaRepository = mockk()
    private val readingHistoryStatRepository: ReadingHistoryStatRepository = mockk()
    private val appDatabase: AppDatabase = mockk()
    private val downloadManager: DownloadManager = mockk()
    private val chapterUseCases: ChapterUseCases = mockk()
    private val mangaDexPreferences: MangaDexPreferences = mockk()
    private val chapterItemSort: ChapterItemSort = mockk()

    private val repository =
        FeedRepositoryImpl(
            chapterRepository = chapterRepository,
            historyRepository = historyRepository,
            mangaRepository = mangaRepository,
            readingHistoryStatRepository = readingHistoryStatRepository,
            appDatabase = appDatabase,
            downloadManager = downloadManager,
            chapterUseCases = chapterUseCases,
            mangaDexPreferences = mangaDexPreferences,
            chapterItemSort = chapterItemSort,
        )

    @BeforeEach
    fun setup() {
        mockkStatic("androidx.room.RoomDatabaseKt")
        val transaction = slot<suspend () -> Unit>()
        coEvery { appDatabase.withTransaction(capture(transaction)) } coAnswers
            {
                transaction.captured.invoke()
            }
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    private fun statItem(
        mangaUrl: String = "/title/1",
        mangaId: Long? = 1L,
        mangaTitle: String = "Manga 1",
        chapterUrl: String = "/chapter/101",
        chapterId: Long? = 101L,
        chapterNumber: Float = 1f,
        chapterName: String = "Ch. 1",
        readDate: String = "2026-12-27",
        lastReadAt: Long = 1000L,
        completed: Boolean = true,
        manga: Manga? = null,
        chapter: Chapter? = null,
    ): ReadingHistoryStatFeedItem {
        return ReadingHistoryStatFeedItem(
            stat =
                ReadingHistoryStat(
                    id = 1L,
                    mangaUrl = mangaUrl,
                    mangaId = mangaId,
                    mangaTitle = mangaTitle,
                    chapterUrl = chapterUrl,
                    chapterId = chapterId,
                    chapterNumber = chapterNumber,
                    chapterName = chapterName,
                    scanlator = "Group",
                    readDate = readDate,
                    firstReadAt = lastReadAt,
                    lastReadAt = lastReadAt,
                    timeRead = 500L,
                    completed = completed,
                    hiddenFromFeed = false,
                ),
            manga = manga,
            chapter = chapter,
        )
    }

    @Test
    fun `deleteAllHistory hides stats and delegates to historyRepository`() = runTest {
        coEvery { readingHistoryStatRepository.hideAllFromFeed() } just runs
        coEvery { historyRepository.deleteAllHistory() } returns Unit

        repository.deleteAllHistory()

        coVerify(exactly = 1) { readingHistoryStatRepository.hideAllFromFeed() }
        coVerify(exactly = 1) { historyRepository.deleteAllHistory() }
    }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_Series filters out seenMangaIds`() = runTest {
        val manga1 =
            Manga.create(1L).apply {
                id = 1L
                title = "Manga 1"
                url = "/title/1"
            }
        val manga2 =
            Manga.create(1L).apply {
                id = 2L
                title = "Manga 2"
                url = "/title/2"
            }
        val chapter1 =
            Chapter.create().apply {
                id = 101L
                manga_id = 1L
                name = "Ch. 1"
                url = "/chapter/101"
            }
        val chapter2 =
            Chapter.create().apply {
                id = 102L
                manga_id = 2L
                name = "Ch. 2"
                url = "/chapter/102"
            }

        val item1 =
            statItem(
                mangaUrl = "/title/1",
                mangaId = 1L,
                chapterUrl = "/chapter/101",
                chapterId = 101L,
                lastReadAt = 1000L,
                manga = manga1,
                chapter = chapter1,
            )
        val item2 =
            statItem(
                mangaUrl = "/title/2",
                mangaId = 2L,
                chapterUrl = "/chapter/102",
                chapterId = 102L,
                lastReadAt = 2000L,
                manga = manga2,
                chapter = chapter2,
            )

        coEvery {
            readingHistoryStatRepository.getFeedRecentMangaUrls(search = "", offset = 0, limit = 25)
        } returns listOf("/title/1", "/title/2")
        coEvery {
            readingHistoryStatRepository.getFeedHistoryForMangaUrls(listOf("/title/1", "/title/2"))
        } returns listOf(item1, item2)
        every { downloadManager.isChapterDownloaded(any(), any()) } returns false
        every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

        // If manga 1 is already in seenMangaIds, it should be filtered out
        val result =
            repository.getHistoryPage(
                searchQuery = "",
                offset = 0,
                limit = 25,
                group = FeedHistoryGroup.Series,
                seenMangaIds = setOf(1L),
            )

        val page = result.get()
        page!!.items.size shouldBe 1
        page.items.first().mangaId shouldBe 2L
        page.hasNextPage shouldBe false
    }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_Series deduplicates seenMangaUrls for removed manga and preserves hasNextPage from raw urls`() =
        runTest {
            val removed1 =
                statItem(
                    mangaUrl = "/title/removed-1",
                    mangaId = null,
                    mangaTitle = "Removed 1",
                    chapterUrl = "/chapter/r1",
                    chapterId = null,
                    lastReadAt = 2000L,
                )
            val removed2 =
                statItem(
                    mangaUrl = "/title/removed-2",
                    mangaId = null,
                    mangaTitle = "Removed 2",
                    chapterUrl = "/chapter/r2",
                    chapterId = null,
                    lastReadAt = 1000L,
                )

            coEvery {
                readingHistoryStatRepository.getFeedRecentMangaUrls(
                    search = "",
                    offset = 0,
                    limit = 2,
                )
            } returns listOf("/title/removed-1", "/title/removed-2")
            coEvery {
                readingHistoryStatRepository.getFeedHistoryForMangaUrls(listOf("/title/removed-2"))
            } returns listOf(removed2)

            val result =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 2,
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = setOf(-1L),
                    seenMangaUrls = setOf("/title/removed-1"),
                )

            val page = result.get()!!
            page.hasNextPage shouldBe true
            page.items.size shouldBe 1
            page.items.first().mangaId shouldBe -1L
            page.items.first().mangaUrl shouldBe "/title/removed-2"
            page.items.first().isMangaRemoved shouldBe true
            page.items.first().chapters.first().chapter.isRemoved shouldBe true
        }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_Series computes hasNextPage true when all raw urls were already seen`() =
        runTest {
            coEvery {
                readingHistoryStatRepository.getFeedRecentMangaUrls(
                    search = "",
                    offset = 0,
                    limit = 1,
                )
            } returns listOf("/title/already-seen")

            val result =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 1,
                    group = FeedHistoryGroup.Series,
                    seenMangaUrls = setOf("/title/already-seen"),
                )

            val page = result.get()!!
            page.hasNextPage shouldBe true
            page.items shouldBe emptyList()
        }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_Series deduplicates chapters by chapterUrl keeping latest`() =
        runTest {
            val olderDay =
                statItem(
                    mangaUrl = "/title/removed",
                    mangaId = null,
                    mangaTitle = "Removed",
                    chapterUrl = "/chapter/1",
                    chapterId = null,
                    readDate = "2026-12-26",
                    lastReadAt = 1000L,
                )
            val newerDay =
                statItem(
                    mangaUrl = "/title/removed",
                    mangaId = null,
                    mangaTitle = "Removed",
                    chapterUrl = "/chapter/1",
                    chapterId = null,
                    readDate = "2026-12-27",
                    lastReadAt = 5000L,
                )

            coEvery {
                readingHistoryStatRepository.getFeedRecentMangaUrls(
                    search = "",
                    offset = 0,
                    limit = 25,
                )
            } returns listOf("/title/removed")
            coEvery {
                readingHistoryStatRepository.getFeedHistoryForMangaUrls(listOf("/title/removed"))
            } returns listOf(olderDay, newerDay)

            val result =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 25,
                    group = FeedHistoryGroup.Series,
                )

            val page = result.get()!!
            page.items.size shouldBe 1
            page.items.first().chapters.size shouldBe 1
            page.items.first().chapters.first().chapter.lastRead shouldBe 5000L
        }

    @Test
    fun `getRecentlyReadManga returns empty list when history page is empty`() = runTest {
        coEvery {
            readingHistoryStatRepository.getFeedRecentMangaUrls(search = "", offset = 0, limit = 25)
        } returns emptyList()
        coEvery { mangaRepository.getMangaByIds(emptyList()) } returns emptyList()

        val result = repository.getRecentlyReadManga()

        result shouldBe emptyList()
    }

    @Test
    fun `getHistoryPage rethrows CancellationException`() = runTest {
        coEvery { readingHistoryStatRepository.getFeedRecentMangaUrls(any(), any(), any()) } throws
            CancellationException("Job was cancelled")

        assertThrows<CancellationException> {
            repository.getHistoryPage(offset = 0, limit = 25, group = FeedHistoryGroup.Series)
        }
    }

    @Test
    fun `deleteChapter deletes downloaded chapter when manga exists`() = runTest {
        val manga =
            Manga.create(1L).apply {
                id = 1L
                title = "Manga 1"
                url = "/title/1"
            }
        val chapter =
            Chapter.create().apply {
                id = 101L
                manga_id = 1L
                name = "Ch 1"
                url = "/ch/101"
            }
        val chapterItem = chapter.toSimpleChapter()!!.toChapterItem()

        coEvery { mangaRepository.getMangaById(1L) } returns manga
        coEvery { downloadManager.deleteChapters(manga, any()) } returns Unit

        repository.deleteChapter(chapterItem)

        coVerify(exactly = 1) { downloadManager.deleteChapters(manga, any()) }
    }

    @Test
    fun `deleteChapter does nothing when manga does not exist`() = runTest {
        val chapter =
            Chapter.create().apply {
                id = 101L
                manga_id = 1L
                name = "Ch 1"
                url = "/ch/101"
            }
        val chapterItem = chapter.toSimpleChapter()!!.toChapterItem()

        coEvery { mangaRepository.getMangaById(1L) } returns null

        repository.deleteChapter(chapterItem)

        coVerify(exactly = 0) { downloadManager.deleteChapters(any(), any()) }
    }

    @Test
    fun `deleteAllHistoryForManga resets last_read and time_read and upserts list`() = runTest {
        val manga =
            Manga.create(1L).apply {
                id = 1L
                url = "/title/1"
            }
        val chapter1 = Chapter.create().apply { id = 101L }
        val chapter2 = Chapter.create().apply { id = 102L }
        val history1 =
            History.create(chapter1).apply {
                last_read = 5000L
                time_read = 1000L
            }
        val history2 =
            History.create(chapter2).apply {
                last_read = 6000L
                time_read = 2000L
            }
        coEvery { mangaRepository.getMangaById(1L) } returns manga
        coEvery { readingHistoryStatRepository.hideMangaFromFeed("/title/1") } just runs
        coEvery { historyRepository.getHistoryByMangaId(1L) } returns listOf(history1, history2)
        coEvery { historyRepository.upsertHistoryList(any()) } returns Unit

        repository.deleteAllHistoryForManga(1L)

        history1.last_read shouldBe 0L
        history1.time_read shouldBe 0L
        history2.last_read shouldBe 0L
        history2.time_read shouldBe 0L
        coVerify(exactly = 1) { readingHistoryStatRepository.hideMangaFromFeed("/title/1") }
        coVerify(exactly = 1) { historyRepository.upsertHistoryList(listOf(history1, history2)) }
    }

    @Test
    fun `deleteAllHistoryForManga hides removed manga by mangaUrl without querying history`() =
        runTest {
            coEvery { readingHistoryStatRepository.hideMangaFromFeed("/title/removed") } just runs

            repository.deleteAllHistoryForManga(mangaId = -1L, mangaUrl = "/title/removed")

            coVerify(exactly = 1) {
                readingHistoryStatRepository.hideMangaFromFeed("/title/removed")
            }
            coVerify(exactly = 0) { historyRepository.getHistoryByMangaId(any()) }
        }

    @Test
    fun `deleteHistoryForChapter resets last_read and time_read and upserts`() = runTest {
        val chapter = Chapter.create().apply { id = 101L }
        val history =
            History.create(chapter).apply {
                last_read = 5000L
                time_read = 1000L
            }
        coEvery { readingHistoryStatRepository.hideChapterFromFeed("/ch/101") } just runs
        coEvery { historyRepository.getHistoryByChapterUrl("/ch/101") } returns history
        coEvery { historyRepository.upsertHistory(any()) } returns Unit

        repository.deleteHistoryForChapter("/ch/101")

        history.last_read shouldBe 0L
        history.time_read shouldBe 0L
        coVerify(exactly = 1) { readingHistoryStatRepository.hideChapterFromFeed("/ch/101") }
        coVerify(exactly = 1) { historyRepository.upsertHistory(history) }
    }

    @Test
    fun `deleteHistoryForChapter still hides stat when live history not found`() = runTest {
        coEvery { readingHistoryStatRepository.hideChapterFromFeed("/ch/unknown") } just runs
        coEvery { historyRepository.getHistoryByChapterUrl("/ch/unknown") } returns null

        repository.deleteHistoryForChapter("/ch/unknown")

        coVerify(exactly = 1) { readingHistoryStatRepository.hideChapterFromFeed("/ch/unknown") }
        coVerify(exactly = 0) { historyRepository.upsertHistory(any()) }
    }

    @Test
    fun `getUpdatesPage returns mapped items and filters out blocked groups and uploaders`() =
        runTest {
            val blockedGroupsPref =
                mockk<Preference<Set<String>>> { every { get() } returns setOf("Blocked Group") }
            val blockedUploadersPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
            every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

            val manga1 =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                }
            val manga2 =
                Manga.create(1L).apply {
                    id = 2L
                    title = "Manga 2"
                    url = "/title/2"
                }

            val chapter1 =
                Chapter.create().apply {
                    id = 101L
                    manga_id = 1L
                    name = "Ch 1"
                    url = "/ch/101"
                    scanlator = "Allowed Group"
                    date_upload = 1000L
                }
            val chapter2 =
                Chapter.create().apply {
                    id = 102L
                    manga_id = 2L
                    name = "Ch 2"
                    url = "/ch/102"
                    scanlator = "Blocked Group"
                    date_upload = 2000L
                }

            every {
                chapterUseCases.validateChapterNotBlocked(
                    listOf("Allowed Group"),
                    any(),
                    setOf("Blocked Group"),
                    emptySet(),
                )
            } returns true

            every {
                chapterUseCases.validateChapterNotBlocked(
                    listOf("Blocked Group"),
                    any(),
                    setOf("Blocked Group"),
                    emptySet(),
                )
            } returns false

            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            coEvery {
                chapterRepository.getRecentChapters(
                    search = "",
                    offset = 0,
                    limit = 25,
                    sortByFetched = false,
                )
            } returns listOf(MangaChapter(manga1, chapter1), MangaChapter(manga2, chapter2))

            val result =
                repository.getUpdatesPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 25,
                    uploadsFetchSort = false,
                )

            val page = result.get()
            page shouldNotBe null
            page!!.items.size shouldBe 1
            page.items.first().mangaId shouldBe 1L
            page.hasNextPage shouldBe false
        }

    @Test
    fun `getUpdatesPage computes hasNextPage from raw result size when every chapter is blocked`() =
        runTest {
            every { mangaDexPreferences.blockedGroups() } returns
                InMemoryPreference("blocked_groups", setOf("Blocked Group"))
            every { mangaDexPreferences.blockedUploaders() } returns
                InMemoryPreference("blocked_uploaders", emptySet())
            every { chapterUseCases.validateChapterNotBlocked(any(), any(), any(), any()) } returns
                false
            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            val manga =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                }
            val rows =
                (101L..102L).map { chapterId ->
                    val chapter =
                        Chapter.create().apply {
                            id = chapterId
                            manga_id = 1L
                            name = "Ch $chapterId"
                            url = "/ch/$chapterId"
                            scanlator = "Blocked Group"
                        }
                    MangaChapter(manga, chapter)
                }
            coEvery { chapterRepository.getRecentChapters(any(), any(), any(), any()) } returns rows

            val pages =
                listOf(2, 3).map { limit ->
                    repository
                        .getUpdatesPage(offset = 0, limit = limit, uploadsFetchSort = false)
                        .get()
                }

            pages shouldBe
                listOf(
                    FeedPage(hasNextPage = true, items = emptyList()),
                    FeedPage(hasNextPage = false, items = emptyList()),
                )
        }

    @Test
    fun `getUpdatesPage with non-positive limit returns empty FeedPage without querying repository`() =
        runTest {
            every { mangaDexPreferences.blockedGroups() } returns
                InMemoryPreference("blocked_groups", emptySet())
            every { mangaDexPreferences.blockedUploaders() } returns
                InMemoryPreference("blocked_uploaders", emptySet())

            listOf(0, -5).forEach { limit ->
                repository
                    .getUpdatesPage(offset = 0, limit = limit, uploadsFetchSort = false)
                    .get() shouldBe FeedPage(hasNextPage = false, items = emptyList())
            }

            coVerify(exactly = 0) {
                chapterRepository.getRecentChapters(any(), any(), any(), any())
            }
        }

    @Test
    fun `getUpdatesPage rethrows CancellationException`() = runTest {
        val blockedGroupsPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        val blockedUploadersPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
        every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

        coEvery { chapterRepository.getRecentChapters(any(), any(), any(), any()) } throws
            CancellationException("Cancelled")

        assertThrows<CancellationException> {
            repository.getUpdatesPage(offset = 0, limit = 25, uploadsFetchSort = false)
        }
    }

    @Test
    fun `getSummaryUpdatesList rethrows CancellationException`() = runTest {
        val blockedGroupsPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        val blockedUploadersPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
        every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

        coEvery { chapterRepository.getRecentChapters(any(), any(), any(), any()) } throws
            CancellationException("Cancelled")

        assertThrows<CancellationException> { repository.getSummaryUpdatesList() }
    }

    @Test
    fun `getSummaryContinueReadingList rethrows CancellationException`() = runTest {
        val blockedGroupsPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        val blockedUploadersPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
        every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

        coEvery { historyRepository.getRecentMangaLimit(any(), any(), any()) } throws
            CancellationException("Cancelled")

        assertThrows<CancellationException> { repository.getSummaryContinueReadingList() }
    }

    @Test
    fun `getSummaryNewlyAddedList rethrows CancellationException`() = runTest {
        val blockedGroupsPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        val blockedUploadersPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
        every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

        coEvery { mangaRepository.getFavoriteMangaList() } throws CancellationException("Cancelled")

        assertThrows<CancellationException> { repository.getSummaryNewlyAddedList() }
    }

    @Test
    fun `getSummaryNewlyAddedList returns top 6 unread favorited manga in descending date_added order`() =
        runTest {
            val blockedGroupsPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            val blockedUploadersPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
            every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

            val manga1 =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                    date_added = 100L
                }
            val manga2 =
                Manga.create(1L).apply {
                    id = 2L
                    title = "Manga 2"
                    url = "/title/2"
                    date_added = 200L
                }

            val chapter1 =
                Chapter.create().apply {
                    id = 101L
                    manga_id = 1L
                    name = "Ch 1"
                    url = "/ch/101"
                    read = false
                }
            val chapter2 =
                Chapter.create().apply {
                    id = 102L
                    manga_id = 2L
                    name = "Ch 2"
                    url = "/ch/102"
                    read = false
                }

            coEvery { mangaRepository.getFavoriteMangaList() } returns listOf(manga1, manga2)
            coEvery { chapterRepository.getChaptersForMangaIds(listOf(2L, 1L)) } returns
                listOf(chapter2, chapter1)
            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            val result = repository.getSummaryNewlyAddedList()

            val list = result.get()
            list shouldNotBe null
            list!!.size shouldBe 2
            // Manga 2 has date_added = 200L, so it should be first
            list[0].mangaId shouldBe 2L
            list[1].mangaId shouldBe 1L
        }

    @Test
    fun `getSummaryNewlyAddedList filters out manga with read chapters`() = runTest {
        val blockedGroupsPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        val blockedUploadersPref =
            mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
        every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
        every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

        val manga1 =
            Manga.create(1L).apply {
                id = 1L
                title = "Manga 1"
                url = "/title/1"
                date_added = 100L
            }
        val chapter1 =
            Chapter.create().apply {
                id = 101L
                manga_id = 1L
                name = "Ch 1"
                url = "/ch/101"
                read = true
            }

        coEvery { mangaRepository.getFavoriteMangaList() } returns listOf(manga1)
        coEvery { chapterRepository.getChaptersForMangaIds(listOf(1L)) } returns listOf(chapter1)

        val result = repository.getSummaryNewlyAddedList()

        val list = result.get()
        list shouldNotBe null
        list!!.shouldBe(emptyList())
    }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_Week formats items using week formatter`() = runTest {
        val manga =
            Manga.create(1L).apply {
                id = 1L
                title = "Manga 1"
                url = "/title/1"
            }
        val chapter =
            Chapter.create().apply {
                id = 101L
                manga_id = 1L
                name = "Ch. 1"
                url = "/ch/101"
            }
        val item =
            statItem(
                mangaUrl = "/title/1",
                mangaId = 1L,
                chapterUrl = "/ch/101",
                chapterId = 101L,
                lastReadAt = 1600000000000L,
                manga = manga,
                chapter = chapter,
            )

        coEvery {
            readingHistoryStatRepository.getFeedHistoryUngrouped(
                search = "",
                offset = 0,
                limit = 25,
            )
        } returns listOf(item)
        every { downloadManager.isChapterDownloaded(any(), any()) } returns false
        every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

        val result =
            repository.getHistoryPage(
                searchQuery = "",
                offset = 0,
                limit = 25,
                group = FeedHistoryGroup.Week,
            )

        val page = result.get()
        page shouldNotBe null
        page!!.items.size shouldBe 1
        page.items.first().mangaId shouldBe 1L
    }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_Day deduplicates within day card while keeping separate days`() =
        runTest {
            val manga =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                }
            val chapter =
                Chapter.create().apply {
                    id = 101L
                    manga_id = 1L
                    name = "Ch. 1"
                    url = "/ch/101"
                }
            val day1Older =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = 1L,
                    chapterUrl = "/ch/101",
                    chapterId = 101L,
                    readDate = "2026-12-26",
                    lastReadAt = 1_766_707_200_000L,
                    manga = manga,
                    chapter = chapter,
                )
            val day2Newer =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = 1L,
                    chapterUrl = "/ch/101",
                    chapterId = 101L,
                    readDate = "2026-12-27",
                    lastReadAt = 1_766_793_600_000L,
                    manga = manga,
                    chapter = chapter,
                )
            val day2Duplicate =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = 1L,
                    chapterUrl = "/ch/101",
                    chapterId = 101L,
                    readDate = "2026-12-27",
                    lastReadAt = 1_766_793_700_000L,
                    manga = manga,
                    chapter = chapter,
                )

            coEvery {
                readingHistoryStatRepository.getFeedHistoryUngrouped(
                    search = "",
                    offset = 0,
                    limit = 25,
                )
            } returns listOf(day2Duplicate, day2Newer, day1Older)
            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            val result =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 25,
                    group = FeedHistoryGroup.Day,
                )

            val page = result.get()!!
            page.items.size shouldBe 2
            page.items[0].chapters.size shouldBe 1
            page.items[0].chapters.first().chapter.lastRead shouldBe 1_766_793_700_000L
            page.items[1].chapters.size shouldBe 1
        }

    @Test
    fun `getHistoryPage with FeedHistoryGroup_No returns chronological entries without deduplicating`() =
        runTest {
            val row1 =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = 1L,
                    chapterUrl = "/ch/101",
                    chapterId = null,
                    lastReadAt = 3000L,
                )
            val row2 =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = 1L,
                    chapterUrl = "/ch/101",
                    chapterId = null,
                    lastReadAt = 1000L,
                )

            coEvery {
                readingHistoryStatRepository.getFeedHistoryUngrouped(
                    search = "",
                    offset = 0,
                    limit = 25,
                )
            } returns listOf(row1, row2)

            val result =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 25,
                    group = FeedHistoryGroup.No,
                )

            val page = result.get()!!
            page.items.size shouldBe 2
            page.items[0].date shouldBe 3000L
            page.items[1].date shouldBe 1000L
            page.items[0].chapters.first().chapter.isRemoved shouldBe true
        }

    @Test
    fun `getSummaryContinueReadingList returns in-progress chapter if present in history`() =
        runTest {
            val blockedGroupsPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            val blockedUploadersPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
            every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

            val manga =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                }
            val chapter =
                Chapter.create().apply {
                    id = 101L
                    manga_id = 1L
                    name = "Ch. 1"
                    url = "/ch/101"
                    read = false
                    last_page_read = 5
                }
            val history = History.create(chapter).apply { last_read = 1000L }
            val mch = MangaChapterHistory(manga, chapter, history)

            coEvery {
                historyRepository.getRecentMangaLimit(search = any(), offset = 0, limit = 50)
            } returns listOf(mch)
            coEvery {
                historyRepository.getRecentMangaLimit(
                    search = any(),
                    offset = neq(0),
                    limit = any(),
                )
            } returns emptyList()
            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            val result = repository.getSummaryContinueReadingList()

            val list = result.get()
            list shouldNotBe null
            list!!.size shouldBe 1
            list.first().mangaId shouldBe 1L
            list.first().chapters.first().chapter.id shouldBe 101L
        }

    @Test
    fun `getSummaryContinueReadingList falls back to next unread with most recent lastReadChapter and date`() =
        runTest {
            val blockedGroupsPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            val blockedUploadersPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
            every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

            val manga =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                }
            val chapter1 =
                Chapter.create().apply {
                    id = 101L
                    manga_id = 1L
                    name = "Ch. 1"
                    url = "/ch/101"
                    read = true
                }
            val chapter2 =
                Chapter.create().apply {
                    id = 102L
                    manga_id = 1L
                    name = "Ch. 2"
                    url = "/ch/102"
                    read = true
                }
            val history1 = History.create(chapter1).apply { last_read = 1000L }
            val history2 = History.create(chapter2).apply { last_read = 5000L }

            val mch1 = MangaChapterHistory(manga, chapter1, history1)
            val mch2 = MangaChapterHistory(manga, chapter2, history2)

            coEvery {
                historyRepository.getRecentMangaLimit(search = any(), offset = 0, limit = 50)
            } returns listOf(mch1, mch2)
            coEvery {
                historyRepository.getRecentMangaLimit(
                    search = any(),
                    offset = neq(0),
                    limit = any(),
                )
            } returns emptyList()

            val nextChapter =
                Chapter.create().apply {
                    id = 103L
                    manga_id = 1L
                    name = "Ch. 3"
                    url = "/ch/103"
                    read = false
                    date_fetch = 9000L
                    date_upload = 8000L
                }

            coEvery { mangaRepository.getMangaByIds(listOf(1L)) } returns listOf(manga)
            coEvery { chapterRepository.getChaptersForMangaIds(listOf(1L)) } returns
                listOf(chapter1, chapter2, nextChapter)
            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            val nextSimpleChapter = nextChapter.toSimpleChapter()!!.toChapterItem()
            every { chapterItemSort.getNextUnreadChapter(manga, any()) } returns nextSimpleChapter

            val result = repository.getSummaryContinueReadingList()

            val list = result.get()
            list shouldNotBe null
            list!!.size shouldBe 1
            val item = list.first()
            item.mangaId shouldBe 1L
            // Should be Ch. 2 (from max last_read date 5000L, not Ch. 1)
            item.lastReadChapter shouldBe "Ch. 2"
            // Date should be date_fetch 9000L
            item.date shouldBe 9000L
            item.chapters.first().chapter.id shouldBe 103L
        }

    @Test
    fun `getSummaryUpdatesList filters out read chapters and uses max dateUpload across chapters`() =
        runTest {
            val blockedGroupsPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            val blockedUploadersPref =
                mockk<Preference<Set<String>>> { every { get() } returns emptySet() }
            every { mangaDexPreferences.blockedGroups() } returns blockedGroupsPref
            every { mangaDexPreferences.blockedUploaders() } returns blockedUploadersPref

            val manga1 =
                Manga.create(1L).apply {
                    id = 1L
                    title = "Manga 1"
                    url = "/title/1"
                }
            val manga2 =
                Manga.create(1L).apply {
                    id = 2L
                    title = "Manga 2"
                    url = "/title/2"
                }

            val ch1 =
                Chapter.create().apply {
                    id = 101L
                    manga_id = 1L
                    name = "Ch. 1"
                    url = "/ch/101"
                    read = false
                    last_page_read = 0
                    date_upload = 1000L
                }
            val ch2 =
                Chapter.create().apply {
                    id = 102L
                    manga_id = 1L
                    name = "Ch. 2"
                    url = "/ch/102"
                    read = false
                    last_page_read = 0
                    date_upload = 3000L
                }
            // ch3 is read, so manga 2 should be filtered out
            val ch3 =
                Chapter.create().apply {
                    id = 201L
                    manga_id = 2L
                    name = "Ch. 201"
                    url = "/ch/201"
                    read = true
                    last_page_read = 0
                    date_upload = 2000L
                }

            coEvery {
                chapterRepository.getRecentChapters(
                    search = "",
                    offset = 0,
                    limit = 100,
                    sortByFetched = false,
                )
            } returns
                listOf(
                    MangaChapter(manga1, ch1),
                    MangaChapter(manga1, ch2),
                    MangaChapter(manga2, ch3),
                )
            coEvery {
                chapterRepository.getRecentChapters(
                    search = "",
                    offset = neq(0),
                    limit = any(),
                    sortByFetched = false,
                )
            } returns emptyList()

            every { chapterUseCases.validateChapterNotBlocked(any(), any(), any(), any()) } returns
                true
            every { downloadManager.isChapterDownloaded(any(), any()) } returns false
            every { downloadManager.getQueuedDownloadOrNull(any()) } returns null

            coEvery { mangaRepository.getMangaByIds(listOf(1L)) } returns listOf(manga1)
            coEvery { chapterRepository.getChaptersForMangaIds(listOf(1L)) } returns
                listOf(ch1, ch2)

            val simpleChapterItem = ch1.toSimpleChapter()!!.toChapterItem()
            every { chapterItemSort.getNextUnreadChapter(manga1, any()) } returns simpleChapterItem

            val result = repository.getSummaryUpdatesList()

            val list = result.get()
            list shouldNotBe null
            list!!.size shouldBe 1
            val item = list.first()
            item.mangaId shouldBe 1L
            // Date should be the max dateUpload across chapters (ch2 has 3000L)
            item.date shouldBe 3000L
        }

    @Test
    fun `getHistoryPage computes hasNextPage from raw result size vs limit for Series, Day, Week, and No`() =
        runTest {
            // Given: Series with rawMangaUrls.size < limit -> false, >= limit -> true
            val seriesItem1 =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = null,
                    chapterUrl = "/ch/1",
                    chapterId = null,
                    lastReadAt = 2000L,
                )
            val seriesItem2 =
                statItem(
                    mangaUrl = "/title/2",
                    mangaId = null,
                    chapterUrl = "/ch/2",
                    chapterId = null,
                    lastReadAt = 1000L,
                )
            coEvery {
                readingHistoryStatRepository.getFeedRecentMangaUrls(
                    search = "",
                    offset = 0,
                    limit = 3,
                )
            } returns listOf("/title/1", "/title/2")
            coEvery {
                readingHistoryStatRepository.getFeedHistoryForMangaUrls(
                    listOf("/title/1", "/title/2"),
                )
            } returns listOf(seriesItem1, seriesItem2)

            val seriesBelowLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 3,
                    group = FeedHistoryGroup.Series,
                )
            seriesBelowLimit.get()!!.hasNextPage shouldBe false

            coEvery {
                readingHistoryStatRepository.getFeedRecentMangaUrls(
                    search = "",
                    offset = 0,
                    limit = 2,
                )
            } returns listOf("/title/1", "/title/2")

            val seriesAtLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 2,
                    group = FeedHistoryGroup.Series,
                )
            seriesAtLimit.get()!!.hasNextPage shouldBe true

            // Given: Day and Week with rawRows.size < limit -> false, >= limit -> true (even when
            // grouped into 1 FeedItem)
            val sameDayRow1 =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = null,
                    chapterUrl = "/ch/1",
                    chapterId = null,
                    lastReadAt = 1_766_793_600_000L,
                )
            val sameDayRow2 =
                statItem(
                    mangaUrl = "/title/1",
                    mangaId = null,
                    chapterUrl = "/ch/2",
                    chapterId = null,
                    lastReadAt = 1_766_793_700_000L,
                )
            coEvery {
                readingHistoryStatRepository.getFeedHistoryUngrouped(
                    search = "",
                    offset = 0,
                    limit = 3,
                )
            } returns listOf(sameDayRow2, sameDayRow1)
            coEvery {
                readingHistoryStatRepository.getFeedHistoryUngrouped(
                    search = "",
                    offset = 0,
                    limit = 2,
                )
            } returns listOf(sameDayRow2, sameDayRow1)

            val dayBelow =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 3,
                    group = FeedHistoryGroup.Day,
                )
            dayBelow.get()!!.hasNextPage shouldBe false

            val dayAtLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 2,
                    group = FeedHistoryGroup.Day,
                )
            dayAtLimit.get()!!.hasNextPage shouldBe true
            dayAtLimit.get()!!.items.size shouldBe 1

            val weekBelow =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 3,
                    group = FeedHistoryGroup.Week,
                )
            weekBelow.get()!!.hasNextPage shouldBe false

            val weekAtLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 2,
                    group = FeedHistoryGroup.Week,
                )
            weekAtLimit.get()!!.hasNextPage shouldBe true

            // Given: No grouping
            val noBelow =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 3,
                    group = FeedHistoryGroup.No,
                )
            noBelow.get()!!.hasNextPage shouldBe false

            val noAtLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 2,
                    group = FeedHistoryGroup.No,
                )
            noAtLimit.get()!!.hasNextPage shouldBe true
        }

    @Test
    fun `getHistoryPage with non-positive limit returns empty FeedPage without querying repository`() =
        runTest {
            // When
            val zeroLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = 0,
                    group = FeedHistoryGroup.Series,
                )
            val negativeLimit =
                repository.getHistoryPage(
                    searchQuery = "",
                    offset = 0,
                    limit = -5,
                    group = FeedHistoryGroup.No,
                )

            // Then
            val zeroPage = zeroLimit.get()!!
            zeroPage.hasNextPage shouldBe false
            zeroPage.items shouldBe emptyList()

            val negativePage = negativeLimit.get()!!
            negativePage.hasNextPage shouldBe false
            negativePage.items shouldBe emptyList()

            coVerify(exactly = 0) {
                readingHistoryStatRepository.getFeedRecentMangaUrls(any(), any(), any())
                readingHistoryStatRepository.getFeedHistoryUngrouped(any(), any(), any())
            }
        }

    @Test
    fun `getHistoryPage clamps negative offset to zero`() = runTest {
        // Given
        coEvery {
            readingHistoryStatRepository.getFeedRecentMangaUrls(search = "", offset = 0, limit = 10)
        } returns emptyList()
        coEvery {
            readingHistoryStatRepository.getFeedHistoryUngrouped(
                search = "",
                offset = 0,
                limit = 10,
            )
        } returns emptyList()

        // When
        repository.getHistoryPage(
            searchQuery = "",
            offset = -10,
            limit = 10,
            group = FeedHistoryGroup.Series,
        )
        repository.getHistoryPage(
            searchQuery = "",
            offset = -5,
            limit = 10,
            group = FeedHistoryGroup.No,
        )

        // Then
        coVerify(exactly = 1) {
            readingHistoryStatRepository.getFeedRecentMangaUrls(search = "", offset = 0, limit = 10)
        }
        coVerify(exactly = 1) {
            readingHistoryStatRepository.getFeedHistoryUngrouped(
                search = "",
                offset = 0,
                limit = 10,
            )
        }
    }

    @Test
    fun `deleteHistoryForChapter with blank URL returns early without calling database or repositories`() =
        runTest {
            // When
            repository.deleteHistoryForChapter("")
            repository.deleteHistoryForChapter("   ")

            // Then
            coVerify(exactly = 0) {
                appDatabase.withTransaction(any<suspend () -> Unit>())
                readingHistoryStatRepository.hideChapterFromFeed(any())
                historyRepository.getHistoryByChapterUrl(any())
            }
        }
}

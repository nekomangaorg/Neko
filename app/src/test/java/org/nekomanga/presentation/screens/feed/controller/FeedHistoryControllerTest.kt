package org.nekomanga.presentation.screens.feed.controller

import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedItem
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference

@ExtendWith(InjektResetExtension::class)
class FeedHistoryControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var historyGroupingFlow: MutableStateFlow<FeedHistoryGroup>
    private lateinit var historyGroupingPref: Preference<FeedHistoryGroup>
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockFeedRepository: FeedRepository

    private var refreshSearchCalls = 0
    private var refreshSummaryCalls = 0
    private val removedContinueReadingIds = mutableListOf<Long>()

    @BeforeEach
    fun setup() {
        FeedHistoryControllerImpl.clearCache()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        mockkStatic("eu.kanade.tachiyomi.util.system.CoroutinesExtensionsKt")
        every { any<CoroutineScope>().launchIO(any()) } answers
            {
                firstArg<CoroutineScope>()
                    .launch(UnconfinedTestDispatcher(testDispatcher.scheduler), block = secondArg())
            }

        historyGroupingFlow = MutableStateFlow(FeedHistoryGroup.Series)
        historyGroupingPref = mockk()
        every { historyGroupingPref.get() } answers { historyGroupingFlow.value }
        every { historyGroupingPref.changes() } returns historyGroupingFlow
        every { historyGroupingPref.set(any()) } answers
            {
                historyGroupingFlow.value = firstArg()
            }

        mockPreferences = mockk()
        every { mockPreferences.historyChapterGrouping() } returns historyGroupingPref

        mockFeedRepository = mockk(relaxed = true)
        coEvery {
            mockFeedRepository.getHistoryPage(any(), any(), any(), any(), any())
        } returns Ok(FeedPage(items = emptyList(), hasNextPage = false))

        refreshSearchCalls = 0
        refreshSummaryCalls = 0
        removedContinueReadingIds.clear()
    }

    @AfterEach
    fun tearDown() {
        FeedHistoryControllerImpl.clearCache()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): FeedHistoryControllerImpl {
        return FeedHistoryControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            onRefreshSearch = { refreshSearchCalls++ },
            onRefreshSummary = { refreshSummaryCalls++ },
            onRemoveFromSummaryContinueReading = { mangaId ->
                removedContinueReadingIds.add(mangaId)
            },
            preferences = mockPreferences,
            feedRepository = mockFeedRepository,
        )
    }

    private fun createSimpleChapter(id: Long, mangaId: Long): SimpleChapter {
        return SimpleChapter(
            id = id,
            mangaId = mangaId,
            read = false,
            bookmark = false,
            lastPageRead = 0,
            dateFetch = 0L,
            sourceOrder = 0,
            smartOrder = 0,
            url = "/ch/$id",
            name = "Ch $id",
            dateUpload = 0L,
            chapterNumber = id.toFloat(),
            pagesLeft = 0,
            volume = "",
            chapterText = "",
            chapterTitle = "",
            language = "en",
            mangaDexChapterId = "md-$id",
            oldMangaDexChapterId = null,
            scanlator = "Group",
            uploader = "",
            isUnavailable = false,
        )
    }

    private fun createFeedItem(mangaId: Long, chapterId: Long): FeedItem {
        val chapter = createSimpleChapter(id = chapterId, mangaId = mangaId)
        return FeedItem(
            mangaId = mangaId,
            mangaTitle = "Manga $mangaId",
            date = 0L,
            artwork = Artwork(mangaId = mangaId),
            chapters = listOf(ChapterItem(chapter = chapter)),
            mangaUrl = "/manga/$mangaId",
        )
    }

    private fun createFeedManga(mangaId: Long, chapterId: Long): FeedManga {
        val chapter = createSimpleChapter(id = chapterId, mangaId = mangaId)
        return FeedManga(
            mangaId = mangaId,
            mangaTitle = "Manga $mangaId",
            mangaUrl = "/manga/$mangaId",
            date = 0L,
            artwork = Artwork(mangaId = mangaId),
            chapters = listOf(ChapterItem(chapter = chapter)),
        )
    }

    @Nested
    inner class PagingAndMutex {

        @Test
        fun `given Series grouping when loadNextPage is called twice then passes seenIds and seenUrls on page 2`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                coEvery {
                    mockFeedRepository.getHistoryPage(
                        offset = 0,
                        limit = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        group = FeedHistoryGroup.Series,
                        seenMangaIds = emptySet(),
                        seenMangaUrls = emptySet(),
                    )
                } returns Ok(FeedPage(items = listOf(createFeedItem(1L, 10L)), hasNextPage = true))
                coEvery {
                    mockFeedRepository.getHistoryPage(
                        offset = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        limit = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        group = FeedHistoryGroup.Series,
                        seenMangaIds = setOf(1L),
                        seenMangaUrls = setOf("/manga/1"),
                    )
                } returns Ok(FeedPage(items = listOf(createFeedItem(2L, 20L)), hasNextPage = false))

                // When
                controller.loadNextPage()
                advanceUntilIdle()
                controller.loadNextPage()
                advanceUntilIdle()

                // Then
                controller.state.value.historyFeedMangaList.map { it.mangaId } shouldContainExactly
                    listOf(1L, 2L)
                controller.state.value.hasMoreResults shouldBe false
            }

        @Test
        fun `given concurrent resetAndLoadNextPage calls when first suspends then mutex serializes cleanly`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val gate = CompletableDeferred<Unit>()
                var callCount = 0
                coEvery {
                    mockFeedRepository.getHistoryPage(
                        offset = 0,
                        limit = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        group = FeedHistoryGroup.Series,
                        seenMangaIds = emptySet(),
                        seenMangaUrls = emptySet(),
                    )
                } coAnswers
                    {
                        callCount++
                        if (callCount == 1) gate.await()
                        Ok(
                            FeedPage(
                                items = listOf(createFeedItem(callCount.toLong(), 100L)),
                                hasNextPage = false,
                            ),
                        )
                    }

                // When
                controller.resetAndLoadNextPage()
                controller.resetAndLoadNextPage()
                gate.complete(Unit)
                advanceUntilIdle()

                // Then
                controller.state.value.historyFeedMangaList.map { it.mangaId } shouldContainExactly
                    listOf(2L)
            }
    }

    @Nested
    inner class HistoryDeletion {

        @Test
        fun `given active history when deleteHistory runs then marks unread, deletes, and prunes`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val feedManga = createFeedManga(1L, 10L)
                val chapter = feedManga.chapters.first().chapter
                coEvery {
                    mockFeedRepository.getHistoryPage(
                        offset = 0,
                        limit = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        group = FeedHistoryGroup.Series,
                        seenMangaIds = emptySet(),
                        seenMangaUrls = emptySet(),
                    )
                } returns Ok(FeedPage(items = listOf(createFeedItem(1L, 10L)), hasNextPage = false))
                controller.loadNextPage()
                advanceUntilIdle()

                // When
                coEvery {
                    mockFeedRepository.getHistoryPage(
                        offset = 0,
                        limit = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        group = FeedHistoryGroup.Series,
                        seenMangaIds = emptySet(),
                        seenMangaUrls = emptySet(),
                    )
                } returns Ok(FeedPage(items = emptyList(), hasNextPage = false))
                controller.deleteHistory(feedManga, chapter)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) {
                    mockFeedRepository.markChapter(
                        chapter.toChapterItem(),
                        ChapterMarkActions.Unread(),
                    )
                }
                coVerify(exactly = 1) { mockFeedRepository.deleteHistoryForChapter(chapter.url) }
                removedContinueReadingIds shouldContainExactly listOf(1L)
                controller.state.value.historyFeedMangaList.shouldBeEmpty()
            }

        @Test
        fun `given history when deleteAllHistoryForAllManga runs then mutex guards clear and reset`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val gate = CompletableDeferred<Unit>()
                coEvery { mockFeedRepository.deleteAllHistory() } coAnswers { gate.await() }

                // When
                controller.deleteAllHistoryForAllManga()
                gate.complete(Unit)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockFeedRepository.deleteAllHistory() }
                controller.state.value.historyFeedMangaList.shouldBeEmpty()
                controller.state.value.searchHistoryFeedMangaList.shouldBeEmpty()
                controller.state.value.searchQuery shouldBe ""
                refreshSummaryCalls shouldBe 1
            }

        @Test
        fun `given toggleGroupHistoryType when invoked then updates historyChapterGrouping preference`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()

                // When
                controller.toggleGroupHistoryType(FeedHistoryGroup.Day)
                advanceUntilIdle()

                // Then
                historyGroupingPref.get() shouldBe FeedHistoryGroup.Day
                controller.state.value.historyGrouping shouldBe FeedHistoryGroup.Day
                refreshSearchCalls shouldBe 1
            }
    }
}

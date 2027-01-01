package org.nekomanga.presentation.screens.feed.controller

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.util.system.launchIO
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.feed.FeedItem
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.network.ResultError
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension

@ExtendWith(InjektResetExtension::class)
class FeedSummaryControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var mockFeedRepository: FeedRepository

    @BeforeEach
    fun setup() {
        FeedSummaryControllerImpl.clearCache()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        mockkStatic("eu.kanade.tachiyomi.util.system.CoroutinesExtensionsKt")
        every { any<CoroutineScope>().launchIO(any()) } answers
            {
                firstArg<CoroutineScope>()
                    .launch(UnconfinedTestDispatcher(testDispatcher.scheduler), block = secondArg())
            }

        mockFeedRepository = mockk(relaxed = true)
    }

    @AfterEach
    fun tearDown() {
        FeedSummaryControllerImpl.clearCache()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): FeedSummaryControllerImpl {
        return FeedSummaryControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            feedRepository = mockFeedRepository,
        )
    }

    private fun createFeedItem(mangaId: Long, chapterId: Long): FeedItem {
        val chapter =
            SimpleChapter(
                id = chapterId,
                mangaId = mangaId,
                read = false,
                bookmark = false,
                lastPageRead = 0,
                dateFetch = 0L,
                sourceOrder = 0,
                smartOrder = 0,
                url = "/ch/$chapterId",
                name = "Ch $chapterId",
                dateUpload = 0L,
                chapterNumber = chapterId.toFloat(),
                pagesLeft = 0,
                volume = "",
                chapterText = "",
                chapterTitle = "",
                language = "en",
                mangaDexChapterId = "md-$chapterId",
                oldMangaDexChapterId = null,
                scanlator = "Group",
                uploader = "",
                isUnavailable = false,
            )
        return FeedItem(
            mangaId = mangaId,
            mangaTitle = "Manga $mangaId",
            date = 0L,
            artwork = Artwork(mangaId = mangaId),
            chapters = listOf(ChapterItem(chapter = chapter)),
        )
    }

    @Nested
    inner class LoadSummary {

        @Test
        fun `given summary responses when loadSummaryPage runs then populates lists and clears flags`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                coEvery { mockFeedRepository.getSummaryUpdatesList() } returns
                    Ok(listOf(createFeedItem(1L, 10L)))
                coEvery { mockFeedRepository.getSummaryContinueReadingList() } returns
                    Ok(listOf(createFeedItem(2L, 20L)))
                coEvery { mockFeedRepository.getSummaryNewlyAddedList() } returns
                    Ok(listOf(createFeedItem(3L, 30L)))

                // When
                controller.loadSummaryPage()
                advanceUntilIdle()

                // Then
                val state = controller.state.value
                state.updatesFeedMangaList.map { it.mangaId } shouldContainExactly listOf(1L)
                state.continueReadingList.map { it.mangaId } shouldContainExactly listOf(2L)
                state.newlyAddedFeedMangaList.map { it.mangaId } shouldContainExactly listOf(3L)
                state.updatingUpdates shouldBe false
                state.updatingContinueReading shouldBe false
                state.updatingNewlyAdded shouldBe false
                controller.hasChapter(20L) shouldBe true
                controller.hasChapter(999L) shouldBe false
            }

        @Test
        fun `given error responses when loadSummaryPage is called then onErr resets all updating flags to false`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                coEvery { mockFeedRepository.getSummaryUpdatesList() } returns
                    Err(ResultError.Generic("updates failed"))
                coEvery { mockFeedRepository.getSummaryContinueReadingList() } returns
                    Err(ResultError.Generic("continue reading failed"))
                coEvery { mockFeedRepository.getSummaryNewlyAddedList() } returns
                    Err(ResultError.Generic("newly added failed"))

                // When
                controller.loadSummaryPage()
                advanceUntilIdle()

                // Then
                val state = controller.state.value
                state.updatingUpdates shouldBe false
                state.updatingContinueReading shouldBe false
                state.updatingNewlyAdded shouldBe false
                state.updatesFeedMangaList shouldBe emptyList()
                state.continueReadingList shouldBe emptyList()
                state.newlyAddedFeedMangaList shouldBe emptyList()
            }
    }

    @Nested
    inner class ContinueReadingPruning {

        @Test
        fun `given loaded continueReadingList when removeContinueReadingManga is called then removes matching manga`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                coEvery { mockFeedRepository.getSummaryUpdatesList() } returns Ok(emptyList())
                coEvery { mockFeedRepository.getSummaryContinueReadingList() } returns
                    Ok(listOf(createFeedItem(10L, 100L), createFeedItem(20L, 200L)))
                coEvery { mockFeedRepository.getSummaryNewlyAddedList() } returns Ok(emptyList())
                controller.loadSummaryPage()
                advanceUntilIdle()

                // When
                controller.removeContinueReadingManga(10L)

                // Then
                controller.state.value.continueReadingList.map { it.mangaId } shouldContainExactly
                    listOf(20L)
            }
    }
}

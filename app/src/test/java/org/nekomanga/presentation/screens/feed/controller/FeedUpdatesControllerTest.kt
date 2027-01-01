package org.nekomanga.presentation.screens.feed.controller

import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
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
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreferenceStore
import tachiyomi.core.preference.Preference

@ExtendWith(InjektResetExtension::class)
class FeedUpdatesControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var sortFetchedPref: Preference<Boolean>
    private lateinit var groupUpdatesPref: Preference<Boolean>
    private lateinit var removeAfterReadPref: Preference<Boolean>
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockFeedRepository: FeedRepository

    private var refreshSearchCalls = 0
    private val updatedChapterIds = mutableListOf<Long>()
    private val refreshedSummaryChapterIds = mutableListOf<Long>()

    @BeforeEach
    fun setup() {
        FeedUpdatesControllerImpl.clearCache()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        mockkStatic("eu.kanade.tachiyomi.util.system.CoroutinesExtensionsKt")
        every { any<CoroutineScope>().launchIO(any()) } answers
            {
                firstArg<CoroutineScope>()
                    .launch(UnconfinedTestDispatcher(testDispatcher.scheduler), block = secondArg())
            }

        preferenceStore = InMemoryPreferenceStore()
        sortFetchedPref = preferenceStore.getBoolean("sort_fetched_time", false)
        groupUpdatesPref = preferenceStore.getBoolean("group_chapters_updates", true)
        removeAfterReadPref = preferenceStore.getBoolean("remove_after_read", false)

        mockPreferences = mockk()
        every { mockPreferences.sortFetchedTime() } returns sortFetchedPref
        every { mockPreferences.groupChaptersUpdates() } returns groupUpdatesPref
        every { mockPreferences.removeAfterMarkedAsRead() } returns removeAfterReadPref

        mockFeedRepository = mockk(relaxed = true)
        refreshSearchCalls = 0
        updatedChapterIds.clear()
        refreshedSummaryChapterIds.clear()
    }

    @AfterEach
    fun tearDown() {
        FeedUpdatesControllerImpl.clearCache()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): FeedUpdatesControllerImpl {
        return FeedUpdatesControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            onRefreshSearch = { refreshSearchCalls++ },
            onUpdateChapterOnFeed = { chapterId, _ -> updatedChapterIds.add(chapterId) },
            onRefreshSummaryIfHasChapter = { chapterId ->
                refreshedSummaryChapterIds.add(chapterId)
            },
            preferences = mockPreferences,
            feedRepository = mockFeedRepository,
        )
    }

    private fun createSimpleChapter(
        id: Long,
        mangaId: Long,
        read: Boolean = false,
    ): SimpleChapter {
        return SimpleChapter(
            id = id,
            mangaId = mangaId,
            read = read,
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
        )
    }

    @Nested
    inner class PagingAndMutex {

        @Test
        fun `given paginated updates when loadNextPage is called twice then appends pages and updates offset`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val page1 = FeedPage(items = listOf(createFeedItem(1L, 10L)), hasNextPage = true)
                val page2 = FeedPage(items = listOf(createFeedItem(2L, 20L)), hasNextPage = false)
                coEvery {
                    mockFeedRepository.getUpdatesPage(
                        "",
                        0,
                        FeedViewModel.UPDATES_ENDLESS_LIMIT,
                        false,
                    )
                } returns Ok(page1)
                coEvery {
                    mockFeedRepository.getUpdatesPage(
                        "",
                        FeedViewModel.UPDATES_ENDLESS_LIMIT,
                        FeedViewModel.UPDATES_ENDLESS_LIMIT,
                        false,
                    )
                } returns Ok(page2)

                // When
                controller.loadNextPage()
                advanceUntilIdle()
                controller.loadNextPage()
                advanceUntilIdle()

                // Then
                controller.state.value.updatesFeedMangaList.map { it.mangaId } shouldContainExactly
                    listOf(1L, 2L)
                controller.state.value.hasMoreResults shouldBe false
                controller.state.value.offset shouldBe FeedViewModel.UPDATES_ENDLESS_LIMIT * 2
            }

        @Test
        fun `given concurrent resetAndLoadNextPage calls when suspended then mutex serializes`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val firstGate = CompletableDeferred<Unit>()
                var callCount = 0
                coEvery {
                    mockFeedRepository.getUpdatesPage(
                        "",
                        0,
                        FeedViewModel.UPDATES_ENDLESS_LIMIT,
                        false,
                    )
                } coAnswers
                    {
                        callCount++
                        if (callCount == 1) {
                            firstGate.await()
                        }
                        Ok(
                            FeedPage(
                                items = listOf(createFeedItem(callCount.toLong(), 100L)),
                                hasNextPage = false,
                            ),
                        )
                    }

                // When: two concurrent resetAndLoadNextPage calls
                controller.resetAndLoadNextPage()
                controller.resetAndLoadNextPage()
                firstGate.complete(Unit)
                advanceUntilIdle()

                // Then: serialized cleanly; final list contains only the second reset's page (no
                // duplicates)
                controller.state.value.updatesFeedMangaList.map { it.mangaId } shouldContainExactly
                    listOf(2L)
                controller.state.value.offset shouldBe FeedViewModel.UPDATES_ENDLESS_LIMIT
            }
    }

    @Nested
    inner class ChapterAndPreferenceActions {

        @Test
        fun `given removeAfterMarkedAsRead when toggleChapterRead marks read then deletes chapter`() =
            runTest(testDispatcher) {
                // Given
                removeAfterReadPref.set(true)
                val controller = createController()
                val unreadChapter =
                    ChapterItem(
                        chapter = createSimpleChapter(id = 50L, mangaId = 5L, read = false),
                        downloadState = Download.State.DOWNLOADED,
                    )
                val readChapter =
                    unreadChapter.copy(chapter = unreadChapter.chapter.copy(read = true))
                coEvery { mockFeedRepository.toggleChapterRead(unreadChapter) } returns readChapter

                // When
                controller.toggleChapterRead(unreadChapter)
                advanceUntilIdle()

                // Then
                updatedChapterIds shouldContainExactly listOf(50L)
                refreshedSummaryChapterIds shouldContainExactly listOf(50L)
                coVerify(exactly = 1) { mockFeedRepository.deleteChapter(readChapter) }
            }

        @Test
        fun `given group and sort toggles when invoked then prefs update and sort restarts feed`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                coEvery {
                    mockFeedRepository.getUpdatesPage(any(), any(), any(), any())
                } returns Ok(FeedPage(items = emptyList(), hasNextPage = false))

                // When
                controller.togglerGroupUpdateChapters()
                controller.toggleUploadsSortOrder()
                advanceUntilIdle()

                // Then
                groupUpdatesPref.get() shouldBe false
                sortFetchedPref.get() shouldBe true
                controller.state.value.updatesSortedByFetch shouldBe true
                refreshSearchCalls shouldBe 1
            }
    }
}

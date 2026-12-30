package org.nekomanga.presentation.screens.feed

import android.app.Application
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.NetworkState
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedItem
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.feed.FeedScreenType
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.SimpleManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.download.DownloadDisplayState
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.download.DownloadRowUiModel
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import tachiyomi.core.preference.Preference
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class FeedViewModelTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var mockApplication: Application
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockLibraryPreferences: LibraryPreferences
    private lateinit var mockSecurityPreferences: SecurityPreferences
    private lateinit var mockMangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockFeedRepository: FeedRepository
    private lateinit var mockDownloadManager: DownloadManager
    private lateinit var mockUpdateLibraryUseCase: UpdateLibraryUseCase
    private lateinit var validateChapterDownloadUseCase: ValidateChapterDownloadUseCase

    private data class RecordedLog(
        val priority: Int,
        val message: String,
        val throwable: Throwable?,
    )

    private class RecordingTree : Timber.Tree() {
        val logs = mutableListOf<RecordedLog>()

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            logs += RecordedLog(priority = priority, message = message, throwable = t)
        }
    }

    private val feedViewTypeFlow = MutableStateFlow(FeedScreenType.History)
    private val downloadQueueState = MutableStateFlow<List<Download>>(emptyList())
    private val downloadNetworkState = MutableStateFlow<NetworkState>(mockk(relaxed = true))
    private val downloaderRunning = MutableStateFlow(false)
    private val downloadStatusFlow = MutableSharedFlow<Download>()
    private val downloadProgressFlow = MutableSharedFlow<Download>()

    private fun <T> mockPreference(defaultValue: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns defaultValue
        every { pref.changes() } returns flowOf(defaultValue)
        return pref
    }

    private fun createFeedItem(
        mangaId: Long,
        title: String,
        chapters: List<ChapterItem> = emptyList(),
    ): FeedItem {
        return FeedItem(
            mangaId = mangaId,
            mangaTitle = title,
            date = 1000L,
            artwork = Artwork(mangaId = mangaId),
            chapters = chapters,
        )
    }

    private fun createChapterItem(
        chapterId: Long = 10L,
        mangaId: Long = 1L,
        scanlator: String = "Fan Group",
        isUnavailable: Boolean = false,
        downloadState: Download.State = Download.State.NOT_DOWNLOADED,
        downloadProgress: Int = 0,
    ): ChapterItem {
        return SimpleChapter.create()
            .copy(
                id = chapterId,
                mangaId = mangaId,
                name = "Chapter 1",
                scanlator = scanlator,
                isUnavailable = isUnavailable,
            )
            .toChapterItem(downloadState = downloadState, downloadProgress = downloadProgress)
    }

    private fun createFeedManga(
        mangaId: Long = 1L,
        title: String = "Manga 1",
        chapters: List<ChapterItem> = emptyList(),
    ): FeedManga {
        return FeedManga(
            mangaTitle = title,
            date = 1000L,
            mangaId = mangaId,
            artwork = Artwork(mangaId = mangaId),
            chapters = chapters,
        )
    }

    private fun createDownload(
        chapterId: Long,
        mangaId: Long = 1L,
        mangaTitle: String = "Manga $mangaId",
        chapterName: String = "Chapter $chapterId",
        scanlator: String = "Fan Group",
        sourceName: String = MdConstants.name,
        status: Download.State = Download.State.QUEUE,
        progress: Int = 0,
    ): Download {
        val mockSource = mockk<HttpSource>()
        every { mockSource.name } returns sourceName
        val simpleManga = SimpleManga(title = mangaTitle, id = mangaId)
        val simpleChapter =
            SimpleChapter.create()
                .copy(
                    id = chapterId,
                    mangaId = mangaId,
                    name = chapterName,
                    scanlator = scanlator,
                )
        return Download(
                source = mockSource,
                mangaItem = simpleManga,
                chapterItem = simpleChapter,
            )
            .apply {
                this.status = status
                if (progress != 0) {
                    this.pages = listOf(Page(index = 0).apply { this.progress = progress })
                }
            }
    }

    @BeforeEach
    fun setup() {
        Timber.uprootAll()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher

        FeedViewModel.onLowMemory()

        feedViewTypeFlow.value = FeedScreenType.History
        downloadQueueState.value = emptyList()

        mockApplication = mockk(relaxed = true)
        mockPreferences = mockk()
        mockLibraryPreferences = mockk()
        mockSecurityPreferences = mockk()
        mockMangaDetailsPreferences = mockk()
        mockFeedRepository = mockk()
        mockDownloadManager = mockk()
        mockUpdateLibraryUseCase = mockk()
        validateChapterDownloadUseCase = ValidateChapterDownloadUseCase()

        stubPreferences()
        stubDownloadManager()
        stubRepositoryAndUseCases()
        registerInjektDependencies()
    }

    private fun stubPreferences() {
        val feedViewTypePref = mockk<Preference<FeedScreenType>>()
        every { feedViewTypePref.get() } answers { feedViewTypeFlow.value }
        every { feedViewTypePref.changes() } returns feedViewTypeFlow
        every { feedViewTypePref.set(any()) } answers
            {
                val newType = firstArg<FeedScreenType>()
                feedViewTypeFlow.value = newType
            }
        every { mockPreferences.feedViewType() } returns feedViewTypePref

        every { mockLibraryPreferences.outlineOnCovers() } returns mockPreference(false)
        every { mockMangaDetailsPreferences.dynamicCovers() } returns mockPreference(false)
        every { mockPreferences.feedViewOutlineCards() } returns mockPreference(false)
        every { mockSecurityPreferences.incognitoMode() } returns mockPreference(false)
        every { mockPreferences.groupChaptersUpdates() } returns mockPreference(false)
        every { mockPreferences.downloadOnlyOverUnmetered() } returns mockPreference(false)
        every { mockPreferences.swipeRefreshFeedScreen() } returns mockPreference(false)
        every { mockPreferences.historyChapterGrouping() } returns
            mockPreference(FeedHistoryGroup.Series)
        every { mockPreferences.useVividColorHeaders() } returns mockPreference(false)
        every { mockPreferences.sortFetchedTime() } returns mockPreference(false)
        every { mockPreferences.removeAfterMarkedAsRead() } returns mockPreference(false)
    }

    private fun stubDownloadManager() {
        every { mockDownloadManager.queueState } returns downloadQueueState
        every { mockDownloadManager.isDownloaderRunning } returns downloaderRunning
        every { mockDownloadManager.networkStateFlow() } returns downloadNetworkState
        every { mockDownloadManager.statusFlow() } returns downloadStatusFlow
        every { mockDownloadManager.progressFlow() } returns downloadProgressFlow
        coEvery { mockDownloadManager.deletePendingDownloadsItems(any()) } just runs
        coEvery { mockDownloadManager.deletePendingDownloads(any()) } just runs
        every { mockDownloadManager.reorderQueue(any()) } answers
            {
                val reorder = firstArg<(List<Download>) -> List<Download>?>()
                reorder(downloadQueueState.value)?.let { reordered ->
                    downloadQueueState.value = reordered
                }
            }
    }

    private fun stubRepositoryAndUseCases() {
        coEvery { mockFeedRepository.getSummaryUpdatesList() } returns Ok(emptyList())
        coEvery { mockFeedRepository.getSummaryContinueReadingList() } returns Ok(emptyList())
        coEvery { mockFeedRepository.getSummaryNewlyAddedList() } returns Ok(emptyList())
        coEvery {
            mockFeedRepository.getUpdatesPage(
                offset = any(),
                limit = any(),
                uploadsFetchSort = any(),
            )
        } returns Ok(FeedPage(hasNextPage = false, items = emptyList()))
        coEvery {
            mockFeedRepository.getHistoryPage(
                offset = any(),
                limit = any(),
                group = any(),
                seenMangaIds = any(),
            )
        } returns Ok(FeedPage(hasNextPage = false, items = emptyList()))
        coEvery { mockFeedRepository.downloadChapter(any(), any(), any()) } just runs

        coEvery { mockUpdateLibraryUseCase() } returns true
        coEvery { mockUpdateLibraryUseCase.stop() } just runs
    }

    private fun registerInjektDependencies() {
        Injekt.addSingleton(mockApplication)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockLibraryPreferences)
        Injekt.addSingleton(mockSecurityPreferences)
        Injekt.addSingleton(mockMangaDetailsPreferences)
        Injekt.addSingleton(mockFeedRepository)
        Injekt.addSingleton(mockDownloadManager)
        Injekt.addSingleton(mockUpdateLibraryUseCase)
        Injekt.addSingleton(validateChapterDownloadUseCase)
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
        FeedViewModel.onLowMemory()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    @Test
    fun `given history page 0 when requested then seenIds is empty even if list contains items`() =
        runTest {
            val seenIdsSlot = slot<Set<Long>>()
            val feedItem = createFeedItem(1L, "Manga 1")

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = capture(seenIdsSlot),
                )
            } returns Ok(FeedPage(hasNextPage = true, items = listOf(feedItem)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // Verify initial load passed empty seenIds
            seenIdsSlot.captured shouldBe emptySet()
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1
            viewModel.historyScreenPagingState.value.historyFeedMangaList.first().mangaId shouldBe
                1L
        }

    @Test
    fun `given history loaded when switching to summary and back to history then history is preserved`() =
        runTest {
            val feedItem = createFeedItem(1L, "Manga 1")

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = true, items = listOf(feedItem)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // Verify history has items loaded
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1

            // Switch to Summary
            viewModel.switchViewType(FeedScreenType.Summary)
            advanceUntilIdle()
            viewModel.feedScreenState.value.feedScreenType shouldBe FeedScreenType.Summary

            // Switch back to History
            viewModel.switchViewType(FeedScreenType.History)
            advanceUntilIdle()
            viewModel.feedScreenState.value.feedScreenType shouldBe FeedScreenType.History

            // Assert: history list is not wiped out / shown as empty
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1
            viewModel.historyScreenPagingState.value.historyFeedMangaList.first().mangaId shouldBe
                1L
        }

    @Test
    fun `given page offset greater than 0 when requesting next page then seenIds contains previously loaded manga IDs`() =
        runTest {
            val item1 = createFeedItem(1L, "Manga 1")
            val item2 = createFeedItem(2L, "Manga 2")
            val seenIdsPage0 = slot<Set<Long>>()
            val seenIdsPage1 = slot<Set<Long>>()

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = capture(seenIdsPage0),
                )
            } returns Ok(FeedPage(hasNextPage = true, items = listOf(item1)))

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 15,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = capture(seenIdsPage1),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(item2)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // First page should have empty seenIds
            seenIdsPage0.captured shouldBe emptySet()
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1

            // Load next page
            viewModel.loadNextPage()
            advanceUntilIdle()

            // Next page (offset = 15) must pass seenIds containing manga ID 1
            seenIdsPage1.captured shouldContainExactly setOf(1L)
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 2
        }

    @Test
    fun `given populated history with offset zero when refreshHistoryFeed runs then items are not wiped out`() =
        runTest {
            val item = createFeedItem(1L, "Manga 1")

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(item)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1

            // Switch to Summary and back to History:
            // Since history already has items, switching back calls refreshHistoryFeed()
            viewModel.switchViewType(FeedScreenType.Summary)
            advanceUntilIdle()

            viewModel.switchViewType(FeedScreenType.History)
            advanceUntilIdle()

            // Feed must not be erased
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1
            viewModel.historyScreenPagingState.value.historyFeedMangaList.first().mangaId shouldBe
                1L
        }

    @Test
    fun `given partial failure during history refresh then existing history is preserved and not corrupted`() =
        runTest {
            val item1 = createFeedItem(1L, "Manga 1")
            val item2 = createFeedItem(2L, "Manga 2")

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = true, items = listOf(item1)))

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 15,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(item2)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 2

            // Simulate failure on refreshing page at offset 15
            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 15,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Err(ResultError.Generic("Network failure"))

            // Trigger tab switch to run refreshHistoryFeed()
            viewModel.switchViewType(FeedScreenType.Summary)
            advanceUntilIdle()

            viewModel.switchViewType(FeedScreenType.History)
            advanceUntilIdle()

            // Assert: Since page 15 failed, the entire list was not corrupted with partial page 0
            // data
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 2
        }

    @Test
    fun `given saved items and offsets when viewModel recreated then state and offsets are restored`() =
        runTest {
            val item1 = createFeedItem(1L, "Manga 1")
            val item2 = createFeedItem(2L, "Manga 2")

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = true, items = listOf(item1)))

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 15,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(item2)))

            val viewModel1 = FeedViewModel()
            advanceUntilIdle()

            viewModel1.loadNextPage()
            advanceUntilIdle()

            viewModel1.historyScreenPagingState.value.offset shouldBe 30
            viewModel1.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 2

            // Save items on clearing
            viewModel1.saveItems()

            // Create new ViewModel instance (simulating Activity / ViewModel recreation)
            val viewModel2 = FeedViewModel()
            advanceUntilIdle()

            // Assert: Items and offset restored from cache
            viewModel2.historyScreenPagingState.value.offset shouldBe 30
            viewModel2.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 2
        }

    @Test
    fun `given 1 page loaded when refreshHistoryFeed runs then only offset 0 is queried and not offset 15`() =
        runTest {
            val item1 = createFeedItem(1L, "Manga 1")
            val capturedOffsets = mutableListOf<Int>()

            coEvery {
                mockFeedRepository.getHistoryPage(
                    searchQuery = any(),
                    offset = capture(capturedOffsets),
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } answers
                {
                    val offset = secondArg<Int>()
                    if (offset == 0) {
                        Ok(FeedPage(hasNextPage = true, items = listOf(item1)))
                    } else {
                        Ok(FeedPage(hasNextPage = false, items = emptyList()))
                    }
                }

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // Page 0 loaded, offset is 15
            viewModel.historyScreenPagingState.value.offset shouldBe 15
            viewModel.historyScreenPagingState.value.historyFeedMangaList.size shouldBe 1

            // Switch to Summary and back to History to trigger refreshHistoryFeed
            viewModel.switchViewType(FeedScreenType.Summary)
            advanceUntilIdle()

            viewModel.switchViewType(FeedScreenType.History)
            advanceUntilIdle()

            // Verify offset 0 was queried for initial load and refresh
            capturedOffsets.filter { it == 0 }.size shouldBe 2

            // Verify offset 15 was NEVER queried during refresh
            capturedOffsets shouldNotContain 15
        }

    @Test
    fun `given history refreshed when hasNextPage changes then hasMoreResults is updated`() =
        runTest {
            val item1 = createFeedItem(1L, "Manga 1")

            // Initial load has next page
            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = true, items = listOf(item1)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            viewModel.historyScreenPagingState.value.hasMoreResults shouldBe true

            // During refresh, hasNextPage becomes false (e.g. no more history)
            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(item1)))

            viewModel.switchViewType(FeedScreenType.Summary)
            advanceUntilIdle()

            viewModel.switchViewType(FeedScreenType.History)
            advanceUntilIdle()

            // hasMoreResults must be updated to false
            viewModel.historyScreenPagingState.value.hasMoreResults shouldBe false
        }

    @Test
    fun `given unavailable and unsupported-group chapters when downloadChapter called with Remove then bypasses eligibility and invokes repository without emitting uiEvents`() =
        runTest {
            // Given
            val unsupportedChapter =
                createChapterItem(
                    chapterId = 101L,
                    mangaId = 1L,
                    scanlator = "Tapas",
                    isUnavailable = false,
                    downloadState = Download.State.DOWNLOADED,
                    downloadProgress = 100,
                )
            val unavailableChapter =
                createChapterItem(
                    chapterId = 102L,
                    mangaId = 1L,
                    scanlator = "Fan Group",
                    isUnavailable = true,
                    downloadState = Download.State.DOWNLOADED,
                    downloadProgress = 100,
                )
            val bothChapter =
                createChapterItem(
                    chapterId = 103L,
                    mangaId = 1L,
                    scanlator = "Kodansha USA",
                    isUnavailable = true,
                    downloadState = Download.State.DOWNLOADED,
                    downloadProgress = 100,
                )
            val chapters = listOf(unsupportedChapter, unavailableChapter, bothChapter)
            val feedItem = createFeedItem(mangaId = 1L, title = "Manga 1", chapters = chapters)
            val feedManga = feedItem.toFeedManga()

            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = FeedHistoryGroup.Series,
                    seenMangaIds = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(feedItem)))

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val collectedEvents = mutableListOf<UiText>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiEvents.collect { collectedEvents += it }
            }

            // When
            viewModel.downloadChapter(unsupportedChapter, feedManga, DownloadAction.Remove)
            viewModel.downloadChapter(unavailableChapter, feedManga, DownloadAction.Remove)
            viewModel.downloadChapter(bothChapter, feedManga, DownloadAction.Remove)
            advanceUntilIdle()

            // Then
            collectedEvents.shouldBeEmpty()
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    feedItem,
                    unsupportedChapter,
                    DownloadAction.Remove,
                )
            }
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    feedItem,
                    unavailableChapter,
                    DownloadAction.Remove,
                )
            }
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(feedItem, bothChapter, DownloadAction.Remove)
            }
            val updatedChapters =
                viewModel.historyScreenPagingState.value.historyFeedMangaList.single().chapters
            updatedChapters.all { it.downloadState == Download.State.NOT_DOWNLOADED } shouldBe true
        }

    @Test
    fun `given unavailable and unsupported-group chapters when downloadChapter called with Cancel then bypasses eligibility and invokes repository without emitting uiEvents`() =
        runTest {
            // Given
            val unsupportedChapter =
                createChapterItem(
                    chapterId = 201L,
                    mangaId = 1L,
                    scanlator = "Tapas",
                    isUnavailable = false,
                    downloadState = Download.State.QUEUE,
                )
            val unavailableChapter =
                createChapterItem(
                    chapterId = 202L,
                    mangaId = 1L,
                    scanlator = "Fan Group",
                    isUnavailable = true,
                    downloadState = Download.State.DOWNLOADING,
                )
            val bothChapter =
                createChapterItem(
                    chapterId = 203L,
                    mangaId = 1L,
                    scanlator = "Kodansha USA",
                    isUnavailable = true,
                    downloadState = Download.State.QUEUE,
                )
            val chapters = listOf(unsupportedChapter, unavailableChapter, bothChapter)
            val feedManga = createFeedManga(mangaId = 1L, title = "Manga 1", chapters = chapters)
            val expectedFeedItem = feedManga.toFeedItem()

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val collectedEvents = mutableListOf<UiText>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiEvents.collect { collectedEvents += it }
            }

            // When
            viewModel.downloadChapter(unsupportedChapter, feedManga, DownloadAction.Cancel)
            viewModel.downloadChapter(unavailableChapter, feedManga, DownloadAction.Cancel)
            viewModel.downloadChapter(bothChapter, feedManga, DownloadAction.Cancel)
            advanceUntilIdle()

            // Then
            collectedEvents.shouldBeEmpty()
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    expectedFeedItem,
                    unsupportedChapter,
                    DownloadAction.Cancel,
                )
            }
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    expectedFeedItem,
                    unavailableChapter,
                    DownloadAction.Cancel,
                )
            }
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    expectedFeedItem,
                    bothChapter,
                    DownloadAction.Cancel,
                )
            }
        }

    @Test
    fun `given unsupported official group chapter when downloadChapter called with Download or ImmediateDownload then emits scanlator not supported uiEvent and skips repository`() =
        runTest {
            // Given
            val tapasChapter =
                createChapterItem(
                    chapterId = 301L,
                    mangaId = 1L,
                    scanlator = "Tapas",
                    isUnavailable = false,
                )
            val kodanshaChapter =
                createChapterItem(
                    chapterId = 302L,
                    mangaId = 1L,
                    scanlator = "Kodansha USA",
                    isUnavailable = true,
                )
            val feedManga =
                createFeedManga(
                    mangaId = 1L,
                    title = "Manga 1",
                    chapters = listOf(tapasChapter, kodanshaChapter),
                )

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val collectedEvents = mutableListOf<UiText>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiEvents.collect { collectedEvents += it }
            }

            // When
            viewModel.downloadChapter(tapasChapter, feedManga, DownloadAction.Download)
            viewModel.downloadChapter(
                kodanshaChapter,
                feedManga,
                DownloadAction.ImmediateDownload,
            )
            advanceUntilIdle()

            // Then
            collectedEvents shouldContainExactly
                listOf(
                    UiText.StringResource(R.string.scanlator_not_supported_try_webview, "Tapas"),
                    UiText.StringResource(
                        R.string.scanlator_not_supported_try_webview,
                        "Kodansha USA",
                    ),
                )
            coVerify(exactly = 0) { mockFeedRepository.downloadChapter(any(), any(), any()) }
        }

    @Test
    fun `given unavailable chapter when downloadChapter called with Download or ImmediateDownload then emits chapter not available uiEvent and skips repository`() =
        runTest {
            // Given
            val unavailableChapter1 =
                createChapterItem(
                    chapterId = 401L,
                    mangaId = 1L,
                    scanlator = "Fan Group",
                    isUnavailable = true,
                )
            val unavailableChapter2 =
                createChapterItem(
                    chapterId = 402L,
                    mangaId = 1L,
                    scanlator = "",
                    isUnavailable = true,
                )
            val feedManga =
                createFeedManga(
                    mangaId = 1L,
                    title = "Manga 1",
                    chapters = listOf(unavailableChapter1, unavailableChapter2),
                )

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val collectedEvents = mutableListOf<UiText>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiEvents.collect { collectedEvents += it }
            }

            // When
            viewModel.downloadChapter(unavailableChapter1, feedManga, DownloadAction.Download)
            viewModel.downloadChapter(
                unavailableChapter2,
                feedManga,
                DownloadAction.ImmediateDownload,
            )
            advanceUntilIdle()

            // Then
            collectedEvents shouldContainExactly
                listOf(
                    UiText.StringResource(R.string.chapter_not_available),
                    UiText.StringResource(R.string.chapter_not_available),
                )
            coVerify(exactly = 0) { mockFeedRepository.downloadChapter(any(), any(), any()) }
        }

    @Test
    fun `given eligible chapter when downloadChapter called with Download or ImmediateDownload then invokes repository without emitting uiEvents`() =
        runTest {
            // Given
            val chapter1 =
                createChapterItem(
                    chapterId = 501L,
                    mangaId = 1L,
                    scanlator = "Fan Group",
                    isUnavailable = false,
                )
            val chapter2 =
                createChapterItem(
                    chapterId = 502L,
                    mangaId = 1L,
                    scanlator = "",
                    isUnavailable = false,
                )
            val feedManga =
                createFeedManga(
                    mangaId = 1L,
                    title = "Manga 1",
                    chapters = listOf(chapter1, chapter2),
                )
            val expectedFeedItem = feedManga.toFeedItem()

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val collectedEvents = mutableListOf<UiText>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiEvents.collect { collectedEvents += it }
            }

            // When
            viewModel.downloadChapter(chapter1, feedManga, DownloadAction.Download)
            viewModel.downloadChapter(chapter2, feedManga, DownloadAction.ImmediateDownload)
            advanceUntilIdle()

            // Then
            collectedEvents.shouldBeEmpty()
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    expectedFeedItem,
                    chapter1,
                    DownloadAction.Download,
                )
            }
            coVerify(exactly = 1) {
                mockFeedRepository.downloadChapter(
                    expectedFeedItem,
                    chapter2,
                    DownloadAction.ImmediateDownload,
                )
            }
        }

    @Test
    fun `given start true when toggleLibraryUpdate called then invokes updateLibraryUseCase start without calling stop`() =
        runTest {
            // Given
            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When
            viewModel.toggleLibraryUpdate(start = true)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { mockUpdateLibraryUseCase() }
            coVerify(exactly = 0) { mockUpdateLibraryUseCase.stop() }
        }

    @Test
    fun `given start false when toggleLibraryUpdate called then invokes updateLibraryUseCase stop without calling start`() =
        runTest {
            // Given
            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When
            viewModel.toggleLibraryUpdate(start = false)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { mockUpdateLibraryUseCase.stop() }
            coVerify(exactly = 0) { mockUpdateLibraryUseCase() }
        }

    @Test
    fun `given updateLibraryUseCase throws CancellationException when toggleLibraryUpdate called then rethrows CancellationException without logging error or cancelling viewModelScope`() =
        runTest {
            // Given
            val recordingTree = RecordingTree()
            Timber.plant(recordingTree)
            val startCancellation = CancellationException("Start cancelled")
            val stopCancellation = CancellationException("Stop cancelled")
            coEvery { mockUpdateLibraryUseCase() } throws startCancellation
            coEvery { mockUpdateLibraryUseCase.stop() } throws stopCancellation

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val scopeJob = viewModel.viewModelScope.coroutineContext[Job]!!
            val jobsBeforeStart = scopeJob.children.toSet()

            // When
            viewModel.toggleLibraryUpdate(start = true)
            val startJob = (scopeJob.children.toSet() - jobsBeforeStart).single()
            advanceUntilIdle()

            val jobsBeforeStop = scopeJob.children.toSet()
            viewModel.toggleLibraryUpdate(start = false)
            val stopJob = (scopeJob.children.toSet() - jobsBeforeStop).single()
            advanceUntilIdle()

            // Then
            startJob.isCancelled shouldBe true
            stopJob.isCancelled shouldBe true
            recordingTree.logs.filter { it.priority == Log.ERROR }.shouldBeEmpty()
            viewModel.viewModelScope.isActive shouldBe true
        }

    @Test
    fun `given updateLibraryUseCase throws RuntimeException when toggleLibraryUpdate called then catches and logs error without cancelling viewModelScope`() =
        runTest {
            // Given
            val recordingTree = RecordingTree()
            Timber.plant(recordingTree)
            val startFailure = IllegalStateException("WorkManager start failure")
            val stopFailure = RuntimeException("WorkManager stop failure")
            coEvery { mockUpdateLibraryUseCase() } throws startFailure andThen true
            coEvery { mockUpdateLibraryUseCase.stop() } throws stopFailure

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val scopeJob = viewModel.viewModelScope.coroutineContext[Job]!!
            val jobsBeforeStart = scopeJob.children.toSet()

            // When
            viewModel.toggleLibraryUpdate(start = true)
            val failedStartJob = (scopeJob.children.toSet() - jobsBeforeStart).single()
            advanceUntilIdle()

            val jobsBeforeStop = scopeJob.children.toSet()
            viewModel.toggleLibraryUpdate(start = false)
            val failedStopJob = (scopeJob.children.toSet() - jobsBeforeStop).single()
            advanceUntilIdle()

            // Subsequent call verifies viewModelScope remains active and healthy
            viewModel.toggleLibraryUpdate(start = true)
            advanceUntilIdle()

            // Then
            failedStartJob.isCompleted shouldBe true
            failedStartJob.isCancelled shouldBe false
            failedStopJob.isCompleted shouldBe true
            failedStopJob.isCancelled shouldBe false
            viewModel.viewModelScope.isActive shouldBe true

            val errorLogs = recordingTree.logs.filter { it.priority == Log.ERROR }
            errorLogs shouldHaveSize 2
            errorLogs[0].throwable shouldBe startFailure
            errorLogs[0].message shouldContain "Failed to toggle library update"
            errorLogs[1].throwable shouldBe stopFailure
            errorLogs[1].message shouldContain "Failed to toggle library update"
            coVerify(exactly = 2) { mockUpdateLibraryUseCase() }
            coVerify(exactly = 1) { mockUpdateLibraryUseCase.stop() }
        }

    @Test
    fun `given buffered uiEvent emitted before collector attaches when first collector consumes event then second collector does not receive replayed event`() =
        runTest {
            // Given
            val unavailableChapter =
                createChapterItem(
                    chapterId = 601L,
                    mangaId = 1L,
                    scanlator = "Fan Group",
                    isUnavailable = true,
                )
            val feedManga =
                createFeedManga(
                    mangaId = 1L,
                    title = "Manga 1",
                    chapters = listOf(unavailableChapter),
                )

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // Emit event before any collector is attached (tests Channel.BUFFERED capacity)
            viewModel.downloadChapter(unavailableChapter, feedManga, DownloadAction.Download)
            advanceUntilIdle()

            // When: first collector attaches, consumes the buffered event, and cancels
            val firstCollectorEvents = mutableListOf<UiText>()
            val firstCollectorJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.uiEvents.collect { firstCollectorEvents += it }
                }
            advanceUntilIdle()
            firstCollectorJob.cancel()

            // And a second collector attaches afterwards
            val secondCollectorEvents = mutableListOf<UiText>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiEvents.collect { secondCollectorEvents += it }
            }
            advanceUntilIdle()

            // Then
            firstCollectorEvents shouldContainExactly
                listOf(UiText.StringResource(R.string.chapter_not_available))
            secondCollectorEvents.shouldBeEmpty()
        }

    @Test
    fun `given chapter present in rawDownloads when DeleteDownload action dispatched then calls deletePendingDownloadsItems without fallback`() =
        runTest {
            // Given
            val targetDownload = createDownload(chapterId = 701L, mangaId = 10L)
            val otherDownload = createDownload(chapterId = 702L, mangaId = 10L)
            downloadQueueState.value = listOf(targetDownload, otherDownload)

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val expectedDownloadItem =
                DownloadItem(
                    mangaItem = targetDownload.mangaItem,
                    chapterItem =
                        targetDownload.chapterItem.toChapterItem(
                            targetDownload.status,
                            targetDownload.progress,
                        ),
                )

            // When
            viewModel.onDownloadRowAction(DownloadRowAction.DeleteDownload(chapterId = 701L))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                mockDownloadManager.deletePendingDownloadsItems(listOf(expectedDownloadItem))
            }
            coVerify(exactly = 0) { mockDownloadManager.deletePendingDownloads(any()) }
        }

    @Test
    fun `given chapter not yet in rawDownloads during debounce window when DeleteDownload action dispatched then falls back to queueState and calls deletePendingDownloads`() =
        runTest {
            // Given: ViewModel initialized with empty queue so _rawDownloads is empty
            val viewModel = FeedViewModel()
            advanceUntilIdle()

            val newlyQueuedDownload = createDownload(chapterId = 711L, mangaId = 10L)
            val otherQueuedDownload = createDownload(chapterId = 712L, mangaId = 20L)
            // Update queueState without advancing past debounce(100) yet
            downloadQueueState.value = listOf(newlyQueuedDownload, otherQueuedDownload)

            // When: DeleteDownload runs immediately before 100ms debounce populates _rawDownloads
            viewModel.onDownloadRowAction(DownloadRowAction.DeleteDownload(chapterId = 711L))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { mockDownloadManager.deletePendingDownloadsItems(any()) }
            coVerify(exactly = 1) {
                mockDownloadManager.deletePendingDownloads(listOf(newlyQueuedDownload))
            }
        }

    @Test
    fun `given chapter absent from both rawDownloads and queueState when DeleteDownload action dispatched then performs no deletion`() =
        runTest {
            // Given
            val existingDownload = createDownload(chapterId = 721L, mangaId = 10L)
            downloadQueueState.value = listOf(existingDownload)

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When
            viewModel.onDownloadRowAction(DownloadRowAction.DeleteDownload(chapterId = 999L))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { mockDownloadManager.deletePendingDownloadsItems(any()) }
            coVerify(exactly = 0) { mockDownloadManager.deletePendingDownloads(any()) }
        }

    @Test
    fun `given queued downloads when MoveDownload Top and Bottom actions dispatched then reorders chapter to top and bottom and updates downloadScreenUiModel`() =
        runTest {
            // Given
            val d1 = createDownload(chapterId = 801L, mangaId = 1L)
            val d2 = createDownload(chapterId = 802L, mangaId = 1L)
            val d3 = createDownload(chapterId = 803L, mangaId = 2L)
            downloadQueueState.value = listOf(d1, d2, d3)

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When: Move 803L to Top
            viewModel.onDownloadRowAction(
                DownloadRowAction.MoveDownload(
                    chapterId = 803L,
                    direction = MoveDownloadDirection.Top,
                ),
            )
            advanceUntilIdle()

            // Then: 803L is first
            val afterTopIds =
                viewModel.feedScreenState.value.downloadScreenUiModel.sections.single().items.map {
                    it.chapterId
                }
            afterTopIds shouldContainExactly listOf(803L, 801L, 802L)

            // When: Move 803L to Bottom
            viewModel.onDownloadRowAction(
                DownloadRowAction.MoveDownload(
                    chapterId = 803L,
                    direction = MoveDownloadDirection.Bottom,
                ),
            )
            advanceUntilIdle()

            // Then: 803L is last
            val afterBottomItems =
                viewModel.feedScreenState.value.downloadScreenUiModel.sections.single().items
            afterBottomItems.map { it.chapterId } shouldContainExactly listOf(801L, 802L, 803L)
            afterBottomItems.first().isFirst shouldBe true
            afterBottomItems.last().isLast shouldBe true
            verify(exactly = 2) { mockDownloadManager.reorderQueue(any()) }
        }

    @Test
    fun `given queued downloads across series when MoveSeries Top and Bottom actions dispatched then moves all chapters of target series together`() =
        runTest {
            // Given
            val m1Ch1 = createDownload(chapterId = 811L, mangaId = 1L)
            val m2Ch1 = createDownload(chapterId = 821L, mangaId = 2L)
            val m3Ch1 = createDownload(chapterId = 831L, mangaId = 3L)
            val m2Ch2 = createDownload(chapterId = 822L, mangaId = 2L)
            downloadQueueState.value = listOf(m1Ch1, m2Ch1, m3Ch1, m2Ch2)

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When: Move series 2L to Top
            viewModel.onDownloadRowAction(
                DownloadRowAction.MoveSeries(mangaId = 2L, direction = MoveDownloadDirection.Top),
            )
            advanceUntilIdle()

            // Then: Series 2L chapters lead in relative order
            val afterTopIds =
                viewModel.feedScreenState.value.downloadScreenUiModel.sections.single().items.map {
                    it.chapterId
                }
            afterTopIds shouldContainExactly listOf(821L, 822L, 811L, 831L)

            // When: Move series 2L to Bottom
            viewModel.onDownloadRowAction(
                DownloadRowAction.MoveSeries(
                    mangaId = 2L,
                    direction = MoveDownloadDirection.Bottom,
                ),
            )
            advanceUntilIdle()

            // Then: Series 2L chapters trail in relative order
            val afterBottomIds =
                viewModel.feedScreenState.value.downloadScreenUiModel.sections.single().items.map {
                    it.chapterId
                }
            afterBottomIds shouldContainExactly listOf(811L, 831L, 821L, 822L)
            verify(exactly = 2) { mockDownloadManager.reorderQueue(any()) }
        }

    @Test
    fun `given queued downloads across series when CancelSeries action dispatched then deletes only downloads matching mangaId`() =
        runTest {
            // Given
            val m1Ch1 = createDownload(chapterId = 841L, mangaId = 1L)
            val m2Ch1 = createDownload(chapterId = 842L, mangaId = 2L)
            val m1Ch2 = createDownload(chapterId = 843L, mangaId = 1L)
            downloadQueueState.value = listOf(m1Ch1, m2Ch1, m1Ch2)

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When
            viewModel.onDownloadRowAction(DownloadRowAction.CancelSeries(mangaId = 1L))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                mockDownloadManager.deletePendingDownloads(listOf(m1Ch1, m1Ch2))
            }
        }

    @Test
    fun `given queued downloads across sources when cancelDownloadSource called then deletes only downloads matching sourceName`() =
        runTest {
            // Given
            val mdDownload1 =
                createDownload(
                    chapterId = 851L,
                    mangaId = 1L,
                    sourceName = MdConstants.name,
                )
            val komgaDownload =
                createDownload(
                    chapterId = 852L,
                    mangaId = 2L,
                    scanlator = MergeType.Komga.scanlatorName,
                    sourceName = MergeType.Komga.scanlatorName,
                )
            val mdDownload2 =
                createDownload(
                    chapterId = 853L,
                    mangaId = 3L,
                    sourceName = MdConstants.name,
                )
            downloadQueueState.value = listOf(mdDownload1, komgaDownload, mdDownload2)

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // When
            viewModel.cancelDownloadSource(MdConstants.name)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                mockDownloadManager.deletePendingDownloads(listOf(mdDownload1, mdDownload2))
            }
        }

    @Test
    fun `given queueState emission followed by progressFlow and statusFlow DOWNLOADED updates when drained then feedScreenState downloadScreenUiModel reflects final snapshot`() =
        runTest {
            // Given
            val viewModel = FeedViewModel()
            advanceUntilIdle()
            viewModel.feedScreenState.value.downloadScreenUiModel.totalDownloadsCount shouldBe 0

            val ch1Queued =
                createDownload(
                    chapterId = 901L,
                    mangaId = 10L,
                    mangaTitle = "Series Alpha",
                    chapterName = "Ch. 1",
                    status = Download.State.QUEUE,
                    progress = 0,
                )
            val ch2Queued =
                createDownload(
                    chapterId = 902L,
                    mangaId = 10L,
                    mangaTitle = "Series Alpha",
                    chapterName = "Ch. 2",
                    status = Download.State.QUEUE,
                    progress = 0,
                )

            // When 1: queueState emits 2 queued chapters (past 100ms debounce + Default mapper)
            downloadQueueState.value = listOf(ch1Queued, ch2Queued)
            advanceUntilIdle()

            val afterQueueModel = viewModel.feedScreenState.value.downloadScreenUiModel
            afterQueueModel.totalDownloadsCount shouldBe 2
            afterQueueModel.sections shouldHaveSize 1
            afterQueueModel.sections.single().items shouldContainExactly
                listOf(
                    DownloadRowUiModel(
                        chapterId = 901L,
                        mangaId = 10L,
                        mangaTitle = "Series Alpha",
                        chapterName = "Ch. 1",
                        displayState = DownloadDisplayState.Queued,
                        isFirst = true,
                        isLast = false,
                    ),
                    DownloadRowUiModel(
                        chapterId = 902L,
                        mangaId = 10L,
                        mangaTitle = "Series Alpha",
                        chapterName = "Ch. 2",
                        displayState = DownloadDisplayState.Queued,
                        isFirst = false,
                        isLast = true,
                    ),
                )

            // When 2: progressFlow reports chapter 901L is DOWNLOADING at 65%
            val ch1Downloading =
                createDownload(
                    chapterId = 901L,
                    mangaId = 10L,
                    mangaTitle = "Series Alpha",
                    chapterName = "Ch. 1",
                    status = Download.State.DOWNLOADING,
                    progress = 65,
                )
            downloadProgressFlow.emit(ch1Downloading)
            advanceUntilIdle()

            val afterProgressModel = viewModel.feedScreenState.value.downloadScreenUiModel
            afterProgressModel.totalDownloadsCount shouldBe 2
            afterProgressModel.sections.single().items.first().displayState shouldBe
                DownloadDisplayState.Downloading(progress = 0.65f)

            // When 3: statusFlow reports chapter 901L completed (DOWNLOADED)
            val ch1Completed =
                createDownload(
                    chapterId = 901L,
                    mangaId = 10L,
                    mangaTitle = "Series Alpha",
                    chapterName = "Ch. 1",
                    status = Download.State.DOWNLOADED,
                    progress = 100,
                )
            downloadStatusFlow.emit(ch1Completed)
            advanceUntilIdle()

            // Then: chapter 901L is removed and remaining chapter 902L becomes both first and last
            val finalModel = viewModel.feedScreenState.value.downloadScreenUiModel
            finalModel.totalDownloadsCount shouldBe 1
            finalModel.sections shouldHaveSize 1
            finalModel.sections.single().sourceName shouldBe MdConstants.name
            finalModel.sections.single().items shouldContainExactly
                listOf(
                    DownloadRowUiModel(
                        chapterId = 902L,
                        mangaId = 10L,
                        mangaTitle = "Series Alpha",
                        chapterName = "Ch. 2",
                        displayState = DownloadDisplayState.Queued,
                        isFirst = true,
                        isLast = true,
                    ),
                )
        }

    @Test
    fun `given live chapter when deleteHistory then marks unread and deletes history`() = runTest {
        val liveChapter =
            SimpleChapter.create()
                .copy(id = 101L, mangaId = 1L, url = "/chapter/101", isRemoved = false)
        val feedManga =
            createFeedManga(mangaId = 1L, chapters = listOf(liveChapter.toChapterItem()))
        coEvery { mockFeedRepository.markChapter(any(), any()) } returns liveChapter.toChapterItem()
        coEvery { mockFeedRepository.deleteHistoryForChapter("/chapter/101") } just runs

        val viewModel = FeedViewModel()
        advanceUntilIdle()

        viewModel.deleteHistory(feedManga, liveChapter)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockFeedRepository.markChapter(
                match { it.chapter.url == "/chapter/101" },
                match { it is ChapterMarkActions.Unread },
            )
        }
        coVerify(exactly = 1) { mockFeedRepository.deleteHistoryForChapter("/chapter/101") }
    }

    @Test
    fun `given removed chapter when deleteHistory then skips markChapter Unread and deletes history`() =
        runTest {
            val removedChapter =
                SimpleChapter.create()
                    .copy(id = -1L, mangaId = -1L, url = "/chapter/removed", isRemoved = true)
            val feedManga =
                createFeedManga(mangaId = -1L, chapters = listOf(removedChapter.toChapterItem()))
            coEvery { mockFeedRepository.deleteHistoryForChapter("/chapter/removed") } just runs

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            viewModel.deleteHistory(feedManga, removedChapter)
            advanceUntilIdle()

            coVerify(exactly = 0) { mockFeedRepository.markChapter(any(), any()) }
            coVerify(exactly = 1) { mockFeedRepository.deleteHistoryForChapter("/chapter/removed") }
        }

    @Test
    fun `given two removed series with mangaId -1 when deleteAllHistory on one then removes only matching mangaUrl`() =
        runTest {
            val removedItem1 =
                FeedItem(
                    mangaId = -1L,
                    mangaUrl = "/title/removed-1",
                    mangaTitle = "Removed 1",
                    date = 2000L,
                    artwork = Artwork(mangaId = -1L),
                    chapters = listOf(createChapterItem(chapterId = -1L, mangaId = -1L)),
                    isMangaRemoved = true,
                )
            val removedItem2 =
                FeedItem(
                    mangaId = -1L,
                    mangaUrl = "/title/removed-2",
                    mangaTitle = "Removed 2",
                    date = 1000L,
                    artwork = Artwork(mangaId = -1L),
                    chapters = listOf(createChapterItem(chapterId = -2L, mangaId = -1L)),
                    isMangaRemoved = true,
                )
            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = any(),
                    seenMangaIds = any(),
                    seenMangaUrls = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(removedItem1, removedItem2)))
            coEvery {
                mockFeedRepository.deleteAllHistoryForManga(-1L, "/title/removed-1")
            } just runs

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            // Prevent refreshHistoryFeed from re-populating with the initial stub
            coEvery {
                mockFeedRepository.getHistoryPage(
                    offset = 0,
                    limit = any(),
                    group = any(),
                    seenMangaIds = any(),
                    seenMangaUrls = any(),
                )
            } returns Ok(FeedPage(hasNextPage = false, items = listOf(removedItem2)))

            viewModel.deleteAllHistory(removedItem1.toFeedManga())
            advanceUntilIdle()

            coVerify(exactly = 1) {
                mockFeedRepository.deleteAllHistoryForManga(-1L, "/title/removed-1")
            }
            viewModel.historyScreenPagingState.value.historyFeedMangaList.map {
                it.mangaUrl
            } shouldContainExactly listOf("/title/removed-2")
        }

    @Test
    fun `given series grouping page 1 when loadNextPage then passes seenMangaUrls`() = runTest {
        val seenUrlsSlot = slot<Set<String>>()
        val item1 =
            FeedItem(
                mangaId = -1L,
                mangaUrl = "/title/removed-1",
                mangaTitle = "Removed 1",
                date = 2000L,
                artwork = Artwork(mangaId = -1L),
                chapters = emptyList(),
                isMangaRemoved = true,
            )
        coEvery {
            mockFeedRepository.getHistoryPage(
                offset = 0,
                limit = any(),
                group = FeedHistoryGroup.Series,
                seenMangaIds = emptySet(),
                seenMangaUrls = emptySet(),
            )
        } returns Ok(FeedPage(hasNextPage = true, items = listOf(item1)))
        coEvery {
            mockFeedRepository.getHistoryPage(
                offset = neq(0),
                limit = any(),
                group = FeedHistoryGroup.Series,
                seenMangaIds = any(),
                seenMangaUrls = capture(seenUrlsSlot),
            )
        } returns Ok(FeedPage(hasNextPage = false, items = emptyList()))

        val viewModel = FeedViewModel()
        advanceUntilIdle()

        viewModel.loadNextPage()
        advanceUntilIdle()

        seenUrlsSlot.captured shouldBe setOf("/title/removed-1")
    }

    @Test
    fun `given deleteAllHistoryForAllManga when called then cancels in-flight refresh and clears state`() =
        runTest {
            coEvery { mockFeedRepository.deleteAllHistory() } just runs

            val viewModel = FeedViewModel()
            advanceUntilIdle()

            viewModel.deleteAllHistoryForAllManga()
            advanceUntilIdle()

            coVerify(exactly = 1) { mockFeedRepository.deleteAllHistory() }
            viewModel.historyScreenPagingState.value.historyFeedMangaList.shouldBeEmpty()
            viewModel.historyScreenPagingState.value.searchQuery shouldBe ""
        }
}

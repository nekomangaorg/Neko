package org.nekomanga.presentation.screens.feed.controller

import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.launchIO
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.SimpleManga
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.feed.DownloaderStatus
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import tachiyomi.core.preference.InMemoryPreferenceStore
import tachiyomi.core.preference.Preference

@ExtendWith(InjektResetExtension::class)
class FeedDownloadsControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var unmeteredPref: Preference<Boolean>
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockFeedRepository: FeedRepository
    private lateinit var mockDownloadManager: DownloadManager
    private lateinit var validateChapterDownloadUseCase: ValidateChapterDownloadUseCase

    private lateinit var queueStateFlow: MutableStateFlow<List<Download>>
    private lateinit var downloaderRunningFlow: MutableStateFlow<Boolean>
    private lateinit var networkStateFlow: MutableStateFlow<NetworkState>
    private lateinit var statusFlow: MutableSharedFlow<Download>
    private lateinit var progressFlow: MutableSharedFlow<Download>

    private val downloadChanges = mutableListOf<Pair<Long, Download?>>()
    private val uiEvents = mutableListOf<UiText>()

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns UnconfinedTestDispatcher(testDispatcher.scheduler)
        every { Dispatchers.Default } returns UnconfinedTestDispatcher(testDispatcher.scheduler)
        mockkStatic("eu.kanade.tachiyomi.util.system.CoroutinesExtensionsKt")
        every { any<CoroutineScope>().launchIO(any()) } answers
            {
                firstArg<CoroutineScope>()
                    .launch(UnconfinedTestDispatcher(testDispatcher.scheduler), block = secondArg())
            }

        preferenceStore = InMemoryPreferenceStore()
        unmeteredPref = preferenceStore.getBoolean("download_unmetered", false)

        mockPreferences = mockk()
        every { mockPreferences.downloadOnlyOverUnmetered() } returns unmeteredPref

        mockFeedRepository = mockk(relaxed = true)

        queueStateFlow = MutableStateFlow(emptyList())
        downloaderRunningFlow = MutableStateFlow(false)
        val initialNetwork = mockk<NetworkState>(relaxed = true)
        every { initialNetwork.isUnmetered } returns true
        networkStateFlow = MutableStateFlow(initialNetwork)
        statusFlow = MutableSharedFlow()
        progressFlow = MutableSharedFlow()

        mockDownloadManager = mockk(relaxed = true)
        every { mockDownloadManager.queueState } returns queueStateFlow
        every { mockDownloadManager.isDownloaderRunning } returns downloaderRunningFlow
        every { mockDownloadManager.networkStateFlow() } returns networkStateFlow
        every { mockDownloadManager.statusFlow() } returns statusFlow
        every { mockDownloadManager.progressFlow() } returns progressFlow
        every { mockDownloadManager.isRunning } returns false

        validateChapterDownloadUseCase = ValidateChapterDownloadUseCase()
        downloadChanges.clear()
        uiEvents.clear()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): FeedDownloadsControllerImpl {
        return FeedDownloadsControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            onDownloadChanged = { id, download -> downloadChanges.add(id to download) },
            emitUiEvent = { event -> uiEvents.add(event) },
            preferences = mockPreferences,
            feedRepository = mockFeedRepository,
            downloadManager = mockDownloadManager,
            validateChapterDownloadUseCase = validateChapterDownloadUseCase,
        )
    }

    private fun createSimpleChapter(
        id: Long,
        scanlator: String = "Group",
        isUnavailable: Boolean = false,
    ): SimpleChapter {
        return SimpleChapter(
            id = id,
            mangaId = 100L,
            read = false,
            bookmark = false,
            lastPageRead = 0,
            dateFetch = 0L,
            sourceOrder = 0,
            smartOrder = 0,
            url = "/chapter/$id",
            name = "Chapter $id",
            dateUpload = 0L,
            chapterNumber = id.toFloat(),
            pagesLeft = 0,
            volume = "",
            chapterText = "",
            chapterTitle = "",
            language = "en",
            mangaDexChapterId = "md-$id",
            oldMangaDexChapterId = null,
            scanlator = scanlator,
            uploader = "",
            isUnavailable = isUnavailable,
        )
    }

    private fun createFeedManga(mangaId: Long = 100L): FeedManga {
        return FeedManga(
            mangaId = mangaId,
            mangaTitle = "Test Manga",
            date = 0L,
            artwork = Artwork(mangaId = mangaId),
            chapters = emptyList(),
        )
    }

    private fun createMockDownload(
        chapterId: Long,
        mangaId: Long = 100L,
        sourceName: String = "MangaDex",
        status: Download.State = Download.State.QUEUE,
        progress: Int = 0,
    ): Download {
        val simpleChapter = createSimpleChapter(chapterId)
        val simpleManga = SimpleManga(id = mangaId, title = "Manga $mangaId")
        val mockSource = mockk<HttpSource>()
        every { mockSource.name } returns sourceName
        val download = mockk<Download>(relaxed = true)
        every { download.chapterItem } returns simpleChapter
        every { download.mangaItem } returns simpleManga
        every { download.source } returns mockSource
        every { download.status } returns status
        every { download.progress } returns progress
        return download
    }

    @Nested
    inner class QueueObservation {

        @Test
        fun `given queueState emissions when debounced then updates uiModel and statusFlow`() =
            runTest(testDispatcher) {
                // Given
                val download = createMockDownload(chapterId = 10L)
                queueStateFlow.value = listOf(download)
                val controller = createController()
                advanceTimeBy(150)
                advanceUntilIdle()

                // Then: initial queue observed
                controller.state.value.downloadScreenUiModel.totalDownloadsCount shouldBe 1

                // When: statusFlow emits DOWNLOADED
                val completedDownload =
                    createMockDownload(
                        chapterId = 10L,
                        status = Download.State.DOWNLOADED,
                        progress = 100,
                    )
                statusFlow.emit(completedDownload)
                advanceUntilIdle()

                // Then
                downloadChanges shouldContainExactly listOf(10L to completedDownload)
                controller.state.value.downloadScreenUiModel.totalDownloadsCount shouldBe 0
            }
    }

    @Nested
    inner class DownloadValidationAndActions {

        @Test
        fun `given unsupported scanlator when downloadChapter is called then emits event and skips`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val unsupportedGroup = MdConstants.UnsupportedOfficialGroupList.first()
                val chapterItem =
                    ChapterItem(chapter = createSimpleChapter(1L, scanlator = unsupportedGroup))

                // When
                controller.downloadChapter(chapterItem, createFeedManga(), DownloadAction.Download)
                advanceUntilIdle()

                // Then
                uiEvents shouldContainExactly
                    listOf(
                        UiText.StringResource(
                            R.string.scanlator_not_supported_try_webview,
                            unsupportedGroup,
                        ),
                    )
                coVerify(exactly = 0) { mockFeedRepository.downloadChapter(any(), any(), any()) }
            }

        @Test
        fun `given unavailable chapter when downloadChapter is called then emits event and skips`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val chapterItem =
                    ChapterItem(chapter = createSimpleChapter(2L, isUnavailable = true))

                // When
                controller.downloadChapter(chapterItem, createFeedManga(), DownloadAction.Download)
                advanceUntilIdle()

                // Then
                uiEvents shouldContainExactly
                    listOf(UiText.StringResource(R.string.chapter_not_available))
                coVerify(exactly = 0) { mockFeedRepository.downloadChapter(any(), any(), any()) }
            }

        @Test
        fun `given Cancel on unavailable chapter when downloadChapter then skips validation`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val chapterItem =
                    ChapterItem(chapter = createSimpleChapter(3L, isUnavailable = true))

                // When
                controller.downloadChapter(chapterItem, createFeedManga(), DownloadAction.Cancel)
                advanceUntilIdle()

                // Then
                uiEvents shouldBe emptyList()
                coVerify(exactly = 1) {
                    mockFeedRepository.downloadChapter(any(), chapterItem, DownloadAction.Cancel)
                }
                downloadChanges shouldContainExactly listOf(3L to null)
            }
    }

    @Nested
    inner class RowAndQueueActions {

        @Test
        fun `given queued downloads when row, source, and clear actions run then manager handles each`() =
            runTest(testDispatcher) {
                // Given
                val d1 = createMockDownload(chapterId = 1L, mangaId = 10L, sourceName = "MangaDex")
                val d2 = createMockDownload(chapterId = 2L, mangaId = 20L, sourceName = "Other")
                queueStateFlow.value = listOf(d1, d2)
                val controller = createController()
                advanceTimeBy(150)
                advanceUntilIdle()

                // When: DeleteDownload from _rawDownloads
                controller.onDownloadRowAction(DownloadRowAction.DeleteDownload(1L))
                // When: CancelSeries
                controller.onDownloadRowAction(DownloadRowAction.CancelSeries(20L))
                // When: cancelDownloadSource
                controller.cancelDownloadSource("MangaDex")
                // When: clearDownloadQueue
                controller.clearDownloadQueue()
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) {
                    mockDownloadManager.deletePendingDownloadsItems(
                        match<List<DownloadItem>> {
                            it.map { item -> item.chapterItem.chapter.id } == listOf(1L)
                        },
                    )
                }
                coVerify(exactly = 1) { mockDownloadManager.deletePendingDownloads(listOf(d2)) }
                coVerify(exactly = 1) { mockDownloadManager.deletePendingDownloads(listOf(d1)) }
                coVerify(exactly = 1) { mockDownloadManager.clearQueue() }
            }

        @Test
        fun `given downloader state when toggles are called then states and manager update`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val meteredNetwork = mockk<NetworkState>(relaxed = true)
                every { meteredNetwork.isUnmetered } returns false
                networkStateFlow.value = meteredNetwork
                every { mockDownloadManager.isRunning } returns false andThen true

                // When: toggleDownloader when paused -> starts; when running -> pauses
                controller.toggleDownloader()
                controller.toggleDownloader()
                controller.toggleShowingDownloads()
                controller.toggleDownloadOnUnmetered()
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockDownloadManager.startDownloads() }
                coVerify(exactly = 1) { mockDownloadManager.pauseDownloads() }
                controller.state.value.showingDownloads shouldBe true
                controller.state.value.downloadOnlyOnUnmetered shouldBe true
                controller.state.value.downloaderStatus shouldBe DownloaderStatus.NetworkPaused
            }
    }
}

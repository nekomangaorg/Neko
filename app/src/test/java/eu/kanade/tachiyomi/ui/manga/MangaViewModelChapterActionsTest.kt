package eu.kanade.tachiyomi.ui.manga

import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.ArtworkImpl
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.launchConfirmed
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.SimpleManga
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.presentation.components.ChapterDownloadState
import org.nekomanga.presentation.components.ChapterUiAction
import org.nekomanga.presentation.components.UiText
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.chapters.MarkChapterUseCase
import org.nekomanga.usecases.chapters.MarkPreviousChaptersUseCase
import org.nekomanga.usecases.chapters.OpenChapterUseCase
import org.nekomanga.usecases.chapters.OpenChapterUseCase.OpenResult
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase.DownloadEligibility
import org.nekomanga.usecases.manga.BlockScanlator
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import org.nekomanga.usecases.tracking.TrackUseCases
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class MangaViewModelChapterActionsTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val mangaFlow = MutableStateFlow<Manga?>(null)
    private val chaptersFlow = MutableSharedFlow<List<Chapter>>(replay = 1)
    private val downloadStatusFlow = MutableSharedFlow<Download>()
    private val downloadProgressFlow = MutableSharedFlow<Download>()
    private val downloadQueueState = MutableStateFlow<List<Download>>(emptyList())

    private val preferences: PreferencesHelper = mockk(relaxed = true)
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val historyRepository: HistoryRepository = mockk(relaxed = true)
    private val artworkRepository: ArtworkRepository = mockk(relaxed = true)
    private val trackRepository: TrackRepository = mockk(relaxed = true)
    private val mergeMangaRepository: MergeMangaRepository = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private val chapterItemFilter: ChapterItemFilter = mockk(relaxed = true)
    private val sourceManager: SourceManager = mockk(relaxed = true)
    private val mangaDexSource: MangaDex = mockk(relaxed = true)

    private val openChapterUseCase: OpenChapterUseCase = mockk()
    private val markChapterUseCase: MarkChapterUseCase = mockk(relaxed = true)
    private val markPreviousChaptersUseCase: MarkPreviousChaptersUseCase = mockk()
    private val validateChapterDownloadUseCase: ValidateChapterDownloadUseCase = mockk()
    private val blockScanlatorUseCase: BlockScanlator = mockk(relaxed = true)

    private val chapterUseCases: ChapterUseCases = mockk(relaxed = true)
    private val categoryUseCases: CategoryUseCases = mockk(relaxed = true)
    private val mangaUseCases: MangaUseCases = mockk(relaxed = true)
    private val trackUseCases: TrackUseCases = mockk(relaxed = true)
    private val snackbarManager = AppSnackbarManager()

    @BeforeEach
    fun setUp() {
        stubDispatchers()
        stubFlowAndUseCases()
        registerInjektDependencies()
    }

    private fun stubDispatchers() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher
        mockkStatic(::launchConfirmed)
        every { launchConfirmed(any()) } answers
            {
                CoroutineScope(mainDispatcherExtension.testDispatcher).launch(block = firstArg())
            }
    }

    private fun stubFlowAndUseCases() {
        coEvery { mangaRepository.getMangaById(MANGA_ID) } answers { mangaFlow.value }
        every { mangaRepository.observeMangaById(MANGA_ID) } returns mangaFlow
        every { chapterRepository.observeChaptersForManga(MANGA_ID) } returns chaptersFlow
        every { historyRepository.observeHistoryByMangaId(MANGA_ID) } returns
            MutableStateFlow<List<History>>(emptyList())
        every { artworkRepository.observeArtworkByMangaId(MANGA_ID) } returns
            MutableStateFlow<List<ArtworkImpl>>(emptyList())
        every { trackRepository.observeTracksForManga(MANGA_ID) } returns
            MutableStateFlow<List<Track>>(emptyList())
        every { mergeMangaRepository.observeMergeMangaList(MANGA_ID) } returns
            MutableStateFlow<List<MergeMangaImpl>>(emptyList())
        every { categoryUseCases.getCategories.observe() } returns
            MutableStateFlow<List<CategoryItem>>(emptyList())
        every { categoryUseCases.getCategories.observeCategoriesForManga(MANGA_ID) } returns
            MutableStateFlow<List<CategoryItem>>(emptyList())

        every { downloadManager.queueState } returns downloadQueueState
        every { downloadManager.statusFlow() } returns downloadStatusFlow
        every { downloadManager.progressFlow() } returns downloadProgressFlow
        every { downloadManager.getDownloadCount(any()) } returns 0
        every { downloadManager.networkStateFlow() } returns
            flowOf(NetworkState(isConnected = false, isValidated = false, isUnmetered = false))

        every { chapterItemFilter.filterChapters(any(), any()) } answers { firstArg() }
        every { chapterUseCases.openChapter } returns openChapterUseCase
        every { chapterUseCases.markChapters } returns markChapterUseCase
        every { chapterUseCases.markPreviousChapters } returns markPreviousChaptersUseCase
        every { chapterUseCases.validateChapterDownload } returns validateChapterDownloadUseCase
        every { chapterUseCases.validateChapterNotBlocked(any(), any(), any(), any()) } returns true
        every { mangaUseCases.blockScanlator } returns blockScanlatorUseCase
        every { sourceManager.mangaDex } returns mangaDexSource
    }

    private fun registerInjektDependencies() {
        val trackManager: TrackManager = mockk(relaxed = true)
        every { trackManager.services } returns hashMapOf()

        Injekt.addSingleton(preferences)
        Injekt.addSingleton(mockk<GetDateFormatUseCase>(relaxed = true))
        Injekt.addSingleton(MangaDexPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(LibraryPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(SecurityPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(MangaDetailsPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(mockk<CoverCache>(relaxed = true))
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(mockk<MangaAggregateRepository>(relaxed = true))
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(artworkRepository)
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(historyRepository)
        Injekt.addSingleton(trackRepository)
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(snackbarManager)
        Injekt.addSingleton(chapterItemFilter)
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(mockk<MangaDexLoginHelper>(relaxed = true))
        Injekt.addSingleton(mockk<StatusHandler>(relaxed = true))
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(mockk<MangaUpdateCoordinator>(relaxed = true))
        Injekt.addSingleton(mockk<StorageManager>(relaxed = true))
        Injekt.addSingleton(chapterUseCases)
        Injekt.addSingleton(trackUseCases)
        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(mangaUseCases)
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given available chapter when ChapterUiAction Open runs then emits OpenReader event`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(id = 101L)
            coEvery { openChapterUseCase(MANGA_ID, 101L) } returns
                OpenResult.Success(manga, chapter)
            val viewModel = createViewModel(manga, listOf(chapter))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.onChapterUiAction(ChapterUiAction.Open(chapterId = 101L))
            advanceUntilIdle()

            // Then
            events shouldContainExactly listOf(MangaUiEvent.OpenReader(manga, chapter))
        }

    @Test
    fun `given unsupported scanlator when ChapterUiAction Open runs then emits scanlator ShowNotice event`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(id = 101L, scanlator = "Tapas")
            coEvery { openChapterUseCase(MANGA_ID, 101L) } returns
                OpenResult.UnsupportedScanlator("Tapas")
            val viewModel = createViewModel(manga, listOf(chapter))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.onChapterUiAction(ChapterUiAction.Open(chapterId = 101L))
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(
                            R.string.scanlator_not_supported_try_webview,
                            "Tapas",
                        ),
                    ),
                )
        }

    @Test
    fun `given unavailable chapter when ChapterUiAction Open runs then emits chapter_not_available ShowNotice event`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(id = 101L, isUnavailable = true)
            coEvery { openChapterUseCase(MANGA_ID, 101L) } returns OpenResult.ChapterUnavailable
            val viewModel = createViewModel(manga, listOf(chapter))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.onChapterUiAction(ChapterUiAction.Open(chapterId = 101L))
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
        }

    @Test
    fun `given in-flight openChapter job when second openChapter arrives then duplicate tap is ignored`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val firstChapter = createChapter(id = 101L, uuid = "uuid-101")
            val secondChapter = createChapter(id = 102L, uuid = "uuid-102")
            val gate = CompletableDeferred<OpenResult>()
            coEvery { openChapterUseCase(MANGA_ID, 101L) } coAnswers { gate.await() }
            coEvery { openChapterUseCase(MANGA_ID, 102L) } returns
                OpenResult.Success(manga, secondChapter)

            val viewModel = createViewModel(manga, listOf(firstChapter, secondChapter))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.openChapter(101L)
            testScheduler.runCurrent()
            viewModel.openChapter(102L)
            gate.complete(OpenResult.Success(manga, firstChapter))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { openChapterUseCase(MANGA_ID, 101L) }
            coVerify(exactly = 0) { openChapterUseCase(MANGA_ID, 102L) }
            events shouldContainExactly listOf(MangaUiEvent.OpenReader(manga, firstChapter))
        }

    @Test
    fun `given unread chapter and all-read chapters when openNextUnreadChapter runs then opens next unread or no-ops`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val readChapter =
                createChapter(id = 101L, uuid = "uuid-101", read = true, smartOrder = 2)
            val unreadChapter =
                createChapter(id = 102L, uuid = "uuid-102", read = false, smartOrder = 1)
            coEvery { openChapterUseCase(MANGA_ID, 102L) } returns
                OpenResult.Success(manga, unreadChapter)
            val viewModel = createViewModel(manga, listOf(readChapter, unreadChapter))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.openNextUnreadChapter()
            advanceUntilIdle()

            // Then
            events shouldContainExactly listOf(MangaUiEvent.OpenReader(manga, unreadChapter))

            // Given all chapters become read
            chaptersFlow.tryEmit(
                listOf(
                    readChapter,
                    createChapter(id = 102L, uuid = "uuid-102", read = true, smartOrder = 1),
                ),
            )
            advanceUntilIdle()

            // When
            viewModel.openNextUnreadChapter()
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { openChapterUseCase(any(), any()) }
        }

    @Test
    fun `given Bookmark and MarkRead actions when onChapterUiAction runs then delegates matching ChapterItem to markChapters`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(id = 101L)
            val viewModel = createViewModel(manga, listOf(chapter))

            // When
            viewModel.onChapterUiAction(
                ChapterUiAction.Bookmark(chapterId = 101L, bookmarked = true),
            )
            viewModel.onChapterUiAction(ChapterUiAction.MarkRead(chapterId = 101L, read = true))
            viewModel.onChapterUiAction(ChapterUiAction.MarkRead(chapterId = 999L, read = false))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                markChapterUseCase(
                    match { it is ChapterMarkActions.Bookmark && it.canUndo },
                    match { it.size == 1 && it[0].chapter.id == 101L },
                )
            }
            coVerify(exactly = 1) {
                markChapterUseCase(
                    match { it is ChapterMarkActions.Read && it.canUndo },
                    match { it.size == 1 && it[0].chapter.id == 101L },
                )
            }
            coVerify(exactly = 2) { markChapterUseCase(any(), any()) }
        }

    @Test
    fun `given single chapter Download action when unsupported or unavailable or eligible then emits notice or starts download`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val unsupported =
                createChapter(id = 101L, uuid = "uuid-101", scanlator = "Kodansha USA")
            val unavailable = createChapter(id = 102L, uuid = "uuid-102", isUnavailable = true)
            val eligible = createChapter(id = 103L, uuid = "uuid-103", scanlator = "Fan Scans")

            every { validateChapterDownloadUseCase("Kodansha USA", false) } returns
                DownloadEligibility.UnsupportedGroup("Kodansha USA")
            every { validateChapterDownloadUseCase("Fan Scans", true) } returns
                DownloadEligibility.Unavailable
            every { validateChapterDownloadUseCase("Fan Scans", false) } returns
                DownloadEligibility.Eligible

            val viewModel = createViewModel(manga, listOf(unsupported, unavailable, eligible))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.onChapterUiAction(
                ChapterUiAction.Download(chapterId = 101L, action = DownloadAction.Download),
            )
            viewModel.onChapterUiAction(
                ChapterUiAction.Download(
                    chapterId = 102L,
                    action = DownloadAction.ImmediateDownload,
                ),
            )
            viewModel.onChapterUiAction(
                ChapterUiAction.Download(chapterId = 103L, action = DownloadAction.Download),
            )
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(
                            R.string.scanlator_not_supported_try_webview,
                            "Kodansha USA",
                        ),
                    ),
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
            coVerify(exactly = 0) { downloadManager.startDownloadNow(any()) }
            verify(exactly = 1) {
                downloadManager.downloadChapters(
                    any(),
                    match { it.size == 1 && it[0].id == 103L },
                    any(),
                )
            }
        }

    @Test
    fun `given OpenInBrowser action when chapter is available unavailable or url resolution fails then emits OpenWebView or ShowNotice`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val available =
                createChapter(id = 101L, uuid = "uuid-101", name = "Ch. 1", isUnavailable = false)
            val unavailable =
                createChapter(id = 102L, uuid = "uuid-102", name = "Ch. 2", isUnavailable = true)
            val broken =
                createChapter(id = 103L, uuid = "uuid-103", name = "Ch. 3", isUnavailable = false)

            every {
                mangaDexSource.getChapterUrl(match { it.id == 101L })
            } returns "https://mangadex.org/chapter/uuid-101"
            every {
                mangaDexSource.getChapterUrl(match { it.id == 103L })
            } throws IllegalStateException("Malformed chapter URL")

            val viewModel = createViewModel(manga, listOf(available, unavailable, broken))
            val events = collectUiEvents(viewModel)

            // When
            viewModel.onChapterUiAction(ChapterUiAction.OpenInBrowser(chapterId = 101L))
            advanceUntilIdle()
            viewModel.onChapterUiAction(ChapterUiAction.OpenInBrowser(chapterId = 102L))
            advanceUntilIdle()
            viewModel.onChapterUiAction(ChapterUiAction.OpenInBrowser(chapterId = 103L))
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(
                    MangaUiEvent.OpenWebView(
                        url = "https://mangadex.org/chapter/uuid-101",
                        title = "Ch. 1",
                    ),
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
        }

    @Test
    fun `given BlockScanlator and MarkPrevious actions when searching vs browsing then routes to blockScanlator and uses active or search list`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val first =
                createChapter(
                    id = 101L,
                    uuid = "uuid-101",
                    name = "Ch. 1 - Prologue",
                    smartOrder = 2,
                )
            val second =
                createChapter(
                    id = 102L,
                    uuid = "uuid-102",
                    name = "Ch. 2 - Finale",
                    smartOrder = 1,
                )
            every { markPreviousChaptersUseCase(any(), any(), any()) } returns null
            val viewModel = createViewModel(manga, listOf(first, second))

            // When browsing normally
            viewModel.onChapterUiAction(
                ChapterUiAction.BlockScanlator(
                    type = MangaConstants.BlockType.Group,
                    scanlator = "Spam Scans",
                ),
            )
            viewModel.onChapterUiAction(
                ChapterUiAction.MarkPrevious(chapterId = 102L, read = true),
            )
            advanceUntilIdle()

            // When searching
            viewModel.onSearch("Finale")
            advanceUntilIdle()
            viewModel.onChapterUiAction(
                ChapterUiAction.MarkPrevious(chapterId = 102L, read = false),
            )
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                blockScanlatorUseCase.block(
                    MangaConstants.BlockType.Group,
                    "Spam Scans",
                    any(),
                )
            }
            verify(exactly = 1) {
                markPreviousChaptersUseCase(
                    match { it.chapter.id == 102L },
                    match { list -> list.map { it.chapter.id } == listOf(101L, 102L) },
                    true,
                )
            }
            verify(exactly = 1) {
                markPreviousChaptersUseCase(
                    match { it.chapter.id == 102L },
                    match { list -> list.map { it.chapter.id } == listOf(102L) },
                    false,
                )
            }
        }

    @Test
    fun `given active search query when onSearch chapters update and download status changes then syncs activeChapterRows and searchChapterRows`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga = createManga()
            val prologue =
                createChapter(
                    id = 101L,
                    uuid = "uuid-101",
                    name = "Ch. 1",
                    chapterTitle = "Quiet Beginning",
                    scanlator = "Alpha Scans",
                    chapterNumber = 1.0f,
                    smartOrder = 2,
                )
            val finale =
                createChapter(
                    id = 102L,
                    uuid = "uuid-102",
                    name = "Ch. 2",
                    chapterTitle = "Grand Finale",
                    scanlator = "Omega Team",
                    chapterNumber = 2.5f,
                    read = false,
                    smartOrder = 1,
                )
            val viewModel = createViewModel(manga, listOf(prologue, finale))

            // Initial active rows are mapped
            viewModel.mangaDetailScreenState.value.chapters.activeChapterRows.map {
                it.id to it.formattedChapterNumber
            } shouldContainExactly listOf(101L to "1", 102L to "2.5")

            // When searching case-insensitively
            viewModel.onSearch("finale")
            advanceUntilIdle()

            // Then search state and mapped rows match
            val searchingGeneral = viewModel.mangaDetailScreenState.value.general
            searchingGeneral.isSearching shouldBe true
            searchingGeneral.searchChapters.map { it.chapter.id } shouldContainExactly listOf(102L)
            searchingGeneral.searchChapterRows.map { it.id } shouldContainExactly listOf(102L)
            searchingGeneral.searchChapterRows[0].isRead shouldBe false

            // When DB emits updated read state while search remains active
            val readFinale =
                createChapter(
                    id = 102L,
                    uuid = "uuid-102",
                    name = "Ch. 2",
                    chapterTitle = "Grand Finale",
                    scanlator = "Omega Team",
                    chapterNumber = 2.5f,
                    read = true,
                    smartOrder = 1,
                )
            chaptersFlow.tryEmit(listOf(prologue, readFinale))
            advanceUntilIdle()

            // Then both activeChapterRows and searchChapterRows reflect updated read flag
            viewModel.mangaDetailScreenState.value.chapters.activeChapterRows
                .first { it.id == 102L }
                .isRead shouldBe true
            viewModel.mangaDetailScreenState.value.general.searchChapterRows
                .single()
                .isRead shouldBe true

            // When download status emits DOWNLOADING with progress 65
            val downloadingUpdate =
                Download(
                        source = mockk<HttpSource>(relaxed = true),
                        mangaItem = SimpleManga(title = "Test Manga", id = MANGA_ID),
                        chapterItem = readFinale.toSimpleChapter()!!,
                    )
                    .apply {
                        pages = listOf(Page(index = 0).apply { progress = 65 })
                        status = Download.State.DOWNLOADING
                    }
            downloadStatusFlow.emit(downloadingUpdate)
            advanceUntilIdle()

            // Then both activeChapterRows and searchChapterRows update downloadState and progress
            val activeRowDownloading =
                viewModel.mangaDetailScreenState.value.chapters.activeChapterRows.first {
                    it.id == 102L
                }
            val searchRowDownloading =
                viewModel.mangaDetailScreenState.value.general.searchChapterRows.single()
            activeRowDownloading.downloadState shouldBe ChapterDownloadState.Downloading
            activeRowDownloading.downloadProgress shouldBe 65
            searchRowDownloading.downloadState shouldBe ChapterDownloadState.Downloading
            searchRowDownloading.downloadProgress shouldBe 65

            // When deleting the chapter download
            val itemToDelete =
                ChapterItem(
                    chapter = readFinale.toSimpleChapter()!!,
                    downloadState = Download.State.DOWNLOADED,
                )
            viewModel.deleteChapters(listOf(itemToDelete))
            advanceUntilIdle()

            // Then both activeChapterRows and searchChapterRows reset downloadState to None
            viewModel.mangaDetailScreenState.value.chapters.activeChapterRows
                .first { it.id == 102L }
                .downloadState shouldBe ChapterDownloadState.None
            viewModel.mangaDetailScreenState.value.general.searchChapterRows
                .single()
                .downloadState shouldBe ChapterDownloadState.None

            // When clearing search with null
            viewModel.onSearch(null)
            advanceUntilIdle()

            // Then search is deactivated and lists are empty
            val clearedGeneral = viewModel.mangaDetailScreenState.value.general
            clearedGeneral.isSearching shouldBe false
            clearedGeneral.searchChapters.shouldBeEmpty()
            clearedGeneral.searchChapterRows.shouldBeEmpty()
        }

    private fun TestScope.createViewModel(
        manga: Manga,
        chapters: List<Chapter>,
    ): MangaViewModel {
        mangaFlow.value = manga
        chaptersFlow.tryEmit(chapters)
        return MangaViewModel(MANGA_ID).also { advanceUntilIdle() }
    }

    private fun TestScope.collectUiEvents(viewModel: MangaViewModel): MutableList<MangaUiEvent> {
        val events = mutableListOf<MangaUiEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiEvents.toList(events)
        }
        return events
    }

    private fun createManga(): Manga =
        Manga.create("/title/$MANGA_UUID", "Test Manga").apply {
            id = MANGA_ID
            initialized = true
            favorite = true
        }

    private fun createChapter(
        id: Long,
        uuid: String = "chapter-$id",
        name: String = "Chapter $id",
        chapterTitle: String = name,
        scanlator: String = "Fan Scans",
        chapterNumber: Float = 1.0f,
        read: Boolean = false,
        isUnavailable: Boolean = false,
        smartOrder: Int = 0,
    ): Chapter =
        Chapter.create().apply {
            this.id = id
            this.manga_id = MANGA_ID
            this.url = "/chapter/$uuid"
            this.name = name
            this.chapter_title = chapterTitle
            this.mangadex_chapter_id = uuid
            this.scanlator = scanlator
            this.chapter_number = chapterNumber
            this.read = read
            this.isUnavailable = isUnavailable
            this.smart_order = smartOrder
        }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
    }
}

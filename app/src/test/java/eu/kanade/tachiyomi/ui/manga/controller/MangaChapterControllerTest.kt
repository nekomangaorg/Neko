package eu.kanade.tachiyomi.ui.manga.controller

import android.content.Context
import androidx.compose.ui.state.ToggleableState
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants.ChapterDisplayOptions
import eu.kanade.tachiyomi.ui.manga.MangaConstants.ChapterDisplayType
import eu.kanade.tachiyomi.ui.manga.MangaConstants.LanguageOption
import eu.kanade.tachiyomi.ui.manga.MangaConstants.ScanlatorOption
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SetGlobal
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SortOption
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SortType
import eu.kanade.tachiyomi.ui.manga.MangaConstants.applyToManga
import eu.kanade.tachiyomi.ui.manga.MangaUiEvent
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
import eu.kanade.tachiyomi.util.manga.toSimpleManga
import eu.kanade.tachiyomi.util.system.launchConfirmed
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.details.SortState
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.manga.toManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.components.ChapterDownloadState
import org.nekomanga.presentation.components.UiText
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.chapters.CalculateChapterFilterUseCase
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.chapters.OpenChapterUseCase
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.manga.BlockScanlator
import org.nekomanga.usecases.manga.MangaUseCases
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class MangaChapterControllerTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val mangaFlow =
        MutableStateFlow(
            MangaItem(
                id = MANGA_ID,
                url = "/manga/uuid-1",
                title = "Test Manga",
                initialized = true,
            ),
        )
    private val dbChaptersFlow = MutableStateFlow<List<Chapter>>(emptyList())
    private val downloadStatusFlow = MutableSharedFlow<Download>()
    private val downloadProgressFlow = MutableSharedFlow<Download>()
    private val downloadQueueState = MutableStateFlow<List<Download>>(emptyList())

    private val context: Context = mockk(relaxed = true)
    private val preferences: PreferencesHelper = mockk(relaxed = true)
    private val mangaDexPreferences = MangaDexPreferences(InMemoryPreferenceStore())
    private val libraryPreferences = LibraryPreferences(InMemoryPreferenceStore())
    private val mangaDetailsPreferences = MangaDetailsPreferences(InMemoryPreferenceStore())
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private lateinit var chapterItemFilter: ChapterItemFilter
    private val sourceManager: SourceManager = mockk(relaxed = true)
    private val mangaDexSource: MangaDex = mockk(relaxed = true)
    private val loginHelper: MangaDexLoginHelper = mockk(relaxed = true)
    private val statusHandler: StatusHandler = mockk(relaxed = true)
    private val appSnackbarManager: AppSnackbarManager = mockk(relaxed = true)

    private val openChapter: OpenChapterUseCase = mockk()
    private val validateChapterDownload: ValidateChapterDownloadUseCase = mockk()
    private val blockScanlator: BlockScanlator = mockk(relaxed = true)

    private lateinit var chapterUseCases: ChapterUseCases
    private val mangaUseCases: MangaUseCases = mockk(relaxed = true)

    private var onlineStatus = true
    private var inLibraryStatus = true
    private val refreshingHistory = mutableListOf<Boolean>()
    private val emittedEvents = mutableListOf<MangaUiEvent>()
    private val controllerScopes = mutableListOf<CoroutineScope>()

    @BeforeEach
    fun setUp() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher
        mockkStatic(::launchConfirmed)
        every { launchConfirmed(any()) } answers
            {
                CoroutineScope(mainDispatcherExtension.testDispatcher).launch(block = firstArg())
            }

        Injekt.addSingleton(mockk<TrackManager>(relaxed = true))
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(mangaDetailsPreferences)
        chapterItemFilter =
            ChapterItemFilter(
                preferences = preferences,
                mangaDexPreferences = mangaDexPreferences,
                libraryPreferences = libraryPreferences,
                readerPreferences = ReaderPreferences(InMemoryPreferenceStore()),
                mangaDetailsPreferences = mangaDetailsPreferences,
                downloadManager = downloadManager,
            )

        every { preferences.context } returns context
        every { context.getString(R.string.comments) } returns "Comments"
        every { preferences.removeAfterMarkedAsRead() } returns
            mockk { every { get() } returns false }
        every { preferences.deleteRemovedChapters() } returns mockk { every { get() } returns 0 }

        every { chapterRepository.observeChaptersForManga(MANGA_ID) } returns dbChaptersFlow
        every { downloadManager.statusFlow() } returns downloadStatusFlow
        every { downloadManager.progressFlow() } returns downloadProgressFlow
        every { downloadManager.queueState } returns downloadQueueState
        every { downloadManager.getDownloadCount(any()) } returns 0
        every { downloadManager.isChapterDownloaded(any(), any()) } returns false
        every { sourceManager.mangaDex } returns mangaDexSource

        chapterUseCases =
            ChapterUseCases(
                chapterRepository = chapterRepository,
                statusHandler = statusHandler,
                mangaDexPreferences = mangaDexPreferences,
                calculateChapterFilter = CalculateChapterFilterUseCase(),
                validateChapterDownload = validateChapterDownload,
                openChapter = openChapter,
            )
        every { mangaUseCases.blockScanlator } returns blockScanlator
    }

    @AfterEach
    fun tearDown() {
        controllerScopes.forEach { it.cancel() }
        controllerScopes.clear()
        refreshingHistory.clear()
        emittedEvents.clear()
        unmockkAll()
    }

    private fun createController(): MangaChapterControllerImpl {
        val scope = CoroutineScope(SupervisorJob() + mainDispatcherExtension.testDispatcher)
        controllerScopes += scope
        return MangaChapterControllerImpl(
            mangaId = MANGA_ID,
            scope = scope,
            mangaFlow = mangaFlow,
            isOnline = { onlineStatus },
            isInLibrary = { inLibraryStatus },
            onAddToLibrary = {},
            getSnackbarColor = { null },
            emitUiEvent = { emittedEvents += it },
            setRefreshing = { refreshingHistory += it },
            preferences = preferences,
            mangaDexPreferences = mangaDexPreferences,
            libraryPreferences = libraryPreferences,
            mangaDetailsPreferences = mangaDetailsPreferences,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
            downloadManager = downloadManager,
            chapterItemFilter = chapterItemFilter,
            sourceManager = sourceManager,
            loginHelper = loginHelper,
            statusHandler = statusHandler,
            chapterUseCases = chapterUseCases,
            mangaUseCases = mangaUseCases,
            appSnackbarManager = appSnackbarManager,
        )
    }

    private fun createDbChapter(
        id: Long,
        name: String,
        chapterNumber: Float,
        scanlator: String = "Group A",
        language: String = "en",
        chapterTitle: String = "",
        mangaDexChapterId: String = "md-$id",
    ): Chapter {
        return ChapterImpl().apply {
            this.id = id
            this.manga_id = MANGA_ID
            this.url = "/chapter/$id"
            this.name = name
            this.chapter_number = chapterNumber
            this.scanlator = scanlator
            this.language = language
            this.chapter_title = chapterTitle
            this.mangadex_chapter_id = mangaDexChapterId
            this.source_order = id.toInt()
            this.smart_order = id.toInt()
        }
    }

    private fun createDownload(
        chapterItem: ChapterItem,
        status: Download.State,
        progress: Int = 0,
    ): Download {
        val download = mockk<Download>(relaxed = true)
        every { download.mangaItem } returns mangaFlow.value.toManga().toSimpleManga()
        every { download.chapterItem } returns chapterItem.chapter
        every { download.status } returns status
        every { download.progress } returns progress
        every { download.errorMessage } returns null
        return download
    }

    @Test
    fun `given filter and sort changes when forceGlobalSort and forceGlobalFilter are used then flags remain independent and setGlobalOption flushes`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val dbManga =
                Manga.create("/manga/uuid-1", "Test Manga", 1L).apply {
                    id = MANGA_ID
                    setFilterToLocal()
                    readFilter = Manga.CHAPTER_SHOW_UNREAD
                    SortOption(SortState.Ascending, SortType.UploadDate).applyToManga(this)
                }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            val controller = createController()
            advanceUntilIdle()

            // When: force global sort while keeping local filter
            controller.changeSortOption(null)
            // And hide chapter titles locally
            controller.changeFilterOption(
                ChapterDisplayOptions(ChapterDisplayType.HideTitles, ToggleableState.On),
            )
            advanceTimeBy(2100L)
            advanceUntilIdle()

            // Then: sort reset to global, filter stayed local with hideChapterTitles
            dbManga.usesLocalSort shouldBe false
            dbManga.usesLocalFilter shouldBe true
            dbManga.hideChapterTitles shouldBe true
            controller.state.value.chapterState.chapterFilter.hideChapterTitles shouldBe
                ToggleableState.On

            // When: force global filter while setting local sort
            controller.changeSortOption(SortOption(SortState.Ascending, SortType.SourceOrder))
            controller.changeFilterOption(null)
            advanceTimeBy(2100L)
            advanceUntilIdle()

            // Then: filter reset to global, sort became local
            dbManga.usesLocalFilter shouldBe false
            dbManga.usesLocalSort shouldBe true
            dbManga.sorting shouldBe Manga.CHAPTER_SORTING_SOURCE

            // When: setGlobalOption(Sort) saves to prefs, resets to global, and clears pending
            // persist
            controller.setGlobalOption(SetGlobal.Sort)
            advanceUntilIdle()

            // Then
            mangaDetailsPreferences.sortChapterOrder().get() shouldBe Manga.CHAPTER_SORTING_SOURCE
            mangaDetailsPreferences.chaptersDescAsDefault().get() shouldBe false
            dbManga.usesLocalSort shouldBe false
            coVerify(atLeast = 1) { mangaRepository.updateChapterFlags(dbManga) }

            // Advancing time after setGlobalOption must NOT re-persist cleared _mangaFilterState
            advanceTimeBy(2500L)
            advanceUntilIdle()
            dbManga.usesLocalSort shouldBe false
        }

    @Test
    fun `given multiple scanlator and language toggles when called in sequence then toggles accumulate atomically and null clears`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val dbManga =
                Manga.create("/manga/uuid-1", "Test Manga", 1L).apply {
                    id = MANGA_ID
                    filtered_scanlators = null
                    filtered_language = null
                }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            val controller = createController()
            advanceUntilIdle()

            // When: toggle two scanlators and two languages in sequence
            controller.changeScanlatorOption(ScanlatorOption("Group A", disabled = true))
            controller.changeScanlatorOption(ScanlatorOption("Group B", disabled = true))
            controller.changeLanguageOption(LanguageOption("en", disabled = true))
            controller.changeLanguageOption(LanguageOption("fr", disabled = true))
            advanceTimeBy(2100L)
            advanceUntilIdle()

            // Then: both scanlators and both languages are persisted
            dbManga.filtered_scanlators?.contains("Group A") shouldBe true
            dbManga.filtered_scanlators?.contains("Group B") shouldBe true
            dbManga.filtered_language?.contains("en") shouldBe true
            dbManga.filtered_language?.contains("fr") shouldBe true

            // When: re-enable one and clear languages with null
            controller.changeScanlatorOption(ScanlatorOption("Group A", disabled = false))
            controller.changeLanguageOption(null)
            advanceTimeBy(2100L)
            advanceUntilIdle()

            // Then
            dbManga.filtered_scanlators?.contains("Group A") shouldBe false
            dbManga.filtered_scanlators?.contains("Group B") shouldBe true
            dbManga.filtered_language shouldBe null
        }

    @Test
    fun `given live download state when searching, querying, clearing search, and changing filter then live download overlay is preserved`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ch1 = createDbChapter(1L, "Ch. 1 Alpha", 1f, scanlator = "Group A")
            val ch2 = createDbChapter(2L, "Ch. 2 Beta", 2f, scanlator = "Group B")
            dbChaptersFlow.value = listOf(ch1, ch2)
            val controller = createController()
            advanceUntilIdle()

            val item1 =
                controller.state.value.chapterState.activeChapters.first { it.chapter.id == 1L }

            // When: emit live download progress
            downloadProgressFlow.emit(
                createDownload(item1, Download.State.DOWNLOADING, progress = 65),
            )
            advanceUntilIdle()

            // Then: activeChapters and rows reflect live download
            controller.state.value.chapterState.activeChapters
                .first { it.chapter.id == 1L }
                .let {
                    it.downloadState shouldBe Download.State.DOWNLOADING
                    it.downloadProgress shouldBe 65
                }
            controller.state.value.chapterState.activeChapterRows
                .first { it.id == 1L }
                .let {
                    it.downloadState shouldBe ChapterDownloadState.Downloading
                    it.downloadProgress shouldBe 65
                }

            // When: open search, update query, then clear search
            controller.onSearch("Alpha")
            advanceUntilIdle()
            controller.state.value.isSearching shouldBe true
            controller.state.value.searchChapters shouldHaveSize 1
            controller.state.value.searchChapters.first().downloadState shouldBe
                Download.State.DOWNLOADING
            controller.state.value.searchChapterRows.first().downloadProgress shouldBe 65

            controller.onSearch(null)
            advanceUntilIdle()
            controller.state.value.isSearching shouldBe false

            // When: change filter option (triggers snapshot recomputation)
            controller.changeFilterOption(
                ChapterDisplayOptions(ChapterDisplayType.HideTitles, ToggleableState.On),
            )
            advanceUntilIdle()

            // Then: live download state is still preserved
            controller.state.value.chapterState.activeChapters
                .first { it.chapter.id == 1L }
                .let {
                    it.downloadState shouldBe Download.State.DOWNLOADING
                    it.downloadProgress shouldBe 65
                }
        }

    @Test
    fun `given multiple downloaded chapters when deleteChapters is called then batched updateRemovedDownload resets all in state and search`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val dbManga = Manga.create("/manga/uuid-1", "Test Manga", 1L).apply { id = MANGA_ID }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            val ch1 = createDbChapter(1L, "Ch. 1", 1f)
            val ch2 = createDbChapter(2L, "Ch. 2", 2f)
            every { downloadManager.getDownloadCount(any()) } returns 2
            every { downloadManager.isChapterDownloaded(any(), any()) } returns true
            dbChaptersFlow.value = listOf(ch1, ch2)

            val controller = createController()
            advanceUntilIdle()
            controller.onSearch("Ch.")
            advanceUntilIdle()

            val items = controller.state.value.chapterState.allChapters
            items.all { it.isDownloaded } shouldBe true

            // When: delete first chapter (and second in one batch)
            controller.deleteChapters(items, isEverything = false, canUndo = false)
            advanceUntilIdle()

            // Then: all chapters and search chapters are reset to NOT_DOWNLOADED
            controller.state.value.chapterState.allChapters.all {
                it.downloadState == Download.State.NOT_DOWNLOADED
            } shouldBe true
            controller.state.value.chapterState.activeChapterRows.all {
                it.downloadState == ChapterDownloadState.None
            } shouldBe true
            controller.state.value.searchChapters.all {
                it.downloadState == Download.State.NOT_DOWNLOADED
            } shouldBe true
            controller.state.value.searchChapterRows.all {
                it.downloadState == ChapterDownloadState.None
            } shouldBe true
        }

    @Test
    fun `given unmerging with local chapters disabled when handleRemovedChapters runs then only merged chapters are deleted via toDbChapter`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val dbManga = Manga.create("/manga/uuid-1", "Test Manga", 1L).apply { id = MANGA_ID }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            libraryPreferences.enableLocalChapters().set(false)

            val normalCh = createDbChapter(1L, "Ch. 1", 1f, scanlator = "Group A")
            val mergedCh =
                createDbChapter(2L, "Ch. 2", 2f, scanlator = MergeType.Komga.scanlatorName)
            every { downloadManager.getDownloadCount(any()) } returns 2
            every { downloadManager.isChapterDownloaded(any(), any()) } returns true
            dbChaptersFlow.value = listOf(normalCh, mergedCh)

            val controller = createController()
            advanceUntilIdle()

            // When
            controller.handleRemovedChapters(listOf(1L, 2L), isUnmerging = true)
            advanceUntilIdle()

            // Then: only mergedCh (id = 2L) is deleted from downloadManager and chapterRepository
            coVerify(exactly = 1) {
                downloadManager.deleteChapters(
                    dbManga,
                    match { it.size == 1 && it.first().id == 2L },
                )
            }
            coVerify(exactly = 1) {
                chapterRepository.deleteChapters(match { it.size == 1 && it.first().id == 2L })
            }
        }

    @Test
    fun `given non-unmerging removed chapters when deleteRemovedChapters is 0 then removedChapters is populated and clearRemovedChapters resets it`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ch1 = createDbChapter(1L, "Ch. 1", 1f)
            every { downloadManager.getDownloadCount(any()) } returns 1
            every { downloadManager.isChapterDownloaded(any(), any()) } returns true
            dbChaptersFlow.value = listOf(ch1)

            val controller = createController()
            advanceUntilIdle()

            // When
            controller.handleRemovedChapters(listOf(1L), isUnmerging = false)
            advanceUntilIdle()

            // Then
            controller.state.value.removedChapters shouldHaveSize 1
            controller.state.value.removedChapters.first().chapter.id shouldBe 1L

            // When
            controller.clearRemovedChapters()
            advanceUntilIdle()

            // Then
            controller.state.value.removedChapters.shouldBeEmpty()
        }

    @Test
    fun `given online and offline states when openComment runs then try-finally resets refreshing on success and failure`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()

            // Case 1: offline
            onlineStatus = false
            controller.openComment("md-1")
            advanceUntilIdle()
            refreshingHistory.shouldBeEmpty()
            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(
                    match { it.messageRes == R.string.no_network_connection },
                )
            }

            // Case 2: online + success
            onlineStatus = true
            coEvery { mangaDexSource.getChapterCommentId("md-1") } returns Ok("thread-99")
            controller.openComment("md-1")
            advanceUntilIdle()
            refreshingHistory shouldContainExactly listOf(true, false)
            emittedEvents shouldContainExactly
                listOf(
                    MangaUiEvent.OpenWebView(
                        url = "${MdConstants.forumUrl}thread-99",
                        title = "Comments",
                    ),
                )

            // Case 3: online + failure
            refreshingHistory.clear()
            emittedEvents.clear()
            coEvery { mangaDexSource.getChapterCommentId("md-2") } returns
                Err(ResultError.Generic("error"))
            controller.openComment("md-2")
            advanceUntilIdle()
            refreshingHistory shouldContainExactly listOf(true, false)
            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(
                    match { it.messageRes == R.string.comments_unavailable },
                )
            }
        }

    @Test
    fun `given chapters when onSearch is called with query and null then searchChapters filters by title, scanlator, or name`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ch1 =
                createDbChapter(1L, "Ch. 1", 1f, scanlator = "AlphaScans", chapterTitle = "Dawn")
            val ch2 =
                createDbChapter(2L, "Ch. 2", 2f, scanlator = "BetaScans", chapterTitle = "Dusk")
            dbChaptersFlow.value = listOf(ch1, ch2)

            val controller = createController()
            advanceUntilIdle()

            // When: search by chapterTitle
            controller.onSearch("dawn")
            advanceUntilIdle()

            // Then
            controller.state.value.isSearching shouldBe true
            controller.state.value.searchChapters.map { it.chapter.id } shouldContainExactly
                listOf(1L)

            // When: search by scanlator
            controller.onSearch("betascans")
            advanceUntilIdle()

            // Then
            controller.state.value.searchChapters.map { it.chapter.id } shouldContainExactly
                listOf(2L)

            // When: clear search
            controller.onSearch(null)
            advanceUntilIdle()

            // Then
            controller.state.value.isSearching shouldBe false
            controller.state.value.searchChapters.shouldBeEmpty()
            controller.state.value.searchChapterRows.shouldBeEmpty()
        }

    @Test
    fun `given sync read chapters fails with non-cancellation exception when syncChaptersReadStatus runs then error snackbar is emitted only after 3000ms delay`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            mangaDexPreferences.readingSync().set(true)
            onlineStatus = true
            every { loginHelper.isLoggedIn() } returns true
            val dbManga = Manga.create("/manga/uuid-1", "Test Manga", 1L).apply { id = MANGA_ID }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            coEvery { statusHandler.getReadChapterIds("uuid-1") } throws
                RuntimeException("Sync failed")

            val controller = createController()
            advanceUntilIdle()

            // When
            controller.syncChaptersReadStatus()
            advanceTimeBy(2999L)
            runCurrent()

            // Then: snackbar is not emitted before the 3000ms delay
            coVerify(exactly = 0) { appSnackbarManager.showSnackbar(any()) }

            // When: advance past the 3000ms delay
            advanceTimeBy(1L)
            advanceUntilIdle()

            // Then: error snackbar is emitted with the expected string resource and message
            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(
                    match {
                        it.messageRes == R.string.error_syncing_read_chapters_ &&
                            it.message == "Sync failed"
                    },
                )
            }
        }

    @ParameterizedTest(name = "volume={0}, chapterText={1} -> {2}")
    @CsvSource(
        "'13', 'Ch.69', 'Vol. 13 Ch.69'",
        "'Vol.13', 'Ch.69', 'Vol. 13 Ch.69'",
        "'Vol. 13', 'Ch.69', 'Vol. 13 Ch.69'",
        "'', 'Ch.5', 'Ch.5'",
        "'1', '', 'Vol. 1'",
        "'2', 'Vol. 2', 'Vol. 2'",
        "'3', 'Special  3', 'Special  3'",
        "'2', 'Christmas Special', 'Christmas Special'",
    )
    fun `given the volume and chapter text of a source when the next unread chapter is set then the button names the volume once`(
        volume: String,
        chapterText: String,
        expected: String,
    ) =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            dbChaptersFlow.value =
                listOf(
                    createDbChapter(1L, "Chapter name", 1f).apply {
                        vol = volume
                        chapter_txt = chapterText
                    },
                )

            // When
            val controller = createController()
            advanceUntilIdle()

            // Then
            val text = controller.state.value.chapterState.nextUnreadChapter.text
            (text as UiText.StringResource).args.toList() shouldBe listOf(expected)
        }

    companion object {
        private const val MANGA_ID = 1L
    }
}

package eu.kanade.tachiyomi.ui.manga

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.ArtworkImpl
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants.MangaShareEvent
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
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
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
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
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.icons.Numeric1BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric2BoxOutlineIcon
import org.nekomanga.presentation.screens.manga.HeaderActionId
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.category.GetCategoriesUseCase
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.manga.MangaSharePayload
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.manga.PrepareMangaSharePayloadUseCase
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import org.nekomanga.usecases.tracking.TrackUseCases
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class MangaViewModelShareAndHeaderTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    // MangaImpl.equals compares only url, so MutableSharedFlow avoids StateFlow dropping flag
    // updates (initialized, favorite) on rows with the same url.
    private var currentMangaRow: Manga? = null
    private val mangaRowFlow = MutableSharedFlow<Manga?>(replay = 1)
    private val chaptersFlow = MutableStateFlow<List<Chapter>>(emptyList())
    private val allCategoriesFlow = MutableStateFlow<List<CategoryItem>>(emptyList())
    private val mangaCategoriesFlow = MutableStateFlow<List<CategoryItem>>(emptyList())
    private val artworksFlow = MutableStateFlow<List<ArtworkImpl>>(emptyList())
    private val tracksFlow = MutableStateFlow<List<Track>>(emptyList())
    private val mergedFlow = MutableStateFlow<List<MergeMangaImpl>>(emptyList())
    private val historyFlow = MutableStateFlow<List<History>>(emptyList())

    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val artworkRepository: ArtworkRepository = mockk(relaxed = true)
    private val trackRepository: TrackRepository = mockk(relaxed = true)
    private val mergeMangaRepository: MergeMangaRepository = mockk(relaxed = true)
    private val historyRepository: HistoryRepository = mockk(relaxed = true)
    private val categoryUseCases: CategoryUseCases = mockk(relaxed = true)
    private val getCategoriesUseCase: GetCategoriesUseCase = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private val trackManager: TrackManager = mockk(relaxed = true)
    private val mangaUseCases: MangaUseCases = mockk(relaxed = true)
    private val prepareMangaSharePayload: PrepareMangaSharePayloadUseCase = mockk()
    private val mangaDexPreferences = MangaDexPreferences(InMemoryPreferenceStore())

    @BeforeEach
    fun setUp() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher

        coEvery { mangaRepository.getMangaById(MANGA_ID) } answers { currentMangaRow }
        every { mangaRepository.observeMangaById(MANGA_ID) } returns mangaRowFlow
        every { chapterRepository.observeChaptersForManga(MANGA_ID) } returns chaptersFlow
        every { categoryUseCases.getCategories } returns getCategoriesUseCase
        every { getCategoriesUseCase.observe() } returns allCategoriesFlow
        every { getCategoriesUseCase.observeCategoriesForManga(MANGA_ID) } returns
            mangaCategoriesFlow
        every { artworkRepository.observeArtworkByMangaId(MANGA_ID) } returns artworksFlow
        every { trackRepository.observeTracksForManga(MANGA_ID) } returns tracksFlow
        every { mergeMangaRepository.observeMergeMangaList(MANGA_ID) } returns mergedFlow
        every { historyRepository.observeHistoryByMangaId(MANGA_ID) } returns historyFlow
        every { downloadManager.queueState } returns MutableStateFlow(emptyList())
        every { trackManager.services } returns hashMapOf()
        every { mangaUseCases.prepareMangaSharePayload } returns prepareMangaSharePayload

        val getDateFormatUseCase =
            mockk<GetDateFormatUseCase> {
                every { this@mockk.invoke() } returns SimpleDateFormat("yyyy-MM-dd", Locale.US)
            }

        Injekt.addSingleton(mockk<PreferencesHelper>(relaxed = true))
        Injekt.addSingleton(getDateFormatUseCase)
        Injekt.addSingleton(mangaDexPreferences)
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
        Injekt.addSingleton(AppSnackbarManager())
        Injekt.addSingleton(mockk<ChapterItemFilter>(relaxed = true))
        Injekt.addSingleton(mockk<SourceManager>(relaxed = true))
        Injekt.addSingleton(mockk<MangaDexLoginHelper>(relaxed = true))
        Injekt.addSingleton(mockk<StatusHandler>(relaxed = true))
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(mockk<MangaUpdateCoordinator>(relaxed = true))
        Injekt.addSingleton(mockk<StorageManager>(relaxed = true))
        Injekt.addSingleton(mockk<ChapterUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<TrackUseCases>(relaxed = true))
        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(mangaUseCases)
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given prepareMangaSharePayload succeeds when shareManga is called then emits LaunchShareManga with currentArtwork`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            val expectedPayload =
                MangaSharePayload(
                    title = "Berserk",
                    canonicalUrl = "https://mangadex.org/title/$MANGA_UUID/berserk",
                    coverUri = mockk<Uri>(),
                )
            val currentArtwork = viewModel.mangaDetailScreenState.value.manga.currentArtwork
            coEvery { prepareMangaSharePayload.invoke(MANGA_ID, currentArtwork) } returns
                Result.success(expectedPayload)

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When
            viewModel.shareManga()
            advanceUntilIdle()

            // Then
            events shouldContainExactly listOf(MangaShareEvent.LaunchShareManga(expectedPayload))
        }

    @Test
    fun `given prepareMangaSharePayload fails when shareManga is called then emits ShowError`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            coEvery { prepareMangaSharePayload.invoke(MANGA_ID, any()) } returns
                Result.failure(IllegalStateException("share failure"))

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When
            viewModel.shareManga()
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(MangaShareEvent.ShowError(UiText.StringResource(R.string.unknown_error)))
        }

    @Test
    fun `given missing artworkId when shareCover is called then emits ShowError without calling prepareCoverUri`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When
            viewModel.shareCover("https://uploads.mangadex.org/covers/nonexistent.jpg")
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(MangaShareEvent.ShowError(UiText.StringResource(R.string.unknown_error)))
            coVerify(exactly = 0) { prepareMangaSharePayload.prepareCoverUri(any(), any()) }
        }

    @Test
    fun `given matching alternative artworkId and prepareCoverUri succeeds when shareCover is called then emits LaunchShareCover`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            artworksFlow.value =
                listOf(
                    ArtworkImpl(
                        mangaId = MANGA_ID,
                        fileName = "vol1-cover.jpg",
                        volume = "Vol. 1",
                        locale = "ja",
                        description = "Volume 1",
                    ),
                )
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            val expectedCoverUrl =
                MdUtil.cdnCoverUrl(
                    MANGA_UUID,
                    "vol1-cover.jpg",
                    mangaDexPreferences.coverQuality().get(),
                )
            val expectedUri = mockk<Uri>()
            coEvery {
                prepareMangaSharePayload.prepareCoverUri(
                    MANGA_ID,
                    match { it.cover == expectedCoverUrl && it.volume == "Vol. 1" },
                )
            } returns Result.success(expectedUri)

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When
            viewModel.shareCover(expectedCoverUrl)
            advanceUntilIdle()

            // Then
            events shouldContainExactly listOf(MangaShareEvent.LaunchShareCover(expectedUri))
        }

    @Test
    fun `given matching alternative artworkId and prepareCoverUri fails when shareCover is called then emits ShowError`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            artworksFlow.value =
                listOf(
                    ArtworkImpl(
                        mangaId = MANGA_ID,
                        fileName = "vol1-cover.jpg",
                        volume = "Vol. 1",
                        locale = "ja",
                        description = "Volume 1",
                    ),
                )
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            val expectedCoverUrl =
                MdUtil.cdnCoverUrl(
                    MANGA_UUID,
                    "vol1-cover.jpg",
                    mangaDexPreferences.coverQuality().get(),
                )
            coEvery { prepareMangaSharePayload.prepareCoverUri(MANGA_ID, any()) } returns
                Result.failure(IllegalStateException("cache failure"))

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When
            viewModel.shareCover(expectedCoverUrl)
            advanceUntilIdle()

            // Then
            events shouldContainExactly
                listOf(MangaShareEvent.ShowError(UiText.StringResource(R.string.unknown_error)))
        }

    @Test
    fun `given shareManga is in flight when shareManga or shareCover is called again then single-flight guard ignores concurrent calls until completion`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            val gate = CompletableDeferred<Result<MangaSharePayload>>()
            val payload =
                MangaSharePayload(
                    title = "Berserk",
                    canonicalUrl = "https://mangadex.org/title/$MANGA_UUID/berserk",
                    coverUri = null,
                )
            coEvery { prepareMangaSharePayload.invoke(MANGA_ID, any()) } coAnswers { gate.await() }

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When: start first shareManga and fire duplicate shareManga + shareCover while active
            viewModel.shareManga()
            testScheduler.runCurrent()

            viewModel.shareManga()
            viewModel.shareCover("missing-id")
            testScheduler.runCurrent()

            // Then: no events emitted yet and use case invoked only once
            events.shouldBeEmpty()
            coVerify(exactly = 1) { prepareMangaSharePayload.invoke(MANGA_ID, any()) }

            // When: complete first job, then trigger another shareManga
            gate.complete(Result.success(payload))
            advanceUntilIdle()
            events shouldHaveSize 1

            viewModel.shareManga()
            advanceUntilIdle()

            // Then: second shareManga after completion succeeds
            events shouldContainExactly
                listOf(
                    MangaShareEvent.LaunchShareManga(payload),
                    MangaShareEvent.LaunchShareManga(payload),
                )
            coVerify(exactly = 2) { prepareMangaSharePayload.invoke(MANGA_ID, any()) }
        }

    @Test
    fun `given shareCover is in flight when shareCover or shareManga is called again then single-flight guard ignores concurrent calls until completion`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga())
            artworksFlow.value =
                listOf(
                    ArtworkImpl(
                        mangaId = MANGA_ID,
                        fileName = "vol1-cover.jpg",
                        volume = "Vol. 1",
                        locale = "ja",
                        description = "Volume 1",
                    ),
                )
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            val coverUrl =
                MdUtil.cdnCoverUrl(
                    MANGA_UUID,
                    "vol1-cover.jpg",
                    mangaDexPreferences.coverQuality().get(),
                )
            val gate = CompletableDeferred<Result<Uri>>()
            val expectedUri = mockk<Uri>()
            coEvery { prepareMangaSharePayload.prepareCoverUri(MANGA_ID, any()) } coAnswers
                {
                    gate.await()
                }

            val events = mutableListOf<MangaShareEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.shareEvents.toList(events)
            }

            // When: start shareCover and fire duplicate shareCover + shareManga while active
            viewModel.shareCover(coverUrl)
            testScheduler.runCurrent()

            viewModel.shareCover(coverUrl)
            viewModel.shareManga()
            testScheduler.runCurrent()

            // Then: only one prepareCoverUri call and zero prepareMangaSharePayload calls
            events.shouldBeEmpty()
            coVerify(exactly = 1) { prepareMangaSharePayload.prepareCoverUri(MANGA_ID, any()) }
            coVerify(exactly = 0) { prepareMangaSharePayload.invoke(any(), any()) }

            // When: complete in-flight cover share
            gate.complete(Result.success(expectedUri))
            advanceUntilIdle()

            // Then
            events shouldContainExactly listOf(MangaShareEvent.LaunchShareCover(expectedUri))
        }

    @Test
    fun `given manga state transitions from uninitialized to initialized favorite merged and tracked when flows emit then uuid and headerActions update reactively`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given: uninitialized manga initially
            emitMangaRow(createManga(initialized = false, favorite = false))
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            // Then: initial uuid populated from DB row, headerActions empty while uninitialized
            viewModel.mangaDetailScreenState.value.manga.uuid shouldBe MANGA_UUID
            viewModel.mangaDetailScreenState.value.manga.headerActions.shouldBeEmpty()

            // When: manga becomes initialized (not favorite, not merged, no logged-in trackers)
            emitMangaRow(createManga(initialized = true, favorite = false))
            advanceUntilIdle()

            // Then: 6 header actions without Tracking, Favorite unchecked
            val initialActions = viewModel.mangaDetailScreenState.value.manga.headerActions
            initialActions.map { it.id } shouldContainExactly
                listOf(
                    HeaderActionId.Favorite,
                    HeaderActionId.Artwork,
                    HeaderActionId.Similar,
                    HeaderActionId.Merge,
                    HeaderActionId.Links,
                    HeaderActionId.Share,
                )
            initialActions.first { it.id == HeaderActionId.Favorite }.icon shouldBe
                Icons.Filled.FavoriteBorder

            // When: tracker logs in, manga is favorited, tracked by 1 service, and merged with 2
            val loggedInService =
                mockk<TrackService>(relaxed = true) {
                    every { id } returns 10
                    every { isLogged() } returns true
                    every { isMdList() } returns false
                    every { getStatusList() } returns listOf(1)
                    every { getScoreList() } returns listOf("10")
                }
            every { trackManager.services } returns hashMapOf(10 to loggedInService)

            tracksFlow.value =
                listOf(
                    Track.create(10).apply {
                        id = 1L
                        manga_id = MANGA_ID
                        title = "Berserk"
                        status = 1
                    },
                )
            mergedFlow.value =
                listOf(
                    MergeMangaImpl(
                        id = 1L,
                        mangaId = MANGA_ID,
                        url = "/series/1",
                        title = "Merge 1",
                        mergeType = MergeType.WeebCentral,
                    ),
                    MergeMangaImpl(
                        id = 2L,
                        mangaId = MANGA_ID,
                        url = "/series/2",
                        title = "Merge 2",
                        mergeType = MergeType.Comix,
                    ),
                )
            emitMangaRow(createManga(initialized = true, favorite = true))
            advanceUntilIdle()

            // Then: headerActions reactively updates to 7 actions with checked Favorite dropdown,
            // checked Tracking (1), and checked Merge (2)
            val updatedMangaState = viewModel.mangaDetailScreenState.value.manga
            updatedMangaState.uuid shouldBe MANGA_UUID
            val updatedActions = updatedMangaState.headerActions
            updatedActions.map { it.id } shouldContainExactly
                listOf(
                    HeaderActionId.Favorite,
                    HeaderActionId.Tracking,
                    HeaderActionId.Artwork,
                    HeaderActionId.Similar,
                    HeaderActionId.Merge,
                    HeaderActionId.Links,
                    HeaderActionId.Share,
                )

            val favoriteAction = updatedActions.first { it.id == HeaderActionId.Favorite }
            favoriteAction.isChecked shouldBe true
            favoriteAction.icon shouldBe Icons.Filled.Favorite
            favoriteAction.dropdownItems.map { it.id } shouldContainExactly
                listOf(HeaderActionId.Favorite, HeaderActionId.Categories)

            val trackingAction = updatedActions.first { it.id == HeaderActionId.Tracking }
            trackingAction.isChecked shouldBe true
            trackingAction.icon shouldBe Numeric1BoxOutlineIcon

            val mergeAction = updatedActions.first { it.id == HeaderActionId.Merge }
            mergeAction.isChecked shouldBe true
            mergeAction.icon shouldBe Numeric2BoxOutlineIcon
        }

    @Test
    fun `given initialized manga emits blank url update when mangaFlow emits then existing non-blank uuid is preserved`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            emitMangaRow(createManga(initialized = true))
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()
            viewModel.mangaDetailScreenState.value.manga.uuid shouldBe MANGA_UUID

            // When: row emits an entry whose url produces a blank uuid
            emitMangaRow(
                Manga.create("/title/   ", "Berserk").apply {
                    id = MANGA_ID
                    initialized = true
                },
            )
            advanceUntilIdle()

            // Then: previous non-blank uuid is retained via ifBlank fallback
            viewModel.mangaDetailScreenState.value.manga.uuid shouldBe MANGA_UUID
        }

    @Test
    fun `given initialized manga with year when flows emit then state exposes year and resets to null when uninitialized`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given: initialized manga with publication year 1989
            emitMangaRow(createManga(initialized = true, year = 1989))
            val viewModel = MangaViewModel(MANGA_ID)
            advanceUntilIdle()

            // Then: state exposes year
            viewModel.mangaDetailScreenState.value.manga.year shouldBe 1989

            // When: manga becomes uninitialized
            emitMangaRow(createManga(initialized = false, year = 1989))
            advanceUntilIdle()

            // Then: year is reset to null while uninitialized
            viewModel.mangaDetailScreenState.value.manga.year shouldBe null

            // When: manga is initialized again with updated year
            emitMangaRow(createManga(initialized = true, year = 1990))
            advanceUntilIdle()

            // Then: state exposes updated year
            viewModel.mangaDetailScreenState.value.manga.year shouldBe 1990

            // When: initialized manga emits null year
            emitMangaRow(createManga(initialized = true, year = null))
            advanceUntilIdle()

            // Then: previously exposed year is cleared while remaining initialized
            viewModel.mangaDetailScreenState.value.manga.initialized shouldBe true
            viewModel.mangaDetailScreenState.value.manga.year shouldBe null
        }

    private fun emitMangaRow(manga: Manga?) {
        currentMangaRow = manga
        mangaRowFlow.tryEmit(manga)
    }

    private fun createManga(
        initialized: Boolean = true,
        favorite: Boolean = false,
        year: Int? = null,
    ): Manga {
        return Manga.create("/title/$MANGA_UUID", "Berserk").apply {
            id = MANGA_ID
            this.initialized = initialized
            this.favorite = favorite
            this.year = year
            thumbnail_url = "https://uploads.mangadex.org/covers/default.jpg"
        }
    }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
    }
}

package eu.kanade.tachiyomi.ui.manga.controller

import android.content.Context
import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.ArtworkImpl
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.HistoryImpl
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants.MangaShareEvent
import eu.kanade.tachiyomi.util.manga.MangaCoverMetadata
import eu.kanade.tachiyomi.util.system.ImageUtil
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import org.nekomanga.R
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.manga.MangaSharePayload
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.manga.PrepareMangaSharePayloadUseCase
import tachiyomi.core.preference.InMemoryPreferenceStore
import tachiyomi.core.util.storage.DiskUtil

class MangaArtworkControllerTest {

    @TempDir lateinit var tempDir: File

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val mangaFlow =
        MutableStateFlow(
            MangaItem(
                id = MANGA_ID,
                url = "/manga/uuid-123",
                title = "Test Manga",
                coverUrl = "https://cdn.test/default.jpg",
                initialized = true,
                favorite = true,
            ),
        )
    private val artworkFlow = MutableStateFlow<List<ArtworkImpl>>(emptyList())
    private val historyFlow = MutableStateFlow<List<History>>(emptyList())
    private val allChapterFlow = MutableStateFlow<List<ChapterItem>>(emptyList())

    private val preferences: PreferencesHelper = mockk(relaxed = true)
    private val mangaDexPreferences = MangaDexPreferences(InMemoryPreferenceStore())
    private val mangaDetailsPreferences = MangaDetailsPreferences(InMemoryPreferenceStore())
    private val coverCache: CoverCache = mockk(relaxed = true)
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val mangaAggregateRepository: MangaAggregateRepository = mockk(relaxed = true)
    private val storageManager: StorageManager = mockk(relaxed = true)
    private val mangaUseCases: MangaUseCases = mockk(relaxed = true)
    private val prepareMangaSharePayload: PrepareMangaSharePayloadUseCase = mockk()
    private val appSnackbarManager: AppSnackbarManager = mockk(relaxed = true)

    private val controllerScopes = mutableListOf<CoroutineScope>()

    @BeforeEach
    fun setUp() {
        MangaCoverMetadata.remove(MANGA_ID)
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher

        every { mangaUseCases.prepareMangaSharePayload } returns prepareMangaSharePayload
    }

    @AfterEach
    fun tearDown() {
        controllerScopes.forEach { it.cancel() }
        controllerScopes.clear()
        MangaCoverMetadata.remove(MANGA_ID)
        unmockkAll()
    }

    private fun createController(
        initialManga: MangaItem? = mangaFlow.value,
    ): MangaArtworkControllerImpl {
        val scope = CoroutineScope(SupervisorJob() + mainDispatcherExtension.testDispatcher)
        controllerScopes += scope
        return MangaArtworkControllerImpl(
            mangaId = MANGA_ID,
            scope = scope,
            mangaFlow = mangaFlow,
            artworkFlow = artworkFlow,
            historyFlow = historyFlow,
            allChapterFlow = allChapterFlow,
            initialManga = initialManga,
            getSnackbarColor = { null },
            preferences = preferences,
            mangaDexPreferences = mangaDexPreferences,
            mangaDetailsPreferences = mangaDetailsPreferences,
            coverCache = coverCache,
            mangaRepository = mangaRepository,
            mangaAggregateRepository = mangaAggregateRepository,
            storageManager = storageManager,
            mangaUseCases = mangaUseCases,
            appSnackbarManager = appSnackbarManager,
        )
    }

    private fun sampleArtwork(fileName: String, volume: String = "Vol.1"): ArtworkImpl {
        return ArtworkImpl(
            mangaId = MANGA_ID,
            fileName = fileName,
            volume = volume,
            locale = "",
            description = "Desc $volume",
        )
    }

    private fun sampleChapterItem(id: Long, volume: String, number: Float): ChapterItem {
        return ChapterItem(
            chapter =
                SimpleChapter(
                    id = id,
                    mangaId = MANGA_ID,
                    read = false,
                    bookmark = false,
                    lastPageRead = 0,
                    dateFetch = 0L,
                    sourceOrder = 0,
                    smartOrder = 0,
                    url = "/chapter/$id",
                    name = "Ch. $number",
                    dateUpload = 0L,
                    chapterNumber = number,
                    pagesLeft = 0,
                    volume = volume,
                    chapterText = "Ch. $number",
                    chapterTitle = "",
                    language = "en",
                    mangaDexChapterId = "md-$id",
                    oldMangaDexChapterId = null,
                    scanlator = "Group",
                    uploader = "",
                    isUnavailable = false,
                ),
        )
    }

    @Test
    fun `given alternative artwork when selectArtwork is called then artworkSheetUiModel reflects selection`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            artworkFlow.value =
                listOf(sampleArtwork("vol1.jpg", "Vol.1"), sampleArtwork("vol2.jpg", "Vol.2"))
            val controller = createController()
            advanceUntilIdle()
            val secondCoverUrl = controller.state.value.alternativeArtwork[1].cover

            // When
            controller.selectArtwork(secondCoverUrl)
            advanceUntilIdle()

            // Then
            val sheetModel = controller.state.value.artworkSheetUiModel
            sheetModel.artworks shouldHaveSize 2
            sheetModel.selectedArtwork?.id shouldBe secondCoverUrl
        }

    @Test
    fun `given vibrantColor updates when updateMangaColor and resetCover are called then state vibrantColor reacts`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            mangaDetailsPreferences.dynamicCovers().set(false)
            val dbManga = Manga.create("/manga/uuid-123", "Test Manga", 1L).apply { id = MANGA_ID }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            val controller = createController()
            advanceUntilIdle()
            controller.state.value.vibrantColor shouldBe null

            // When
            controller.updateMangaColor(0xFF123456.toInt())
            advanceUntilIdle()

            // Then
            controller.state.value.vibrantColor shouldBe 0xFF123456.toInt()

            // When
            controller.resetCover()
            advanceUntilIdle()

            // Then
            controller.state.value.vibrantColor shouldBe null
        }

    @Test
    fun `given dynamic cover enabled when input changes rapidly then debounce cancels prior update and runs latest after 1000ms`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            mangaDetailsPreferences.dynamicCovers().set(true)
            val dbManga = Manga.create("/manga/uuid-123", "Test Manga", 1L).apply { id = MANGA_ID }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            coEvery { mangaAggregateRepository.getMangaAggregate(MANGA_ID) } returns null
            artworkFlow.value =
                listOf(sampleArtwork("vol1.jpg", "Vol.1"), sampleArtwork("vol2.jpg", "Vol.2"))
            allChapterFlow.value =
                listOf(
                    sampleChapterItem(10L, "1", 1f),
                    sampleChapterItem(20L, "2", 2f),
                )
            historyFlow.value =
                listOf(
                    HistoryImpl().apply {
                        chapter_id = 10L
                        last_read = 100L
                    },
                )

            createController()
            runCurrent()

            // Before 1000ms elapses, no DB update should have happened
            advanceTimeBy(500L)
            runCurrent()
            coVerify(exactly = 0) { mangaRepository.updateManga(any()) }

            // When: history changes to chapter 20 (Vol.2) before debounce completes
            historyFlow.value =
                listOf(
                    HistoryImpl().apply {
                        chapter_id = 20L
                        last_read = 200L
                    },
                )
            advanceTimeBy(600L)
            runCurrent()
            coVerify(exactly = 0) { mangaRepository.updateManga(any()) }

            // Advance past remaining debounce for the second emission
            advanceTimeBy(400L)
            advanceUntilIdle()

            // Then: only Vol.2 dynamic cover is persisted once
            coVerify(exactly = 1) {
                mangaRepository.updateManga(
                    match { it.dynamic_cover?.contains("vol2.jpg") == true },
                )
            }
        }

    @Test
    fun `given missing manga in db when dynamic cover updates then updateManga is not called`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            mangaDetailsPreferences.dynamicCovers().set(true)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null
            coEvery { mangaAggregateRepository.getMangaAggregate(MANGA_ID) } returns null
            artworkFlow.value = listOf(sampleArtwork("vol1.jpg", "Vol.1"))

            createController()
            advanceTimeBy(1100L)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { mangaRepository.updateManga(any()) }
        }

    @Test
    fun `given in-flight shareManga when shareManga is called again then single-flight guard ignores duplicate`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()
            val events = mutableListOf<MangaShareEvent>()
            val collectJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    controller.shareEvents.toList(events)
                }

            val payloadGate = CompletableDeferred<Unit>()
            val payload = mockk<MangaSharePayload>()
            coEvery { prepareMangaSharePayload.invoke(MANGA_ID, any()) } coAnswers
                {
                    payloadGate.await()
                    Result.success(payload)
                }

            // When
            controller.shareManga()
            controller.shareManga()
            runCurrent()
            events.size shouldBe 0

            payloadGate.complete(Unit)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { prepareMangaSharePayload.invoke(MANGA_ID, any()) }
            events shouldHaveSize 1
            (events.first() as MangaShareEvent.LaunchShareManga).payload shouldBe payload
            collectJob.cancel()
        }

    @Test
    fun `given unknown or in-flight shareCover when shareCover is called then error or single-flight guard applies`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            artworkFlow.value = listOf(sampleArtwork("vol1.jpg", "Vol.1"))
            val controller = createController()
            advanceUntilIdle()
            val events = mutableListOf<MangaShareEvent>()
            val collectJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    controller.shareEvents.toList(events)
                }

            // When (unknown artworkId)
            controller.shareCover("missing-id")
            advanceUntilIdle()

            // Then
            events shouldHaveSize 1
            (events.first() is MangaShareEvent.ShowError) shouldBe true

            // Given (valid artworkId with suspended prepareCoverUri)
            val validId = controller.state.value.alternativeArtwork.first().cover
            val uriGate = CompletableDeferred<Unit>()
            val uri = mockk<Uri>()
            coEvery { prepareMangaSharePayload.prepareCoverUri(MANGA_ID, any()) } coAnswers
                {
                    uriGate.await()
                    Result.success(uri)
                }

            // When
            controller.shareCover(validId)
            controller.shareCover(validId)
            runCurrent()
            uriGate.complete(Unit)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { prepareMangaSharePayload.prepareCoverUri(MANGA_ID, any()) }
            events shouldHaveSize 2
            (events[1] as MangaShareEvent.LaunchShareCover).coverUri shouldBe uri
            collectJob.cancel()
        }

    @Test
    fun `given failing shareManga when prepareMangaSharePayload fails then ShowError event is emitted`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()
            val events = mutableListOf<MangaShareEvent>()
            val collectJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    controller.shareEvents.toList(events)
                }
            coEvery { prepareMangaSharePayload.invoke(MANGA_ID, any()) } returns
                Result.failure(RuntimeException("fail"))

            // When
            controller.shareManga()
            advanceUntilIdle()

            // Then
            events shouldHaveSize 1
            (events.first() is MangaShareEvent.ShowError) shouldBe true
            collectJob.cancel()
        }

    @Test
    fun `given valid artwork and destDir when saveCover is called then file is written, media scanned, and snackbar shown`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            mangaDetailsPreferences.dynamicCovers().set(false)
            val dbManga =
                Manga.create("/manga/uuid-123", "Test Manga", 1L).apply {
                    id = MANGA_ID
                    thumbnail_url = "https://cdn.test/default.jpg"
                }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga

            val coverFile: File = File(tempDir, "cover.jpg").apply { createNewFile() }
            coverFile.writeBytes(byteArrayOf(1, 2, 3, 4))
            every { coverCache.getCoverFile("https://cdn.test/alt.jpg") } returns coverFile

            mockkObject(ImageUtil)
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.JPEG

            mockkObject(DiskUtil)
            every { DiskUtil.buildValidFilename(any<String>()) } returns
                "Test Manga-Vol.1-uuid-123.jpg"
            every { DiskUtil.scanMedia(any<Context>(), any<Uri>()) } returns Unit

            val destDir = mockk<UniFile>()
            val destFile = mockk<UniFile>()
            val destUri = mockk<Uri>()
            val outStream = ByteArrayOutputStream()
            every { destDir.createFile("Test Manga-Vol.1-uuid-123.jpg") } returns destFile
            every { destFile.openOutputStream() } returns outStream
            every { destFile.uri } returns destUri

            val controller = createController()
            advanceUntilIdle()
            val artwork =
                Artwork(mangaId = MANGA_ID, cover = "https://cdn.test/alt.jpg", volume = "Vol.1")

            // When
            controller.saveCover(artwork, destDir)
            advanceUntilIdle()

            // Then
            outStream.toByteArray() shouldBe byteArrayOf(1, 2, 3, 4)
            verify(exactly = 1) { DiskUtil.scanMedia(any(), destUri) }
            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(match { it.messageRes == R.string.cover_saved })
            }
        }

    @Test
    fun `given missing cover directory when saveCover is called then error snackbar is shown`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { storageManager.getCoverDirectory() } returns null
            val controller = createController()
            advanceUntilIdle()

            // When
            controller.saveCover(Artwork(mangaId = MANGA_ID, cover = "https://cdn.test/alt.jpg"))
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(
                    match { it.messageRes == R.string.error_saving_cover },
                )
            }
        }

    @Test
    fun `given dbManga when setCoverById and resetCover are called then coverCache and mangaRepository update`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            mangaDetailsPreferences.dynamicCovers().set(false)
            val dbManga =
                Manga.create("/manga/uuid-123", "Test Manga", 1L).apply {
                    id = MANGA_ID
                    user_cover = null
                }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            artworkFlow.value =
                listOf(sampleArtwork("vol1.jpg", "Vol.1"), sampleArtwork("vol2.jpg", "Vol.2"))
            val controller = createController()
            advanceUntilIdle()

            val firstCoverUrl = controller.state.value.alternativeArtwork[0].cover
            val secondCoverUrl = controller.state.value.alternativeArtwork[1].cover
            controller.selectArtwork(secondCoverUrl)
            advanceUntilIdle()
            controller.state.value.artworkSheetUiModel.selectedArtwork?.id shouldBe secondCoverUrl

            // When (setCoverById)
            controller.setCoverById(secondCoverUrl)
            advanceUntilIdle()

            // Then
            verify(exactly = 1) { coverCache.setCustomCoverToCache(dbManga, secondCoverUrl) }
            dbManga.user_cover shouldBe secondCoverUrl
            coVerify(exactly = 1) { mangaRepository.updateManga(dbManga) }
            controller.state.value.artworkSheetUiModel.selectedArtwork?.id shouldBe firstCoverUrl

            // When (resetCover)
            controller.resetCover()
            advanceUntilIdle()

            // Then
            verify(exactly = 1) { coverCache.deleteCustomCover(dbManga) }
            dbManga.user_cover shouldBe null
            coVerify(exactly = 2) { mangaRepository.updateManga(dbManga) }
        }

    companion object {
        private const val MANGA_ID = 1L
    }
}

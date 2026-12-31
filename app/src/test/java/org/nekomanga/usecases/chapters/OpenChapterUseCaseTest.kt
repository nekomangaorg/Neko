package org.nekomanga.usecases.chapters

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.DownloadManager
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.usecases.chapters.OpenChapterUseCase.OpenResult

class OpenChapterUseCaseTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mangaRepository: MangaRepository
    private lateinit var chapterRepository: ChapterRepository
    private lateinit var downloadManager: DownloadManager
    private lateinit var useCase: OpenChapterUseCase

    @BeforeEach
    fun setUp() {
        mangaRepository = mockk()
        chapterRepository = mockk()
        downloadManager = mockk()
        useCase =
            OpenChapterUseCase(
                mangaRepository = mangaRepository,
                chapterRepository = chapterRepository,
                downloadManager = downloadManager,
                dispatcher = testDispatcher,
            )
    }

    @Test
    fun `given missing manga when opening chapter then returns ChapterUnavailable without querying chapter`() =
        runTest(testDispatcher) {
            // Given
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.ChapterUnavailable
            coVerify(exactly = 0) { chapterRepository.getChapterById(any()) }
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given missing chapter when opening chapter then returns ChapterUnavailable without querying downloads`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns null

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.ChapterUnavailable
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given chapter belonging to different manga when opening chapter then returns ChapterUnavailable`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(id = MANGA_ID)
            val mismatchedChapter = createChapter(mangaId = MANGA_ID + 99L)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns mismatchedChapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.ChapterUnavailable
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given chapter with null manga_id when opening chapter then returns ChapterUnavailable`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(id = MANGA_ID)
            val orphanedChapter = createChapter(mangaId = null)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns orphanedChapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.ChapterUnavailable
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given every single unsupported official scanlator when opening chapter then returns matching UnsupportedScanlator`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga

            // When / Then
            for (officialGroup in MdConstants.UnsupportedOfficialGroupList) {
                val chapter = createChapter(scanlator = officialGroup, isUnavailable = false)
                coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter

                val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

                result shouldBe OpenResult.UnsupportedScanlator(officialGroup)
            }
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given multi-scanlator string containing unsupported official group when opening chapter then returns UnsupportedScanlator`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val multiScanlator = "Fan Scans${Constants.SCANLATOR_SEPARATOR}Kodansha USA"
            val chapter = createChapter(scanlator = multiScanlator, isUnavailable = false)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.UnsupportedScanlator("Kodansha USA")
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given multi-scanlator string with multiple unsupported groups when opening chapter then returns first unsupported group`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val multiScanlator = "Tapas${Constants.SCANLATOR_SEPARATOR}INKR Comics"
            val chapter = createChapter(scanlator = multiScanlator, isUnavailable = true)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.UnsupportedScanlator("Tapas")
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given unavailable undownloaded non-local chapter when opening chapter then returns ChapterUnavailable`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(scanlator = "Fan Scans", isUnavailable = true)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter
            every { downloadManager.isChapterDownloaded(chapter, manga) } returns false

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.ChapterUnavailable
            verify(exactly = 1) { downloadManager.isChapterDownloaded(chapter, manga) }
        }

    @Test
    fun `given available chapter with supported scanlator when opening chapter then returns Success`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(scanlator = "Fan Scans", isUnavailable = false)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.Success(manga = manga, chapter = chapter)
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given merged chapter with unsupported official group segment when opening chapter then returns Success`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val mergedScanlator =
                "${MergeType.Suwayomi.scanlatorName}${Constants.SCANLATOR_SEPARATOR}Tapas"
            val chapter = createChapter(scanlator = mergedScanlator, isUnavailable = false)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.Success(manga = manga, chapter = chapter)
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    @Test
    fun `given unavailable chapter that is already downloaded when opening chapter then returns Success`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val chapter = createChapter(scanlator = "Fan Scans", isUnavailable = true)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns chapter
            every { downloadManager.isChapterDownloaded(chapter, manga) } returns true

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.Success(manga = manga, chapter = chapter)
            verify(exactly = 1) { downloadManager.isChapterDownloaded(chapter, manga) }
        }

    @Test
    fun `given local source chapter marked unavailable when opening chapter then returns Success`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val localChapter =
                createChapter(scanlator = Constants.LOCAL_SOURCE, isUnavailable = true)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChapterById(CHAPTER_ID) } returns localChapter

            // When
            val result = useCase(mangaId = MANGA_ID, chapterId = CHAPTER_ID)

            // Then
            result shouldBe OpenResult.Success(manga = manga, chapter = localChapter)
            verify(exactly = 0) { downloadManager.isChapterDownloaded(any(), any()) }
        }

    private fun createManga(id: Long = MANGA_ID): Manga =
        Manga.create("/title/$MANGA_UUID", "Test Manga").apply { this.id = id }

    private fun createChapter(
        id: Long = CHAPTER_ID,
        mangaId: Long? = MANGA_ID,
        scanlator: String? = "Fan Scans",
        isUnavailable: Boolean = false,
    ): Chapter =
        Chapter.create().apply {
            this.id = id
            this.manga_id = mangaId
            this.url = "/chapter/$CHAPTER_UUID"
            this.name = "Chapter 1"
            this.mangadex_chapter_id = CHAPTER_UUID
            this.scanlator = scanlator
            this.isUnavailable = isUnavailable
        }

    private companion object {
        const val MANGA_ID = 10L
        const val CHAPTER_ID = 100L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val CHAPTER_UUID = "9c2e4d1b-6a7f-4e80-9b2c-3d4e5f6a7b8c"
    }
}

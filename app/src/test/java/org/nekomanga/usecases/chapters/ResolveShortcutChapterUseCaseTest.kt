package org.nekomanga.usecases.chapters

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import tachiyomi.core.preference.InMemoryPreferenceStore
import tachiyomi.core.preference.Preference

class ResolveShortcutChapterUseCaseTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var chapterRepository: ChapterRepository
    private lateinit var mangaRepository: MangaRepository
    private lateinit var downloadManager: DownloadManager
    private lateinit var mangaDexPreferences: MangaDexPreferences
    private lateinit var mangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var chapterItemSort: ChapterItemSort
    private lateinit var useCase: ResolveShortcutChapterUseCase

    @BeforeEach
    fun setUp() {
        chapterRepository = mockk()
        mangaRepository = mockk()
        downloadManager = mockk(relaxed = true)
        mangaDexPreferences = MangaDexPreferences(InMemoryPreferenceStore())
        mangaDetailsPreferences = mockk(relaxed = true)

        val sortOrderPref =
            mockk<Preference<Int>> { every { get() } returns Manga.CHAPTER_SORTING_SMART }
        every { mangaDetailsPreferences.sortChapterOrder() } returns sortOrderPref

        val preferences = mockk<PreferencesHelper>(relaxed = true)
        chapterItemSort =
            ChapterItemSort(
                chapterFilter =
                    ChapterItemFilter(
                        preferences = preferences,
                        mangaDexPreferences = mangaDexPreferences,
                        libraryPreferences = LibraryPreferences(InMemoryPreferenceStore()),
                        readerPreferences = ReaderPreferences(InMemoryPreferenceStore()),
                        mangaDetailsPreferences = mangaDetailsPreferences,
                        downloadManager = downloadManager,
                    ),
                preferences = preferences,
                mangaDetailsPreferences = mangaDetailsPreferences,
            )

        useCase =
            ResolveShortcutChapterUseCase(
                chapterRepository = chapterRepository,
                mangaRepository = mangaRepository,
                downloadManager = downloadManager,
                chapterItemSort = chapterItemSort,
                dispatcher = testDispatcher,
            )
    }

    @Test
    fun `given zero mangaId when resolving shortcut chapter then returns null without touching repositories`() =
        runTest(testDispatcher) {
            // When
            val result = useCase(0L)

            // Then
            result shouldBe null
            coVerify(exactly = 0) { mangaRepository.getMangaById(any()) }
            coVerify(exactly = 0) { chapterRepository.getChaptersForManga(any()) }
        }

    @Test
    fun `given negative mangaId when resolving shortcut chapter then returns null without touching repositories`() =
        runTest(testDispatcher) {
            // When
            val result = useCase(-1L)

            // Then
            result shouldBe null
            coVerify(exactly = 0) { mangaRepository.getMangaById(any()) }
            coVerify(exactly = 0) { chapterRepository.getChaptersForManga(any()) }
        }

    @Test
    fun `given missing manga when resolving shortcut chapter then returns null`() =
        runTest(testDispatcher) {
            // Given
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null

            // When
            val result = useCase(MANGA_ID)

            // Then
            result shouldBe null
            coVerify(exactly = 0) { chapterRepository.getChaptersForManga(any()) }
        }

    @Test
    fun `given manga with zero unread chapters when resolving shortcut chapter then returns null`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val readChapter = createChapter(id = 101L, read = true)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns listOf(readChapter)

            // When
            val result = useCase(MANGA_ID)

            // Then
            result shouldBe null
        }

    @Test
    fun `given valid manga with unread chapters when resolving shortcut chapter then returns expected ShortcutChapter`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga()
            val readChapter = createChapter(id = 101L, name = "Ch. 1", read = true, smartOrder = 1)
            val unreadChapter =
                createChapter(id = 102L, name = "Ch. 2", read = false, smartOrder = 2)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns
                listOf(readChapter, unreadChapter)

            // When
            val result = useCase(MANGA_ID)

            // Then
            result?.manga shouldBe manga
            result?.chapter?.id shouldBe unreadChapter.id
            result?.chapter?.name shouldBe unreadChapter.name
            result?.chapter?.url shouldBe unreadChapter.url
        }

    @Test
    fun `given chapters of hidden groups and languages when resolving then returns the first one shown`() =
        runTest(testDispatcher) {
            // Given
            val hidden = givenHiddenChapters()
            val shown = createChapter(id = 104L, smartOrder = 1)
            coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns hidden + shown

            // When
            val result = useCase(MANGA_ID)

            // Then
            result?.chapter?.id shouldBe shown.id
        }

    @Test
    fun `given only chapters of hidden groups and languages when resolving then returns null`() =
        runTest(testDispatcher) {
            // Given
            val hidden = givenHiddenChapters()
            coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns hidden

            // When
            val result = useCase(MANGA_ID)

            // Then
            result shouldBe null
        }

    @Test
    fun `given a filter for read chapters when resolving then still returns the unread one`() =
        runTest(testDispatcher) {
            // Given
            val manga =
                createManga().apply {
                    chapter_flags = Manga.CHAPTER_FILTER_LOCAL or Manga.CHAPTER_SHOW_READ
                }
            val unreadChapter = createChapter(id = 101L)
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns
                listOf(unreadChapter)

            // When
            val result = useCase(MANGA_ID)

            // Then
            result?.chapter?.id shouldBe unreadChapter.id
        }

    /** Hides two groups and a language, and returns an unread chapter of each. */
    private fun givenHiddenChapters(): List<Chapter> {
        mangaDexPreferences.blockedGroups().set(setOf("Blocked Scans"))
        val manga =
            createManga().apply {
                filtered_scanlators = "Filtered Scans"
                filtered_language = "es"
            }
        coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga

        return listOf(
            createChapter(id = 101L, smartOrder = 4, scanlator = "Blocked Scans"),
            createChapter(id = 102L, smartOrder = 3, scanlator = "Filtered Scans"),
            createChapter(id = 103L, smartOrder = 2).apply { language = "es" },
        )
    }

    private fun createManga(id: Long = MANGA_ID): Manga =
        Manga.create("/title/$MANGA_UUID", "Test Manga").apply { this.id = id }

    private fun createChapter(
        id: Long,
        name: String = "Chapter 1",
        read: Boolean = false,
        smartOrder: Int = 1,
        scanlator: String = "Fan Scans",
    ): Chapter =
        Chapter.create().apply {
            this.id = id
            this.manga_id = MANGA_ID
            this.url = "/chapter/$CHAPTER_UUID-$id"
            this.name = name
            this.mangadex_chapter_id = "$CHAPTER_UUID-$id"
            this.scanlator = scanlator
            this.read = read
            this.smart_order = smartOrder
            this.isUnavailable = false
        }

    private companion object {
        const val MANGA_ID = 10L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val CHAPTER_UUID = "9c2e4d1b-6a7f-4e80-9b2c-3d4e5f6a7b8c"
    }
}

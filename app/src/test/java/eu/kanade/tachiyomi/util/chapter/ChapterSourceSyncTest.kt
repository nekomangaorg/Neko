package eu.kanade.tachiyomi.util.chapter

import androidx.room.withTransaction
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.isLocalSource
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.toChapterItem
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class ChapterSourceSyncTest {

    private val appDatabase: AppDatabase = mockk()
    private val chapterRepository: ChapterRepository = mockk()
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)

    private val manga = Manga.create("/title/1", "Same Title").apply { id = 1L }
    private val ownChapter = mangaDexChapter(id = 10L, mangaId = 1L, uuid = OWN_UUID)

    // Manga 2 has the same title, so its downloads sit in the same folder as the ones of manga 1.
    private val chaptersInDatabase =
        mutableListOf(
            ownChapter,
            mangaDexChapter(id = 20L, mangaId = 2L, uuid = OTHER_UUID),
            mangaDexChapter(id = 21L, mangaId = 2L, uuid = SECOND_OTHER_UUID),
        )

    private val urlLookups = mutableListOf<List<String>>()
    private val insertedBatches = mutableListOf<List<Chapter>>()
    private val updatedBatches = mutableListOf<List<Chapter>>()

    /** The old and the new file name of each download that the sync renames. */
    private val renamedDownloads = mutableListOf<Pair<String, String>>()

    @BeforeEach
    fun setup() {
        val libraryPreferences: LibraryPreferences = mockk()
        val mangaDexPreferences: MangaDexPreferences = mockk()
        val localChaptersEnabled = booleanPreference(true)
        val readingSyncDisabled = booleanPreference(false)
        every { libraryPreferences.enableLocalChapters() } returns localChaptersEnabled
        every { mangaDexPreferences.readingSync() } returns readingSyncDisabled
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(mangaDexPreferences)

        mockkStatic("androidx.room.RoomDatabaseKt")
        val transaction = slot<suspend () -> Unit>()
        coEvery { appDatabase.withTransaction(capture(transaction)) } coAnswers
            {
                transaction.captured.invoke()
            }

        coEvery { chapterRepository.getChaptersForManga(1L) } answers
            {
                chaptersInDatabase.filter { it.manga_id == 1L }
            }
        coEvery { chapterRepository.getChaptersByUrls(capture(urlLookups)) } answers
            {
                val urls = firstArg<List<String>>()
                chaptersInDatabase.filter { it.url in urls }
            }
        coEvery { chapterRepository.insertChapters(capture(insertedBatches)) } answers
            {
                firstArg<List<Chapter>>().indices.map { it + 100L }
            }
        coEvery { chapterRepository.deleteChapter(any()) } just Runs
        coEvery { chapterRepository.deleteChapters(any()) } just Runs
        coEvery { chapterRepository.updateChapters(capture(updatedBatches)) } just Runs

        // The answers of the download cache stay false, as before its first scan ends.
        every { downloadManager.getAllDownloads(manga) } returns emptyList()
        every { downloadManager.downloadedChapterName(any()) } answers
            {
                setOf(downloadName(firstArg()))
            }
        every { downloadManager.renameChapter(manga, any(), any()) } answers
            {
                renamedDownloads += downloadName(secondArg()) to downloadName(thirdArg())
            }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `chapterUuid reads the uuid from a cbz name`() {
        assertEquals(OWN_UUID, chapterUuid("Ch.1 - $OWN_UUID.cbz"))
        assertEquals(OWN_UUID, chapterUuid("Local_Ch.1 - $OWN_UUID.cbz"))
    }

    @Test
    fun `chapterUuid reads the uuid from a folder name that contains a dot`() {
        assertEquals(OWN_UUID, chapterUuid("Vol.2 Ch.1 - $OWN_UUID"))
        assertEquals(OWN_UUID, chapterUuid("Local_Ch.1 - $OWN_UUID"))
    }

    @Test
    fun `chapterUuid ignores whitespace around the uuid`() {
        assertEquals(OWN_UUID, chapterUuid("Ch.1 - $OWN_UUID .cbz"))
    }

    @Test
    fun `chapterUuid returns null for a name without a uuid`() {
        assertNull(chapterUuid("Ch.1"))
        assertNull(chapterUuid("Ch.1 - Scanlator.cbz"))
        assertNull(chapterUuid(".nomedia"))
    }

    @Test
    fun `otherMangaChapterUuids returns only the uuids another manga stores`() = runTest {
        val uuids =
            otherMangaChapterUuids(
                listOf(OWN_UUID, OTHER_UUID, ORPHAN_UUID),
                mangaId = 1L,
                chapterRepository = chapterRepository,
            )

        assertEquals(setOf(OTHER_UUID), uuids)
    }

    @Test
    fun `otherMangaChapterUuids skips the query when there is nothing to look up`() = runTest {
        val uuids =
            otherMangaChapterUuids(
                emptyList(),
                mangaId = 1L,
                chapterRepository = chapterRepository,
            )

        assertEquals(emptySet<String>(), uuids)
        coVerify(exactly = 0) { chapterRepository.getChaptersByUrls(any()) }
    }

    @Test
    fun `sync removes the Local_ prefix from a cbz of another manga`() = runTest {
        val file = download("Local_Ch.1 - $OTHER_UUID.cbz")
        every { downloadManager.getAllDownloads(manga) } returns listOf(file)

        syncChapters()

        verify { file.renameTo("Ch.1 - $OTHER_UUID.cbz") }
        assertEquals(emptyList<String>(), localChaptersInserted())
    }

    @Test
    fun `sync leaves a chapter folder of another manga untouched`() = runTest {
        val folder = download("Ch.1 - $OTHER_UUID")
        every { downloadManager.getAllDownloads(manga) } returns listOf(folder)

        syncChapters()

        verify(exactly = 0) { folder.renameTo(any()) }
        assertEquals(emptyList<String>(), localChaptersInserted())
    }

    @Test
    fun `sync removes the Local_ prefix from a chapter folder of this manga`() = runTest {
        val folder = download("Local_Ch.1 - $OWN_UUID")
        every { downloadManager.getAllDownloads(manga) } returns listOf(folder)

        syncChapters()

        verify { folder.renameTo("Ch.1 - $OWN_UUID") }
        assertEquals(emptyList<String>(), localChaptersInserted())
    }

    @Test
    fun `sync turns a download no manga stores into a local chapter`() = runTest {
        val file = download("Ch.3 - $ORPHAN_UUID.cbz")
        every { downloadManager.getAllDownloads(manga) } returns listOf(file)

        syncChapters()

        verify { file.renameTo("Local_Ch.3 - $ORPHAN_UUID.cbz") }
        assertEquals(listOf("Ch.3 - $ORPHAN_UUID"), localChaptersInserted())
    }

    @Test
    fun `sync leaves the download of a merged chapter alone while the cache is empty`() = runTest {
        val chapter = storedChapter("Ch.5", "Toonily")
        val file = download("Toonily_Ch.5.cbz")
        every { downloadManager.getAllDownloads(manga) } returns listOf(file)

        syncChapters(listOf(chapter))

        verify(exactly = 0) { file.renameTo(any()) }
        localChaptersInserted() shouldBe emptyList()
    }

    @Test
    fun `sync gives a local chapter its place while the cache is empty`() = runTest {
        storedChapter("Ch.2", Constants.LOCAL_SOURCE)
        every { downloadManager.getAllDownloads(manga) } returns listOf(download("Local_Ch.2.cbz"))
        every { downloadManager.isChapterDownloaded(any(), manga, true) } returns true

        syncChapters(listOf("Ch.3", "Ch.1").map { sourceChapter(it) })

        storedChapters(Manga.CHAPTER_SORTING_SOURCE) shouldBe listOf("Ch.1", "Ch.2", "Ch.3")
    }

    @ParameterizedTest
    @CsvSource("Ch.5 - Coffee, Comix & Old", "Ch.5, Comix & New")
    fun `the download of a merged chapter gets its new name or scanlator`(
        newName: String,
        newScanlator: String,
    ) = runTest {
        val chapter = storedChapter("Ch.5", "Comix & Old")
        every { downloadManager.getAllDownloads(manga) } returns
            listOf(download("Comix & Old_Ch.5.cbz"))

        syncChapters(
            listOf(
                chapter.apply {
                    name = newName
                    scanlator = newScanlator
                },
            ),
        )

        renamedDownloads shouldBe listOf("Comix & Old_Ch.5.cbz" to "${newScanlator}_$newName.cbz")
    }

    @Test
    fun `sync renames nothing for a chapter that is not downloaded`() = runTest {
        val chapter = storedChapter("Ch.5", "Toonily")

        syncChapters(listOf(chapter.apply { name = "Ch.5 - Coffee" }))

        renamedDownloads shouldBe emptyList()
    }

    @Test
    fun `sync looks up every download in the folder with one query`() = runTest {
        val downloads =
            listOf(
                download("Ch.1 - $OTHER_UUID.cbz"),
                download("Ch.2 - $SECOND_OTHER_UUID.cbz"),
                download("Ch.3 - $ORPHAN_UUID.cbz"),
            )
        every { downloadManager.getAllDownloads(manga) } returns downloads

        syncChapters()

        assertEquals(1, urlLookups.size)
        assertEquals(
            listOf(OTHER_UUID, SECOND_OTHER_UUID, ORPHAN_UUID)
                .map { MdConstants.chapterSuffix + it }
                .toSet(),
            urlLookups.single().toSet(),
        )
    }

    @Test
    fun `sync deletes a local chapter that holds a chapter of another manga`() = runTest {
        val localChapter =
            Chapter.create().apply {
                id = 11L
                manga_id = 1L
                url = "${Constants.LOCAL_SOURCE}/Local_Ch.1 - $OTHER_UUID.cbz"
                name = "Ch.1 - $OTHER_UUID"
                scanlator = Constants.LOCAL_SOURCE
                isUnavailable = true
            }
        chaptersInDatabase.add(localChapter)

        syncChapters()

        coVerify { chapterRepository.deleteChapter(localChapter) }
    }

    @Test
    fun `the source order starts with the oldest chapter`() = runTest {
        assertSourceOrder(
            listOf("Ch.1", "Ch.2 B", "Ch.2 A", "Ch.3"),
            listOf("Ch.3", "Ch.2 A", "Ch.2 B", "Ch.1").map { sourceChapter(it) },
        )
    }

    @Test
    fun `the source order counts the parts of a chapter that has a tenth part`() = runTest {
        assertSourceOrder(
            listOf(
                "Ch.5",
                "Ch.5.1",
                "Ch.5.2 Toonily",
                "Ch.5.9",
                "Ch.5.10",
                "Ch.5.10 Toonily",
                "Ch.6",
            ),
            listOf("Ch.6", "Ch.5.10", "Ch.5.9", "Ch.5.1", "Ch.5").map { sourceChapter(it) },
            listOf("Ch.5.10 Toonily", "Ch.5.2 Toonily").map { sourceChapter(it, "Toonily") },
        )
    }

    @Test
    fun `the source order puts MangaDex before the other sources for the same number`() = runTest {
        val file = download("Ch.1 Local.cbz")
        every { downloadManager.getAllDownloads(manga) } returns listOf(file)

        assertSourceOrder(
            listOf("Ch.1", "Ch.1 Comix", "Ch.1 Local", "Ch.1 Toonily", "Ch.2", "Ch.2 Toonily"),
            listOf("Ch.2", "Ch.1").map { sourceChapter(it) },
            listOf("Ch.2 Toonily", "Ch.1 Toonily").map { sourceChapter(it, "Toonily") },
            listOf(sourceChapter("Ch.1 Comix", "Comix")),
        )
    }

    @Test
    fun `the smart order puts MangaDex first for the same number and volume`() = runTest {
        val sources =
            listOf(
                listOf("Ch.5.10", "Ch.5.9", "Ch.5.1").map { sourceChapter(it) },
                listOf(sourceChapter("Ch.5.10 Comikey", "Suwayomi & Comikey")),
                listOf("Ch.5.10 Tapas", "Ch.5.9 Tapas").map {
                    sourceChapter(it, "Suwayomi & Tapas")
                },
            )

        syncAsBothCallers(sources) {
            storedChapters(Manga.CHAPTER_SORTING_SMART) shouldBe
                listOf(
                    "Ch.5.1",
                    "Ch.5.9",
                    "Ch.5.9 Tapas",
                    "Ch.5.10",
                    "Ch.5.10 Comikey",
                    "Ch.5.10 Tapas",
                )
        }
    }

    @Test
    fun `the source order puts a local chapter between the chapters next to it`() = runTest {
        val file = download("Ch.2.cbz")
        every { downloadManager.getAllDownloads(manga) } returns listOf(file)

        assertSourceOrder(
            listOf("Ch.1", "Ch.2", "Ch.3"),
            listOf("Ch.3", "Ch.1").map { sourceChapter(it) },
        )
    }

    @Test
    fun `the source order starts with the oldest chapter for chapters without a number`() =
        runTest {
            assertSourceOrder(
                listOf("1 - One", "2 - Two", "3 - Three", "Ch.1", "Ch.2"),
                listOf("Ch.2", "Ch.1").map { sourceChapter(it) },
                listOf("3 - Three", "2 - Two", "1 - One").map { komgaChapter(it) },
            )
        }

    @Test
    fun `chapters without a number keep the order of their source in both orders`() = runTest {
        val sources =
            listOf(
                listOf("Ch.1", "Notice").map { sourceChapter(it) },
                listOf("Epilogue" to "Group A", "Prologue" to "Group B").map { (name, group) ->
                    sourceChapter(name, "Project Suki & $group")
                },
            )

        syncAsBothCallers(sources) {
            storedChapters(Manga.CHAPTER_SORTING_SOURCE) shouldBe
                listOf("Notice", "Prologue", "Epilogue", "Ch.1")
            storedChapters(Manga.CHAPTER_SORTING_SMART) shouldBe
                listOf("Ch.1", "Notice", "Prologue", "Epilogue")
        }
    }

    @Test
    fun `both orders keep the place of the chapters of a merged source that failed`() = runTest {
        // The database returns the chapters in the order in which they were added.
        listOf(
                sourceChapter("Ch.2 Comix", "Comix") to 1,
                komgaChapter("2 - Two") to 5,
                komgaChapter("1 - One") to 6,
                komgaChapter("3 - Three") to 4,
            )
            .forEachIndexed { i, (chapter, smartOrder) ->
                chaptersInDatabase.add(
                    Chapter.create().apply {
                        copyFrom(chapter)
                        id = 30L + i
                        manga_id = 1L
                        smart_order = smartOrder
                    },
                )
            }
        val expected =
            listOf("1 - One", "2 - Two", "3 - Three", "Ch.1", "Ch.2", "Ch.2 Comix", "Ch.3")

        assertSourceOrder(
            expected,
            listOf("Ch.3", "Ch.2", "Ch.1").map { sourceChapter(it) },
            mergedSourceFailed = true,
        )
        storedChapters(Manga.CHAPTER_SORTING_SMART).filter { it.contains(" - ") } shouldBe
            listOf("1 - One", "2 - Two", "3 - Three")
    }

    @Test
    fun `a library update corrects a stored order that starts with the newest chapter`() = runTest {
        val newestFirst = listOf("Ch.3", "Ch.2", "Ch.1").map { sourceChapter(it) }
        newestFirst.forEachIndexed { i, chapter ->
            chaptersInDatabase.add(
                Chapter.create().apply {
                    copyFrom(chapter)
                    id = 30L + i
                    manga_id = 1L
                    source_order = i
                    smart_order = i
                    ChapterRecognition.parseChapterNumber(this, manga)
                },
            )
        }

        syncChapters(newestFirst)

        updatedBatches.flatten().associate { it.name to it.source_order } shouldBe
            mapOf("Ch.3" to 2, "Ch.1" to 0)
    }

    private suspend fun syncChapters(
        sourceChapters: List<SChapter> = listOf(SChapter.create().apply { copyFrom(ownChapter) }),
        mergedSourceFailed: Boolean = false,
    ) {
        syncChaptersWithSource(
            appDatabase,
            chapterRepository,
            mangaRepository,
            rawSourceChapters = sourceChapters,
            manga = manga,
            preserveMissingMergedChapters = mergedSourceFailed,
        )
    }

    private fun sourceChapter(name: String, scanlator: String = "Group"): SChapter =
        SChapter.create().apply {
            url = "/chapter/$name"
            this.name = name
            chapter_txt = name
            this.scanlator = scanlator
        }

    /** Puts a chapter in the database and returns it as the source gives it. */
    private fun storedChapter(name: String, scanlator: String): SChapter =
        sourceChapter(name, scanlator).also { chapter ->
            chapter.isUnavailable = scanlator == Constants.LOCAL_SOURCE
            chaptersInDatabase.add(
                Chapter.create().apply {
                    copyFrom(chapter)
                    id = 30L
                    manga_id = 1L
                },
            )
        }

    /** Komga gives no chapter text, so its chapters have no number to sort by. */
    private fun komgaChapter(name: String): SChapter =
        sourceChapter(name, "Komga").apply { chapter_txt = "" }

    private suspend fun assertSourceOrder(
        expected: List<String>,
        vararg sources: List<SChapter>,
        mergedSourceFailed: Boolean = false,
    ) =
        syncAsBothCallers(sources.toList(), mergedSourceFailed) {
            storedChapters(Manga.CHAPTER_SORTING_SOURCE) shouldBe expected
        }

    /**
     * Runs the [check] after a library update and after a refresh of the manga page, which put the
     * lists of the [sources] together in different ways.
     */
    private suspend fun syncAsBothCallers(
        sources: List<List<SChapter>>,
        mergedSourceFailed: Boolean = false,
        check: () -> Unit,
    ) {
        val libraryUpdate =
            sources.mergeSorted(
                compareBy<SChapter> { getChapterNum(it) != null }.thenBy { getChapterNum(it) },
            )
        val mangaPage = sources.flatten().sortedWith(compareBy { getChapterNum(it) })

        mapOf("library update" to libraryUpdate, "manga page" to mangaPage).forEach {
            (caller, sourceChapters) ->
            insertedBatches.clear()
            updatedBatches.clear()
            syncChapters(sourceChapters, mergedSourceFailed)
            withClue(caller) { check() }
        }
    }

    /** Returns the chapters that the sync stored in the order in which the reader opens them. */
    private fun storedChapters(sorting: Int): List<String> {
        manga.setChapterOrder(sorting, Manga.CHAPTER_SORT_DESC)
        val readerOrder =
            ChapterItemSort(mockk(), mockk(), mockk()).sortComparator(manga, forceAscending = true)
        return (insertedBatches + updatedBatches)
            .flatten()
            .map { it.toSimpleChapter()!!.toChapterItem() }
            .sortedWith(readerOrder)
            .map { it.chapter.name }
    }

    private fun localChaptersInserted(): List<String> =
        insertedBatches.flatten().filter { it.isLocalSource() }.map { it.name }

    private fun downloadName(chapter: Chapter): String = "${chapter.scanlator}_${chapter.name}.cbz"

    private fun download(fileName: String): UniFile =
        mockk(relaxed = true) { every { this@mockk.name } returns fileName }

    private fun booleanPreference(value: Boolean): Preference<Boolean> = mockk {
        every { get() } returns value
    }

    private fun mangaDexChapter(id: Long, mangaId: Long, uuid: String): Chapter =
        Chapter.create().apply {
            this.id = id
            manga_id = mangaId
            url = MdConstants.chapterSuffix + uuid
            name = "Ch.1"
            chapter_txt = "Ch.1"
            mangadex_chapter_id = uuid
        }

    companion object {
        private const val OWN_UUID = "2fec6641-beb1-4ae9-a32f-204dd06688ac"
        private const val OTHER_UUID = "9d3c5a1e-6b7f-4c2d-8e0a-1f2b3c4d5e6f"
        private const val SECOND_OTHER_UUID = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"
        private const val ORPHAN_UUID = "5e6f7a8b-9c0d-4e1f-a2b3-c4d5e6f7a8b9"
    }
}

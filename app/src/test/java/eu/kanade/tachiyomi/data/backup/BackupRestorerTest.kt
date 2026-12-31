package eu.kanade.tachiyomi.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergeManga
import eu.kanade.tachiyomi.data.backup.models.BackupReadingStat
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.system.notificationManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStat
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/**
 * Library rows can hold source -1, the value a manga has before anything sets it. Backups list
 * those rows like any other, and Pull follows adds a second row for the same title next to them.
 */
@ExtendWith(InjektResetExtension::class)
class BackupRestorerTest {

    private val context = mockk<Context>(relaxed = true)
    private val uri = mockk<Uri>()
    private val appDatabase = mockk<AppDatabase>()
    private val categoryRepository = mockk<CategoryRepository>(relaxed = true)
    private val chapterRepository = mockk<ChapterRepository>(relaxed = true)
    private val historyRepository = mockk<HistoryRepository>(relaxed = true)
    private val mangaRepository = mockk<MangaRepository>(relaxed = true)
    private val mergeMangaRepository = mockk<MergeMangaRepository>(relaxed = true)
    private val trackRepository = mockk<TrackRepository>(relaxed = true)
    private val readingHistoryStatRepository = mockk<ReadingHistoryStatRepository>(relaxed = true)
    private val trackManager = mockk<TrackManager>()
    private val trackService = mockk<TrackService>(relaxed = true)
    private val sourceManager = mockk<SourceManager>()

    private val insertedManga = mutableListOf<Manga>()
    private val updatedManga = mutableListOf<Manga>()
    private val insertedChapters = mutableListOf<Chapter>()
    private val insertedMerges = mutableListOf<MergeMangaImpl>()
    private val insertedTracks = mutableListOf<List<Track>>()
    private val upsertedHistory = mutableListOf<List<History>>()
    private var databaseRows = emptyList<Manga>()
    private var storedMerges = emptyList<MergeMangaImpl>()

    @BeforeEach
    fun setup() {
        stubRestoreHelpersAndTransaction()
        stubRepositories()
        stubTrackers()
        registerInjektSingletons()
    }

    private fun stubRestoreHelpersAndTransaction() {
        mockkObject(BackupUtil)
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        every { any<Context>().notificationManager } returns mockk(relaxed = true)
        mockkConstructor(RestoreHelper::class)
        every { anyConstructed<RestoreHelper>().showProgressNotification(any(), any(), any()) } just
            runs
        every {
            anyConstructed<RestoreHelper>()
                .showResultNotification(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
        } just runs
        every { anyConstructed<RestoreHelper>().writeErrorLog(any(), any(), any()) } returns null

        mockkStatic("androidx.room.RoomDatabaseKt")
        val transaction = slot<suspend () -> Unit>()
        coEvery { appDatabase.withTransaction(capture(transaction)) } coAnswers
            {
                transaction.captured.invoke()
            }
    }

    private fun stubRepositories() {
        every { sourceManager.isMangadex(any()) } answers { callOriginal() }
        every { sourceManager.isMangadexOrUnset(any(), any()) } answers { callOriginal() }
        coEvery { categoryRepository.getCategories() } returns emptyList()
        coEvery { chapterRepository.getChaptersForMangaIds(any()) } returns emptyList()
        coEvery { historyRepository.getHistoryByMangaIds(any()) } returns emptyList()
        coEvery { mergeMangaRepository.getMergeMangaList(any<List<Long>>()) } answers
            {
                val mangaIds = firstArg<List<Long>>()
                storedMerges.filter { it.mangaId in mangaIds }
            }
        coEvery { trackRepository.getTracksForMangaByIds(any()) } returns emptyList()
        coEvery { mangaRepository.getMangaList() } answers { databaseRows }
        coEvery { mangaRepository.insertManga(capture(insertedManga)) } answers
            {
                100L + insertedManga.size
            }
        coEvery { mangaRepository.updateManga(capture(updatedManga)) } just runs
        coEvery { chapterRepository.insertChapters(any()) } answers
            {
                val chapters = firstArg<List<Chapter>>()
                insertedChapters += chapters
                chapters.indices.map { it + 1_000L }
            }
        coEvery { mergeMangaRepository.insertMergeManga(capture(insertedMerges)) } returns 1L
        coEvery { trackRepository.insertTracks(capture(insertedTracks)) } just runs
        coEvery { historyRepository.upsertHistoryList(capture(upsertedHistory)) } just runs
    }

    private fun stubTrackers() {
        // MDList's values, since every track in these tests is an MDList track
        every { trackService.completedStatus() } returns FollowStatus.COMPLETED.int
        every { trackService.readingStatus() } returns FollowStatus.READING.int
        every { trackService.rereadingStatus() } returns FollowStatus.RE_READING.int
        every { trackManager.getService(any()) } returns trackService
    }

    private fun registerInjektSingletons() {
        Injekt.addSingleton(appDatabase)
        Injekt.addSingleton(categoryRepository)
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(historyRepository)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(trackRepository)
        Injekt.addSingleton(readingHistoryStatRepository)
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(sourceManager)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `row with source -1 and its copy restore as one manga with the data of both`() {
        restore(
            backupRow(
                source = -1L,
                merges = listOf(BackupMergeManga(url = "/toonily/a", mergeType = TOONILY)),
                chapters = listOf(chapter("/chapter/merged"), chapter("/chapter/shared")),
            ),
            backupRow(
                source = MANGADEX_SOURCE,
                chapters = listOf(chapter("/chapter/shared"), chapter("/chapter/new")),
            ),
        )

        assertEquals(listOf(MANGADEX_SOURCE), insertedManga.map { it.source })
        assertEquals(listOf("/toonily/a"), insertedMerges.map { it.url })
        assertEquals(
            setOf("/chapter/merged", "/chapter/shared", "/chapter/new"),
            insertedChapters.map { it.url }.toSet(),
        )
        assertEquals(3, insertedChapters.size)
        assertResult(restored = 1, restoreAmount = 1, skipped = 0, total = 1)
    }

    @Test
    fun `row with source -1 and its copy restore one tracker with the furthest chapter`() {
        restore(
            backupRow(
                source = -1L,
                tracking = listOf(track(title = "old", lastChapterRead = 12f)),
            ),
            backupRow(source = MANGADEX_SOURCE, tracking = listOf(track(title = "new"))),
        )

        assertEquals(
            listOf(Triple(TrackManager.MDLIST, "new", 12f)),
            insertedTracks.flatten().map { Triple(it.sync_id, it.title, it.last_chapter_read) },
        )
    }

    @Test
    fun `row with source -1 and its copy restore a completed tracker when either row has it completed`() {
        restore(
            backupRow(
                source = -1L,
                tracking = listOf(track(title = "old", status = FollowStatus.COMPLETED.int)),
            ),
            backupRow(
                source = MANGADEX_SOURCE,
                tracking = listOf(track(title = "new", status = FollowStatus.READING.int)),
            ),
        )

        assertEquals(
            listOf(Triple(TrackManager.MDLIST, "new", FollowStatus.COMPLETED.int)),
            insertedTracks.flatten().map { Triple(it.sync_id, it.title, it.status) },
        )
    }

    @Test
    fun `row with source -1 and its copy restore a reading tracker when either row has it reading`() {
        restore(
            backupRow(
                source = -1L,
                tracking = listOf(track(title = "old", status = FollowStatus.READING.int)),
            ),
            backupRow(
                source = MANGADEX_SOURCE,
                tracking = listOf(track(title = "new", status = FollowStatus.PLAN_TO_READ.int)),
            ),
        )

        assertEquals(
            listOf(Triple(TrackManager.MDLIST, "new", FollowStatus.READING.int)),
            insertedTracks.flatten().map { Triple(it.sync_id, it.title, it.status) },
        )
    }

    @Test
    fun `row with source -1 and its copy restore a re-reading tracker when the copy has it re-reading and the other row reading`() {
        restore(
            backupRow(
                source = -1L,
                tracking = listOf(track(title = "old", status = FollowStatus.READING.int)),
            ),
            backupRow(
                source = MANGADEX_SOURCE,
                tracking = listOf(track(title = "new", status = FollowStatus.RE_READING.int)),
            ),
        )

        assertEquals(
            listOf(Triple(TrackManager.MDLIST, "new", FollowStatus.RE_READING.int)),
            insertedTracks.flatten().map { Triple(it.sync_id, it.title, it.status) },
        )
    }

    @Test
    fun `row with source -1 and its copy restore one history entry per chapter`() {
        restore(
            backupRow(
                source = -1L,
                chapters = listOf(chapter("/chapter/a")),
                history = listOf(BackupHistory("/chapter/a", lastRead = 200L, readDuration = 5L)),
            ),
            backupRow(
                source = MANGADEX_SOURCE,
                chapters = listOf(chapter("/chapter/a")),
                history = listOf(BackupHistory("/chapter/a", lastRead = 100L, readDuration = 9L)),
            ),
        )

        assertEquals(
            listOf(Triple(1_000L, 200L, 9L)),
            upsertedHistory.flatten().map { Triple(it.chapter_id, it.last_read, it.time_read) },
        )
    }

    @Test
    fun `row with source -1 restores as a MangaDex manga`() {
        restore(backupRow(source = -1L))

        assertEquals(listOf(MANGADEX_SOURCE), insertedManga.map { it.source })
        assertResult(restored = 1, restoreAmount = 1, skipped = 0, total = 1)
    }

    @Test
    fun `restoring over a stored row with source -1 repairs it and adds no copy`() {
        databaseRows = listOf(storedRow(id = 7L, source = -1L))

        restore(backupRow(source = MANGADEX_SOURCE, dateAdded = 1_790_013_813_030L))

        assertEquals(emptyList<Manga>(), insertedManga)
        val updated = updatedManga.single()
        assertEquals(7L, updated.id)
        assertEquals(MANGADEX_SOURCE, updated.source)
        assertEquals(1_790_013_813_030L, updated.date_added)
    }

    @Test
    fun `restoring over a doubled title updates the row with the real source`() {
        databaseRows =
            listOf(storedRow(id = 8L, source = MANGADEX_SOURCE), storedRow(id = 9L, source = -1L))

        restore(backupRow(source = MANGADEX_SOURCE))

        assertEquals(emptyList<Manga>(), insertedManga)
        assertEquals(listOf(8L), updatedManga.map { it.id })
    }

    @Test
    fun `restoring over a stored title adds the Komga series it does not have`() {
        databaseRows = listOf(storedRow(id = 7L, source = MANGADEX_SOURCE))
        storedMerges =
            listOf(
                MergeMangaImpl(
                    id = 1L,
                    mangaId = 7L,
                    url = "/api/v1/series/0A",
                    mergeType = MergeType.Komga,
                ),
            )

        restore(
            backupRow(
                source = MANGADEX_SOURCE,
                merges =
                    listOf(
                        BackupMergeManga(url = "/api/v1/series/0A", mergeType = KOMGA),
                        BackupMergeManga(url = "/api/v1/series/0B", mergeType = KOMGA),
                    ),
            ),
        )

        assertEquals(
            listOf(Triple(7L, MergeType.Komga, "/api/v1/series/0B")),
            insertedMerges.map { Triple(it.mangaId, it.mergeType, it.url) },
        )
    }

    @Test
    fun `restoring over a stored title does not add a second Toonily merge`() {
        databaseRows = listOf(storedRow(id = 7L, source = MANGADEX_SOURCE))
        storedMerges =
            listOf(
                MergeMangaImpl(
                    id = 1L,
                    mangaId = 7L,
                    url = "/toonily/a",
                    mergeType = MergeType.Toonily,
                ),
            )

        restore(
            backupRow(
                source = MANGADEX_SOURCE,
                merges = listOf(BackupMergeManga(url = "/toonily/b", mergeType = TOONILY)),
            ),
        )

        assertEquals(emptyList<MergeMangaImpl>(), insertedMerges)
    }

    @Test
    fun `a backup row that lists a merge twice restores it once`() {
        restore(
            backupRow(
                source = MANGADEX_SOURCE,
                merges =
                    listOf(
                        BackupMergeManga(url = "/api/v1/series/0A", mergeType = KOMGA),
                        BackupMergeManga(url = "/toonily/a", mergeType = TOONILY),
                        BackupMergeManga(url = "/api/v1/series/0A", mergeType = KOMGA),
                        BackupMergeManga(url = "/toonily/b", mergeType = TOONILY),
                    ),
            ),
        )

        assertEquals(
            listOf(MergeType.Komga to "/api/v1/series/0A", MergeType.Toonily to "/toonily/a"),
            insertedMerges.map { it.mergeType to it.url },
        )
    }

    @Test
    fun `row with source -1 and a url that is not MangaDex stays skipped`() {
        restore(backupRow(source = -1L, url = "/manga/12345"))

        assertEquals(emptyList<Manga>(), insertedManga)
        assertResult(restored = 0, restoreAmount = 0, skipped = 1, total = 1)
    }

    @Test
    fun `row from another source stays skipped`() {
        restore(backupRow(source = 12_345L))

        assertEquals(emptyList<Manga>(), insertedManga)
        assertResult(restored = 0, restoreAmount = 0, skipped = 1, total = 1)
    }

    @Test
    fun `backupReadingStats restores orphan stats directly without seeding legacy history`() =
        runBlocking {
            val orphanStat =
                BackupReadingStat(
                    mangaUrl = "/title/orphan",
                    mangaTitle = "Orphan",
                    chapterUrl = "/chapter/orphan-1",
                    chapterNumber = 2f,
                    chapterName = "Ch. 2",
                    scanlator = "Group",
                    readDate = "2026-12-27",
                    firstReadAt = 1_000L,
                    lastReadAt = 2_000L,
                    timeRead = 5_000L,
                    completed = true,
                    hiddenFromFeed = false,
                )
            val capturedStats = mutableListOf<List<ReadingHistoryStat>>()
            coEvery {
                readingHistoryStatRepository.upsertRestoredStats(capture(capturedStats))
            } just runs
            every { BackupUtil.decodeBackup(context, uri) } returns
                Backup(
                    backupManga =
                        listOf(
                            backupRow(
                                source = MANGADEX_SOURCE,
                                chapters = listOf(chapter("/chapter/a")),
                                history =
                                    listOf(
                                        BackupHistory(
                                            "/chapter/a",
                                            lastRead = 9_000L,
                                            readDuration = 100L,
                                        ),
                                    ),
                            ),
                        ),
                    backupReadingStats = listOf(orphanStat),
                )

            assertTrue(BackupRestorer(context, mockk(relaxed = true)).restoreBackup(uri))

            assertEquals(1, capturedStats.size)
            assertEquals(listOf(orphanStat.toReadingHistoryStat()), capturedStats.single())
        }

    @Test
    fun `legacy backup without backupReadingStats seeds stats even when chapter is missing and resolves preFetchedDbChapters`() =
        runBlocking {
            val mangaId = 101L
            databaseRows = listOf(storedRow(id = mangaId, source = MANGADEX_SOURCE))
            val existingDbChapter =
                Chapter.create().apply {
                    id = 555L
                    manga_id = mangaId
                    url = "/chapter/existing"
                    name = "Ch. 5"
                    chapter_number = 5f
                    scanlator = "Scan"
                    read = true
                }
            coEvery { chapterRepository.getChaptersForMangaIds(listOf(mangaId)) } returns
                listOf(existingDbChapter)
            val capturedStats = mutableListOf<List<ReadingHistoryStat>>()
            coEvery {
                readingHistoryStatRepository.upsertRestoredStats(capture(capturedStats))
            } just runs

            restore(
                backupRow(
                    source = MANGADEX_SOURCE,
                    history =
                        listOf(
                            BackupHistory(
                                url = "/chapter/existing",
                                lastRead = 1_700_000_000_000L,
                                readDuration = 3_000L,
                            ),
                            BackupHistory(
                                url = "/chapter/missing",
                                lastRead = 1_700_000_100_000L,
                                readDuration = 2_000L,
                            ),
                        ),
                ),
            )

            val seeded = capturedStats.flatten()
            assertEquals(2, seeded.size)
            val existingStat = seeded.first { it.chapterUrl == "/chapter/existing" }
            assertEquals(555L, existingStat.chapterId)
            assertEquals(5f, existingStat.chapterNumber)
            assertEquals("Ch. 5", existingStat.chapterName)
            assertEquals("Scan", existingStat.scanlator)
            assertTrue(existingStat.completed)

            val missingStat = seeded.first { it.chapterUrl == "/chapter/missing" }
            assertEquals(null, missingStat.chapterId)
            assertEquals(-1f, missingStat.chapterNumber)
            assertEquals("", missingStat.chapterName)
            assertEquals(2_000L, missingStat.timeRead)
            coVerify(exactly = 1) { readingHistoryStatRepository.upsertRestoredStats(any()) }
        }

    private fun restore(vararg rows: BackupManga) = runBlocking {
        every { BackupUtil.decodeBackup(context, uri) } returns Backup(rows.toList())

        assertTrue(BackupRestorer(context, mockk(relaxed = true)).restoreBackup(uri))

        // A failed row only lands in this list, so nothing else would show it
        verify { anyConstructed<RestoreHelper>().writeErrorLog(emptyList(), any(), any()) }
    }

    private fun assertResult(restored: Int, restoreAmount: Int, skipped: Int, total: Int) {
        verify {
            anyConstructed<RestoreHelper>()
                .showResultNotification(
                    any(),
                    any(),
                    any(),
                    restored,
                    restoreAmount,
                    skipped,
                    total,
                    any(),
                    any(),
                    any(),
                )
        }
    }

    private fun backupRow(
        source: Long,
        url: String = "/manga/$UUID",
        dateAdded: Long = 0L,
        merges: List<BackupMergeManga> = emptyList(),
        chapters: List<BackupChapter> = emptyList(),
        tracking: List<BackupTracking> = emptyList(),
        history: List<BackupHistory> = emptyList(),
    ) =
        BackupManga(
            source = source,
            url = url,
            title = TITLE,
            dateAdded = dateAdded,
            chapters = chapters,
            tracking = tracking,
            history = history,
            mergeMangaList = merges,
        )

    private fun chapter(url: String) = BackupChapter(url = url, name = url)

    private fun track(title: String, lastChapterRead: Float = 0f, status: Int = 0) =
        BackupTracking(
            syncId = TrackManager.MDLIST,
            libraryId = -1L,
            title = title,
            lastChapterRead = lastChapterRead,
            status = status,
        )

    private fun storedRow(id: Long, source: Long) =
        Manga.create("/title/$UUID", TITLE, source).apply { this.id = id }

    private companion object {
        const val MANGADEX_SOURCE = 2499283573021220255L
        const val UUID = "00000000-0000-4000-8000-000000000001"
        const val TITLE = "Title"
        val TOONILY = MergeType.Toonily.id
        val KOMGA = MergeType.Komga.id
    }
}

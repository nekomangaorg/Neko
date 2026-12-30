package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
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
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.orientationType
import org.nekomanga.domain.manga.readingModeType
import org.nekomanga.domain.reader.OrientationType
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.domain.reader.ReadingModeType
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class ReaderViewModelSaveProgressTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val appDatabase: AppDatabase = mockk()
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private val historyRepository: HistoryRepository = mockk(relaxed = true)
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val readingHistoryStatRepository: ReadingHistoryStatRepository = mockk(relaxed = true)

    private lateinit var chapterItemFilter: ChapterItemFilter
    private lateinit var sourceManager: SourceManager
    private lateinit var mangaDexPreferences: MangaDexPreferences
    private lateinit var storageManager: StorageManager
    private lateinit var preferences: PreferencesHelper
    private lateinit var mangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var readerPreferences: ReaderPreferences
    private lateinit var securityPreferences: SecurityPreferences

    /** Chapter id and last_page_read of each chapter passed to updateChaptersProgress. */
    private val savedProgress = CopyOnWriteArrayList<Pair<Long?, Int>>()

    @Volatile private var incognito = true
    @Volatile private var fakeClockMs = 1_700_000_000_000L

    private lateinit var viewModel: ReaderViewModel

    @BeforeEach
    fun setup() {
        stubRepositories()

        chapterItemFilter = mockk()
        every { chapterItemFilter.filterChaptersForReader(any(), any(), any(), any()) } answers
            {
                firstArg()
            }
        sourceManager = mockk(relaxed = true)
        mangaDexPreferences = mockk()
        every { mangaDexPreferences.readingSync() } returns preference(false)
        storageManager = mockk(relaxed = true)
        preferences = mockk(relaxed = true)
        mangaDetailsPreferences = mockk(relaxed = true)
        every { mangaDetailsPreferences.sortChapterOrder() } returns preference(0)
        registerInjektDependencies()

        readerPreferences = mockk(relaxed = true)
        every { readerPreferences.defaultReadingMode() } returns preference(0)
        every { readerPreferences.defaultOrientationType() } returns preference(0)
        val incognitoMode: Preference<Boolean> = mockk { every { get() } answers { incognito } }
        securityPreferences = mockk(relaxed = true)
        every { securityPreferences.incognitoMode() } returns incognitoMode
        stubNotificationAndLoader()

        viewModel = buildViewModel()
    }

    private fun stubRepositories() {
        val manga =
            Manga.create("/title/$MANGA_UUID", "Title").apply {
                id = MANGA_ID
                viewer_flags = 0
            }
        coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
        coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns
            (1L..4L).map { chapterId ->
                Chapter.create().apply {
                    id = chapterId
                    manga_id = MANGA_ID
                    url = "/chapter/$chapterId"
                    name = "Ch.$chapterId"
                    chapter_txt = "Ch.$chapterId"
                    last_page_read = STORED_PAGE
                }
            }
        coEvery { chapterRepository.getChapterById(any()) } returns null
        coEvery { chapterRepository.updateChaptersProgress(any()) } answers
            {
                firstArg<List<Chapter>>().forEach { savedProgress += it.id to it.last_page_read }
            }

        mockkStatic("androidx.room.RoomDatabaseKt")
        val transaction = slot<suspend () -> Unit>()
        coEvery { appDatabase.withTransaction(capture(transaction)) } coAnswers
            {
                transaction.captured.invoke()
            }
    }

    private fun registerInjektDependencies() {
        val libraryPreferences: LibraryPreferences = mockk()
        every { libraryPreferences.enableLocalChapters() } returns preference(false)
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(mangaDexPreferences)
        Injekt.addSingleton(storageManager)
        Injekt.addSingleton(preferences)
        Injekt.addSingleton(mangaDetailsPreferences)
        Injekt.addSingleton(chapterItemFilter)
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
        Injekt.addSingleton<Application>(mockk(relaxed = true))
    }

    private fun stubNotificationAndLoader() {
        mockkObject(NotificationReceiver.Companion)
        every { NotificationReceiver.dismissNotification(any(), any(), any()) } just runs
        mockkConstructor(ChapterLoader::class)
        coEvery { anyConstructed<ChapterLoader>().loadChapter(any()) } just runs
        coEvery { downloadManager.getQueuedDownloadOrNull(any()) } returns null
    }

    private fun buildViewModel(): ReaderViewModel =
        ReaderViewModel(
            savedState = SavedStateHandle(),
            appDatabase = appDatabase,
            chapterRepository = chapterRepository,
            historyRepository = historyRepository,
            readingHistoryStatRepository = readingHistoryStatRepository,
            mangaRepository = mangaRepository,
            trackRepository = mockk(relaxed = true),
            sourceManager = sourceManager,
            downloadManager = downloadManager,
            coverCache = mockk(relaxed = true),
            preferences = preferences,
            mangaDexPreferences = mangaDexPreferences,
            readerPreferences = readerPreferences,
            securityPreferences = securityPreferences,
            chapterItemFilter = chapterItemFilter,
            storageManager = storageManager,
            mangaDetailsPreferences = mangaDetailsPreferences,
            clock = { fakeClockMs },
        )

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `pausing in incognito keeps the page the reader is on`() = runTest {
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)

        awaitWork { viewModel.saveCurrentChapterReadingProgress() }

        assertEquals(SELECTED_PAGE, chapter.requestedPage)
    }

    @Test
    fun `saving the instance state in incognito keeps the page the reader is on`() = runTest {
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)

        awaitWork { viewModel.onSaveInstanceState() }

        assertEquals(SELECTED_PAGE, chapter.requestedPage)
    }

    @Test
    fun `pausing outside incognito saves the page the reader is on`() = runTest {
        incognito = false
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)

        awaitWork { viewModel.saveCurrentChapterReadingProgress() }

        assertEquals(SELECTED_PAGE, chapter.requestedPage)
        assertEquals(listOf<Pair<Long?, Int>>(3L to SELECTED_PAGE), savedProgress.toList())
    }

    @Test
    fun `saving progress outside incognito records reading session with snapshot and completed flag`() =
        runTest {
            // Given
            incognito = false
            val chapter = openChapter()
            chapter.chapter.chapter_number = 3f
            chapter.chapter.scanlator = "Test Scanlator"
            chapter.chapter.read = true
            selectPage(chapter, SELECTED_PAGE)
            viewModel.restartReadTimer()

            val recordedReadDate = slot<String>()
            val recordedReadAt = slot<Long>()
            val recordedDuration = slot<Long>()

            // When
            awaitWork { viewModel.saveCurrentChapterReadingProgress() }

            // Then
            coVerify(exactly = 1) {
                readingHistoryStatRepository.recordReadingSession(
                    mangaUrl = "/title/$MANGA_UUID",
                    mangaId = MANGA_ID,
                    mangaTitle = "Title",
                    chapterUrl = "/chapter/3",
                    chapterId = 3L,
                    chapterNumber = 3f,
                    chapterName = "Ch.3",
                    scanlator = "Test Scanlator",
                    readDate = capture(recordedReadDate),
                    readAt = capture(recordedReadAt),
                    sessionDurationMs = capture(recordedDuration),
                    completed = true,
                )
            }
            val expectedDate =
                Instant.ofEpochMilli(recordedReadAt.captured)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                    .toString()
            assertEquals(expectedDate, recordedReadDate.captured)
            assertTrue(recordedDuration.captured >= 0L)
        }

    @Test
    fun `saving progress in incognito writes zero rows to readingHistoryStatRepository`() =
        runTest {
            // Given
            incognito = true
            val chapter = openChapter()
            selectPage(chapter, SELECTED_PAGE)
            viewModel.restartReadTimer()

            // When
            awaitWork { viewModel.saveCurrentChapterReadingProgress() }

            // Then
            coVerify(exactly = 0) {
                readingHistoryStatRepository.recordReadingSession(
                    mangaUrl = any(),
                    mangaId = any(),
                    mangaTitle = any(),
                    chapterUrl = any(),
                    chapterId = any(),
                    chapterNumber = any(),
                    chapterName = any(),
                    scanlator = any(),
                    readDate = any(),
                    readAt = any(),
                    sessionDurationMs = any(),
                    completed = any(),
                )
            }
        }

    @Test
    fun `rapid flush and save captures timer once without double-counting duration`() = runTest {
        // Given
        incognito = false
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)
        viewModel.restartReadTimer()
        fakeClockMs += 25L

        val durations = mutableListOf<Long>()
        coEvery {
            readingHistoryStatRepository.recordReadingSession(
                mangaUrl = any(),
                mangaId = any(),
                mangaTitle = any(),
                chapterUrl = any(),
                chapterId = any(),
                chapterNumber = any(),
                chapterName = any(),
                scanlator = any(),
                readDate = any(),
                readAt = any(),
                sessionDurationMs = capture(durations),
                completed = any(),
            )
        } returns Unit

        // When: flushReadTimer captures and resets timer, then saveCurrentChapterReadingProgress
        // runs immediately without restarting timer
        awaitWork { viewModel.flushReadTimer() }
        awaitWork { viewModel.saveCurrentChapterReadingProgress() }

        // Then
        assertEquals(2, durations.size)
        assertEquals(25L, durations[0])
        assertEquals(0L, durations[1], "Second save must not double-count reset timer")
    }

    @Test
    fun `save progress followed immediately by flushReadTimer writes once with exact elapsed duration`() =
        runTest {
            // Given
            incognito = false
            val chapter = openChapter()
            selectPage(chapter, SELECTED_PAGE)
            viewModel.restartReadTimer()
            fakeClockMs += 250L

            // When
            awaitWork { viewModel.saveCurrentChapterReadingProgress() }
            awaitWork { viewModel.flushReadTimer() }

            // Then
            coVerify(exactly = 1) { historyRepository.upsertHistory(any()) }
            coVerify(exactly = 1) {
                readingHistoryStatRepository.recordReadingSession(
                    mangaUrl = "/title/$MANGA_UUID",
                    mangaId = MANGA_ID,
                    mangaTitle = "Title",
                    chapterUrl = "/chapter/3",
                    chapterId = 3L,
                    chapterNumber = any(),
                    chapterName = "Ch.3",
                    scanlator = any(),
                    readDate = any(),
                    readAt = fakeClockMs,
                    sessionDurationMs = 250L,
                    completed = any(),
                )
            }
        }

    @Test
    fun `standalone flushReadTimer with elapsed duration runs inside appDatabase withTransaction`() =
        runTest {
            // Given
            incognito = false
            val chapter = openChapter()
            selectPage(chapter, SELECTED_PAGE)
            viewModel.restartReadTimer()
            fakeClockMs += 500L

            // When
            awaitWork { viewModel.flushReadTimer() }

            // Then
            coVerify(exactly = 1) { appDatabase.withTransaction(any<suspend () -> Any?>()) }
            coVerify(exactly = 1) { historyRepository.upsertHistory(any()) }
            coVerify(exactly = 1) {
                readingHistoryStatRepository.recordReadingSession(
                    mangaUrl = "/title/$MANGA_UUID",
                    mangaId = MANGA_ID,
                    mangaTitle = "Title",
                    chapterUrl = "/chapter/3",
                    chapterId = 3L,
                    chapterNumber = any(),
                    chapterName = "Ch.3",
                    scanlator = any(),
                    readDate = any(),
                    readAt = fakeClockMs,
                    sessionDurationMs = 500L,
                    completed = any(),
                )
            }
        }

    @Test
    fun `pausing after incognito is turned off keeps the page the reader is on`() = runTest {
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)
        // The incognito notification turns it off while the reader stays open
        incognito = false

        awaitWork { viewModel.saveCurrentChapterReadingProgress() }

        assertEquals(SELECTED_PAGE, chapter.requestedPage)
    }

    @Test
    fun `changing the reading mode in incognito keeps the page the reader is on`() = runTest {
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)

        val events = changeReadingMode()

        // The reader builds a new viewer on this event, and that viewer opens at requestedPage
        assertEquals(listOf(ReaderViewModel.Event.ReloadMangaAndChapters), events)
        assertEquals(SELECTED_PAGE, chapter.requestedPage)
        assertTrue(savedProgress.isEmpty())
    }

    @Test
    fun `changing the reading mode outside incognito keeps the page the reader is on`() = runTest {
        incognito = false
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)

        val events = changeReadingMode()

        assertEquals(listOf(ReaderViewModel.Event.ReloadMangaAndChapters), events)
        assertEquals(SELECTED_PAGE, chapter.requestedPage)
    }

    @Test
    fun `changing the reading mode after incognito is turned off keeps the page`() = runTest {
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)
        // The incognito notification turns it off while the reader stays open
        incognito = false

        val events = changeReadingMode()

        assertEquals(listOf(ReaderViewModel.Event.ReloadMangaAndChapters), events)
        assertEquals(SELECTED_PAGE, chapter.requestedPage)
    }

    @Test
    fun `changing the orientation reloads the viewer on the page the reader is on`() = runTest {
        val chapter = openChapter()
        selectPage(chapter, SELECTED_PAGE)

        val portrait = OrientationType.PORTRAIT.flagValue
        val events = collectEvents { viewModel.setMangaOrientationType(portrait) }

        assertEquals(
            listOf(
                ReaderViewModel.Event.SetOrientation(portrait),
                ReaderViewModel.Event.ReloadViewerChapters,
            ),
            events,
        )
        assertEquals(SELECTED_PAGE, chapter.requestedPage)
    }

    @Test
    fun `an orientation picked while the reading mode is being saved keeps the reading mode`() =
        runTest {
            openChapter()
            val savedFlags = mutableListOf<Int>()
            val databaseIsFree = CompletableDeferred<Unit>()
            coEvery { mangaRepository.updateViewerFlags(any<Manga>()) } coAnswers
                {
                    databaseIsFree.await()
                    savedFlags += firstArg<Manga>().viewer_flags
                }
            // With IO on the test scheduler, each runCurrent() takes the changes as far as they can
            // go, so the second one always starts before the first one is saved
            mockkStatic(Dispatchers::class)
            every { Dispatchers.IO } returns StandardTestDispatcher(testScheduler)

            viewModel.setMangaReadingMode(ReadingModeType.WEBTOON.flagValue)
            runCurrent()
            viewModel.setMangaOrientationType(OrientationType.LANDSCAPE.flagValue)
            runCurrent()
            databaseIsFree.complete(Unit)
            runCurrent()

            val manga = viewModel.state.value.manga!!
            assertEquals(
                ReadingModeType.WEBTOON.flagValue to OrientationType.LANDSCAPE.flagValue,
                manga.readingModeType to manga.orientationType,
                "reading mode and orientation",
            )
            assertEquals(manga.viewerFlags, savedFlags.last(), "saved last")
        }

    /** Opens Ch.3. It is unread, so the reader starts at its stored page. */
    private suspend fun TestScope.openChapter(): ReaderChapter {
        assertTrue(viewModel.init(MANGA_ID, 3L).getOrThrow())
        advanceUntilIdle()
        val chapter = viewModel.state.value.viewerChapters!!.currChapter
        assertEquals(STORED_PAGE, chapter.requestedPage)
        return chapter
    }

    private suspend fun selectPage(readerChapter: ReaderChapter, index: Int) = awaitWork {
        val page = ReaderPage(index).apply { chapter = readerChapter }
        viewModel.onPageSelected(page, hasExtraPage = false)
    }

    /** Switches the manga to webtoon mode and returns the events the view model sent. */
    private suspend fun TestScope.changeReadingMode() = collectEvents {
        viewModel.setMangaReadingMode(ReadingModeType.WEBTOON.flagValue)
    }

    /** Runs [action] and returns the events the view model sent until its work finished. */
    private suspend fun TestScope.collectEvents(action: () -> Unit): List<ReaderViewModel.Event> {
        val events = CopyOnWriteArrayList<ReaderViewModel.Event>()
        // The event channel has no buffer, so the view model's send waits for a collector. The
        // send comes from Dispatchers.IO, and an unconfined dispatcher takes it on that thread.
        val collector =
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.eventFlow.collect { events += it }
            }
        try {
            awaitWork(action)
        } finally {
            collector.cancel()
        }
        return events.toList()
    }

    /** Runs [action], then waits until the jobs it started on the view model scope finish. */
    private suspend fun awaitWork(action: () -> Unit) {
        val scopeJob = viewModel.viewModelScope.coroutineContext.job
        val alreadyRunning = scopeJob.children.toSet()
        action()
        // They run on Dispatchers.IO, outside the test scheduler, so this waits in real time
        withContext(Dispatchers.Default) {
            withTimeout(10_000) {
                while (scopeJob.children.any { it !in alreadyRunning && !it.isCompleted }) {
                    delay(5)
                }
            }
        }
    }

    private fun <T : Any> preference(value: T): Preference<T> = mockk {
        every { get() } returns value
    }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val STORED_PAGE = 2
        const val SELECTED_PAGE = 9
    }
}

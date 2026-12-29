package eu.kanade.tachiyomi.ui.main

import android.app.Application
import eu.kanade.tachiyomi.crash.CrashReport
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.data.updater.AppUpdateResult
import eu.kanade.tachiyomi.util.manga.MangaShortcutManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.domain.navigation.SideNavAlignment
import org.nekomanga.domain.navigation.SideNavMode
import org.nekomanga.usecases.chapters.ResolveShortcutChapterUseCase
import tachiyomi.core.preference.Preference

@OptIn(ExperimentalCoroutinesApi::class)
class MainActivityViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var application: Application
    private lateinit var securityPreferences: SecurityPreferences
    private lateinit var preferences: PreferencesHelper
    private lateinit var downloadManager: DownloadManager
    private lateinit var mangaShortcutManager: MangaShortcutManager
    private lateinit var resolveShortcutChapter: ResolveShortcutChapterUseCase
    private lateinit var updateChecker: AppUpdateChecker
    private lateinit var crashReport: CrashReport

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        application = mockk(relaxed = true)
        securityPreferences = mockk(relaxed = true)
        preferences = mockk(relaxed = true)
        downloadManager = mockk(relaxed = true)
        mangaShortcutManager = mockk(relaxed = true)
        resolveShortcutChapter = mockk()
        updateChecker = mockk()
        crashReport = mockk(relaxed = true)

        val incognitoPref = mockk<Preference<Boolean>> { every { changes() } returns emptyFlow() }
        val alignmentPref =
            mockk<Preference<SideNavAlignment>> { every { changes() } returns emptyFlow() }
        val sideNavModePref =
            mockk<Preference<SideNavMode>> { every { changes() } returns emptyFlow() }

        every { securityPreferences.incognitoMode() } returns incognitoPref
        every { preferences.sideNavIconAlignment() } returns alignmentPref
        every { preferences.sideNavMode() } returns sideNavModePref
        coEvery { updateChecker.checkForUpdate() } returns AppUpdateResult.NoNewUpdate
        coEvery { crashReport.pendingReport() } returns null
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `given zero or negative mangaId when openShortcutChapter then emits no event`() =
        runTest(testDispatcher) {
            // Given
            val viewModel = createViewModel()
            val events = mutableListOf<ResolveShortcutChapterUseCase.ShortcutChapter>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.openReaderEvent.collect { events.add(it) }
                }

            // When
            viewModel.openShortcutChapter(0L)
            viewModel.openShortcutChapter(-1L)
            advanceUntilIdle()

            // Then
            assertTrue(events.isEmpty())
            coVerify(exactly = 0) { resolveShortcutChapter(any()) }
            collector.cancel()
        }

    @Test
    fun `given openReaderEvent emitted before collection when collected then delivers buffered event to first collector`() =
        runTest(testDispatcher) {
            // Given
            val expected =
                ResolveShortcutChapterUseCase.ShortcutChapter(
                    manga = Manga.create("/title/1", "Test Manga").apply { id = 42L },
                    chapter = Chapter.create().apply { id = 100L },
                )
            coEvery { resolveShortcutChapter(42L) } returns expected
            val viewModel = createViewModel()

            // When
            viewModel.openShortcutChapter(42L)
            advanceUntilIdle()
            val received = viewModel.openReaderEvent.first()

            // Then
            assertEquals(expected, received)
        }

    @Test
    fun `given null result from use case when openShortcutChapter then emits no event`() =
        runTest(testDispatcher) {
            // Given
            coEvery { resolveShortcutChapter(42L) } returns null
            val viewModel = createViewModel()
            val events = mutableListOf<ResolveShortcutChapterUseCase.ShortcutChapter>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.openReaderEvent.collect { events.add(it) }
                }

            // When
            viewModel.openShortcutChapter(42L)
            advanceUntilIdle()

            // Then
            assertTrue(events.isEmpty())
            coVerify(exactly = 1) { resolveShortcutChapter(42L) }
            collector.cancel()
        }

    @Test
    fun `given exception from use case when openShortcutChapter then catches safely without crashing or emitting`() =
        runTest(testDispatcher) {
            // Given
            coEvery { resolveShortcutChapter(42L) } throws IllegalStateException("db failure")
            val viewModel = createViewModel()
            val events = mutableListOf<ResolveShortcutChapterUseCase.ShortcutChapter>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.openReaderEvent.collect { events.add(it) }
                }

            // When
            viewModel.openShortcutChapter(42L)
            advanceUntilIdle()

            // Then
            assertTrue(events.isEmpty())
            coVerify(exactly = 1) { resolveShortcutChapter(42L) }
            collector.cancel()
        }

    private fun createViewModel(): MainActivityViewModel =
        MainActivityViewModel(
            application = application,
            securityPreferences = securityPreferences,
            preferences = preferences,
            downloadManager = downloadManager,
            mangaShortcutManager = mangaShortcutManager,
            resolveShortcutChapter = resolveShortcutChapter,
            updateChecker = updateChecker,
            crashReport = crashReport,
        )
}

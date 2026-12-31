package eu.kanade.tachiyomi.ui.setting

import android.app.Application
import android.util.Log
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MangaCategory
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.library.BlockingWork
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.jobs.library.LibraryRepairJob
import eu.kanade.tachiyomi.jobs.library.LibraryRepairer
import eu.kanade.tachiyomi.jobs.library.RepairCheck
import eu.kanade.tachiyomi.jobs.library.RepairGroup
import eu.kanade.tachiyomi.jobs.library.RepairInventory
import eu.kanade.tachiyomi.jobs.library.SkipReason
import eu.kanade.tachiyomi.jobs.library.SkippedEntry
import eu.kanade.tachiyomi.network.NetworkHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.core.network.NetworkPreferences
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.presentation.components.UiText
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class AdvancedSettingsViewModelTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private lateinit var preferences: PreferencesHelper
    private lateinit var readerPreferences: ReaderPreferences
    private lateinit var mangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var networkPreferences: NetworkPreferences
    private lateinit var networkHelper: NetworkHelper
    private lateinit var downloadManager: DownloadManager
    private lateinit var mangaRepository: MangaRepository
    private lateinit var chapterRepository: ChapterRepository
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var historyRepository: HistoryRepository
    private lateinit var application: Application
    private lateinit var libraryRepairer: LibraryRepairer
    private lateinit var libraryRepairGate: LibraryRepairGate
    private lateinit var sendCrashReportsPref: Preference<Boolean>

    private val doubledTitle =
        RepairInventory(
            work = listOf(RepairGroup("uuid", listOf(1L, 2L), "Title")),
            duplicateTitles = 1,
            damagedEntries = 0,
            skipped = emptyList(),
        )

    @BeforeEach
    fun setup() {
        preferences = mockk(relaxed = true)
        sendCrashReportsPref = mockk(relaxed = true)
        every { sendCrashReportsPref.get() } returns true
        every { sendCrashReportsPref.changes() } returns emptyFlow()
        every { preferences.sendCrashReports() } returns sendCrashReportsPref
        readerPreferences = mockk(relaxed = true)
        mangaDetailsPreferences = mockk(relaxed = true)
        networkPreferences = mockk(relaxed = true)
        networkHelper = mockk(relaxed = true)
        downloadManager = mockk(relaxed = true)
        mangaRepository = mockk(relaxed = true)
        chapterRepository = mockk(relaxed = true)
        categoryRepository = mockk(relaxed = true)
        historyRepository = mockk(relaxed = true)
        application = mockk(relaxed = true)
        libraryRepairer = mockk()
        libraryRepairGate = mockk(relaxed = true)

        Injekt.addSingleton(preferences)
        Injekt.addSingleton(readerPreferences)
        Injekt.addSingleton(mangaDetailsPreferences)
        Injekt.addSingleton(networkPreferences)
        Injekt.addSingleton(networkHelper)
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(categoryRepository)
        Injekt.addSingleton(historyRepository)
        Injekt.addSingleton(application)
        Injekt.addSingleton(libraryRepairer)
        Injekt.addSingleton(libraryRepairGate)
        mockkObject(LibraryRepairJob.Companion)
        justRun { LibraryRepairJob.start(any()) }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `reindexDownloads calls downloadManager and emits progress and complete toasts`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            every { downloadManager.isReindexing } returns false
            coEvery { downloadManager.reindexDownloads() } returns true

            val viewModel = AdvancedSettingsViewModel()

            val toastEvents = mutableListOf<UiText>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.toastEvent.toList(toastEvents)
                }

            viewModel.reindexDownloads().join()

            coVerify(exactly = 1) { downloadManager.reindexDownloads() }
            assertEquals(
                listOf(
                    R.string.reindex_downloads_invalidate,
                    R.string.reindex_downloads_complete,
                ),
                toastEvents.map { (it as UiText.StringResource).resourceId },
            )

            job.cancel()
        }

    @Test
    fun `reindexDownloads when already running emits in progress toast and skips reindexing`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            every { downloadManager.isReindexing } returns true

            val viewModel = AdvancedSettingsViewModel()

            val toastEvents = mutableListOf<UiText>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.toastEvent.toList(toastEvents)
                }

            viewModel.reindexDownloads().join()

            coVerify(exactly = 0) { downloadManager.reindexDownloads() }
            assertEquals(
                listOf(R.string.reindex_in_progress),
                toastEvents.map { (it as UiText.StringResource).resourceId },
            )

            job.cancel()
        }

    @Test
    fun `reindexDownloads when downloadManager returns false does not emit complete toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            every { downloadManager.isReindexing } returns false
            coEvery { downloadManager.reindexDownloads() } returns false

            val viewModel = AdvancedSettingsViewModel()

            val toastEvents = mutableListOf<UiText>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.toastEvent.toList(toastEvents)
                }

            viewModel.reindexDownloads().join()

            coVerify(exactly = 1) { downloadManager.reindexDownloads() }
            assertEquals(
                listOf(R.string.reindex_downloads_invalidate),
                toastEvents.map { (it as UiText.StringResource).resourceId },
            )

            job.cancel()
        }

    @Test
    fun `given a folder with no manga when cleanupDownloads then it deletes and counts the folder`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val orphan = downloadFolder("Orphan", files = 1)
            coEvery { mangaRepository.getMangaList() } returns emptyList()
            every { downloadManager.getMangaFolders() } returns listOf(orphan)
            val viewModel = AdvancedSettingsViewModel()

            val toasts =
                toastsDuring(viewModel) {
                    viewModel.cleanupDownloads(removeRead = false, removeNonFavorite = true).join()
                }

            verify(exactly = 1) { orphan.delete() }
            assertEquals(
                listOf(
                    UiText.StringResource(R.string.starting_cleanup),
                    UiText.PluralsResource(R.plurals.cleanup_done, 2, 2),
                ),
                toasts,
            )
        }

    @Test
    fun `given the manga list can't be read when cleanupDownloads then a failure toast and no delete`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val orphan = downloadFolder("Orphan", files = 1)
            coEvery { mangaRepository.getMangaList() } throws IllegalStateException("disk")
            every { downloadManager.getMangaFolders() } returns listOf(orphan)
            val viewModel = AdvancedSettingsViewModel()

            val toasts =
                toastsDuring(viewModel) {
                    viewModel.cleanupDownloads(removeRead = false, removeNonFavorite = true).join()
                }

            verify(exactly = 0) { orphan.delete() }
            assertEquals(
                listOf(
                    UiText.StringResource(R.string.starting_cleanup),
                    UiText.StringResource(R.string.cleanup_failed),
                ),
                toasts,
            )
        }

    @Test
    fun `given the chapters can't be read when cleanupDownloads then a failure toast and no cleanup`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val manga = Manga.create(pathUrl = "/manga/1", title = "Title").apply { id = 1L }
            coEvery { mangaRepository.getMangaList() } returns listOf(manga)
            every { downloadManager.getMangaDirName(manga) } returns "Title"
            every { downloadManager.getMangaFolders() } returns
                listOf(downloadFolder("Title", files = 1))
            coEvery { chapterRepository.getChaptersForMangaIds(listOf(1L)) } throws
                IllegalStateException("disk")
            val viewModel = AdvancedSettingsViewModel()

            val toasts =
                toastsDuring(viewModel) {
                    viewModel.cleanupDownloads(removeRead = true, removeNonFavorite = true).join()
                }

            verify(exactly = 0) { downloadManager.cleanupChapters(any(), any(), any(), any()) }
            assertEquals(
                listOf(
                    UiText.StringResource(R.string.starting_cleanup),
                    UiText.StringResource(R.string.cleanup_failed),
                ),
                toasts,
            )
        }

    @Test
    fun `given keepRead when clearDatabase then it deletes the unread manga and shows the done toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.clearDatabase(keepRead = true).join() }

            coVerify(exactly = 1) { mangaRepository.deleteAllNotInLibraryAndNotRead() }
            coVerify(exactly = 0) { mangaRepository.deleteAllNotInLibrary() }
            coVerify(exactly = 1) { historyRepository.deleteHistoryNoLastRead() }
            assertEquals(
                listOf(UiText.StringResource(R.string.clear_database_completed)),
                toasts,
            )
        }

    @Test
    fun `given the delete fails when clearDatabase then only a failure toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { mangaRepository.deleteAllNotInLibrary() } throws IllegalStateException("disk")
            val viewModel = AdvancedSettingsViewModel()

            val toasts =
                toastsDuring(viewModel) {
                    viewModel.clearDatabase(keepRead = false).join()
                }

            assertEquals(listOf(UiText.StringResource(R.string.cache_delete_error)), toasts)
        }

    @Test
    fun `given the delete fails when clearDatabase then the exception is logged`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val logs = mutableListOf<Pair<String, String?>>()
            val tree =
                object : Timber.Tree() {
                    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                        if (priority == Log.ERROR) logs += message.lines().first() to t?.message
                    }
                }
            coEvery { mangaRepository.deleteAllNotInLibrary() } throws IllegalStateException("disk")
            val viewModel = AdvancedSettingsViewModel()

            Timber.plant(tree)
            try {
                viewModel.clearDatabase(keepRead = false).join()
            } finally {
                Timber.uproot(tree)
            }

            assertEquals(
                listOf<Pair<String, String?>>("Error clearing the database" to "disk"),
                logs,
            )
        }

    @Test
    fun `given the delete is cancelled when clearDatabase then it ends cancelled with no toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { mangaRepository.deleteAllNotInLibrary() } throws
                CancellationException("left the screen")
            val viewModel = AdvancedSettingsViewModel()
            var cancelled = false

            val toasts =
                toastsDuring(viewModel) {
                    val job = viewModel.clearDatabase(keepRead = false)
                    job.join()
                    cancelled = job.isCancelled
                }

            assertEquals(emptyList<UiText>(), toasts)
            assertEquals(true, cancelled)
        }

    @Test
    fun `given two categories with one name when dedupeCategories then the newer one moves into the older`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val older = category(1, "Reading")
            val newer = category(2, "Reading")
            val inNewer =
                MangaCategory().apply {
                    manga_id = 5L
                    category_id = 2
                }
            coEvery { categoryRepository.getCategories() } returns
                listOf(newer, older, category(3, "Other"))
            coEvery { categoryRepository.getMangaCategoriesForCategory(2) } returns listOf(inNewer)
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.dedupeCategories().join() }

            coVerifyOrder {
                categoryRepository.insertMangaCategory(
                    match { it.manga_id == 5L && it.category_id == 1 },
                )
                categoryRepository.deleteCategories(listOf(newer))
            }
            assertEquals(
                listOf(UiText.PluralsResource(R.plurals.category_duplicates_removed, 1, 1)),
                toasts,
            )
        }

    @Test
    fun `given the categories can't be read when dedupeCategories then a failure toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { categoryRepository.getCategories() } throws IllegalStateException("disk")
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.dedupeCategories().join() }

            assertEquals(listOf(UiText.StringResource(R.string.dedupe_categories_failed)), toasts)
        }

    @Test
    fun `given nothing to repair when checkLibraryRepair then a toast and no confirmation`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } returns RepairCheck.NothingToRepair
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.checkLibraryRepair().join() }

            assertEquals(listOf(UiText.StringResource(R.string.library_repair_nothing)), toasts)
            assertEquals(null, viewModel.libraryRepairConfirm.value)
        }

    @Test
    fun `given a doubled title when checkLibraryRepair then the confirmation holds the inventory`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } returns
                RepairCheck.Confirm(doubledTitle)
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.checkLibraryRepair().join() }

            assertEquals(doubledTitle, viewModel.libraryRepairConfirm.value)
            assertEquals(emptyList<UiText>(), toasts)
        }

    @Test
    fun `given titles to repair when checkLibraryRepair then the counts are logged`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val logs = mutableListOf<String>()
            val tree =
                object : Timber.Tree() {
                    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                        if (priority == Log.INFO) logs += message
                    }
                }
            coEvery { libraryRepairer.check(libraryRepairGate) } returns
                RepairCheck.Confirm(
                    RepairInventory(
                        work = listOf(RepairGroup("uuid", listOf(1L, 2L), "Title")),
                        duplicateTitles = 3,
                        damagedEntries = 2,
                        skipped = listOf(SkippedEntry("Other", SkipReason.NotMangaDex)),
                    ),
                )
            val viewModel = AdvancedSettingsViewModel()

            Timber.plant(tree)
            try {
                viewModel.checkLibraryRepair().join()
            } finally {
                Timber.uproot(tree)
            }

            assertEquals(
                listOf(
                    "Library repair check found 3 duplicate titles, 2 damaged entries, 1 skipped",
                ),
                logs,
            )
        }

    @Test
    fun `given a confirmation when startLibraryRepair then the job starts and the confirmation clears`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } returns
                RepairCheck.Confirm(doubledTitle)
            val viewModel = AdvancedSettingsViewModel()
            viewModel.checkLibraryRepair().join()

            viewModel.startLibraryRepair()

            verify(exactly = 1) { LibraryRepairJob.start(application) }
            assertEquals(null, viewModel.libraryRepairConfirm.value)
        }

    @Test
    fun `given a confirmation when dismissLibraryRepair then it clears and no job starts`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } returns
                RepairCheck.Confirm(doubledTitle)
            val viewModel = AdvancedSettingsViewModel()
            viewModel.checkLibraryRepair().join()

            viewModel.dismissLibraryRepair()

            verify(exactly = 0) { LibraryRepairJob.start(any()) }
            assertEquals(null, viewModel.libraryRepairConfirm.value)
        }

    @Test
    fun `given the repair is running when checkLibraryRepair then the running toast shows`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } returns RepairCheck.Running
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.checkLibraryRepair().join() }

            assertEquals(listOf(UiText.StringResource(R.string.library_repair_running)), toasts)
            assertEquals(null, viewModel.libraryRepairConfirm.value)
        }

    @Test
    fun `given a check still counting when checkLibraryRepair runs again then one check runs and one toast shows`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val counting = CompletableDeferred<RepairCheck>()
            coEvery { libraryRepairer.check(libraryRepairGate) } coAnswers { counting.await() }
            val viewModel = AdvancedSettingsViewModel()

            val toasts =
                toastsDuring(viewModel) {
                    val first = viewModel.checkLibraryRepair()
                    val second = viewModel.checkLibraryRepair()
                    assertSame(first, second)
                    counting.complete(RepairCheck.NothingToRepair)
                    first.join()
                    second.join()
                }

            assertEquals(listOf(UiText.StringResource(R.string.library_repair_nothing)), toasts)
            coVerify(exactly = 1) { libraryRepairer.check(libraryRepairGate) }
        }

    @Test
    fun `given the last check ended when checkLibraryRepair runs again then a new check runs`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } returns RepairCheck.NothingToRepair
            val viewModel = AdvancedSettingsViewModel()

            viewModel.checkLibraryRepair().join()
            viewModel.checkLibraryRepair().join()

            coVerify(exactly = 2) { libraryRepairer.check(libraryRepairGate) }
        }

    @Test
    fun `given the last check failed when checkLibraryRepair runs again then a new check runs`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } throws
                IllegalStateException("disk")
            val viewModel = AdvancedSettingsViewModel()

            val toasts =
                toastsDuring(viewModel) {
                    viewModel.checkLibraryRepair().join()
                    viewModel.checkLibraryRepair().join()
                }

            assertEquals(List(2) { UiText.StringResource(R.string.library_repair_error) }, toasts)
            coVerify(exactly = 2) { libraryRepairer.check(libraryRepairGate) }
        }

    @Test
    fun `given running work when checkLibraryRepair then the toast names each kind of work once`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            every { application.getString(R.string.library_repair_work_tracking) } returns
                "tracking sync"
            every { application.getString(R.string.library_repair_work_restore) } returns "restore"
            coEvery { libraryRepairer.check(libraryRepairGate) } returns
                RepairCheck.Blocked(
                    listOf(
                        BlockingWork.TRACKING_SYNC,
                        BlockingWork.DELAYED_TRACKING,
                        BlockingWork.RESTORE,
                    ),
                )
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.checkLibraryRepair().join() }

            assertEquals(
                listOf(
                    UiText.StringResource(
                        R.string.library_repair_blocked,
                        "tracking sync, restore",
                    ),
                ),
                toasts,
            )
            assertEquals(null, viewModel.libraryRepairConfirm.value)
        }

    @Test
    fun `given the check fails when checkLibraryRepair then an error toast and no confirmation`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } throws
                IllegalStateException("disk")
            val viewModel = AdvancedSettingsViewModel()

            val toasts = toastsDuring(viewModel) { viewModel.checkLibraryRepair().join() }

            assertEquals(listOf(UiText.StringResource(R.string.library_repair_error)), toasts)
            assertEquals(null, viewModel.libraryRepairConfirm.value)
        }

    @Test
    fun `given the check is cancelled when checkLibraryRepair then it ends cancelled with no toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            coEvery { libraryRepairer.check(libraryRepairGate) } throws
                CancellationException("left the screen")
            val viewModel = AdvancedSettingsViewModel()
            var cancelled = false

            val toasts =
                toastsDuring(viewModel) {
                    val job = viewModel.checkLibraryRepair()
                    job.join()
                    cancelled = job.isCancelled
                }

            assertEquals(emptyList<UiText>(), toasts)
            assertEquals(true, cancelled)
        }

    @Test
    fun `when setCrashlyticsCollectionEnabled then delegates boolean to setCrashlyticsEnabled`() {
        // Given
        val recorded = mutableListOf<Boolean>()
        val viewModel =
            AdvancedSettingsViewModel(
                application = application,
                setCrashlyticsEnabled = { enabled -> recorded += enabled },
            )

        // When
        viewModel.setCrashlyticsCollectionEnabled(true)
        viewModel.setCrashlyticsCollectionEnabled(false)

        // Then
        assertEquals(listOf(true, false), recorded)
    }

    @Test
    fun `when dumpCrashLogs then executes dumpCrashLogsAction on ioDispatcher`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            var capturedApp: Application? = null
            val viewModel =
                AdvancedSettingsViewModel(
                    application = application,
                    ioDispatcher = ioDispatcher,
                    dumpCrashLogsAction = { app -> capturedApp = app },
                )

            // When
            val job = viewModel.dumpCrashLogs()

            // Then — has not run until ioDispatcher advances
            assertEquals(null, capturedApp)

            job.join()

            assertEquals(application, capturedApp)
            assertEquals(false, job.isCancelled)
        }

    @Test
    fun `given dumpCrashLogsAction throws exception when dumpCrashLogs then catches gracefully without crashing`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val errorLogs = mutableListOf<String>()
            val tree =
                object : Timber.Tree() {
                    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                        if (priority == Log.ERROR) errorLogs += message
                    }
                }
            val viewModel =
                AdvancedSettingsViewModel(
                    application = application,
                    ioDispatcher = ioDispatcher,
                    dumpCrashLogsAction = { throw IllegalStateException("disk full") },
                )

            // When
            Timber.plant(tree)
            val job =
                try {
                    val dumpJob = viewModel.dumpCrashLogs()
                    dumpJob.join()
                    dumpJob
                } finally {
                    Timber.uproot(tree)
                }

            // Then
            assertEquals(false, job.isCancelled)
            assertEquals(true, errorLogs.any { it.contains("Error dumping crash logs") })
        }

    @Test
    fun `given dumpCrashLogsAction throws CancellationException when dumpCrashLogs then job ends cancelled`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val viewModel =
                AdvancedSettingsViewModel(
                    application = application,
                    ioDispatcher = ioDispatcher,
                    dumpCrashLogsAction = { throw CancellationException("cancelled") },
                )

            // When
            val job = viewModel.dumpCrashLogs()
            job.join()

            // Then
            assertEquals(true, job.isCancelled)
        }

    @Test
    fun `given deleteWebViewDataDir returns true when clearWebViewData then emits success toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            var capturedApp: Application? = null
            val viewModel =
                AdvancedSettingsViewModel(
                    application = application,
                    ioDispatcher = ioDispatcher,
                    deleteWebViewDataDir = { app ->
                        capturedApp = app
                        true
                    },
                )

            // When
            val toasts = toastsDuring(viewModel) { viewModel.clearWebViewData().join() }

            // Then
            assertEquals(application, capturedApp)
            assertEquals(listOf(UiText.StringResource(R.string.webview_data_deleted)), toasts)
        }

    @Test
    fun `given deleteWebViewDataDir returns false when clearWebViewData then emits error toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val viewModel =
                AdvancedSettingsViewModel(
                    application = application,
                    ioDispatcher = ioDispatcher,
                    deleteWebViewDataDir = { false },
                )

            // When
            val toasts = toastsDuring(viewModel) { viewModel.clearWebViewData().join() }

            // Then
            assertEquals(listOf(UiText.StringResource(R.string.cache_delete_error)), toasts)
        }

    @Test
    fun `given deleteWebViewDataDir throws exception when clearWebViewData then catches and emits error toast`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val viewModel =
                AdvancedSettingsViewModel(
                    application = application,
                    ioDispatcher = ioDispatcher,
                    deleteWebViewDataDir = { throw SecurityException("permission denied") },
                )

            // When
            val toasts = toastsDuring(viewModel) { viewModel.clearWebViewData().join() }

            // Then
            assertEquals(listOf(UiText.StringResource(R.string.cache_delete_error)), toasts)
        }

    @Test
    fun `given enabled flag when setSendCrashReports then updates preference and Crashlytics`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            var capturedCrashlyticsEnabled: Boolean? = null
            val viewModel =
                AdvancedSettingsViewModel(
                    setCrashlyticsEnabled = { capturedCrashlyticsEnabled = it },
                    preferences = preferences,
                )

            // When
            viewModel.setSendCrashReports(false)

            // Then
            verify(exactly = 1) { sendCrashReportsPref.set(false) }
            assertEquals(false, capturedCrashlyticsEnabled)
        }

    private fun downloadFolder(folderName: String, files: Int): UniFile =
        mockk(relaxed = true) {
            every { name } returns folderName
            every { listFiles() } returns Array(files) { mockk() }
        }

    private fun category(categoryId: Int, categoryName: String): Category =
        Category.create(categoryName).apply { id = categoryId }

    /** The toasts [viewModel] sends while [action] runs. */
    private suspend fun TestScope.toastsDuring(
        viewModel: AdvancedSettingsViewModel,
        action: suspend () -> Unit,
    ): List<UiText> {
        val toasts = mutableListOf<UiText>()
        val collector =
            launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.toastEvent.toList(toasts) }
        action()
        collector.cancel()
        return toasts
    }
}

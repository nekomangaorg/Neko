package eu.kanade.tachiyomi.ui.setting

import android.app.Application
import android.net.Uri
import android.util.Log
import eu.kanade.tachiyomi.data.backup.BackupCreatorJob
import eu.kanade.tachiyomi.data.backup.BackupRestoreJob
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.toTimestampString
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.storage.StoragePreferences
import org.nekomanga.presentation.screens.settings.StorageUsageUiModel
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import tachiyomi.core.preference.Preference
import tachiyomi.core.util.storage.DiskUtil
import timber.log.Timber

class DataStorageSettingsViewModelTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var storagePreferences: StoragePreferences
    private lateinit var application: Application
    private lateinit var chapterCache: ChapterCache
    private lateinit var coverCache: CoverCache
    private lateinit var network: NetworkHelper
    private lateinit var getDateFormatUseCase: GetDateFormatUseCase
    private lateinit var lastAutoBackupPref: Preference<Long>
    private lateinit var lastAutoBackupFlow: MutableStateFlow<Long>

    @BeforeEach
    fun setup() {
        libraryPreferences = mockk(relaxed = true)
        storagePreferences = mockk(relaxed = true)
        application = mockk(relaxed = true)
        chapterCache = mockk(relaxed = true)
        coverCache = mockk(relaxed = true)
        network = mockk(relaxed = true)
        getDateFormatUseCase = mockk()
        lastAutoBackupPref = mockk(relaxed = true)
        lastAutoBackupFlow = MutableStateFlow(0L)

        every { application.cacheDir } returns File("/tmp/neko-cache")
        every { chapterCache.cacheDir } returns File("/tmp/neko-chapter-cache")
        every { coverCache.cacheDir } returns File("/tmp/neko-cover-cache")
        every { coverCache.customCoverCacheDir } returns File("/tmp/neko-custom-cover-cache")
        every { coverCache.onlineCoverDirectory } returns File("/tmp/neko-online-cover-cache")
        every { network.cacheDir } returns File("/tmp/neko-network-cache")

        every { storagePreferences.lastAutoBackupTimestamp() } returns lastAutoBackupPref
        every { lastAutoBackupPref.changes() } returns lastAutoBackupFlow

        mockkObject(BackupCreatorJob.Companion)
        mockkObject(BackupRestoreJob.Companion)
        mockkObject(DiskUtil)

        every { BackupCreatorJob.isManualJobRunningFlow(any()) } returns emptyFlow()
        every { BackupRestoreJob.isRunningFlow(any()) } returns emptyFlow()
        every { DiskUtil.observeDiskSpace(any(), any(), any()) } returns emptyFlow()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private fun createViewModel(
        ioDispatcher: CoroutineDispatcher = mainDispatcherExtension.testDispatcher,
        startBackupCreator: (Uri, Int) -> Unit = { _, _ -> },
        startBackupRestore: (Uri) -> Unit = {},
        loadStorageUsageAction: (() -> List<StorageUsageUiModel>)? = null,
    ): DataStorageSettingsViewModel {
        return if (loadStorageUsageAction != null) {
            DataStorageSettingsViewModel(
                libraryPreferences = libraryPreferences,
                storagePreferences = storagePreferences,
                applicationContext = application,
                chapterCache = chapterCache,
                coverCache = coverCache,
                network = network,
                getDateFormatUseCase = getDateFormatUseCase,
                ioDispatcher = ioDispatcher,
                startBackupCreator = startBackupCreator,
                startBackupRestore = startBackupRestore,
                loadStorageUsageAction = loadStorageUsageAction,
            )
        } else {
            DataStorageSettingsViewModel(
                libraryPreferences = libraryPreferences,
                storagePreferences = storagePreferences,
                applicationContext = application,
                chapterCache = chapterCache,
                coverCache = coverCache,
                network = network,
                getDateFormatUseCase = getDateFormatUseCase,
                ioDispatcher = ioDispatcher,
                startBackupCreator = startBackupCreator,
                startBackupRestore = startBackupRestore,
            )
        }
    }

    @Test
    fun `given valid external storage when collecting storageUsage then emits StorageUsageUiModel on ioDispatcher`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val storageFile = File("/storage/emulated/0")
            every { DiskUtil.getExternalStorages(application) } returns listOf(storageFile)
            every { DiskUtil.getTotalStorageSpace(storageFile) } returns 1_000L
            every { DiskUtil.getAvailableStorageSpace(storageFile) } returns 250L
            every { DiskUtil.readableDiskSize(application, 250L) } returns "250 B"
            every { DiskUtil.readableDiskSize(application, 1_000L) } returns "1000 B"

            val viewModel = createViewModel(ioDispatcher = ioDispatcher)

            // When
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.storageUsage.toList(mutableListOf())
                }

            // Before ioDispatcher executes, initial value is empty
            assertEquals(emptyList<StorageUsageUiModel>(), viewModel.storageUsage.value)

            advanceUntilIdle()

            // Then
            assertEquals(
                listOf(
                    StorageUsageUiModel(
                        path = storageFile.absolutePath,
                        availableSpaceText = "250 B",
                        totalSpaceText = "1000 B",
                        usedRatio = 0.75f,
                    ),
                ),
                viewModel.storageUsage.value,
            )
            collector.cancel()
        }

    @Test
    fun `given invalid total or negative available storage when collecting storageUsage then filters out invalid entries`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val zeroTotal = File("/storage/zero-total")
            val negativeTotal = File("/storage/negative-total")
            val negativeAvailable = File("/storage/negative-avail")
            val validStorage = File("/storage/valid")

            every { DiskUtil.getExternalStorages(application) } returns
                listOf(zeroTotal, negativeTotal, negativeAvailable, validStorage)

            every { DiskUtil.getTotalStorageSpace(zeroTotal) } returns 0L
            every { DiskUtil.getAvailableStorageSpace(zeroTotal) } returns 100L

            every { DiskUtil.getTotalStorageSpace(negativeTotal) } returns -1L
            every { DiskUtil.getAvailableStorageSpace(negativeTotal) } returns 100L

            every { DiskUtil.getTotalStorageSpace(negativeAvailable) } returns 500L
            every { DiskUtil.getAvailableStorageSpace(negativeAvailable) } returns -1L

            every { DiskUtil.getTotalStorageSpace(validStorage) } returns 1_000L
            every { DiskUtil.getAvailableStorageSpace(validStorage) } returns 500L
            every { DiskUtil.readableDiskSize(application, 500L) } returns "500 B"
            every { DiskUtil.readableDiskSize(application, 1_000L) } returns "1000 B"

            val viewModel = createViewModel(ioDispatcher = ioDispatcher)

            // When
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.storageUsage.toList(mutableListOf())
                }
            advanceUntilIdle()

            // Then
            assertEquals(
                listOf(
                    StorageUsageUiModel(
                        path = validStorage.absolutePath,
                        availableSpaceText = "500 B",
                        totalSpaceText = "1000 B",
                        usedRatio = 0.5f,
                    ),
                ),
                viewModel.storageUsage.value,
            )
            collector.cancel()
        }

    @Test
    fun `given available space exceeds total space when collecting storageUsage then clamps available to total`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val storageFile = File("/storage/clamped")
            every { DiskUtil.getExternalStorages(application) } returns listOf(storageFile)
            every { DiskUtil.getTotalStorageSpace(storageFile) } returns 1_000L
            every { DiskUtil.getAvailableStorageSpace(storageFile) } returns 1_500L
            every { DiskUtil.readableDiskSize(application, 1_000L) } returns "1000 B"

            val viewModel = createViewModel(ioDispatcher = ioDispatcher)

            // When
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.storageUsage.toList(mutableListOf())
                }
            advanceUntilIdle()

            // Then
            assertEquals(
                listOf(
                    StorageUsageUiModel(
                        path = storageFile.absolutePath,
                        availableSpaceText = "1000 B",
                        totalSpaceText = "1000 B",
                        usedRatio = 0f,
                    ),
                ),
                viewModel.storageUsage.value,
            )
            collector.cancel()
        }

    @Test
    fun `given empty external storages when collecting storageUsage then emits emptyList`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            every { DiskUtil.getExternalStorages(application) } returns emptyList()

            val viewModel = createViewModel(ioDispatcher = ioDispatcher)

            // When
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.storageUsage.toList(mutableListOf())
                }
            advanceUntilIdle()

            // Then
            assertEquals(emptyList<StorageUsageUiModel>(), viewModel.storageUsage.value)
            collector.cancel()
        }

    @Test
    fun `given loadStorageUsageAction throws exception when collecting storageUsage then catches gracefully and emits emptyList`() =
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
                createViewModel(
                    ioDispatcher = ioDispatcher,
                    loadStorageUsageAction = { throw IllegalStateException("storage read failed") },
                )

            // When
            Timber.plant(tree)
            try {
                val collector =
                    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                        viewModel.storageUsage.toList(mutableListOf())
                    }
                advanceUntilIdle()
                collector.cancel()
            } finally {
                Timber.uproot(tree)
            }

            // Then
            assertEquals(emptyList<StorageUsageUiModel>(), viewModel.storageUsage.value)
            assertTrue(errorLogs.any { it.contains("Failed to load storage usage") })
        }

    @Test
    fun `given loadStorageUsageAction throws CancellationException when collecting storageUsage then rethrows without logging error`() =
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
                createViewModel(
                    ioDispatcher = ioDispatcher,
                    loadStorageUsageAction = { throw CancellationException("cancelled") },
                )

            // When
            Timber.plant(tree)
            try {
                val collector =
                    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                        viewModel.storageUsage.toList(mutableListOf())
                    }
                advanceUntilIdle()
                collector.cancel()
            } finally {
                Timber.uproot(tree)
            }

            // Then — CancellationException is rethrown rather than caught by Throwable handler
            assertEquals(emptyList<StorageUsageUiModel>(), viewModel.storageUsage.value)
            assertEquals(emptyList<String>(), errorLogs)
        }

    @Test
    fun `given lastAutoBackupTimestamp changes when collecting lastAutoBackupText then emits null for 0L and formatted text for non-zero`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            every { getDateFormatUseCase.invoke() } returns dateFormat
            val timestamp = 1_700_000_000_000L
            val expectedFormatted = Date(timestamp).toTimestampString(dateFormat)

            val viewModel = createViewModel()

            // When
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.lastAutoBackupText.toList(mutableListOf())
                }
            advanceUntilIdle()

            // Then — 0L emits null without calling getDateFormatUseCase
            assertNull(viewModel.lastAutoBackupText.value)
            verify(exactly = 0) { getDateFormatUseCase.invoke() }

            // When — non-zero timestamp emits formatted string using GetDateFormatUseCase
            lastAutoBackupFlow.value = timestamp
            advanceUntilIdle()

            // Then
            assertEquals(expectedFormatted, viewModel.lastAutoBackupText.value)
            verify(exactly = 1) { getDateFormatUseCase.invoke() }

            // When — reset back to 0L
            lastAutoBackupFlow.value = 0L
            advanceUntilIdle()

            // Then
            assertNull(viewModel.lastAutoBackupText.value)
            collector.cancel()
        }

    @Test
    fun `when getBackupFilename then returns filename matching Backup filenameRegex`() {
        // Given
        val viewModel = createViewModel()

        // When
        val filename = viewModel.getBackupFilename()

        // Then
        assertTrue(
            Backup.filenameRegex.matches(filename),
            "Expected '$filename' to match Backup.filenameRegex",
        )
    }

    @Test
    fun `when createBackup and restoreBackup then invoke injected job starters`() {
        // Given
        val backupUri = mockk<Uri>()
        val restoreUri = mockk<Uri>()
        var capturedBackupCall: Pair<Uri, Int>? = null
        var capturedRestoreUri: Uri? = null

        val viewModel =
            createViewModel(
                startBackupCreator = { uri, flags -> capturedBackupCall = uri to flags },
                startBackupRestore = { uri -> capturedRestoreUri = uri },
            )

        // When
        viewModel.createBackup(backupUri, 7)
        viewModel.restoreBackup(restoreUri)

        // Then
        assertEquals(backupUri to 7, capturedBackupCall)
        assertEquals(restoreUri, capturedRestoreUri)
    }
}

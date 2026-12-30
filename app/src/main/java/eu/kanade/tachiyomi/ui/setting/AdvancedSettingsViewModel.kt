package eu.kanade.tachiyomi.ui.setting

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.crashlytics.FirebaseCrashlytics
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.jobs.library.LibraryRepairJob
import eu.kanade.tachiyomi.jobs.library.LibraryRepairer
import eu.kanade.tachiyomi.jobs.library.RepairCheck
import eu.kanade.tachiyomi.jobs.library.RepairInventory
import eu.kanade.tachiyomi.jobs.library.names
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.CrashLogUtil
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.launchUI
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.nekomanga.R
import org.nekomanga.core.network.NetworkPreferences
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

// This class just holds some injects.  If a settings screen requires
class AdvancedSettingsViewModel(
    private val application: Application = Injekt.get(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val setCrashlyticsEnabled: (Boolean) -> Unit = { enabled ->
        FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = enabled
    },
    private val dumpCrashLogsAction: suspend (Application) -> Unit = { app ->
        CrashLogUtil(app).dumpLogs()
    },
    private val deleteWebViewDataDir: (Application) -> Boolean = { app ->
        val dataDir = app.applicationInfo.dataDir
        if (dataDir == null) {
            false
        } else {
            val dir = File("$dataDir/app_webview/")
            !dir.exists() || dir.deleteRecursively()
        }
    },
    private val preferences: PreferencesHelper = Injekt.get(),
) : ViewModel() {

    val readerPreferences: ReaderPreferences by injectLazy()

    val mangaDetailsPreferences: MangaDetailsPreferences by injectLazy()
    val networkPreference: NetworkPreferences by injectLazy()
    val networkHelper: NetworkHelper by injectLazy()

    val downloadManager: DownloadManager by injectLazy()

    val historyRepository: HistoryRepository by injectLazy()

    val categoryRepository: CategoryRepository by injectLazy()

    val chapterRepository: ChapterRepository by injectLazy()

    val mangaRepository: MangaRepository by injectLazy()

    private val libraryRepairer: LibraryRepairer by injectLazy()

    private val libraryRepairGate: LibraryRepairGate by injectLazy()

    private val _uiState =
        MutableStateFlow(
            AdvancedSettingsUiState(sendCrashReports = preferences.sendCrashReports().get()),
        )
    val uiState = _uiState.asStateFlow()

    private val _toastEvent = MutableSharedFlow<UiText>()
    val toastEvent = _toastEvent.asSharedFlow()

    private val _libraryRepairConfirm = MutableStateFlow<RepairInventory?>(null)

    /** What a repair would do, while the confirmation dialog shows. */
    val libraryRepairConfirm = _libraryRepairConfirm.asStateFlow()

    /** The last repair check, so a tap while it counts gets it instead of a second check. */
    private var libraryRepairCheck: Job? = null

    init {
        preferences.sendCrashReports().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(sendCrashReports = enabled) }
        }
    }

    fun clearNetworkCookies() {
        viewModelScope.launchUI {
            networkHelper.cookieManager.removeAll()
            _toastEvent.emit(UiText.StringResource(R.string.cookies_cleared))
        }
    }

    fun cleanupDownloads(removeRead: Boolean, removeNonFavorite: Boolean): Job =
        viewModelScope.launchNonCancellable {
            toastOnFailure("Error cleaning up downloads", R.string.cleanup_failed) {
                _toastEvent.emit(UiText.StringResource(R.string.starting_cleanup))
                var foldersCleared = 0
                val mangaMap =
                    mangaRepository.getMangaList().associateBy {
                        downloadManager.getMangaDirName(it)
                    }
                val mangaFolders = downloadManager.getMangaFolders()

                val chaptersByMangaId =
                    mangaFolders
                        .mapNotNull { mangaMap[it.name]?.id }
                        .chunked(900)
                        .map { chunk -> async { chapterRepository.getChaptersForMangaIds(chunk) } }
                        .awaitAll()
                        .flatten()
                        .groupBy { it.manga_id }

                for (mangaFolder in mangaFolders) {
                    val manga = mangaMap[mangaFolder.name]
                    if (manga == null) {
                        // download is orphaned delete it if remove non favorited is enabled
                        if (removeNonFavorite) {
                            foldersCleared += 1 + (mangaFolder.listFiles()?.size ?: 0)
                            mangaFolder.delete()
                        }
                        continue
                    }
                    val chapterList = chaptersByMangaId[manga.id] ?: emptyList()
                    foldersCleared +=
                        downloadManager.cleanupChapters(
                            chapterList,
                            manga,
                            removeRead,
                            removeNonFavorite,
                        )
                }
                val stringResource =
                    if (foldersCleared == 0) {
                        UiText.StringResource(R.string.no_folders_to_cleanup)
                    } else {
                        UiText.PluralsResource(
                            R.plurals.cleanup_done,
                            foldersCleared,
                            foldersCleared,
                        )
                    }

                _toastEvent.emit(stringResource)
            }
        }

    fun clearDatabase(keepRead: Boolean): Job = viewModelScope.launchUI {
        toastOnFailure("Error clearing the database", R.string.cache_delete_error) {
            mangaDetailsPreferences.coverVibrantColors().delete()
            if (keepRead) {
                mangaRepository.deleteAllNotInLibraryAndNotRead()
            } else {
                mangaRepository.deleteAllNotInLibrary()
            }
            historyRepository.deleteHistoryNoLastRead()

            _toastEvent.emit(UiText.StringResource(R.string.clear_database_completed))
        }
    }

    fun reindexDownloads(): Job = viewModelScope.launchNonCancellable {
        if (downloadManager.isReindexing) {
            _toastEvent.emit(UiText.StringResource(R.string.reindex_in_progress))
            return@launchNonCancellable
        }
        _toastEvent.emit(UiText.StringResource(R.string.reindex_downloads_invalidate))
        val completed = downloadManager.reindexDownloads()
        if (completed) {
            _toastEvent.emit(UiText.StringResource(R.string.reindex_downloads_complete))
        }
    }

    fun dedupeCategories(): Job = viewModelScope.launchNonCancellable {
        toastOnFailure("Error removing duplicate categories", R.string.dedupe_categories_failed) {
            val categories = categoryRepository.getCategories()

            val categoriesByName = categories.groupBy { it.name }

            var duplicates = 0
            for ((_, categories) in categoriesByName) {
                if (categories.size > 1) {
                    val oldest = categories.minBy { it.id!! }
                    val others = categories.filter { it.id != oldest.id }
                    val mangaCategoryToMove = others.flatMap {
                        categoryRepository.getMangaCategoriesForCategory(it.id!!)
                    }
                    if (mangaCategoryToMove.isNotEmpty()) {
                        mangaCategoryToMove.forEach {
                            it.category_id = oldest.id!!
                            categoryRepository.insertMangaCategory(it)
                        }
                    }
                    categoryRepository.deleteCategories(others)

                    duplicates++
                }
            }
            val stringResource =
                if (duplicates == 0) {
                    UiText.StringResource(R.string.no_duplicate_categories)
                } else {
                    UiText.PluralsResource(
                        R.plurals.category_duplicates_removed,
                        duplicates,
                        duplicates,
                    )
                }
            _toastEvent.emit(stringResource)
        }
    }

    /**
     * Runs [action] and, if it throws an [Exception], logs [logMessage] and shows [errorToast]. A
     * [CancellationException] is rethrown. An [Error] is left uncaught on purpose, so running out
     * of memory still crashes the app. [action] runs in its own scope. Without it, a failed `async`
     * in [action] would cancel the calling coroutine, and the app would crash even though the
     * exception is caught here.
     */
    private suspend fun toastOnFailure(
        logMessage: String,
        @StringRes errorToast: Int,
        action: suspend CoroutineScope.() -> Unit,
    ) {
        try {
            coroutineScope(action)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TimberKt.e(e) { logMessage }
            _toastEvent.emit(UiText.StringResource(errorToast))
        }
    }

    /**
     * Counts what a repair would do and asks for confirmation, or says why it can't start. A tap
     * while the count runs gets the check in progress, so the result shows once. Call it on the
     * main thread only, since [libraryRepairCheck] has no lock.
     */
    fun checkLibraryRepair(): Job =
        libraryRepairCheck?.takeIf { it.isActive }
            ?: launchLibraryRepairCheck().also { libraryRepairCheck = it }

    private fun launchLibraryRepairCheck(): Job = viewModelScope.launchIO {
        val toast =
            try {
                when (val check = libraryRepairer.check(libraryRepairGate)) {
                    RepairCheck.Running -> UiText.StringResource(R.string.library_repair_running)
                    is RepairCheck.Blocked ->
                        UiText.StringResource(
                            R.string.library_repair_blocked,
                            check.work.names(application),
                        )
                    RepairCheck.NothingToRepair ->
                        UiText.StringResource(R.string.library_repair_nothing)
                    is RepairCheck.Confirm -> {
                        val inventory = check.inventory
                        TimberKt.i {
                            "Library repair check found ${inventory.duplicateTitles} duplicate " +
                                "titles, ${inventory.damagedEntries} damaged entries, " +
                                "${inventory.skipped.size} skipped"
                        }
                        _libraryRepairConfirm.value = inventory
                        null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Library repair check failed" }
                UiText.StringResource(R.string.library_repair_error)
            }
        // Emit inside the job, so that a tap until the toast is sent gets this check
        toast?.let { _toastEvent.emit(it) }
    }

    fun startLibraryRepair() {
        _libraryRepairConfirm.value = null
        LibraryRepairJob.start(application)
    }

    fun dismissLibraryRepair() {
        _libraryRepairConfirm.value = null
    }

    fun setSendCrashReports(enabled: Boolean) {
        preferences.sendCrashReports().set(enabled)
        setCrashlyticsCollectionEnabled(enabled)
    }

    fun setCrashlyticsCollectionEnabled(enabled: Boolean) {
        setCrashlyticsEnabled(enabled)
    }

    fun dumpCrashLogs(): Job =
        viewModelScope.launch(ioDispatcher) {
            try {
                dumpCrashLogsAction(application)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Error dumping crash logs" }
            }
        }

    fun clearWebViewData(): Job =
        viewModelScope.launch(ioDispatcher) {
            try {
                if (deleteWebViewDataDir(application)) {
                    _toastEvent.emit(UiText.StringResource(R.string.webview_data_deleted))
                } else {
                    TimberKt.e { "Failed to delete webview data directory" }
                    _toastEvent.emit(UiText.StringResource(R.string.cache_delete_error))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Error clearing webview data" }
                _toastEvent.emit(UiText.StringResource(R.string.cache_delete_error))
            }
        }
}

@Immutable data class AdvancedSettingsUiState(val sendCrashReports: Boolean = true)

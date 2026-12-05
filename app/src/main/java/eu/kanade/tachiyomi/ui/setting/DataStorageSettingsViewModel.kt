package eu.kanade.tachiyomi.ui.setting

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.backup.BackupCreatorJob
import eu.kanade.tachiyomi.data.backup.BackupRestoreJob
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.coil.CoilDiskCache
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.toTimestampString
import java.io.File
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import org.nekomanga.R
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.storage.StoragePreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.settings.CacheData
import org.nekomanga.presentation.screens.settings.StorageUsageUiModel
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DataStorageSettingsViewModel(
    val libraryPreferences: LibraryPreferences = Injekt.get(),
    val storagePreferences: StoragePreferences = Injekt.get(),
    val applicationContext: Application = Injekt.get(),
    val chapterCache: ChapterCache = Injekt.get(),
    val coverCache: CoverCache = Injekt.get(),
    val network: NetworkHelper = Injekt.get(),
    private val getDateFormatUseCase: GetDateFormatUseCase = Injekt.get(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val startBackupCreator: (Uri, Int) -> Unit = { uri, flags ->
        BackupCreatorJob.startNow(applicationContext, uri, flags)
    },
    private val startBackupRestore: (Uri) -> Unit = { uri ->
        BackupRestoreJob.start(applicationContext, uri)
    },
    private val loadStorageUsageAction: () -> List<StorageUsageUiModel> = {
        DiskUtil.getExternalStorages(applicationContext).mapNotNull { file ->
            val total = DiskUtil.getTotalStorageSpace(file)
            val available = DiskUtil.getAvailableStorageSpace(file)
            if (total <= 0L || available < 0L) {
                return@mapNotNull null
            }
            val clampedAvailable = available.coerceAtMost(total)
            val usedRatio = (1f - (clampedAvailable / total.toFloat())).coerceIn(0f, 1f)
            StorageUsageUiModel(
                path = file.absolutePath,
                availableSpaceText =
                    DiskUtil.readableDiskSize(applicationContext, clampedAvailable),
                totalSpaceText = DiskUtil.readableDiskSize(applicationContext, total),
                usedRatio = usedRatio,
            )
        }
    },
) : ViewModel() {

    private val _toastEvent = MutableSharedFlow<UiText.StringResource>(extraBufferCapacity = 1)
    val toastEvent = _toastEvent.asSharedFlow()

    private val _cacheData = MutableStateFlow(CacheData())

    val cacheData = _cacheData.asStateFlow()

    private val _isBackupRunning = MutableStateFlow(false)
    val isBackupRunning = _isBackupRunning.asStateFlow()

    private val _isRestoreRunning = MutableStateFlow(false)
    val isRestoreRunning = _isRestoreRunning.asStateFlow()

    val storageUsage: StateFlow<List<StorageUsageUiModel>> = flow {
        emit(loadStorageUsage())
    }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val lastAutoBackupText: StateFlow<String?> =
        storagePreferences
            .lastAutoBackupTimestamp()
            .changes()
            .map { timestamp ->
                if (timestamp == 0L) {
                    null
                } else {
                    Date(timestamp).toTimestampString(getDateFormatUseCase())
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = null,
            )

    init {
        BackupCreatorJob.isManualJobRunningFlow(applicationContext).observeAndUpdate(
            viewModelScope,
        ) { isRunning ->
            _isBackupRunning.value = isRunning
        }

        BackupRestoreJob.isRunningFlow(applicationContext).observeAndUpdate(viewModelScope) {
            isRunning ->
            _isRestoreRunning.value = isRunning
        }

        DiskUtil.observeDiskSpace(applicationContext.cacheDir, applicationContext).observeAndUpdate(
            viewModelScope,
        ) { newSize ->
            _cacheData.update { it.copy(parentCacheSize = newSize) }
        }

        DiskUtil.observeDiskSpace(chapterCache.cacheDir, applicationContext).observeAndUpdate(
            viewModelScope,
        ) { newSize ->
            _cacheData.update { it.copy(chapterDiskCacheSize = newSize) }
        }

        DiskUtil.observeDiskSpace(coverCache.cacheDir, applicationContext).observeAndUpdate(
            viewModelScope,
        ) { newSize ->
            _cacheData.update { it.copy(coverCacheSize = newSize) }
        }

        DiskUtil.observeDiskSpace(coverCache.customCoverCacheDir, applicationContext)
            .observeAndUpdate(viewModelScope) { newSize ->
                _cacheData.update { it.copy(customCoverCacheSize = newSize) }
            }
        DiskUtil.observeDiskSpace(coverCache.onlineCoverDirectory, applicationContext)
            .observeAndUpdate(viewModelScope) { newSize ->
                _cacheData.update { it.copy(onlineCoverCacheSize = newSize) }
            }
        DiskUtil.observeDiskSpace(
                File(applicationContext.cacheDir, CoilDiskCache.FOLDER_NAME),
                applicationContext,
            )
            .observeAndUpdate(viewModelScope) { newSize ->
                _cacheData.update { it.copy(imageCacheSize = newSize) }
            }
        DiskUtil.observeDiskSpace(network.cacheDir, applicationContext).observeAndUpdate(
            viewModelScope,
        ) { newSize ->
            _cacheData.update { it.copy(networkCacheSize = newSize) }
        }

        DiskUtil.observeDiskSpace(applicationContext.cacheDir, applicationContext, true)
            .observeAndUpdate(viewModelScope) { newSize ->
                _cacheData.update { it.copy(tempFileCacheSize = newSize) }
            }
    }

    fun clearParentCache(cacheType: CacheType) {
        viewModelScope.launchNonCancellable {
            launchIO {
                when (cacheType) {
                    CacheType.Parent ->
                        DiskUtil.cleanupDiskSpace(applicationContext.cacheDir, applicationContext)
                    CacheType.ChapterDisk -> chapterCache.deleteCache()
                    CacheType.Cover -> coverCache.deleteOldCovers()
                    CacheType.CustomCover -> coverCache.deleteAllCustomCachedCovers()
                    CacheType.OnlineCover -> coverCache.deleteAllCachedCovers()
                    CacheType.Image ->
                        DiskUtil.cleanupDiskSpace(
                            File(applicationContext.cacheDir, CoilDiskCache.FOLDER_NAME),
                            applicationContext,
                        )
                    CacheType.Network ->
                        DiskUtil.cleanupDiskSpace(network.cacheDir, applicationContext)
                    CacheType.Temp ->
                        DiskUtil.cleanupDiskSpace(
                            applicationContext.cacheDir,
                            applicationContext,
                            true,
                        )
                }
            }
            _toastEvent.emit(UiText.StringResource(R.string.cache_cleared))
        }
    }

    fun getBackupFilename(): String = Backup.getBackupFilename()

    fun createBackup(uri: Uri, flags: Int) {
        startBackupCreator(uri, flags)
    }

    fun restoreBackup(uri: Uri) {
        startBackupRestore(uri)
    }

    private fun loadStorageUsage(): List<StorageUsageUiModel> {
        return try {
            loadStorageUsageAction()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TimberKt.e(e) { "Failed to load storage usage" }
            emptyList()
        }
    }
}

enum class CacheType {
    Parent,
    ChapterDisk,
    Cover,
    CustomCover,
    OnlineCover,
    Image,
    Network,
    Temp,
}

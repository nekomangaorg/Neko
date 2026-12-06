package org.nekomanga.presentation.screens.settings.screens

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import eu.kanade.tachiyomi.ui.setting.CacheType
import eu.kanade.tachiyomi.util.system.MiuiUtil
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.flow.SharedFlow
import org.nekomanga.R
import org.nekomanga.domain.storage.StoragePreferences
import org.nekomanga.presentation.components.ButtonGroup
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.dialog.CreateBackupDialog
import org.nekomanga.presentation.components.dialog.RestoreDialog
import org.nekomanga.presentation.components.storage.storageLocationPicker
import org.nekomanga.presentation.components.storage.storageLocationText
import org.nekomanga.presentation.screens.settings.CacheData
import org.nekomanga.presentation.screens.settings.Preference
import org.nekomanga.presentation.screens.settings.StorageUsageUiModel
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm
import org.nekomanga.presentation.theme.Size

internal class DataStorageSettingsScreen(
    incognitoMode: Boolean,
    val storagePreferences: StoragePreferences,
    val cacheData: CacheData,
    val storageUsage: List<StorageUsageUiModel>,
    val lastAutoBackupText: String?,
    val isBackupRunning: Boolean,
    val isRestoreRunning: Boolean,
    val getBackupFilename: () -> String,
    val createBackup: (Uri, Int) -> Unit,
    val restoreBackup: (Uri) -> Unit,
    val clearCache: (CacheType) -> Unit,
    val toastEvent: SharedFlow<UiText.StringResource>,
    onNavigationIconClick: (() -> Unit)?,
) : SearchableSettings(onNavigationIconClick, incognitoMode) {

    override fun getTitleRes(): Int = R.string.data_storage

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current

        LaunchedEffect(toastEvent) {
            toastEvent.collect { event -> context.toast(event.resourceId) }
        }

        val pickStorageLocation = storageLocationPicker(storagePreferences.baseStorageDirectory())

        return listOf(
            Preference.PreferenceItem.TextPreference(
                title = stringResource(R.string.storage_location),
                subtitle = storageLocationText(storagePreferences.baseStorageDirectory()),
                onClick = { pickStorageLocation.launch(null) },
            ),
            backupAndRestoreGroup(context),
            storageGroup(storageUsage),
            cacheGroup(cacheData, clearCache),
        )
    }

    @Composable
    private fun storageGroup(
        storages: List<StorageUsageUiModel>,
    ): Preference.PreferenceGroup {
        val infoPreference =
            Preference.PreferenceItem.InfoPreference(
                stringResource(R.string.storage_usage_info),
            )
        val preferenceItems =
            if (storages.isEmpty()) {
                listOf(infoPreference)
            } else {
                listOf(
                    infoPreference,
                    Preference.PreferenceItem.CustomPreference(
                        title = "",
                        content = {
                            Column(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = Size.medium, vertical = Size.small),
                                verticalArrangement = Arrangement.spacedBy(Size.small),
                            ) {
                                storages.forEach { storage ->
                                    Column(verticalArrangement = Arrangement.spacedBy(Size.tiny)) {
                                        Text(
                                            text = storage.path,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )

                                        LinearProgressIndicator(
                                            progress = { storage.usedRatio },
                                            modifier =
                                                Modifier.fillMaxWidth()
                                                    .height(Size.small)
                                                    .clip(RoundedCornerShape(Size.tiny)),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                        )

                                        Text(
                                            text =
                                                stringResource(
                                                    R.string.available_disk_space_info,
                                                    storage.availableSpaceText,
                                                    storage.totalSpaceText,
                                                ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        },
                    ),
                )
            }

        return Preference.PreferenceGroup(
            title = stringResource(R.string.storage_usage),
            preferenceItems = preferenceItems,
        )
    }

    @Composable
    private fun backupAndRestoreGroup(context: Context): Preference.PreferenceGroup {
        val formattedTime = lastAutoBackupText ?: stringResource(R.string.never)
        val backupInfoText =
            stringResource(R.string.backup_info) +
                "\n\n" +
                stringResource(R.string.last_auto_backup_info, formattedTime)

        var showCreateBackupDialog by rememberSaveable { mutableStateOf(false) }
        var showRestoreDialog by rememberSaveable { mutableStateOf(false) }
        var restoreUri by rememberSaveable { mutableStateOf<Uri?>(null) }

        var pendingBackupFlags by rememberSaveable { mutableStateOf<Int?>(null) }

        val chooseBackupDir =
            rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/*"),
                onResult = { uri: Uri? ->
                    val flags = pendingBackupFlags
                    pendingBackupFlags = null
                    if (uri != null && flags != null) {
                        createBackup(uri, flags)
                    }
                },
            )

        val chooseRestoreFile =
            rememberLauncherForActivityResult(
                contract = ActivityResultContracts.GetContent(),
                onResult = { uri: Uri? ->
                    if (uri != null) {
                        restoreUri = uri
                        showRestoreDialog = true
                    }
                },
            )

        if (showCreateBackupDialog) {
            CreateBackupDialog(
                onDismiss = { showCreateBackupDialog = false },
                onConfirm = { backupFlags ->
                    pendingBackupFlags = backupFlags
                    chooseBackupDir.launch(getBackupFilename())
                },
            )
        }
        if (showRestoreDialog) {
            restoreUri?.let { uri ->
                RestoreDialog(
                    uri = uri,
                    onDismiss = {
                        showRestoreDialog = false
                        restoreUri = null
                    },
                    onConfirm = {
                        restoreBackup(uri)
                        restoreUri = null
                    },
                )
            }
        }

        return Preference.PreferenceGroup(
            title = stringResource(R.string.backup_and_restore),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.CustomPreference(
                        title = stringResource(R.string.backup),
                        content = {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = Size.medium),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                ButtonGroup(
                                    items = listOf("create", "restore"),
                                    selectedItem = "",
                                    onItemClick = { action ->
                                        if (action == "create") {
                                            if (
                                                MiuiUtil.isMiui() &&
                                                    MiuiUtil.isMiuiOptimizationDisabled()
                                            ) {
                                                context.toast(
                                                    R.string.restore_miui_warning,
                                                    Toast.LENGTH_LONG,
                                                )
                                            }
                                            if (!isBackupRunning) {
                                                showCreateBackupDialog = !showCreateBackupDialog
                                            } else {
                                                context.toast(R.string.backup_in_progress)
                                            }
                                        } else {
                                            if (
                                                MiuiUtil.isMiui() &&
                                                    MiuiUtil.isMiuiOptimizationDisabled()
                                            ) {
                                                context.toast(
                                                    R.string.restore_miui_warning,
                                                    Toast.LENGTH_LONG,
                                                )
                                            }
                                            if (!isRestoreRunning) {
                                                chooseRestoreFile.launch("*/*")
                                            } else {
                                                context.toast(R.string.restore_in_progress)
                                            }
                                        }
                                    },
                                ) { action ->
                                    val text =
                                        if (action == "create") stringResource(R.string.create)
                                        else stringResource(R.string.restore)
                                    Text(
                                        text = text,
                                        modifier =
                                            Modifier.padding(
                                                horizontal = Size.huge,
                                                vertical = Size.tiny,
                                            ),
                                        fontWeight = FontWeight.Medium,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        },
                    ),
                    Preference.PreferenceItem.ListPreference(
                        pref = storagePreferences.backupInterval(),
                        title = stringResource(R.string.automatic_backups),
                        entries =
                            mapOf(
                                0 to stringResource(R.string.off),
                                6 to stringResource(R.string.every_6_hours),
                                12 to stringResource(R.string.every_12_hours),
                                24 to stringResource(R.string.daily),
                                48 to stringResource(R.string.every_2_days),
                                168 to stringResource(R.string.weekly),
                            ),
                    ),
                    Preference.PreferenceItem.InfoPreference(backupInfoText),
                ),
        )
    }

    @Composable
    private fun cacheGroup(
        cacheData: CacheData,
        clearCache: (CacheType) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(R.string.cache),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.parent_cache_folder),
                        subtitle = stringResource(R.string.used_, cacheData.parentCacheSize),
                        onClick = { clearCache(CacheType.Parent) },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.chapter_disk_cache),
                        subtitle = stringResource(R.string.used_, cacheData.chapterDiskCacheSize),
                        onClick = { clearCache(CacheType.ChapterDisk) },
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        title = stringResource(R.string.auto_clear_chapter_cache),
                        pref = storagePreferences.autoClearChapterCache(),
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.cover_cache),
                        subtitle = stringResource(R.string.used_, cacheData.coverCacheSize),
                        onClick = { clearCache(CacheType.Cover) },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.custom_cover_cache),
                        subtitle = stringResource(R.string.used_, cacheData.customCoverCacheSize),
                        onClick = { clearCache(CacheType.CustomCover) },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.online_cover_cache),
                        subtitle = stringResource(R.string.used_, cacheData.onlineCoverCacheSize),
                        onClick = { clearCache(CacheType.OnlineCover) },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.image_cache),
                        subtitle = stringResource(R.string.used_, cacheData.imageCacheSize),
                        onClick = { clearCache(CacheType.Image) },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.network_cache),
                        subtitle = stringResource(R.string.used_, cacheData.networkCacheSize),
                        onClick = { clearCache(CacheType.Network) },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.temp_file_cache),
                        subtitle = stringResource(R.string.used_, cacheData.tempFileCacheSize),
                        onClick = { clearCache(CacheType.Temp) },
                    ),
                ),
        )
    }

    companion object : SearchTermProvider {
        @Composable
        override fun getSearchTerms(): List<SearchTerm> {
            return listOf(
                SearchTerm(title = stringResource(R.string.storage_location)),
                SearchTerm(
                    title = stringResource(R.string.storage_usage),
                    group = stringResource(R.string.storage_usage),
                ),
                SearchTerm(
                    title = stringResource(R.string.backup),
                    group = stringResource(R.string.backup_and_restore),
                ),
                SearchTerm(
                    title = stringResource(R.string.automatic_backups),
                    group = stringResource(R.string.backup_and_restore),
                ),
                SearchTerm(
                    title = stringResource(R.string.parent_cache_folder),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.chapter_disk_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.auto_clear_chapter_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.cover_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.custom_cover_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.online_cover_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.image_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.network_cache),
                    group = stringResource(R.string.cache),
                ),
                SearchTerm(
                    title = stringResource(R.string.temp_file_cache),
                    group = stringResource(R.string.cache),
                ),
            )
        }
    }
}

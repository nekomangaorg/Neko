package org.nekomanga.presentation.screens.settings.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.ui.setting.DownloadSettingsUiState
import org.nekomanga.R
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.presentation.screens.settings.Preference
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm
import org.nekomanga.presentation.screens.settings.widgets.TriStateListDialog

internal class DownloadSettingsScreen(
    incognitoMode: Boolean,
    val uiState: DownloadSettingsUiState,
    val readerPreferences: ReaderPreferences,
    val allCategories: List<CategoryItem>,
    val onDownloadOnlyOverUnmeteredChanged: (Boolean) -> Unit,
    val onSaveChaptersAsCBZChanged: (Boolean) -> Unit,
    val onRemoveAfterMarkedAsReadChanged: (Boolean) -> Unit,
    val onRemoveAfterReadSlotsChanged: (Int) -> Unit,
    val onDownloadNewChaptersChanged: (Boolean) -> Unit,
    val onDownloadNewChapterCategoriesChanged: (Set<String>, Set<String>) -> Unit,
    val onAutoDownloadWhileReadingChanged: (Int) -> Unit,
    val onDeleteRemovedChaptersChanged: (Int) -> Unit,
    onNavigationIconClick: (() -> Unit)?,
) : SearchableSettings(onNavigationIconClick, incognitoMode) {
    override fun getTitleRes(): Int = R.string.downloads

    @Composable
    override fun getPreferences(): List<Preference> {
        return listOf(
            Preference.PreferenceItem.BasicSwitchPreference(
                checked = uiState.downloadOnlyOverUnmetered,
                title = stringResource(R.string.only_download_over_unmetered),
                onValueChanged = { enabled ->
                    onDownloadOnlyOverUnmeteredChanged(enabled)
                    true
                },
            ),
            Preference.PreferenceItem.BasicSwitchPreference(
                checked = uiState.saveChaptersAsCBZ,
                title = stringResource(R.string.save_chapters_as_cbz),
                onValueChanged = { enabled ->
                    onSaveChaptersAsCBZChanged(enabled)
                    true
                },
            ),
            Preference.PreferenceItem.SwitchPreference(
                pref = readerPreferences.splitTallImagesDownload(),
                title = stringResource(R.string.split_tall_images_download),
                subtitle = stringResource(R.string.split_tall_images_summary),
            ),
            removeAfterReadGroup(),
            downloadNewChaptersGroup(),
            downloadAheadGroup(),
            automaticRemovalGroup(),
        )
    }

    @Composable
    fun removeAfterReadGroup(): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(R.string.remove_after_read),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.BasicSwitchPreference(
                        checked = uiState.removeAfterMarkedAsRead,
                        title = stringResource(R.string.remove_when_marked_as_read),
                        onValueChanged = { enabled ->
                            onRemoveAfterMarkedAsReadChanged(enabled)
                            true
                        },
                    ),
                    Preference.PreferenceItem.BasicListPreference(
                        value = uiState.removeAfterReadSlots,
                        title = stringResource(R.string.remove_after_read),
                        entries =
                            mapOf(
                                -1 to stringResource(R.string.never),
                                0 to stringResource(R.string.last_read_chapter),
                                1 to stringResource(R.string.second_to_last),
                                2 to stringResource(R.string.third_to_last),
                                3 to stringResource(R.string.fourth_to_last),
                                4 to stringResource(R.string.fifth_to_last),
                            ),
                        onValueChanged = { slots ->
                            onRemoveAfterReadSlotsChanged(slots)
                            true
                        },
                    ),
                ),
        )
    }

    @Composable
    fun downloadNewChaptersGroup(): Preference.PreferenceGroup {
        var showCategoriesDialog by rememberSaveable { mutableStateOf(false) }

        if (showCategoriesDialog) {
            TriStateListDialog(
                title = stringResource(R.string.categories),
                items = allCategories,
                initialChecked =
                    uiState.includedCategories.mapNotNull { id ->
                        allCategories.find { it.id.toString() == id }
                    },
                initialInversed =
                    uiState.excludedCategories.mapNotNull { id ->
                        allCategories.find { it.id.toString() == id }
                    },
                itemLabel = { it.name },
                onDismissRequest = { showCategoriesDialog = false },
                onValueChanged = { newIncluded, newExcluded ->
                    onDownloadNewChapterCategoriesChanged(
                        newIncluded.map { it.id.toString() }.toSet(),
                        newExcluded.map { it.id.toString() }.toSet(),
                    )
                    showCategoriesDialog = false
                },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(R.string.download_new_chapters),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.BasicSwitchPreference(
                        checked = uiState.downloadNewChapters,
                        title = stringResource(R.string.download_new_chapters),
                        onValueChanged = { enabled ->
                            onDownloadNewChaptersChanged(enabled)
                            true
                        },
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(R.string.categories),
                        subtitle =
                            getCategoriesLabel(
                                allCategories,
                                uiState.includedCategories,
                                uiState.excludedCategories,
                            ),
                        onClick = { showCategoriesDialog = true },
                        enabled = uiState.downloadNewChapters,
                    ),
                ),
        )
    }

    @Composable
    fun downloadAheadGroup(): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(R.string.download_ahead),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.BasicListPreference(
                        value = uiState.autoDownloadWhileReading,
                        title = stringResource(R.string.auto_download_while_reading),
                        entries =
                            mapOf(
                                0 to stringResource(R.string.never),
                                2 to pluralStringResource(R.plurals.next_unread_chapters, 2, 2),
                                3 to pluralStringResource(R.plurals.next_unread_chapters, 3, 3),
                                5 to pluralStringResource(R.plurals.next_unread_chapters, 5, 5),
                                10 to pluralStringResource(R.plurals.next_unread_chapters, 10, 10),
                                20 to pluralStringResource(R.plurals.next_unread_chapters, 20, 20),
                            ),
                        onValueChanged = { count ->
                            onAutoDownloadWhileReadingChanged(count)
                            true
                        },
                    ),
                    Preference.PreferenceItem.InfoPreference(
                        title = stringResource(R.string.download_ahead_info),
                    ),
                ),
        )
    }

    @Composable
    fun automaticRemovalGroup(): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(R.string.automatic_removal),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.BasicListPreference(
                        value = uiState.deleteRemovedChapters,
                        title = stringResource(R.string.delete_removed_chapters),
                        subtitle = stringResource(R.string.delete_downloaded_if_removed_online),
                        entries =
                            mapOf(
                                0 to stringResource(R.string.ask_on_chapters_page),
                                1 to stringResource(R.string.always_keep),
                                2 to stringResource(R.string.always_delete),
                            ),
                        onValueChanged = { mode ->
                            onDeleteRemovedChaptersChanged(mode)
                            true
                        },
                    ),
                ),
        )
    }

    companion object : SearchTermProvider {
        @Composable
        override fun getSearchTerms(): List<SearchTerm> {
            return listOf(
                SearchTerm(title = stringResource(R.string.only_download_over_unmetered)),
                SearchTerm(title = stringResource(R.string.save_chapters_as_cbz)),
                SearchTerm(
                    title = stringResource(R.string.split_tall_images_download),
                    subtitle = stringResource(R.string.split_tall_images_summary),
                ),
                SearchTerm(
                    title = stringResource(R.string.remove_when_marked_as_read),
                    group = stringResource(R.string.remove_after_read),
                ),
                SearchTerm(
                    title = stringResource(R.string.remove_after_read),
                    group = stringResource(R.string.remove_after_read),
                ),
                SearchTerm(
                    title = stringResource(R.string.download_new_chapters),
                    group = stringResource(R.string.download_new_chapters),
                ),
                SearchTerm(
                    title = stringResource(R.string.categories),
                    group = stringResource(R.string.download_new_chapters),
                ),
                SearchTerm(
                    title = stringResource(R.string.auto_download_while_reading),
                    group = stringResource(R.string.download_ahead),
                ),
                SearchTerm(
                    title = stringResource(R.string.delete_removed_chapters),
                    subtitle = stringResource(R.string.delete_downloaded_if_removed_online),
                    group = stringResource(R.string.automatic_removal),
                ),
            )
        }
    }
}

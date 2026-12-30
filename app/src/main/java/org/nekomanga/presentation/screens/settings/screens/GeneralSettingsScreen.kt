package org.nekomanga.presentation.screens.settings.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.ui.setting.GeneralSettingsUiState
import org.nekomanga.R
import org.nekomanga.presentation.screens.settings.Preference
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm

internal class GeneralSettingsScreen(
    incognitoMode: Boolean,
    val uiState: GeneralSettingsUiState,
    val showNotificationSetting: Boolean,
    val onStartingTabChanged: (Int) -> Unit,
    val onDateFormatChanged: (String) -> Unit,
    val onOpenLinksInBrowserChanged: (Boolean) -> Unit,
    val onShowSeriesInShortcutsChanged: (Boolean) -> Unit,
    val onOpenChapterInShortcutsChanged: (Boolean) -> Unit,
    val onAppShouldAutoUpdateChanged: (Int) -> Unit,
    onNavigationIconClick: (() -> Unit)?,
    val manageNotificationsClicked: () -> Unit,
) : SearchableSettings(onNavigationIconClick, incognitoMode) {

    override fun getTitleRes(): Int = R.string.general

    @Composable
    override fun getPreferences(): List<Preference> {
        return listOf(
            Preference.PreferenceItem.BasicListPreference(
                value = uiState.startingTab,
                title = stringResource(R.string.starting_screen),
                entries =
                    mapOf(
                        1 to stringResource(R.string.last_used_library_recents),
                        -1 to stringResource(R.string.library),
                        -2 to stringResource(R.string.feed),
                        -3 to stringResource(R.string.browse),
                    ),
                subtitleProvider = { value, options ->
                    options[value] ?: stringResource(R.string.last_used_library_recents)
                },
                onValueChanged = { tab ->
                    onStartingTabChanged(tab)
                    true
                },
            ),
            Preference.PreferenceItem.BasicListPreference(
                value = uiState.dateFormat,
                title = stringResource(R.string.date_format),
                entries =
                    mapOf(
                        "" to stringResource(R.string.system_default),
                        "MM/dd/yy" to "MM/dd/yy",
                        "dd/MM/yy" to "dd/MM/yy",
                        "yyyy-MM-dd" to "yyyy-MM-dd",
                    ),
                onValueChanged = { format ->
                    onDateFormatChanged(format)
                    true
                },
            ),
            Preference.PreferenceItem.BasicSwitchPreference(
                checked = uiState.openLinksInBrowser,
                title = stringResource(R.string.open_links_in_browser),
                subtitle = stringResource(R.string.open_links_in_browser_summary),
                onValueChanged = { enabled ->
                    onOpenLinksInBrowserChanged(enabled)
                    true
                },
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(R.string.manage_notifications),
                enabled = showNotificationSetting,
                onClick = manageNotificationsClicked,
            ),
            appShortcutsGroup(),
            autoUpdatesGroup(),
        )
    }

    @Composable
    fun appShortcutsGroup(): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(R.string.app_shortcuts),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.BasicSwitchPreference(
                        checked = uiState.showSeriesInShortcuts,
                        title = stringResource(R.string.show_recent_series),
                        subtitle = stringResource(R.string.includes_recently_read_updated_added),
                        onValueChanged = { enabled ->
                            onShowSeriesInShortcutsChanged(enabled)
                            true
                        },
                    ),
                    Preference.PreferenceItem.BasicSwitchPreference(
                        checked = uiState.openChapterInShortcuts,
                        title = stringResource(R.string.series_opens_new_chapters),
                        subtitle = stringResource(R.string.no_new_chapters_open_details),
                        onValueChanged = { enabled ->
                            onOpenChapterInShortcutsChanged(enabled)
                            true
                        },
                    ),
                ),
        )
    }

    @Composable
    fun autoUpdatesGroup(): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(R.string.auto_updates),
            preferenceItems =
                listOf(
                    Preference.PreferenceItem.BasicListPreference(
                        value = uiState.appShouldAutoUpdate,
                        title = stringResource(R.string.auto_update_app),
                        entries =
                            mapOf(
                                0 to stringResource(R.string.over_any_network),
                                1 to stringResource(R.string.over_wifi_only),
                                2 to stringResource(R.string.dont_auto_update),
                            ),
                        onValueChanged = { mode ->
                            onAppShouldAutoUpdateChanged(mode)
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
                SearchTerm(title = stringResource(R.string.starting_screen)),
                SearchTerm(title = stringResource(R.string.date_format)),
                SearchTerm(title = stringResource(R.string.open_links_in_browser)),
                SearchTerm(title = stringResource(R.string.manage_notifications)),
                SearchTerm(
                    title = stringResource(R.string.show_recent_series),
                    subtitle = stringResource(R.string.includes_recently_read_updated_added),
                    group = stringResource(R.string.app_shortcuts),
                ),
                SearchTerm(
                    title = stringResource(R.string.series_opens_new_chapters),
                    subtitle = stringResource(R.string.no_new_chapters_open_details),
                    group = stringResource(R.string.app_shortcuts),
                ),
                SearchTerm(
                    title = stringResource(R.string.auto_update_app),
                    group = stringResource(R.string.auto_updates),
                ),
            )
        }
    }
}

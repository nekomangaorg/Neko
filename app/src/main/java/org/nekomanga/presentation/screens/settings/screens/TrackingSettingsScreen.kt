package org.nekomanga.presentation.screens.settings.screens

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.jobs.tracking.TrackingSyncJob
import eu.kanade.tachiyomi.ui.setting.MergeLoginEvent
import eu.kanade.tachiyomi.ui.setting.TrackingSettingsViewModel
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.flow.SharedFlow
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.presentation.components.dialog.LoginDialog
import org.nekomanga.presentation.components.dialog.LogoutDialog
import org.nekomanga.presentation.screens.settings.Preference
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm

internal class TrackingSettingsScreen(
    incognitoMode: Boolean,
    val trackingScreenState: TrackingSettingsViewModel.TrackingSettingsState,
    val onAutoUpdateTrackChanged: (Boolean) -> Unit,
    val onTrackMarkedAsReadChanged: (Boolean) -> Unit,
    val onSyncChaptersWithTrackerChanged: (Boolean) -> Unit,
    val onAutoTrackContentRatingSelectionsChanged: (Set<String>) -> Unit,
    val createMangaBakaAuthUrl: () -> Uri,
    val updateAutoAddTrack: (Boolean, TrackServiceItem) -> Unit,
    val logout: (TrackServiceItem) -> Unit,
    val login: (TrackServiceItem, String, String) -> Unit,
    val loginEvent: SharedFlow<MergeLoginEvent>,
    onNavigationIconClick: (() -> Unit)?,
) : SearchableSettings(onNavigationIconClick, incognitoMode) {
    override fun getTitleRes(): Int = R.string.tracking

    @Composable
    override fun getPreferences(): List<Preference> {

        val context = LocalContext.current

        return (listOf(
                Preference.PreferenceItem.BasicSwitchPreference(
                    checked = trackingScreenState.autoUpdateTrack,
                    title = stringResource(R.string.update_tracking_after_reading),
                    onValueChanged = { enabled ->
                        onAutoUpdateTrackChanged(enabled)
                        true
                    },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    checked = trackingScreenState.trackMarkedAsRead,
                    title = stringResource(R.string.update_tracking_marked_read),
                    onValueChanged = { enabled ->
                        onTrackMarkedAsReadChanged(enabled)
                        true
                    },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    checked = trackingScreenState.syncChaptersWithTracker,
                    title = stringResource(R.string.mark_chapters_from_tracker),
                    subtitle = stringResource(R.string.mark_chapters_from_tracker_subtitle),
                    onValueChanged = { enabled ->
                        onSyncChaptersWithTrackerChanged(enabled)
                        true
                    },
                ),
                Preference.PreferenceItem.BasicMultiSelectListPreference(
                    values = trackingScreenState.autoTrackContentRatingSelections,
                    title = stringResource(R.string.auto_track_content_rating_title),
                    subtitle = stringResource(R.string.auto_track_content_rating_summary),
                    entries =
                        mapOf(
                            MdConstants.ContentRating.safe to
                                stringResource(R.string.content_rating_safe),
                            MdConstants.ContentRating.suggestive to
                                stringResource(R.string.content_rating_suggestive),
                            MdConstants.ContentRating.erotica to
                                stringResource(R.string.content_rating_erotica),
                            MdConstants.ContentRating.pornographic to
                                stringResource(R.string.content_rating_pornographic),
                        ),
                    onValueChanged = { selections ->
                        onAutoTrackContentRatingSelectionsChanged(selections)
                        true
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(R.string.refresh_tracking_metadata),
                    subtitle = stringResource(R.string.updates_tracking_details),
                    onClick = { TrackingSyncJob.doWorkNow(context) },
                ),
            ) + servicesGroup(context))
            .toList()
    }

    @Composable
    fun servicesGroup(context: Context): List<Preference.PreferenceGroup> {
        var trackServiceIdForLoginLogout by rememberSaveable { mutableStateOf<Int?>(null) }
        var trackServiceForLoginLogout =
            remember(trackServiceIdForLoginLogout, trackingScreenState) {
                when (trackServiceIdForLoginLogout) {
                    trackingScreenState.anilist.id -> trackingScreenState.anilist
                    trackingScreenState.kitsu.id -> trackingScreenState.kitsu
                    trackingScreenState.mal.id -> trackingScreenState.mal
                    trackingScreenState.mangaUpdates.id -> trackingScreenState.mangaUpdates
                    trackingScreenState.mangaBaka.id -> trackingScreenState.mangaBaka
                    else -> null
                }
            }
        var showLoginDialog by rememberSaveable { mutableStateOf(false) }

        var loginDialogUsernameLabel by rememberSaveable { mutableStateOf("") }

        val email = stringResource(R.string.email)
        val username = stringResource(R.string.username)

        if (showLoginDialog) {
            if (trackServiceForLoginLogout != null) {
                LoginDialog(
                    sourceName = stringResource(trackServiceForLoginLogout.nameRes),
                    loginEvent = loginEvent,
                    usernameLabel = loginDialogUsernameLabel,
                    onDismiss = {
                        trackServiceIdForLoginLogout = null
                        showLoginDialog = false
                    },
                    onConfirm = { username, password, _ ->
                        login(trackServiceForLoginLogout, username, password)
                    },
                )
            }
        }

        var showLogoutDialog by rememberSaveable { mutableStateOf(false) }

        if (showLogoutDialog) {
            if (trackServiceForLoginLogout != null) {
                LogoutDialog(
                    sourceName = stringResource(trackServiceForLoginLogout.nameRes),
                    onDismiss = {
                        trackServiceIdForLoginLogout = null
                        showLogoutDialog = false
                    },
                    onConfirm = { logout(trackServiceForLoginLogout) },
                )
            }
        }

        return listOf(
            Preference.PreferenceGroup(
                title = stringResource(R.string.anilist),
                preferenceItems =
                    listOf(
                        Preference.PreferenceItem.TrackerPreference(
                            tracker = trackingScreenState.anilist,
                            title =
                                if (trackingScreenState.aniListIsLoggedIn)
                                    stringResource(R.string.sign_out)
                                else stringResource(R.string.sign_in),
                            subtitle =
                                if (trackingScreenState.aniListIsLoggedIn)
                                    trackingScreenState.anilistUsername
                                else null,
                            isLoggedIn = trackingScreenState.aniListIsLoggedIn,
                            login = { context.openInBrowser(trackingScreenState.aniListAuthUrl) },
                            logout = {
                                trackServiceIdForLoginLogout = trackingScreenState.anilist.id
                                showLogoutDialog = true
                            },
                        ),
                        Preference.PreferenceItem.BasicSwitchPreference(
                            title = stringResource(R.string.auto_track),
                            enabled = trackingScreenState.aniListIsLoggedIn,
                            checked = trackingScreenState.aniListAutoAddTrack,
                            onValueChanged = {
                                updateAutoAddTrack(it, trackingScreenState.anilist)
                                true
                            },
                        ),
                    ),
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.kitsu),
                preferenceItems =
                    listOf(
                        Preference.PreferenceItem.TrackerPreference(
                            tracker = trackingScreenState.kitsu,
                            title =
                                if (trackingScreenState.kitsuIsLoggedIn)
                                    stringResource(R.string.sign_out)
                                else stringResource(R.string.sign_in),
                            subtitle =
                                if (trackingScreenState.kitsuIsLoggedIn)
                                    trackingScreenState.kitsuUsername
                                else null,
                            isLoggedIn = trackingScreenState.kitsuIsLoggedIn,
                            login = {
                                loginDialogUsernameLabel = email
                                trackServiceIdForLoginLogout = trackingScreenState.kitsu.id
                                showLoginDialog = true
                            },
                            logout = {
                                trackServiceIdForLoginLogout = trackingScreenState.kitsu.id
                                showLogoutDialog = true
                            },
                        ),
                        Preference.PreferenceItem.BasicSwitchPreference(
                            title = stringResource(R.string.auto_track),
                            enabled = trackingScreenState.kitsuIsLoggedIn,
                            checked = trackingScreenState.kitsuAutoAddTrack,
                            onValueChanged = {
                                updateAutoAddTrack(it, trackingScreenState.kitsu)
                                true
                            },
                        ),
                    ),
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.myanimelist),
                preferenceItems =
                    listOf(
                        Preference.PreferenceItem.TrackerPreference(
                            tracker = trackingScreenState.mal,
                            title =
                                if (trackingScreenState.malIsLoggedIn)
                                    stringResource(R.string.sign_out)
                                else stringResource(R.string.sign_in),
                            subtitle =
                                if (trackingScreenState.malIsLoggedIn)
                                    trackingScreenState.malUsername
                                else null,
                            isLoggedIn = trackingScreenState.malIsLoggedIn,
                            login = { context.openInBrowser(trackingScreenState.malAuthUrl) },
                            logout = {
                                trackServiceIdForLoginLogout = trackingScreenState.mal.id
                                showLogoutDialog = true
                            },
                        ),
                        Preference.PreferenceItem.BasicSwitchPreference(
                            title = stringResource(R.string.auto_track),
                            enabled = trackingScreenState.malIsLoggedIn,
                            checked = trackingScreenState.malAutoAddTrack,
                            onValueChanged = {
                                updateAutoAddTrack(it, trackingScreenState.mal)
                                true
                            },
                        ),
                    ),
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.manga_updates),
                preferenceItems =
                    listOf(
                        Preference.PreferenceItem.TrackerPreference(
                            tracker = trackingScreenState.mangaUpdates,
                            title =
                                if (trackingScreenState.mangaUpdatesIsLoggedIn)
                                    stringResource(R.string.sign_out)
                                else stringResource(R.string.sign_in),
                            subtitle =
                                if (trackingScreenState.mangaUpdatesIsLoggedIn)
                                    trackingScreenState.mangaUpdatesUsername
                                else null,
                            isLoggedIn = trackingScreenState.mangaUpdatesIsLoggedIn,
                            login = {
                                loginDialogUsernameLabel = username
                                trackServiceIdForLoginLogout = trackingScreenState.mangaUpdates.id
                                showLoginDialog = true
                            },
                            logout = {
                                trackServiceIdForLoginLogout = trackingScreenState.mangaUpdates.id
                                showLogoutDialog = true
                            },
                        ),
                        Preference.PreferenceItem.BasicSwitchPreference(
                            title = stringResource(R.string.auto_track),
                            enabled = trackingScreenState.mangaUpdatesIsLoggedIn,
                            checked = trackingScreenState.mangaUpdatesAutoAddTrack,
                            onValueChanged = {
                                updateAutoAddTrack(it, trackingScreenState.mangaUpdates)
                                true
                            },
                        ),
                    ),
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.mangabaka),
                preferenceItems =
                    listOf(
                        Preference.PreferenceItem.TrackerPreference(
                            tracker = trackingScreenState.mangaBaka,
                            title =
                                if (trackingScreenState.mangaBakaIsLoggedIn)
                                    stringResource(R.string.sign_out)
                                else stringResource(R.string.sign_in),
                            subtitle =
                                if (trackingScreenState.mangaBakaIsLoggedIn)
                                    trackingScreenState.mangaBakaUsername
                                else null,
                            isLoggedIn = trackingScreenState.mangaBakaIsLoggedIn,
                            login = { context.openInBrowser(createMangaBakaAuthUrl()) },
                            logout = {
                                trackServiceIdForLoginLogout = trackingScreenState.mangaBaka.id
                                showLogoutDialog = true
                            },
                        ),
                        Preference.PreferenceItem.BasicSwitchPreference(
                            title = stringResource(R.string.auto_track),
                            enabled = trackingScreenState.mangaBakaIsLoggedIn,
                            checked = trackingScreenState.mangaBakaAutoAddTrack,
                            onValueChanged = {
                                updateAutoAddTrack(it, trackingScreenState.mangaBaka)
                                true
                            },
                        ),
                    ),
            ),
        )
    }

    companion object : SearchTermProvider {
        @Composable
        override fun getSearchTerms(): List<SearchTerm> {
            return listOf(
                SearchTerm(title = stringResource(R.string.update_tracking_after_reading)),
                SearchTerm(title = stringResource(R.string.update_tracking_marked_read)),
                SearchTerm(
                    title = stringResource(R.string.mark_chapters_from_tracker),
                    subtitle = stringResource(R.string.mark_chapters_from_tracker_subtitle),
                ),
                SearchTerm(
                    title = stringResource(R.string.auto_track_content_rating_title),
                    subtitle = stringResource(R.string.auto_track_content_rating_summary),
                ),
                SearchTerm(
                    title = stringResource(R.string.refresh_tracking_metadata),
                    subtitle = stringResource(R.string.updates_tracking_details),
                ),
                SearchTerm(title = stringResource(R.string.auto_track)),
            ) +
                listOf(
                        R.string.anilist,
                        R.string.kitsu,
                        R.string.myanimelist,
                        R.string.manga_updates,
                        R.string.mangabaka,
                    )
                    .map { stringResource(it) }
                    .flatMap { tracker ->
                        listOf(
                            SearchTerm(title = tracker),
                            SearchTerm(title = stringResource(R.string.sign_in), group = tracker),
                        )
                    }
        }
    }
}

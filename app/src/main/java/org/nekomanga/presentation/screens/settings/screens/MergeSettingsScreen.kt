package org.nekomanga.presentation.screens.settings.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import eu.kanade.tachiyomi.source.online.merged.suwayomi.LoginMode
import eu.kanade.tachiyomi.ui.setting.MergeLoginEvent
import eu.kanade.tachiyomi.ui.setting.MergeScreenState
import eu.kanade.tachiyomi.ui.setting.MergeScreenType
import eu.kanade.tachiyomi.ui.setting.MergeSettingsUiState
import kotlinx.coroutines.flow.SharedFlow
import org.nekomanga.R
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.dialog.LoginDialog
import org.nekomanga.presentation.components.dialog.LogoutDialog
import org.nekomanga.presentation.screens.settings.LocalNetworkAccess
import org.nekomanga.presentation.screens.settings.LocalNetworkRow
import org.nekomanga.presentation.screens.settings.Preference
import org.nekomanga.presentation.screens.settings.rememberLocalNetworkAccess
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm

internal class MergeSettingsScreen(
    incognitoMode: Boolean,
    onNavigationIconClick: (() -> Unit)?,
    val komgaState: MergeScreenState,
    val suwayomiState: MergeScreenState,
    val uiState: MergeSettingsUiState,
    val onSuwayomiLoginModeChanged: (LoginMode) -> Unit,
    val onMarkLocalNetworkAccessRequested: () -> Unit,
    val logout: (MergeScreenType) -> Unit,
    val login: (MergeScreenType, String, String, String) -> Unit,
    val loginEvent: SharedFlow<MergeLoginEvent>,
) : SearchableSettings(onNavigationIconClick, incognitoMode) {

    override fun getTitleRes(): Int = R.string.merge_source_settings

    @Composable
    override fun getPreferences(): List<Preference> {
        val localNetwork =
            rememberLocalNetworkAccess(
                hasRequestedLocalNetworkAccess = uiState.hasRequestedLocalNetworkAccess,
                onMarkLocalNetworkAccessRequested = onMarkLocalNetworkAccessRequested,
            )
        return listOfNotNull(
            localNetworkRow(localNetwork),
            mergeGroup(
                mergeState = komgaState,
                sourceName = stringResource(R.string.komga),
                infoText = stringResource(R.string.minimum_komga_version),
                loginEvent = loginEvent,
                login = { username, password, url ->
                    login(komgaState.mergeScreenType, username, password, url)
                },
                logout = { logout(komgaState.mergeScreenType) },
                localNetwork = localNetwork,
            ),
            mergeGroup(
                mergeState = suwayomiState,
                sourceName = stringResource(R.string.suwayomi),
                infoText = stringResource(R.string.minimum_suwayomi_version),
                loginEvent = loginEvent,
                login = { username, password, url ->
                    login(suwayomiState.mergeScreenType, username, password, url)
                },
                logout = { logout(suwayomiState.mergeScreenType) },
                localNetwork = localNetwork,
            ),
        )
    }

    /** The Local network access row, or null while Neko has the access it needs. */
    @Composable
    private fun localNetworkRow(
        localNetwork: LocalNetworkAccess,
    ): Preference.PreferenceItem.TextPreference? {
        val context = LocalContext.current
        val request =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted
                ->
                localNetwork.onRequestResult(granted)
            }
        return when (localNetwork.state.row) {
            LocalNetworkRow.Hidden -> null
            LocalNetworkRow.Ask ->
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(R.string.local_network_access),
                    subtitle = stringResource(R.string.local_network_access_summary),
                    onClick = { request.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
                )
            LocalNetworkRow.OpenSettings ->
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(R.string.local_network_access),
                    subtitle = stringResource(R.string.local_network_access_settings_summary),
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = "package:${context.packageName}".toUri()
                                },
                            )
                        } catch (e: ActivityNotFoundException) {
                            TimberKt.e(e) { "Failed to open app settings for local network access" }
                        }
                    },
                )
        }
    }

    @Composable
    private fun mergeGroup(
        mergeState: MergeScreenState,
        sourceName: String,
        infoText: String,
        logout: () -> Unit,
        login: (String, String, String) -> Unit,
        loginEvent: SharedFlow<MergeLoginEvent>,
        localNetwork: LocalNetworkAccess,
    ): Preference.PreferenceGroup {
        var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
        var showLoginDialog by rememberSaveable { mutableStateOf(false) }
        // Sign-in goes ahead whatever the answer, because a server on the internet doesn't need
        // the permission
        val signInRequest =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted
                ->
                localNetwork.onRequestResult(granted)
                showLoginDialog = true
            }

        if (showLoginDialog) {
            val suwayomi = stringResource(R.string.suwayomi)
            LoginDialog(
                sourceName,
                showUrlField = true,
                showCredentialsField = {
                    if (sourceName == suwayomi) {
                        uiState.suwayomiLoginMode != LoginMode.None
                    } else true
                },
                onDismiss = { showLoginDialog = false },
                onConfirm = login,
                loginEvent = loginEvent,
            )
        }

        if (showLogoutDialog) {
            LogoutDialog(sourceName, onDismiss = { showLogoutDialog = false }, onConfirm = logout)
        }

        val loginText =
            when (mergeState.isLoggedIn) {
                true -> stringResource(R.string.sign_out)
                false -> stringResource(R.string.sign_in)
            }

        return Preference.PreferenceGroup(
            title = sourceName,
            preferenceItems =
                listOfNotNull(
                        Preference.PreferenceItem.SitePreference(
                            title = loginText,
                            subtitle = mergeState.currentUrl.ifBlank { null },
                            isLoggedIn = mergeState.isLoggedIn,
                            login = {
                                if (localNetwork.state.needsPermission) {
                                    signInRequest.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                                } else {
                                    showLoginDialog = true
                                }
                            },
                            logout = { showLogoutDialog = true },
                        ),
                        if (sourceName == stringResource(R.string.suwayomi)) {
                            Preference.PreferenceItem.BasicListPreference(
                                value = uiState.suwayomiLoginMode,
                                title = stringResource(R.string.suwayomi_login_mode),
                                entries =
                                    LoginMode.entries
                                        .associateWith { stringResource(it.titleResId) }
                                        .toMap(),
                                onValueChanged = { mode ->
                                    onSuwayomiLoginModeChanged(mode)
                                    true
                                },
                            )
                        } else null,
                        Preference.PreferenceItem.InfoPreference(title = infoText),
                    )
                    .toList(),
        )
    }

    companion object : SearchTermProvider {
        @Composable
        override fun getSearchTerms(): List<SearchTerm> {
            val komga = stringResource(R.string.komga)
            val suwayomi = stringResource(R.string.suwayomi)
            return listOf(
                SearchTerm(title = komga),
                SearchTerm(title = stringResource(R.string.sign_in), group = komga),
                SearchTerm(title = suwayomi),
                SearchTerm(title = stringResource(R.string.sign_in), group = suwayomi),
                SearchTerm(title = stringResource(R.string.suwayomi_login_mode), group = suwayomi),
            )
        }
    }
}

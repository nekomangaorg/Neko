package org.nekomanga.presentation.screens.settings.screens

import androidx.annotation.StringRes
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import org.nekomanga.presentation.components.scaffold.ChildScreenScaffold
import org.nekomanga.presentation.screens.settings.Preference
import org.nekomanga.presentation.screens.settings.PreferenceScreen
import org.nekomanga.presentation.screens.settings.SettingsTopBar
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm

internal abstract class SearchableSettings(
    val onNavigationBackClick: (() -> Unit)?,
    val incognitoMode: Boolean,
) {

    @StringRes abstract fun getTitleRes(): Int

    @Composable abstract fun getPreferences(): List<Preference>

    @Composable
    fun Content() {
        val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())
        val title = stringResource(getTitleRes())
        ChildScreenScaffold(
            scrollBehavior = scrollBehavior,
            topBar = {
                SettingsTopBar(
                    scrollBehavior = scrollBehavior,
                    incognitoMode = incognitoMode,
                    onNavigationIconClicked = onNavigationBackClick,
                    title = title,
                )
            },
        ) { contentPadding ->
            PreferenceScreen(
                titleRes = getTitleRes(),
                items = getPreferences(),
                contentPadding = contentPadding,
            )
        }
    }

    companion object {
        /** The page of this result scrolls to the setting, highlights it, and then sets null. */
        var openedResult by mutableStateOf<OpenedSearchResult?>(null)
    }
}

/**
 * A search result that the user tapped. It is not a data class, because each tap must scroll to the
 * setting again.
 */
internal class OpenedSearchResult(@StringRes val pageTitleRes: Int, val term: SearchTerm)

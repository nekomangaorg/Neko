package eu.kanade.tachiyomi.ui.setting

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.updater.AppDownloadInstallJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.nekomanga.core.preferences.observeAndUpdate
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class GeneralSettingsViewModel(
    private val preferences: PreferencesHelper = Injekt.get(),
) : ViewModel() {

    private val _uiState =
        MutableStateFlow(
            GeneralSettingsUiState(
                startingTab = preferences.startingTab().get(),
                dateFormat = preferences.dateFormatPreference().get(),
                openLinksInBrowser = preferences.openLinksInBrowser().get(),
                showSeriesInShortcuts = preferences.showSeriesInShortcuts().get(),
                openChapterInShortcuts = preferences.openChapterInShortcuts().get(),
                appShouldAutoUpdate = preferences.appShouldAutoUpdate().get(),
            ),
        )
    val uiState = _uiState.asStateFlow()

    init {
        preferences.startingTab().changes().observeAndUpdate(viewModelScope) { tab ->
            _uiState.update { it.copy(startingTab = tab) }
        }
        preferences.dateFormatPreference().changes().observeAndUpdate(viewModelScope) { format ->
            _uiState.update { it.copy(dateFormat = format) }
        }
        preferences.openLinksInBrowser().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(openLinksInBrowser = enabled) }
        }
        preferences.showSeriesInShortcuts().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(showSeriesInShortcuts = enabled) }
        }
        preferences.openChapterInShortcuts().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(openChapterInShortcuts = enabled) }
        }
        preferences.appShouldAutoUpdate().changes().observeAndUpdate(viewModelScope) { mode ->
            _uiState.update { it.copy(appShouldAutoUpdate = mode) }
        }
    }

    fun setStartingTab(tab: Int) {
        preferences.startingTab().set(tab)
    }

    fun setDateFormat(format: String) {
        preferences.dateFormatPreference().set(format)
    }

    fun setOpenLinksInBrowser(enabled: Boolean) {
        preferences.openLinksInBrowser().set(enabled)
    }

    fun setShowSeriesInShortcuts(enabled: Boolean) {
        preferences.showSeriesInShortcuts().set(enabled)
    }

    fun setOpenChapterInShortcuts(enabled: Boolean) {
        preferences.openChapterInShortcuts().set(enabled)
    }

    fun setAppShouldAutoUpdate(mode: Int) {
        preferences.appShouldAutoUpdate().set(mode)
    }
}

@Immutable
data class GeneralSettingsUiState(
    val startingTab: Int = 1,
    val dateFormat: String = "",
    val openLinksInBrowser: Boolean = false,
    val showSeriesInShortcuts: Boolean = true,
    val openChapterInShortcuts: Boolean = true,
    val appShouldAutoUpdate: Int = AppDownloadInstallJob.ONLY_ON_UNMETERED,
)

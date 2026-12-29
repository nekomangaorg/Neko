package eu.kanade.tachiyomi.ui.setting

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.domain.navigation.SideNavAlignment
import org.nekomanga.domain.navigation.SideNavMode
import org.nekomanga.domain.theme.Themes
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AppearanceSettingsViewModel(
    private val preferences: PreferencesHelper = Injekt.get(),
) : ViewModel() {

    private val _uiState =
        MutableStateFlow(
            AppearanceSettingsUiState(
                nightMode = preferences.nightMode().get(),
                lightTheme = preferences.lightTheme().get(),
                darkTheme = preferences.darkTheme().get(),
                useVividColorHeaders = preferences.useVividColorHeaders().get(),
                sideNavIconAlignment = preferences.sideNavIconAlignment().get(),
                sideNavMode = preferences.sideNavMode().get(),
            ),
        )
    val uiState = _uiState.asStateFlow()

    private val _recreateActivityEvent = Channel<RecreateActivityEvent>(Channel.BUFFERED)
    val recreateActivityEvent = _recreateActivityEvent.receiveAsFlow()

    init {
        preferences.nightMode().changes().observeAndUpdate(viewModelScope) { mode ->
            _uiState.update { it.copy(nightMode = mode) }
        }
        preferences.lightTheme().changes().observeAndUpdate(viewModelScope) { theme ->
            _uiState.update { it.copy(lightTheme = theme) }
        }
        preferences.darkTheme().changes().observeAndUpdate(viewModelScope) { theme ->
            _uiState.update { it.copy(darkTheme = theme) }
        }
        preferences.useVividColorHeaders().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(useVividColorHeaders = enabled) }
        }
        preferences.sideNavIconAlignment().changes().observeAndUpdate(viewModelScope) { alignment ->
            _uiState.update { it.copy(sideNavIconAlignment = alignment) }
        }
        preferences.sideNavMode().changes().observeAndUpdate(viewModelScope) { mode ->
            _uiState.update { it.copy(sideNavMode = mode) }
        }
    }

    /**
     * Updates the selected theme, adjusts night mode when needed, and requests activity recreation.
     */
    fun selectTheme(theme: Themes, isDarkTheme: Boolean) {
        val current = _uiState.value
        val followingSystem = current.nightMode == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        val alreadySelected =
            when (current.nightMode) {
                AppCompatDelegate.MODE_NIGHT_YES -> current.darkTheme == theme && isDarkTheme
                AppCompatDelegate.MODE_NIGHT_NO -> current.lightTheme == theme && !isDarkTheme
                else ->
                    (current.darkTheme == theme && isDarkTheme) ||
                        (current.lightTheme == theme && !isDarkTheme)
            }

        val targetNightMode =
            if (isDarkTheme) {
                preferences.darkTheme().set(theme)
                AppCompatDelegate.MODE_NIGHT_YES
            } else {
                preferences.lightTheme().set(theme)
                AppCompatDelegate.MODE_NIGHT_NO
            }

        val updatedNightMode =
            if ((followingSystem && alreadySelected) || !followingSystem) {
                preferences.nightMode().set(targetNightMode)
                targetNightMode
            } else {
                null
            }

        requestRecreateActivity(nightMode = updatedNightMode)
    }

    /** Toggles system-theme following and requests activity recreation when enabled. */
    fun setFollowSystemTheme(followSystem: Boolean, fallbackNightMode: Int) {
        if (followSystem) {
            preferences.nightMode().set(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            requestRecreateActivity(nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        } else {
            preferences.nightMode().set(fallbackNightMode)
        }
    }

    fun setUseVividColorHeaders(enabled: Boolean) {
        preferences.useVividColorHeaders().set(enabled)
    }

    fun setSideNavIconAlignment(alignment: SideNavAlignment) {
        preferences.sideNavIconAlignment().set(alignment)
    }

    fun setSideNavMode(mode: SideNavMode) {
        preferences.sideNavMode().set(mode)
        requestRecreateActivity()
    }

    private fun requestRecreateActivity(nightMode: Int? = null) {
        _recreateActivityEvent.trySend(RecreateActivityEvent(nightMode))
    }
}

@Immutable data class RecreateActivityEvent(val nightMode: Int? = null)

@Immutable
data class AppearanceSettingsUiState(
    val nightMode: Int = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
    val lightTheme: Themes = Themes.Neko,
    val darkTheme: Themes = Themes.Neko,
    val useVividColorHeaders: Boolean = true,
    val sideNavIconAlignment: SideNavAlignment = SideNavAlignment.Center,
    val sideNavMode: SideNavMode = SideNavMode.Default,
) {
    /** Active light theme for the light selector, or null when dark mode is forced. */
    val selectedLightTheme: Themes?
        get() = if (nightMode == AppCompatDelegate.MODE_NIGHT_YES) null else lightTheme

    /** Active dark theme for the dark selector, or null when light mode is forced. */
    val selectedDarkTheme: Themes?
        get() = if (nightMode == AppCompatDelegate.MODE_NIGHT_NO) null else darkTheme
}

package eu.kanade.tachiyomi.ui.setting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.domain.details.MangaDetailsPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class SettingsViewModel(
    private val preferences: PreferencesHelper = Injekt.get(),
    val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    val securityPreferences: SecurityPreferences = Injekt.get(),
) : ViewModel() {

    private val _developerMode = MutableStateFlow(preferences.developerMode().get())
    val developerMode = _developerMode.asStateFlow()

    init {
        preferences.developerMode().changes().observeAndUpdate(viewModelScope) { enabled ->
            _developerMode.value = enabled
        }
    }
}

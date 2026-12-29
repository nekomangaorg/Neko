package org.nekomanga.presentation.screens.onboarding

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.nekomanga.R
import org.nekomanga.domain.storage.StoragePreferences
import org.nekomanga.domain.theme.Themes
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.storage.canHostAppDirectories
import org.nekomanga.presentation.theme.nightMode
import tachiyomi.core.preference.Preference
import tachiyomi.core.util.storage.displayablePath
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class OnboardingViewModel
@JvmOverloads
constructor(
    private val app: Application = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    storagePreferences: StoragePreferences = Injekt.get(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _eventChannel = Channel<OnboardingEvent>(Channel.BUFFERED)
    val eventChannel = _eventChannel.receiveAsFlow()

    private val baseStorageDirectory: Preference<String> = storagePreferences.baseStorageDirectory()

    private val storageStepUiStateFlow =
        baseStorageDirectory
            .changes()
            .map { uriString -> resolveStorageState(uriString) }
            .flowOn(ioDispatcher)

    private val themeStepUiStateFlow =
        combine(
            preferences.lightTheme().changes(),
            preferences.darkTheme().changes(),
            preferences.nightMode().changes(),
        ) { lightTheme, darkTheme, nightMode ->
            ThemeStepUiState(
                lightTheme = lightTheme,
                darkTheme = darkTheme,
                nightMode = nightMode,
            )
        }

    val uiState: StateFlow<OnboardingUiState> =
        combine(storageStepUiStateFlow, themeStepUiStateFlow) { storageState, themeState ->
                OnboardingUiState(
                    storageStepUiState = storageState,
                    themeStepUiState = themeState,
                )
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = createInitialUiState(),
            )

    fun onStorageLocationSelected(uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            val flags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

            // Some devices (e.g., InkBook and certain Samsung models) do not support persistable
            // SAF URI permissions even though access persists normally.
            try {
                app.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (e: SecurityException) {
                TimberKt.e(e) { "Failed to persist storage URI permission" }
                _eventChannel.send(
                    OnboardingEvent.ShowToast(
                        UiText.StringResource(R.string.file_picker_uri_permission_unsupported),
                    ),
                )
            }

            val directory =
                try {
                    UniFile.fromUri(app, uri)
                } catch (e: Exception) {
                    TimberKt.e(e) { "Failed to resolve selected storage URI" }
                    null
                }

            if (directory != null && directory.canHostAppDirectories()) {
                baseStorageDirectory.set(directory.uri.toString())
            } else {
                val invalidPath = directory?.displayablePath ?: uri.toString()
                _eventChannel.send(
                    OnboardingEvent.ShowToast(
                        UiText.StringResource(R.string.invalid_location, invalidPath),
                    ),
                )
            }
        }
    }

    fun onThemeSelected(theme: Themes, isDark: Boolean) {
        val currentNightMode = preferences.nightMode().get()
        val currentTheme =
            if (isDark) preferences.darkTheme().get() else preferences.lightTheme().get()
        val isAlreadySelected = currentTheme == theme
        val followingSystem = currentNightMode == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM

        val targetNightMode =
            if (isDark) {
                preferences.darkTheme().set(theme)
                AppCompatDelegate.MODE_NIGHT_YES
            } else {
                preferences.lightTheme().set(theme)
                AppCompatDelegate.MODE_NIGHT_NO
            }

        val updatedNightMode =
            if ((followingSystem && isAlreadySelected) || !followingSystem) {
                preferences.nightMode().set(targetNightMode)
                targetNightMode
            } else {
                null
            }

        viewModelScope.launch {
            _eventChannel.send(OnboardingEvent.RecreateActivity(nightMode = updatedNightMode))
        }
    }

    fun onFollowSystemToggle(follow: Boolean, isCurrentlyInNightMode: Boolean) {
        if (follow) {
            preferences.nightMode().set(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            viewModelScope.launch {
                _eventChannel.send(
                    OnboardingEvent.RecreateActivity(
                        nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                    ),
                )
            }
        } else {
            val explicitNightMode =
                if (isCurrentlyInNightMode) {
                    AppCompatDelegate.MODE_NIGHT_YES
                } else {
                    AppCompatDelegate.MODE_NIGHT_NO
                }
            preferences.nightMode().set(explicitNightMode)
        }
    }

    private fun createInitialUiState(): OnboardingUiState {
        val initialUri = baseStorageDirectory.get()
        val hasStoredUri =
            initialUri != baseStorageDirectory.defaultValue() && initialUri.isNotBlank()
        val initialStorageState =
            if (hasStoredUri) {
                StorageStepUiState(
                    currentStoragePath = UiText.StringResource(R.string.loading),
                    isStorageConfigured = false,
                )
            } else {
                StorageStepUiState(
                    currentStoragePath = UiText.StringResource(R.string.no_location_set),
                    isStorageConfigured = false,
                )
            }
        return OnboardingUiState(
            storageStepUiState = initialStorageState,
            themeStepUiState =
                ThemeStepUiState(
                    lightTheme = preferences.lightTheme().get(),
                    darkTheme = preferences.darkTheme().get(),
                    nightMode = preferences.nightMode().get(),
                ),
        )
    }

    private fun resolveStorageState(uriString: String): StorageStepUiState {
        if (uriString == baseStorageDirectory.defaultValue() || uriString.isBlank()) {
            return StorageStepUiState(
                currentStoragePath = UiText.StringResource(R.string.no_location_set),
                isStorageConfigured = false,
            )
        }
        return try {
            val resolvedPath = UniFile.fromUri(app, uriString.toUri())?.displayablePath
            if (resolvedPath != null) {
                StorageStepUiState(
                    currentStoragePath = UiText.String(resolvedPath),
                    isStorageConfigured = true,
                )
            } else {
                StorageStepUiState(
                    currentStoragePath =
                        UiText.StringResource(R.string.invalid_location, uriString),
                    isStorageConfigured = false,
                )
            }
        } catch (e: Exception) {
            TimberKt.e(e) { "Failed to get displayable storage path" }
            StorageStepUiState(
                currentStoragePath = UiText.StringResource(R.string.invalid_location, uriString),
                isStorageConfigured = false,
            )
        }
    }
}

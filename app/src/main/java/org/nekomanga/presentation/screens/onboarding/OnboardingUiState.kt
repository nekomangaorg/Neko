package org.nekomanga.presentation.screens.onboarding

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Immutable
import org.nekomanga.R
import org.nekomanga.domain.theme.Themes
import org.nekomanga.presentation.components.UiText

@Immutable
data class StorageStepUiState(
    val currentStoragePath: UiText = UiText.StringResource(R.string.no_location_set),
    val isStorageConfigured: Boolean = false,
)

@Immutable
data class ThemeStepUiState(
    val lightTheme: Themes = Themes.Neko,
    val darkTheme: Themes = Themes.Neko,
    val nightMode: Int = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
) {
    val followSystemTheme: Boolean
        get() = nightMode == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
}

@Immutable
data class PermissionStepUiState(
    val installGranted: Boolean = false,
    val notificationGranted: Boolean = true,
    val batteryGranted: Boolean = false,
    val showNotificationPermission: Boolean = false,
)

@Immutable
data class OnboardingUiState(
    val storageStepUiState: StorageStepUiState = StorageStepUiState(),
    val themeStepUiState: ThemeStepUiState = ThemeStepUiState(),
)

sealed interface OnboardingEvent {
    data class RecreateActivity(val nightMode: Int? = null) : OnboardingEvent

    data class ShowToast(val message: UiText) : OnboardingEvent
}

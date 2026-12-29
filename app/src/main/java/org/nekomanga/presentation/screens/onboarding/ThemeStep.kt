package org.nekomanga.presentation.screens.onboarding

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import jp.wasabeef.gap.Gap
import org.nekomanga.domain.theme.Themes
import org.nekomanga.presentation.components.theme.ThemeFollowSystemSwitch
import org.nekomanga.presentation.components.theme.ThemeSelector
import org.nekomanga.presentation.theme.NekoTheme
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.colorSchemeFromTheme

@Composable
fun ThemeStepContent(
    uiState: ThemeStepUiState,
    onThemeSelected: (Themes, Boolean) -> Unit,
    onFollowSystemToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(Size.medium)) {
        ThemeSelector(
            currentTheme =
                if (uiState.nightMode == AppCompatDelegate.MODE_NIGHT_YES) {
                    null
                } else {
                    uiState.lightTheme
                },
            darkThemeSelector = false,
            onThemeChange = { onThemeSelected(it, false) },
        )
        Gap(Size.small)
        ThemeSelector(
            currentTheme =
                if (uiState.nightMode == AppCompatDelegate.MODE_NIGHT_NO) {
                    null
                } else {
                    uiState.darkTheme
                },
            darkThemeSelector = true,
            onThemeChange = { onThemeSelected(it, true) },
        )
        ThemeFollowSystemSwitch(
            modifier = Modifier.padding(vertical = Size.small),
            nightMode = uiState.nightMode,
            onToggle = onFollowSystemToggle,
        )
    }
}

@Preview(name = "Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun ThemeStepContentLightPreview() {
    ThemeStepContentPreview(isDark = false)
}

@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemeStepContentDarkPreview() {
    ThemeStepContentPreview(isDark = true)
}

@Composable
private fun ThemeStepContentPreview(isDark: Boolean) {
    NekoTheme(
        colorScheme =
            colorSchemeFromTheme(
                context = LocalContext.current,
                theme = Themes.Neko,
                isSystemInDarkTheme = isDark,
            ),
    ) {
        Surface {
            ThemeStepContent(
                uiState =
                    ThemeStepUiState(
                        lightTheme = Themes.Neko,
                        darkTheme = Themes.Neko,
                        nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                    ),
                onThemeSelected = { _, _ -> },
                onFollowSystemToggle = {},
            )
        }
    }
}

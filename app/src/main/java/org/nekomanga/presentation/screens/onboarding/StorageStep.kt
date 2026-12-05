package org.nekomanga.presentation.screens.onboarding

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import org.nekomanga.R
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.theme.NekoTheme
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.Themes
import org.nekomanga.presentation.theme.colorSchemeFromTheme

@Composable
fun StorageStepContent(
    uiState: StorageStepUiState,
    onSelectStorage: () -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(Size.medium).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Size.small),
    ) {
        Text(
            text =
                stringResource(
                    R.string.onboarding_storage_info,
                    stringResource(R.string.app_name),
                    uiState.currentStoragePath.asString(),
                ),
        )

        Button(modifier = Modifier.fillMaxWidth(), onClick = onSelectStorage) {
            Text(stringResource(R.string.onboarding_storage_action_select))
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = Size.small),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        Text(
            text =
                stringResource(
                    R.string.onboarding_storage_help_info,
                    stringResource(R.string.app_name),
                ),
        )
        Button(modifier = Modifier.fillMaxWidth(), onClick = onOpenHelp) {
            Text(stringResource(R.string.onboarding_storage_help_action))
        }
    }
}

@Preview(name = "Configured - Light", showBackground = true)
@Preview(
    name = "Configured - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun StorageStepContentConfiguredPreview() {
    NekoTheme(
        colorScheme =
            colorSchemeFromTheme(
                context = LocalContext.current,
                theme = Themes.Neko,
                isSystemInDarkTheme = isSystemInDarkTheme(),
            ),
    ) {
        Surface {
            StorageStepContent(
                uiState =
                    StorageStepUiState(
                        currentStoragePath = UiText.String("/storage/emulated/0/Neko"),
                        isStorageConfigured = true,
                    ),
                onSelectStorage = {},
                onOpenHelp = {},
            )
        }
    }
}

@Preview(name = "Unconfigured - Light", showBackground = true)
@Preview(
    name = "Unconfigured - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun StorageStepContentNotConfiguredPreview() {
    NekoTheme(
        colorScheme =
            colorSchemeFromTheme(
                context = LocalContext.current,
                theme = Themes.Neko,
                isSystemInDarkTheme = isSystemInDarkTheme(),
            ),
    ) {
        Surface {
            StorageStepContent(
                uiState =
                    StorageStepUiState(
                        currentStoragePath = UiText.StringResource(R.string.no_location_set),
                        isStorageConfigured = false,
                    ),
                onSelectStorage = {},
                onOpenHelp = {},
            )
        }
    }
}

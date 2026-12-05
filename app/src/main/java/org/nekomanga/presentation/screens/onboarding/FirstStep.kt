package org.nekomanga.presentation.screens.onboarding

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.presentation.theme.NekoTheme
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.Themes
import org.nekomanga.presentation.theme.colorSchemeFromTheme

@Composable
fun FirstStepContent(modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = Size.medium)) {
        Text(
            modifier = Modifier.fillMaxWidth(),
            text =
                stringResource(
                    R.string.onboarding_guides_returning_user,
                    stringResource(R.string.app_name),
                ),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Gap(Size.medium)

        Text(
            modifier = Modifier.fillMaxWidth(),
            text = stringResource(R.string.onboarding_guides_new_version),
            textAlign = TextAlign.Center,
        )

        Gap(Size.medium)
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = stringResource(R.string.onboarding_guides_restore_backup),
            textAlign = TextAlign.Center,
        )
        Text(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            text = stringResource(R.string.onboarding_guides_restore_backup_setting_location),
            textAlign = TextAlign.Center,
        )
    }
}

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FirstStepContentPreview() {
    NekoTheme(
        colorScheme =
            colorSchemeFromTheme(
                context = LocalContext.current,
                theme = Themes.Neko,
                isSystemInDarkTheme = isSystemInDarkTheme(),
            ),
    ) {
        Surface { FirstStepContent() }
    }
}

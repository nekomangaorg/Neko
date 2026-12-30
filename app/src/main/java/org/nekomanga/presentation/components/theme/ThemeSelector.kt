package org.nekomanga.presentation.components.theme

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import com.google.android.material.color.DynamicColors
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.domain.theme.Themes
import org.nekomanga.presentation.theme.NekoTheme
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.colorSchemeFromTheme
import org.nekomanga.presentation.theme.followsSystem
import org.nekomanga.presentation.theme.isDarkTheme
import org.nekomanga.presentation.theme.styleRes

@Composable
fun ThemeSelector(
    currentTheme: Themes?,
    darkThemeSelector: Boolean,
    onThemeChange: (Themes) -> Unit,
    modifier: Modifier = Modifier,
) {
    val supportsDynamic = remember { DynamicColors.isDynamicColorAvailable() }

    val themes =
        remember(darkThemeSelector, supportsDynamic) {
            availableThemes(
                darkThemeSelector = darkThemeSelector,
                supportsDynamic = supportsDynamic,
            )
        }

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Size.medium),
    ) {
        Gap(Size.small)

        themes.forEach { theme ->
            ThemeItem(
                theme = theme,
                isDarkTheme = darkThemeSelector,
                selected = theme == currentTheme,
                onClick = { onThemeChange(theme) },
            )
        }
        Gap(Size.small)
    }
}

internal fun availableThemes(darkThemeSelector: Boolean, supportsDynamic: Boolean): List<Themes> {
    return Themes.entries.filter {
        (if (darkThemeSelector) (it.isDarkTheme() || it.followsSystem())
        else (!it.isDarkTheme() || it.followsSystem())) &&
            (it.styleRes() != R.style.Theme_Neko_Monet || supportsDynamic)
    }
}

fun isSelected(
    theme: Themes,
    isDarkTheme: Boolean,
    darkAppTheme: Themes,
    lightAppTheme: Themes,
    nightMode: Int,
): Boolean {
    return when (nightMode) {
        AppCompatDelegate.MODE_NIGHT_YES -> darkAppTheme == theme && isDarkTheme
        AppCompatDelegate.MODE_NIGHT_NO -> lightAppTheme == theme && !isDarkTheme
        else -> (darkAppTheme == theme && isDarkTheme) || (lightAppTheme == theme && !isDarkTheme)
    }
}

@Preview(name = "Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemeSelectorPreview() {
    val isDark = isSystemInDarkTheme()
    NekoTheme(
        colorScheme =
            colorSchemeFromTheme(
                context = LocalContext.current,
                theme = Themes.Neko,
                isSystemInDarkTheme = isDark,
            ),
    ) {
        Surface {
            ThemeSelector(
                currentTheme = Themes.Neko,
                darkThemeSelector = isDark,
                onThemeChange = {},
            )
        }
    }
}

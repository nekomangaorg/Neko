package org.nekomanga.presentation.components.theme

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import com.google.android.material.color.DynamicColors
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.getActivity
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.domain.theme.Themes
import org.nekomanga.presentation.extensions.collectAsStateWithLifecycle
import org.nekomanga.presentation.theme.Size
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

@Composable
fun ThemeSelector(
    modifier: Modifier = Modifier,
    preferences: PreferencesHelper,
    darkThemeSelector: Boolean,
) {
    val nightMode by preferences.nightMode().collectAsStateWithLifecycle()
    val darkAppTheme by preferences.darkTheme().collectAsStateWithLifecycle()
    val lightAppTheme by preferences.lightTheme().collectAsStateWithLifecycle()
    val context = LocalContext.current
    val followingSystemTheme = nightMode == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM

    val selectedTheme =
        when {
            darkThemeSelector && nightMode == AppCompatDelegate.MODE_NIGHT_NO -> null
            !darkThemeSelector && nightMode == AppCompatDelegate.MODE_NIGHT_YES -> null
            darkThemeSelector -> darkAppTheme
            else -> lightAppTheme
        }

    ThemeSelector(
        currentTheme = selectedTheme,
        darkThemeSelector = darkThemeSelector,
        onThemeChange = { theme ->
            val alreadySelected =
                isSelected(
                    theme = theme,
                    isDarkTheme = darkThemeSelector,
                    darkAppTheme = darkAppTheme,
                    lightAppTheme = lightAppTheme,
                    nightMode = nightMode,
                )
            themeClicked(
                theme = theme,
                context = context,
                isSelected = alreadySelected,
                followingSystemTheme = followingSystemTheme,
                preferences = preferences,
                isDarkTheme = darkThemeSelector,
            )
        },
        modifier = modifier,
    )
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

private fun themeClicked(
    theme: Themes,
    context: Context,
    isSelected: Boolean,
    followingSystemTheme: Boolean,
    preferences: PreferencesHelper,
    isDarkTheme: Boolean,
) {
    val nightMode =
        when (isDarkTheme) {
            true -> {
                preferences.darkTheme().set(theme)
                AppCompatDelegate.MODE_NIGHT_YES
            }
            false -> {
                preferences.lightTheme().set(theme)
                AppCompatDelegate.MODE_NIGHT_NO
            }
        }

    if (followingSystemTheme && isSelected) {
        preferences.nightMode().set(nightMode)
    } else if (!followingSystemTheme) {
        preferences.nightMode().set(nightMode)
    }

    context.getActivity()?.let { activity -> ActivityCompat.recreate(activity) }
}

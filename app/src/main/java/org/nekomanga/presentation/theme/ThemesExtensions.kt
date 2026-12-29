package org.nekomanga.presentation.theme

import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatDelegate
import org.nekomanga.R
import org.nekomanga.domain.theme.Themes

fun Themes.followsSystem() = nightMode() == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM

/** Returns false because all themes follow the system light or dark mode. */
fun Themes.isDarkTheme() = false

// With the way kotlin handles when(enum) and the fact that the main activity uses these methods
// immediately, we were getting a .clone() error
// to prevent that we are explicitly calling this ==

@StyleRes
fun Themes.styleRes(): Int {
    return when {
        this == Themes.Monet -> R.style.Theme_Neko_Monet
        this == Themes.Retro -> R.style.Theme_Neko_Retro
        this == Themes.Pink -> R.style.Theme_Neko_Pink
        this == Themes.Orange -> R.style.Theme_Neko_Orange
        this == Themes.Teal -> R.style.Theme_Neko_Teal
        this == Themes.Purple -> R.style.Theme_Neko_Purple
        this == Themes.Brown -> R.style.Theme_Neko_Brown
        this == Themes.Tako -> R.style.Theme_Neko_Tako
        this == Themes.TokyoNight -> R.style.Theme_Neko_TokyoNight
        this == Themes.Nord -> R.style.Theme_Neko_Nord
        this == Themes.Green -> R.style.Theme_Neko_Green
        this == Themes.Blue -> R.style.Theme_Neko_Blue
        this == Themes.Monochrome -> R.style.Theme_Neko_Monochrome
        this == Themes.Neon -> R.style.Theme_Neko_Neon
        else -> R.style.Theme_Neko // DEFAULT
    }
}

fun Themes.nightMode(): Int {
    return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
}

@StringRes
fun Themes.nameRes(): Int {
    return when {
        this == Themes.Monet -> R.string.dynamic
        this == Themes.Retro -> R.string.miami_vice
        this == Themes.Pink -> R.string.cherry_blossom
        this == Themes.Orange -> R.string.citrus_squeeze
        this == Themes.Teal -> R.string.teal_ocean
        this == Themes.Purple -> R.string.royal
        this == Themes.Brown -> R.string.chocolate
        this == Themes.Tako -> R.string.tako
        this == Themes.TokyoNight -> R.string.tokyo_night
        this == Themes.Nord -> R.string.nord
        this == Themes.Green -> R.string.jungle
        this == Themes.Blue -> R.string.crayon
        this == Themes.Monochrome -> R.string.monochrome
        this == Themes.Neon -> R.string.neon_nights
        else -> R.string.kitsune_fire // Default
    }
}

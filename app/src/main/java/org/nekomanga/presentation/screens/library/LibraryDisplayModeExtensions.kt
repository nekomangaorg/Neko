package org.nekomanga.presentation.screens.library

import androidx.annotation.StringRes
import org.nekomanga.R
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.presentation.components.UiText

@StringRes
fun LibraryDisplayMode.stringRes(): Int {
    return when (this) {
        is LibraryDisplayMode.List -> R.string.list
        is LibraryDisplayMode.CompactGrid -> R.string.compact_grid
        is LibraryDisplayMode.ComfortableGrid -> R.string.comfortable_grid
    }
}

fun LibraryDisplayMode.toUiText(): UiText = UiText.StringResource(stringRes())

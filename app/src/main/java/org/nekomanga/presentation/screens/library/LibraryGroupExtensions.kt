package org.nekomanga.presentation.screens.library

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Style
import androidx.compose.ui.graphics.vector.ImageVector
import org.nekomanga.R
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.presentation.components.icons.ProgressClockIcon
import org.nekomanga.presentation.components.icons.UngroupIcon

@get:StringRes
val LibraryGroup.nameRes: Int
    get() =
        when (this) {
            LibraryGroup.ByCategory -> R.string.categories
            LibraryGroup.ByTag -> R.string.tag
            LibraryGroup.ByStatus -> R.string.status
            LibraryGroup.ByTrackStatus -> R.string.tracking_status
            LibraryGroup.Ungrouped -> R.string.ungrouped
            LibraryGroup.ByAuthor -> R.string.author
            LibraryGroup.ByContent -> R.string.content_rating
            LibraryGroup.ByLanguage -> R.string.original_language
        }

val LibraryGroup.icon: ImageVector
    get() =
        when (this) {
            LibraryGroup.ByCategory -> Icons.AutoMirrored.Outlined.Label
            LibraryGroup.ByTag -> Icons.Default.Style
            LibraryGroup.ByStatus -> ProgressClockIcon
            LibraryGroup.ByTrackStatus -> Icons.Default.Autorenew
            LibraryGroup.Ungrouped -> UngroupIcon
            LibraryGroup.ByAuthor -> Icons.Default.Person
            LibraryGroup.ByContent -> Icons.Default.LocalLibrary
            LibraryGroup.ByLanguage -> Icons.Default.Language
        }

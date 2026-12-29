package org.nekomanga.presentation.screens.library

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.ui.graphics.vector.ImageVector
import org.nekomanga.R
import org.nekomanga.domain.library.LibrarySort

@StringRes
fun LibrarySort.stringRes(isDynamic: Boolean = false): Int {
    return when (this) {
        LibrarySort.Title -> R.string.title
        LibrarySort.LastRead -> R.string.last_read
        LibrarySort.LatestChapter -> R.string.latest_chapter
        LibrarySort.Unread -> R.string.unread
        LibrarySort.TotalChapters -> R.string.total_chapters
        LibrarySort.DateAdded -> R.string.date_added
        LibrarySort.DateFetched -> R.string.date_fetched
        LibrarySort.DragAndDrop -> if (isDynamic) R.string.category else R.string.drag_and_drop
        LibrarySort.Rating -> R.string.rating
        LibrarySort.Downloads -> R.string.downloads
    }
}

fun LibrarySort.composeIcon(): ImageVector {
    return when (this) {
        LibrarySort.Title -> Icons.Default.SortByAlpha
        LibrarySort.LastRead -> Icons.Outlined.AccessTime
        LibrarySort.LatestChapter -> Icons.Outlined.NewReleases
        LibrarySort.Unread -> Icons.Filled.RemoveRedEye
        LibrarySort.TotalChapters -> Icons.Filled.FormatListNumbered
        LibrarySort.DateAdded -> Icons.Outlined.Favorite
        LibrarySort.DateFetched -> Icons.Outlined.CalendarMonth
        LibrarySort.DragAndDrop -> Icons.Outlined.SwapVert
        LibrarySort.Rating -> Icons.Default.BarChart
        LibrarySort.Downloads -> Icons.Outlined.FileDownload
    }
}

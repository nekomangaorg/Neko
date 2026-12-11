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

enum class LibrarySort(
    val mainValue: Int,
    @param:StringRes private val stringRes: Int,
    private val catValue: Int = mainValue,
    @param:StringRes private val dynamicStringRes: Int = stringRes,
) {

    Title(0, R.string.title),
    LastRead(1, R.string.last_read, 3),
    LatestChapter(2, R.string.latest_chapter, 1),
    Unread(3, R.string.unread, 2),
    TotalChapters(4, R.string.total_chapters),
    DateAdded(5, R.string.date_added),
    DateFetched(6, R.string.date_fetched),
    DragAndDrop(7, R.string.drag_and_drop, 7, R.string.category),
    Rating(8, R.string.rating),
    Downloads(9, R.string.downloads);

    val categoryValue: Char
        get() = if (this == DragAndDrop) 'D' else 'a' + catValue * 2

    val categoryValueDescending: Char
        get() = if (this == DragAndDrop) 'D' else 'b' + catValue * 2

    @StringRes
    fun stringRes(isDynamic: Boolean = false) = if (isDynamic) dynamicStringRes else stringRes

    fun composeIcon(): ImageVector {
        return when (this) {
            Title -> Icons.Default.SortByAlpha
            LastRead -> Icons.Outlined.AccessTime
            LatestChapter -> Icons.Outlined.NewReleases
            Unread -> Icons.Filled.RemoveRedEye
            TotalChapters -> Icons.Filled.FormatListNumbered
            DateAdded -> Icons.Outlined.Favorite
            DateFetched -> Icons.Outlined.CalendarMonth
            DragAndDrop -> Icons.Outlined.SwapVert
            Rating -> Icons.Default.BarChart
            Downloads -> Icons.Outlined.FileDownload
        }
    }

    companion object {
        fun filteredEntries() = entries.filterNot { it == DragAndDrop }

        fun filteredValueOf(char: Char?) =
            filteredEntries().find {
                it.categoryValue == char || it.categoryValueDescending == char
            } ?: Title

        fun filteredValueOf(value: Int) = filteredEntries().find { it.mainValue == value } ?: Title

        fun valueOf(value: Int) = entries.find { it.mainValue == value } ?: Title

        fun valueOf(char: Char?) =
            entries.find { it.categoryValue == char || it.categoryValueDescending == char } ?: Title
    }
}

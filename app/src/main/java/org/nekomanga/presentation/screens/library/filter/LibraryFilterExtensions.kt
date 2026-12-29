package org.nekomanga.presentation.screens.library.filter

import androidx.annotation.StringRes
import org.nekomanga.R
import org.nekomanga.domain.library.filter.FilterBookmarked
import org.nekomanga.domain.library.filter.FilterCompleted
import org.nekomanga.domain.library.filter.FilterDownloaded
import org.nekomanga.domain.library.filter.FilterMangaType
import org.nekomanga.domain.library.filter.FilterMerged
import org.nekomanga.domain.library.filter.FilterMissingChapters
import org.nekomanga.domain.library.filter.FilterTracked
import org.nekomanga.domain.library.filter.FilterUnavailable
import org.nekomanga.domain.library.filter.FilterUnread
import org.nekomanga.domain.library.filter.LibraryFilterType
import org.nekomanga.presentation.components.UiText

@StringRes
fun LibraryFilterType.stringRes(): Int? {
    return when (this) {
        FilterBookmarked.Bookmarked -> R.string.bookmarked
        FilterBookmarked.NotBookmarked -> R.string.not_bookmarked
        FilterCompleted.Completed -> R.string.completed
        FilterCompleted.Ongoing -> R.string.ongoing
        FilterDownloaded.Downloaded -> R.string.downloaded
        FilterDownloaded.NotDownloaded -> R.string.not_downloaded
        FilterMangaType.Manga -> R.string.manga
        FilterMangaType.Manhwa -> R.string.manhwa
        FilterMangaType.Manhua -> R.string.manhua
        FilterMerged.Merged -> R.string.merged
        FilterMerged.NotMerged -> R.string.not_merged
        FilterMissingChapters.MissingChapter -> R.string.has_missing_chp
        FilterMissingChapters.NoMissingChapters -> R.string.no_missing_chp
        FilterTracked.Tracked -> R.string.tracked
        FilterTracked.NotTracked -> R.string.not_tracked
        FilterUnavailable.Unavailable -> R.string.unavailable
        FilterUnavailable.NoUnavailable -> R.string.no_unavailable
        FilterUnread.Unread -> R.string.unread
        FilterUnread.Read -> R.string.read
        FilterUnread.NotStarted -> R.string.not_started
        FilterUnread.InProgress -> R.string.in_progress
        else -> null
    }
}

fun LibraryFilterType.toUiText(): UiText {
    val res = stringRes()
    return if (res != null) {
        UiText.StringResource(res)
    } else {
        UiText.String("")
    }
}

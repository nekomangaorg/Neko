package org.nekomanga.domain.details

import org.nekomanga.constants.MdConstants

/** Sort direction state shared across search and chapter sorting. */
enum class SortState(val key: String) {
    Ascending(MdConstants.Sort.ascending),
    Descending(MdConstants.Sort.descending),
    None(""),
}

/** Chapter download and removal actions triggered from manga details, library, or feed. */
sealed class DownloadAction {
    data class DownloadNextUnread(val numberToDownload: Int) : DownloadAction()

    data object DownloadAll : DownloadAction()

    data object DownloadUnread : DownloadAction()

    data object Download : DownloadAction()

    data object ImmediateDownload : DownloadAction()

    data object Remove : DownloadAction()

    data object RemoveRead : DownloadAction()

    data object RemoveAll : DownloadAction()

    data object Cancel : DownloadAction()
}

/** Preferred backdrop height on the manga details screen. */
enum class BackdropSize {
    Small,
    Default,
    Large,
}

/** Action triggered when swiping a chapter row. */
enum class ChapterSwipeAction {
    ToggleRead,
    ToggleBookmark,
    Download,
    Disabled,
}

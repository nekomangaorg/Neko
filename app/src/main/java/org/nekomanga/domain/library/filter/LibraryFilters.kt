package org.nekomanga.domain.library.filter

data class LibraryFilters(
    val filterBookmarked: FilterBookmarked = FilterBookmarked.Inactive,
    val filterCompleted: FilterCompleted = FilterCompleted.Inactive,
    val filterDownloaded: FilterDownloaded = FilterDownloaded.Inactive,
    val filterMangaType: FilterMangaType = FilterMangaType.Inactive,
    val filterMerged: FilterMerged = FilterMerged.Inactive,
    val filterMissingChapters: FilterMissingChapters = FilterMissingChapters.Inactive,
    val filterTracked: FilterTracked = FilterTracked.Inactive,
    val filterUnavailable: FilterUnavailable = FilterUnavailable.Inactive,
    val filterUnread: FilterUnread = FilterUnread.Inactive,
) {
    fun hasActiveFilter(): Boolean {
        return filterBookmarked !is FilterBookmarked.Inactive ||
            filterCompleted !is FilterCompleted.Inactive ||
            filterDownloaded !is FilterDownloaded.Inactive ||
            filterMangaType !is FilterMangaType.Inactive ||
            filterMerged !is FilterMerged.Inactive ||
            filterMissingChapters !is FilterMissingChapters.Inactive ||
            filterTracked !is FilterTracked.Inactive ||
            filterUnavailable !is FilterUnavailable.Inactive ||
            filterUnread !is FilterUnread.Inactive
    }
}

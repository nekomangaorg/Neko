package org.nekomanga.domain.library

import org.nekomanga.domain.manga.MangaContentRating

sealed class LibraryGroup(
    val type: Int,
    val keyComparator: Comparator<String>,
) {
    data object ByCategory :
        LibraryGroup(
            type = 0,
            keyComparator = String.CASE_INSENSITIVE_ORDER,
        )

    data object ByTag :
        LibraryGroup(
            type = 1,
            keyComparator = String.CASE_INSENSITIVE_ORDER,
        )

    data object ByStatus :
        LibraryGroup(
            type = 3,
            keyComparator = String.CASE_INSENSITIVE_ORDER,
        )

    data object ByTrackStatus :
        LibraryGroup(
            type = 4,
            keyComparator =
                compareBy {
                    when (it.lowercase()) {
                        "re reading" -> 1
                        "plan to read" -> 2
                        "on hold" -> 3
                        "completed" -> 4
                        "dropped" -> 5
                        "unfollowed" -> 6
                        else -> 0
                    }
                },
        )

    data object Ungrouped :
        LibraryGroup(
            type = 5,
            keyComparator = String.CASE_INSENSITIVE_ORDER,
        )

    data object ByAuthor :
        LibraryGroup(
            type = 6,
            keyComparator = String.CASE_INSENSITIVE_ORDER,
        )

    data object ByContent :
        LibraryGroup(
            type = 7,
            keyComparator =
                compareBy {
                    when (it.lowercase()) {
                        MangaContentRating.Suggestive.key -> 1
                        MangaContentRating.Erotica.key -> 2
                        MangaContentRating.Pornographic.key -> 3
                        MangaContentRating.Unknown.key -> 4
                        else -> 0 // Other statuses
                    }
                },
        )

    data object ByLanguage :
        LibraryGroup(
            type = 8,
            keyComparator = String.CASE_INSENSITIVE_ORDER,
        )

    companion object {
        fun fromInt(type: Int): LibraryGroup {
            return entries.firstOrNull { it.type == type } ?: ByCategory
        }

        val entries: List<LibraryGroup>
            get() =
                listOf(
                    ByCategory,
                    ByTag,
                    ByStatus,
                    ByTrackStatus,
                    Ungrouped,
                    ByAuthor,
                    ByContent,
                    ByLanguage,
                )
    }
}

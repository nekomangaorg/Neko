package org.nekomanga.domain.library.filter

import org.nekomanga.domain.manga.LibraryMangaItem

sealed interface FilterCompleted : LibraryFilterType {
    object Inactive : FilterCompleted, BaseFilter(0)

    object Completed : FilterCompleted, BaseFilter(1)

    object Ongoing : FilterCompleted, BaseFilter(2)

    override fun matches(item: LibraryMangaItem): Boolean {
        return when (this) {
            Completed -> "Completed" in item.status
            Ongoing -> "Completed" !in item.status
            Inactive -> true
        }
    }

    override fun toggle(enabling: Boolean): LibraryFilterType {
        return if (enabling) this else Inactive
    }

    companion object {
        fun fromInt(fromInt: Int): FilterCompleted {
            return when (fromInt) {
                2 -> Ongoing
                1 -> Completed
                else -> Inactive
            }
        }
    }
}

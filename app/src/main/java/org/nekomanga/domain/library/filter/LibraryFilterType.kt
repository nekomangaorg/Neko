package org.nekomanga.domain.library.filter

import org.nekomanga.domain.manga.LibraryMangaItem

interface LibraryFilterType {
    fun toInt(): Int

    fun matches(item: LibraryMangaItem): Boolean

    fun toggle(enabling: Boolean): LibraryFilterType
}

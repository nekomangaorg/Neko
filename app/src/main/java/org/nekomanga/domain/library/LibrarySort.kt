package org.nekomanga.domain.library

enum class LibrarySort(
    val mainValue: Int,
    private val catValue: Int = mainValue,
) {
    Title(0),
    LastRead(1, 3),
    LatestChapter(2, 1),
    Unread(3, 2),
    TotalChapters(4),
    DateAdded(5),
    DateFetched(6),
    DragAndDrop(7, 7),
    Rating(8),
    Downloads(9);

    val categoryValue: Char
        get() = if (this == DragAndDrop) 'D' else 'a' + catValue * 2

    val categoryValueDescending: Char
        get() = if (this == DragAndDrop) 'D' else 'b' + catValue * 2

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

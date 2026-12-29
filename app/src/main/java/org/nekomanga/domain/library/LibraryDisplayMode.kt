package org.nekomanga.domain.library

sealed interface LibraryDisplayMode {

    data object ComfortableGrid : LibraryDisplayMode

    data object CompactGrid : LibraryDisplayMode

    data object List : LibraryDisplayMode

    fun toInt(): Int {
        return when (this) {
            is List -> 0
            is CompactGrid -> 1
            is ComfortableGrid -> 2
        }
    }

    companion object {

        fun entries() = listOf(List, CompactGrid, ComfortableGrid)

        fun fromInt(value: Int): LibraryDisplayMode {
            return when (value) {
                0 -> List
                1 -> CompactGrid
                else -> ComfortableGrid
            }
        }
    }
}

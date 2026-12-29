package org.nekomanga.domain.reader

import eu.kanade.tachiyomi.util.lang.next

enum class ReadingModeType(
    val prefValue: Int,
    val flagValue: Int = prefValue shl ReadingModeType.SHIFT,
) {
    DEFAULT(0),
    LEFT_TO_RIGHT(1),
    RIGHT_TO_LEFT(2),
    VERTICAL(3),
    WEBTOON(4);

    companion object {
        fun fromPreference(preference: Int): ReadingModeType =
            entries.find { it.flagValue == preference } ?: DEFAULT

        private const val SHIFT = 0x00000000
        const val MASK = 7 shl SHIFT

        fun getNextReadingMode(preference: Int): ReadingModeType {
            val current = fromPreference(preference)
            return current.next()
        }

        fun isPagerType(preference: Int): Boolean {
            val mode = fromPreference(preference)
            return mode == LEFT_TO_RIGHT || mode == RIGHT_TO_LEFT || mode == VERTICAL
        }

        fun isWebtoonType(preference: Int): Boolean {
            val mode = fromPreference(preference)
            return mode == WEBTOON
        }

        fun fromSpinner(position: Int?) =
            entries.find { value -> value.prefValue == position } ?: DEFAULT
    }
}

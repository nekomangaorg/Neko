package eu.kanade.tachiyomi.ui.reader.settings

import androidx.annotation.StringRes
import eu.kanade.tachiyomi.util.lang.next
import org.nekomanga.R
import org.nekomanga.presentation.components.icons.ReaderDefault
import org.nekomanga.presentation.components.icons.ReaderLtr
import org.nekomanga.presentation.components.icons.ReaderRtl
import org.nekomanga.presentation.components.icons.ReaderVertical
import org.nekomanga.presentation.components.icons.ReaderWebtoon
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

enum class ReadingModeType(
    val prefValue: Int,
    @param:StringRes val stringRes: Int,
    val flagValue: Int = prefValue shl ReadingModeType.SHIFT,
) {
    DEFAULT(
        0,
        R.string.default_value,
    ),
    LEFT_TO_RIGHT(
        1,
        R.string.left_to_right_viewer,
    ),
    RIGHT_TO_LEFT(
        2,
        R.string.right_to_left_viewer,
    ),
    VERTICAL(
        3,
        R.string.vertical_viewer,
    ),
    WEBTOON(
        4,
        R.string.webtoon,
    );

    val icon: ReaderButtonIcon
        get() =
            when (this) {
                DEFAULT -> ReaderButtonIcon.Vector(ReaderDefault)
                LEFT_TO_RIGHT -> ReaderButtonIcon.Vector(ReaderLtr)
                RIGHT_TO_LEFT -> ReaderButtonIcon.Vector(ReaderRtl)
                VERTICAL -> ReaderButtonIcon.Vector(ReaderVertical)
                WEBTOON -> ReaderButtonIcon.Vector(ReaderWebtoon)
            }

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

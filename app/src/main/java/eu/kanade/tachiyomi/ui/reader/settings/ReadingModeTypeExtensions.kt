package eu.kanade.tachiyomi.ui.reader.settings

import androidx.annotation.StringRes
import org.nekomanga.R
import org.nekomanga.domain.reader.ReadingModeType
import org.nekomanga.presentation.components.icons.ReaderDefault
import org.nekomanga.presentation.components.icons.ReaderLtr
import org.nekomanga.presentation.components.icons.ReaderRtl
import org.nekomanga.presentation.components.icons.ReaderVertical
import org.nekomanga.presentation.components.icons.ReaderWebtoon
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

@get:StringRes
val ReadingModeType.stringRes: Int
    get() =
        when (this) {
            ReadingModeType.DEFAULT -> R.string.default_value
            ReadingModeType.LEFT_TO_RIGHT -> R.string.left_to_right_viewer
            ReadingModeType.RIGHT_TO_LEFT -> R.string.right_to_left_viewer
            ReadingModeType.VERTICAL -> R.string.vertical_viewer
            ReadingModeType.WEBTOON -> R.string.webtoon
        }

val ReadingModeType.icon: ReaderButtonIcon
    get() =
        when (this) {
            ReadingModeType.DEFAULT -> ReaderButtonIcon.Vector(ReaderDefault)
            ReadingModeType.LEFT_TO_RIGHT -> ReaderButtonIcon.Vector(ReaderLtr)
            ReadingModeType.RIGHT_TO_LEFT -> ReaderButtonIcon.Vector(ReaderRtl)
            ReadingModeType.VERTICAL -> ReaderButtonIcon.Vector(ReaderVertical)
            ReadingModeType.WEBTOON -> ReaderButtonIcon.Vector(ReaderWebtoon)
        }

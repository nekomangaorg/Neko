package eu.kanade.tachiyomi.ui.reader.settings

import android.content.pm.ActivityInfo
import androidx.annotation.StringRes
import org.nekomanga.R
import org.nekomanga.domain.reader.OrientationType
import org.nekomanga.presentation.components.icons.ScreenLockLandscape
import org.nekomanga.presentation.components.icons.ScreenLockPortrait
import org.nekomanga.presentation.components.icons.ScreenRotation
import org.nekomanga.presentation.components.icons.StayCurrentLandscape
import org.nekomanga.presentation.components.icons.StayCurrentPortrait
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

@get:StringRes
val OrientationType.stringRes: Int
    get() =
        when (this) {
            OrientationType.DEFAULT -> R.string.default_value
            OrientationType.FREE -> R.string.free
            OrientationType.PORTRAIT -> R.string.portrait
            OrientationType.LANDSCAPE -> R.string.landscape
            OrientationType.LOCKED_PORTRAIT -> R.string.locked_portrait
            OrientationType.LOCKED_LANDSCAPE -> R.string.locked_landscape
        }

val OrientationType.flag: Int
    get() =
        when (this) {
            OrientationType.DEFAULT -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            OrientationType.FREE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            OrientationType.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            OrientationType.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationType.LOCKED_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationType.LOCKED_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }

val OrientationType.icon: ReaderButtonIcon
    get() =
        when (this) {
            OrientationType.DEFAULT,
            OrientationType.FREE -> ReaderButtonIcon.Vector(ScreenRotation)
            OrientationType.PORTRAIT -> ReaderButtonIcon.Vector(StayCurrentPortrait)
            OrientationType.LANDSCAPE -> ReaderButtonIcon.Vector(StayCurrentLandscape)
            OrientationType.LOCKED_PORTRAIT -> ReaderButtonIcon.Vector(ScreenLockPortrait)
            OrientationType.LOCKED_LANDSCAPE -> ReaderButtonIcon.Vector(ScreenLockLandscape)
        }

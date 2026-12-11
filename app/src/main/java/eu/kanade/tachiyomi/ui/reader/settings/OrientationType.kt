package eu.kanade.tachiyomi.ui.reader.settings

import android.content.pm.ActivityInfo
import androidx.annotation.StringRes
import org.nekomanga.R
import org.nekomanga.presentation.components.icons.ScreenLockLandscape
import org.nekomanga.presentation.components.icons.ScreenLockPortrait
import org.nekomanga.presentation.components.icons.ScreenRotation
import org.nekomanga.presentation.components.icons.StayCurrentLandscape
import org.nekomanga.presentation.components.icons.StayCurrentPortrait
import org.nekomanga.presentation.screens.reader.ReaderButtonIcon

enum class OrientationType(
    val prefValue: Int,
    val flag: Int,
    @param:StringRes val stringRes: Int,
    val flagValue: Int = prefValue shl OrientationType.SHIFT,
) {
    DEFAULT(
        0,
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
        R.string.default_value,
    ),
    FREE(
        1,
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
        R.string.free,
    ),
    PORTRAIT(
        2,
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
        R.string.portrait,
    ),
    LANDSCAPE(
        3,
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
        R.string.landscape,
    ),
    LOCKED_PORTRAIT(
        4,
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
        R.string.locked_portrait,
    ),
    LOCKED_LANDSCAPE(
        5,
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
        R.string.locked_landscape,
    );

    val icon: ReaderButtonIcon
        get() =
            when (this) {
                DEFAULT,
                FREE -> ReaderButtonIcon.Vector(ScreenRotation)
                PORTRAIT -> ReaderButtonIcon.Vector(StayCurrentPortrait)
                LANDSCAPE -> ReaderButtonIcon.Vector(StayCurrentLandscape)
                LOCKED_PORTRAIT -> ReaderButtonIcon.Vector(ScreenLockPortrait)
                LOCKED_LANDSCAPE -> ReaderButtonIcon.Vector(ScreenLockLandscape)
            }

    companion object {
        private const val SHIFT = 0x00000003
        const val MASK = 7 shl SHIFT

        fun fromPreference(preference: Int): OrientationType =
            entries.find { it.flagValue == preference } ?: FREE

        fun fromSpinner(position: Int?) =
            entries.find { value -> value.prefValue == position } ?: DEFAULT
    }
}

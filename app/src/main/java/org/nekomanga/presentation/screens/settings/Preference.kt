package org.nekomanga.presentation.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import java.util.IllegalFormatException
import org.nekomanga.R
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.logging.TimberKt
import tachiyomi.core.preference.Preference as PreferenceData

sealed class Preference {
    abstract val title: String
    abstract val enabled: Boolean

    sealed class PreferenceItem<T> : Preference() {
        abstract val subtitle: String?
        abstract val icon: ImageVector?
        abstract val onValueChanged: suspend (newValue: T) -> Boolean

        /** A basic [PreferenceItem] that only displays texts. */
        data class TextPreference(
            override val title: String,
            override val subtitle: String? = null,
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: String) -> Boolean = { true },
            val onClick: (() -> Unit)? = null,
        ) : PreferenceItem<String>()

        /** A [PreferenceItem] that provides a two-state toggleable option. */
        data class SwitchPreference(
            val pref: PreferenceData<Boolean>,
            override val title: String,
            override val subtitle: String? = null,
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: Boolean) -> Boolean = { true },
        ) : PreferenceItem<Boolean>()

        /** [SwitchPreference] but with no connection to a [PreferenceData] */
        data class BasicSwitchPreference(
            override val title: String,
            val checked: Boolean,
            override val subtitle: String? = null,
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: Boolean) -> Boolean = { true },
        ) : PreferenceItem<Boolean>()

        /** A [PreferenceItem] that provides a slider to select an integer number. */
        data class SliderPreference(
            val pref: PreferenceData<Int>,
            val max: Int,
            val min: Int = 0,
            val steps: Int = 0,
            val valueFormatter: (Int) -> String = { "$it" },
            override val title: String = "",
            override val subtitle: String? = null,
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: Int) -> Boolean = { true },
        ) : PreferenceItem<Int>()

        /** A [PreferenceItem] that displays a list of entries as a dialog. */
        @Suppress("UNCHECKED_CAST")
        data class ListPreference<T>(
            val pref: PreferenceData<T>,
            override val title: String,
            override val subtitle: String? = "%s",
            val subtitleProvider: @Composable (value: T, entries: Map<T, String>) -> String? =
                { v, e ->
                    formatListPreferenceSubtitle(subtitle, e[v])
                },
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: T) -> Boolean = { true },
            val entries: Map<T, String>,
        ) : PreferenceItem<T>() {
            internal fun internalSet(newValue: Any) = pref.set(newValue as T)

            internal suspend fun internalOnValueChanged(newValue: Any) =
                onValueChanged(newValue as T)

            @Composable
            internal fun internalSubtitleProvider(
                value: Any?,
                entries: Map<out Any?, String>,
            ) = subtitleProvider(value as T, entries as Map<T, String>)
        }

        /** [ListPreference] with no connection to a [PreferenceData]. */
        @Suppress("UNCHECKED_CAST")
        data class BasicListPreference<T>(
            val value: T,
            override val title: String,
            override val subtitle: String? = "%s",
            val subtitleProvider: @Composable (value: T, entries: Map<T, String>) -> String? =
                { v, e ->
                    formatListPreferenceSubtitle(subtitle, e[v])
                },
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: T) -> Boolean = { true },
            val entries: Map<T, String>,
        ) : PreferenceItem<T>() {
            internal suspend fun internalOnValueChanged(newValue: Any) =
                onValueChanged(newValue as T)

            @Composable
            internal fun internalSubtitleProvider(
                value: Any?,
                entries: Map<out Any?, String>,
            ) = subtitleProvider(value as T, entries as Map<T, String>)
        }

        /**
         * A [PreferenceItem] that displays a list of entries as a dialog. Multiple entries can be
         * selected at the same time.
         */
        data class MultiSelectListPreference(
            val pref: PreferenceData<Set<String>>,
            override val title: String,
            override val subtitle: String? = "%s",
            val subtitleProvider:
                @Composable
                (value: Set<String>, entries: Map<String, String>) -> String? =
                { v, e ->
                    val combined =
                        remember(v, e) {
                            v.mapNotNull { e[it] }.takeIf { it.isNotEmpty() }?.joinToString()
                        } ?: stringResource(R.string.none)
                    formatListPreferenceSubtitle(subtitle, combined)
                },
            val dialogTitle: String? = null,
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: Set<String>) -> Boolean = { true },
            val entries: Map<String, String>,
        ) : PreferenceItem<Set<String>>()

        /** [MultiSelectListPreference] with no connection to a [PreferenceData]. */
        data class BasicMultiSelectListPreference(
            val values: Set<String>,
            override val title: String,
            override val subtitle: String? = "%s",
            val subtitleProvider:
                @Composable
                (value: Set<String>, entries: Map<String, String>) -> String? =
                { v, e ->
                    val combined =
                        remember(v, e) {
                            v.mapNotNull { e[it] }.takeIf { it.isNotEmpty() }?.joinToString()
                        } ?: stringResource(R.string.none)
                    formatListPreferenceSubtitle(subtitle, combined)
                },
            val dialogTitle: String? = null,
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: Set<String>) -> Boolean = { true },
            val entries: Map<String, String>,
        ) : PreferenceItem<Set<String>>()

        /** A [PreferenceItem] that shows a EditText in the dialog. */
        data class EditTextPreference(
            val pref: PreferenceData<String>,
            override val title: String,
            override val subtitle: String? = "%s",
            override val icon: ImageVector? = null,
            override val enabled: Boolean = true,
            override val onValueChanged: suspend (newValue: String) -> Boolean = { true },
        ) : PreferenceItem<String>()

        /** A [PreferenceItem] for individual tracker. */
        data class TrackerPreference(
            val tracker: TrackServiceItem,
            override val title: String,
            override val subtitle: String?,
            val isLoggedIn: Boolean,
            val login: () -> Unit,
            val logout: () -> Unit,
        ) : PreferenceItem<String>() {
            override val enabled: Boolean = true
            override val icon: ImageVector? = null
            override val onValueChanged: suspend (newValue: String) -> Boolean = { true }
        }

        /** A [PreferenceItem] for non tracker site login/logouts. */
        data class SitePreference(
            override val title: String,
            override val subtitle: String? = null,
            val isLoggedIn: Boolean,
            val login: () -> Unit,
            val logout: () -> Unit,
        ) : PreferenceItem<String>() {
            override val enabled: Boolean = true
            override val icon: ImageVector? = null
            override val onValueChanged: suspend (newValue: String) -> Boolean = { true }
        }

        data class InfoPreference(override val title: String) : PreferenceItem<String>() {
            override val enabled: Boolean = true
            override val subtitle: String? = null
            override val icon: ImageVector? = null
            override val onValueChanged: suspend (newValue: String) -> Boolean = { true }
        }

        data class CustomPreference(
            override val title: String,
            val content: @Composable () -> Unit,
        ) : PreferenceItem<Unit>() {
            override val enabled: Boolean = true
            override val subtitle: String? = null
            override val icon: ImageVector? = null
            override val onValueChanged: suspend (newValue: Unit) -> Boolean = { true }
        }
    }

    data class PreferenceGroup(
        override val title: String,
        override val enabled: Boolean = true,
        val subtitle: String? = null,
        val preferenceItems: List<PreferenceItem<out Any>>,
    ) : Preference()
}

/** Formats a list preference subtitle without rendering "null" when an entry key is missing. */
internal fun formatListPreferenceSubtitle(subtitle: String?, entryLabel: String?): String? {
    if (subtitle == null) return null
    if (subtitle == "%s") return entryLabel
    if (!subtitle.contains('%')) return subtitle
    return try {
        if (entryLabel != null) {
            subtitle.format(entryLabel)
        } else {
            val formattedNull = subtitle.format(null as Any?)
            formattedNull.takeIf { subtitle.format("placeholder") == formattedNull }
        }
    } catch (e: IllegalFormatException) {
        TimberKt.e(e) { "Invalid list preference subtitle format: $subtitle" }
        entryLabel
    }
}

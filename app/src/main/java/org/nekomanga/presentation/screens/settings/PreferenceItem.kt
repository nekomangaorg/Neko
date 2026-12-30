package org.nekomanga.presentation.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.nekomanga.presentation.extensions.collectAsState
import org.nekomanga.presentation.screens.settings.widgets.InfoWidget
import org.nekomanga.presentation.screens.settings.widgets.ListPreferenceWidget
import org.nekomanga.presentation.screens.settings.widgets.MultiSelectListPreferenceWidget
import org.nekomanga.presentation.screens.settings.widgets.SitePreferenceWidget
import org.nekomanga.presentation.screens.settings.widgets.SliderPreferenceWidget
import org.nekomanga.presentation.screens.settings.widgets.SwitchPreferenceWidget
import org.nekomanga.presentation.screens.settings.widgets.TextPreferenceWidget
import org.nekomanga.presentation.screens.settings.widgets.TrackingPreferenceWidget
import org.nekomanga.presentation.theme.Size

val LocalPreferenceHighlighted = compositionLocalOf(structuralEqualityPolicy()) { false }
val LocalPreferenceMinHeight = compositionLocalOf(structuralEqualityPolicy()) { 56.dp }

@Composable
fun StatusWrapper(
    item: Preference.PreferenceItem<*>,
    highlighted: Boolean,
    content: @Composable () -> Unit,
) {
    val enabled = item.enabled
    AnimatedVisibility(
        visible = enabled,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        content = {
            CompositionLocalProvider(
                LocalPreferenceHighlighted provides highlighted,
                content = content,
            )
        },
    )
}

@Composable
internal fun PreferenceItem(item: Preference.PreferenceItem<*>, highlighted: Boolean) {
    val scope = rememberCoroutineScope()
    StatusWrapper(item = item, highlighted = highlighted) {
        when (item) {
            is Preference.PreferenceItem.BasicSwitchPreference -> {
                SwitchPreferenceWidget(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    checked = item.checked,
                    onCheckedChanged = { newValue ->
                        scope.launch { item.onValueChanged(newValue) }
                    },
                )
            }
            is Preference.PreferenceItem.SwitchPreference -> {
                val value by item.pref.collectAsState()
                SwitchPreferenceWidget(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    checked = value,
                    onCheckedChanged = { newValue ->
                        scope.launch {
                            if (item.onValueChanged(newValue)) {
                                item.pref.set(newValue)
                            }
                        }
                    },
                )
            }
            is Preference.PreferenceItem.SliderPreference -> {
                val value by item.pref.collectAsState()
                SliderPreferenceWidget(
                    value = value,
                    min = item.min,
                    max = item.max,
                    steps = item.steps,
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    valueFormatter = item.valueFormatter,
                    onValueChange = { newValue ->
                        scope.launch {
                            if (item.onValueChanged(newValue)) {
                                item.pref.set(newValue)
                            }
                        }
                    },
                )
            }
            is Preference.PreferenceItem.ListPreference<*> -> {
                val value by item.pref.collectAsState()
                ListPreferenceWidget(
                    value = value,
                    title = item.title,
                    subtitle = item.internalSubtitleProvider(value, item.entries),
                    icon = item.icon,
                    entries = item.entries,
                    onValueChange = { newValue ->
                        scope.launch {
                            if (item.internalOnValueChanged(newValue!!)) {
                                item.internalSet(newValue)
                            }
                        }
                    },
                )
            }
            is Preference.PreferenceItem.BasicListPreference<*> -> {
                ListPreferenceWidget(
                    value = item.value,
                    title = item.title,
                    subtitle = item.internalSubtitleProvider(item.value, item.entries),
                    icon = item.icon,
                    entries = item.entries,
                    onValueChange = { newValue ->
                        scope.launch { item.internalOnValueChanged(newValue!!) }
                    },
                )
            }
            is Preference.PreferenceItem.MultiSelectListPreference -> {
                val values by item.pref.collectAsState()
                MultiSelectListPreferenceWidget(
                    preference = item,
                    values = values,
                    onValuesChange = { newValues ->
                        scope.launch {
                            if (item.onValueChanged(newValues)) {
                                item.pref.set(newValues.toMutableSet())
                            }
                        }
                    },
                )
            }
            is Preference.PreferenceItem.BasicMultiSelectListPreference -> {
                MultiSelectListPreferenceWidget(
                    title = item.title,
                    subtitle = item.subtitleProvider(item.values, item.entries),
                    dialogTitle = item.dialogTitle ?: item.title,
                    icon = item.icon,
                    entries = item.entries,
                    values = item.values,
                    onValuesChange = { newValues ->
                        scope.launch { item.onValueChanged(newValues) }
                    },
                )
            }
            is Preference.PreferenceItem.TextPreference -> {
                TextPreferenceWidget(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    onPreferenceClick = item.onClick,
                )
            }
            is Preference.PreferenceItem.EditTextPreference -> {
                /*val values by item.pref.collectAsState()
                EditTextPreferenceWidget(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    value = values,
                    onConfirm = {
                        val accepted = item.onValueChanged(it)
                        if (accepted) item.pref.set(it)
                        accepted
                    },
                )*/
            }
            is Preference.PreferenceItem.TrackerPreference -> {
                TrackingPreferenceWidget(
                    tracker = item.tracker,
                    title = item.title,
                    subtitle = item.subtitle,
                    loggedIn = item.isLoggedIn,
                    onClick = { if (item.isLoggedIn) item.logout() else item.login() },
                )
            }
            is Preference.PreferenceItem.SitePreference -> {
                SitePreferenceWidget(
                    title = item.title,
                    subtitle = item.subtitle,
                    loggedIn = item.isLoggedIn,
                    onClick = { if (item.isLoggedIn) item.logout() else item.login() },
                )
            }
            is Preference.PreferenceItem.InfoPreference -> {
                InfoWidget(text = item.title)
            }
            is Preference.PreferenceItem.CustomPreference -> {
                Column(modifier = Modifier.highlightBackground(highlighted).fillMaxWidth()) {
                    if (item.title.isNotEmpty()) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier =
                                Modifier.fillMaxWidth()
                                    .padding(
                                        start = Size.medium,
                                        bottom = Size.small,
                                        top = Size.medium,
                                    ),
                        ) {
                            Text(
                                text = item.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                style =
                                    MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Normal,
                                    ),
                            )
                        }
                    }
                    item.content()
                }
            }
        }
    }
}

package org.nekomanga.presentation.components.bars

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.presentation.components.FlexibleTopBar
import org.nekomanga.presentation.components.FlexibleTopBarColors
import org.nekomanga.presentation.components.ToolTipButton
import org.nekomanga.presentation.components.icons.IncognitoIcon
import org.nekomanga.presentation.extensions.runOnEnterKeyPressed
import org.nekomanga.presentation.theme.Size

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchOutlineTopAppBar(
    onSearch: (String?) -> Unit = {},
    onSearchSubmit: (String) -> Unit = {},
    recentSearches: List<String> = emptyList(),
    onClearRecentSearches: () -> Unit = {},
    onRemoveRecentSearch: (String) -> Unit = {},
    searchPlaceHolder: String = "",
    searchPlaceHolderAlt: String = "",
    initialSearch: String = "",
    onSearchLoaded: () -> Unit = {},
    color: Color,
    navigationEnabled: Boolean = false,
    navigationIconLabel: String = "",
    navigationIcon: ImageVector? = null,
    incognitoMode: Boolean,
    onNavigationIconClicked: () -> Unit = {},
    onSearchDisabled: () -> Unit = {},
    actions: @Composable (RowScope.() -> Unit) = {},
    underHeaderActions: @Composable () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val focusRequester = remember { FocusRequester() }
    val haptic = LocalHapticFeedback.current

    var searchText by rememberSaveable { mutableStateOf(initialSearch) }
    var searchEnabled by rememberSaveable { mutableStateOf(initialSearch.isNotEmpty()) }

    LaunchedEffect(initialSearch) {
        if (initialSearch.isNotEmpty()) {
            searchText = initialSearch
            searchEnabled = true
            onSearch(initialSearch)
            onSearchLoaded()
        }
    }

    LaunchedEffect(Unit) {
        // Android restores the text when it ended Neko in the background, but not the search
        if (initialSearch.isEmpty() && searchText.isNotEmpty()) onSearch(searchText)
    }

    val focusManager = LocalFocusManager.current
    FlexibleTopBar(
        scrollBehavior = scrollBehavior,
        colors = FlexibleTopBarColors(containerColor = color, scrolledContainerColor = color),
    ) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            SearchBar(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = Size.small)
                        .onFocusChanged {
                            if (it.hasFocus) {
                                searchEnabled = true
                            }
                        }
                        .focusRequester(focusRequester),
                expanded = false,
                onExpandedChange = {},
                inputField = {
                    SearchBarDefaults.InputField(
                        modifier =
                            Modifier.runOnEnterKeyPressed {
                                onSearch(searchText)
                                onSearchSubmit(searchText)
                            },
                        query = searchText,
                        expanded = false,
                        onExpandedChange = {},
                        onQueryChange = {
                            searchText = it
                            onSearch(it)
                        },
                        onSearch = {
                            onSearch(it)
                            onSearchSubmit(it)
                        },
                        placeholder = {
                            Text(
                                text =
                                    if (searchEnabled && searchPlaceHolderAlt.isNotEmpty())
                                        searchPlaceHolderAlt
                                    else searchPlaceHolder,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        leadingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (navigationEnabled && navigationIconLabel.isNotEmpty()) {
                                    ToolTipButton(
                                        toolTipLabel = navigationIconLabel,
                                        icon = navigationIcon,
                                        onClick = onNavigationIconClicked,
                                    )
                                }
                                if (searchEnabled) {
                                    ToolTipButton(
                                        toolTipLabel = stringResource(id = R.string.cancel_search),
                                        icon = Icons.Filled.SearchOff,
                                        enabledTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = {
                                            onSearch("")
                                            searchText = ""
                                            searchEnabled = false
                                            focusManager.clearFocus()
                                            onSearchDisabled()
                                        },
                                    )
                                } else {
                                    ToolTipButton(
                                        toolTipLabel = stringResource(id = R.string.search),
                                        icon = Icons.Filled.Search,
                                        enabledTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = { searchEnabled = true },
                                    )
                                }
                                if (incognitoMode) {
                                    Gap(Size.small)
                                    IncognitoIcon()
                                    Gap(Size.small)
                                }
                            }
                        },
                        trailingIcon = {
                            Row {
                                AnimatedVisibility(
                                    visible = searchText.isNotBlank(),
                                    enter = fadeIn(),
                                    exit = fadeOut(),
                                ) {
                                    ToolTipButton(
                                        toolTipLabel = stringResource(id = R.string.clear),
                                        icon = Icons.Filled.Close,
                                        enabledTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = {
                                            onSearch("")
                                            searchText = ""
                                        },
                                    )
                                }
                                if (!searchEnabled) {
                                    actions()
                                }
                            }
                        },
                    )
                },
                content = {},
            )
            AnimatedVisibility(
                visible = searchEnabled && recentSearches.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                LazyRow(
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = Size.small)
                            .padding(top = Size.small, bottom = Size.tiny),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        Text(
                            text = stringResource(id = R.string.recents) + ":",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = Size.small),
                        )
                    }
                    item {
                        Box(
                            modifier =
                                Modifier.padding(end = Size.small)
                                    .clip(RoundedCornerShape(Size.medium))
                                    .background(
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                                    )
                                    .clickable { onClearRecentSearches() }
                                    .padding(horizontal = Size.smedium, vertical = Size.tiny),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription =
                                        stringResource(id = R.string.clear_recent_searches),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Gap(Size.extraTiny)
                                Text(
                                    text = stringResource(id = R.string.clear),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                    items(recentSearches) { query ->
                        Box(
                            modifier =
                                Modifier.padding(end = Size.small)
                                    .clip(RoundedCornerShape(Size.medium))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    )
                                    .combinedClickable(
                                        onLongClick = {
                                            haptic.performHapticFeedback(
                                                HapticFeedbackType.LongPress,
                                            )
                                            onRemoveRecentSearch(query)
                                        },
                                        onClick = {
                                            searchText = query
                                            onSearch(query)
                                            onSearchSubmit(query)
                                        },
                                    )
                                    .padding(horizontal = Size.smedium, vertical = Size.tiny),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = query,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (underHeaderActions != {}) {
                Gap(Size.tiny)
                underHeaderActions()
            }
        }
    }
}

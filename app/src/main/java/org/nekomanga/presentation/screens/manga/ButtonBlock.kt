package org.nekomanga.presentation.screens.manga

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import jp.wasabeef.gap.Gap
import org.nekomanga.presentation.components.NekoColors
import org.nekomanga.presentation.components.dropdown.SimpleDropDownItem
import org.nekomanga.presentation.components.dropdown.SimpleDropdownMenu
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

/** Renders the horizontal row of header action buttons on the manga details screen. */
@Composable
fun ButtonBlock(
    actions: List<HeaderActionButtonUiModel>,
    themeColorState: ThemeColorState,
    hideButtonText: Boolean,
    onActionClick: (HeaderActionId) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (actions.isEmpty()) return

    val checkedButtonColors =
        ButtonDefaults.outlinedButtonColors(
            containerColor = themeColorState.containerColor.copy(alpha = NekoColors.halfAlpha),
            contentColor = themeColorState.primaryColor,
        )
    val checkedBorderStroke = BorderStroke(Size.extraExtraTiny, Color.Transparent)
    val uncheckedButtonColors =
        ButtonDefaults.outlinedButtonColors(contentColor = themeColorState.primaryColor)
    val uncheckedBorderStroke =
        BorderStroke(
            Size.extraExtraTiny,
            themeColorState.containerColor.copy(alpha = NekoColors.mediumAlphaHighContrast),
        )

    val (padding, buttonModifier) =
        remember(hideButtonText) {
            if (hideButtonText) {
                PaddingValues(Size.none) to Modifier.size(Size.huge)
            } else {
                PaddingValues(horizontal = Size.smedium, vertical = Size.small) to
                    Modifier.height(Size.huge)
            }
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = Size.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Size.small),
    ) {
        actions.forEach { data ->
            key(data.id) {
                ActionButton(
                    data = data,
                    modifier = buttonModifier,
                    contentPadding = padding,
                    colors = if (data.isChecked) checkedButtonColors else uncheckedButtonColors,
                    border = if (data.isChecked) checkedBorderStroke else uncheckedBorderStroke,
                    hideText = hideButtonText,
                    themeColorState = themeColorState,
                    onActionClick = onActionClick,
                )
            }
        }
    }
}

/** Renders a single header action button and its optional dropdown menu. */
@Composable
private fun ActionButton(
    data: HeaderActionButtonUiModel,
    modifier: Modifier,
    contentPadding: PaddingValues,
    colors: ButtonColors,
    border: BorderStroke,
    hideText: Boolean,
    themeColorState: ThemeColorState,
    onActionClick: (HeaderActionId) -> Unit,
) {
    var dropdownExpanded by
        rememberSaveable(data.id, data.dropdownItems.isNotEmpty()) {
            mutableStateOf(false)
        }
    val hasDropdown = data.dropdownItems.isNotEmpty()
    val labelText = data.label.asString()
    val isIconOnly = hideText || hasDropdown || labelText.isEmpty()

    val finalOnClick = {
        if (!hasDropdown) {
            onActionClick(data.id)
        } else if (!data.isChecked) {
            onActionClick(data.id)
        } else {
            dropdownExpanded = true
        }
    }

    val dropdownMenuItems =
        remember(data.dropdownItems, onActionClick) {
            data.dropdownItems.map { item ->
                SimpleDropDownItem.Action(
                    text = item.label,
                    onClick = {
                        onActionClick(item.id)
                        dropdownExpanded = false
                    },
                )
            }
        }

    OutlinedButton(
        onClick = finalOnClick,
        enabled = data.isEnabled,
        modifier = if (isIconOnly) Modifier.size(Size.huge) else modifier,
        shapes = ButtonDefaults.shapes(),
        colors = colors,
        border = border,
        contentPadding = if (isIconOnly) PaddingValues(Size.none) else contentPadding,
    ) {
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val iconContentDescription =
                    if (hideText || labelText.isEmpty()) {
                        data.contentDescription?.asString() ?: labelText
                    } else {
                        null
                    }
                Icon(
                    imageVector = data.icon,
                    contentDescription = iconContentDescription,
                    modifier = Modifier.size(Size.large),
                )
                if (!hideText && labelText.isNotEmpty()) {
                    Gap(Size.tiny)
                    Text(
                        text = labelText,
                        style =
                            MaterialTheme.typography.bodyLarge.copy(
                                color = LocalContentColor.current.copy(alpha = .8f),
                                fontWeight = FontWeight.Medium,
                            ),
                    )
                }
            }
        }

        if (hasDropdown) {
            SimpleDropdownMenu(
                expanded = dropdownExpanded,
                themeColorState = themeColorState,
                onDismiss = { dropdownExpanded = false },
                dropDownItems = dropdownMenuItems,
            )
        }
    }
}

@Preview
@Composable
private fun ButtonBlockNotInLibraryPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        ButtonBlock(
            actions =
                HeaderActionButtonMapper.map(
                    initialized = true,
                    inLibrary = false,
                    mergedCount = 0,
                    loggedIntoTrackers = false,
                    trackServiceCount = 0,
                ),
            themeColorState = defaultThemeColorState(),
            hideButtonText = false,
            onActionClick = {},
        )
    }
}

@Preview
@Composable
private fun ButtonBlockInLibraryWithBadgesPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        ButtonBlock(
            actions =
                HeaderActionButtonMapper.map(
                    initialized = true,
                    inLibrary = true,
                    mergedCount = 2,
                    loggedIntoTrackers = true,
                    trackServiceCount = 3,
                ),
            themeColorState = defaultThemeColorState(),
            hideButtonText = false,
            onActionClick = {},
        )
    }
}

@Preview
@Composable
private fun ButtonBlockHideTextPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        ButtonBlock(
            actions =
                HeaderActionButtonMapper.map(
                    initialized = true,
                    inLibrary = true,
                    mergedCount = 1,
                    loggedIntoTrackers = true,
                    trackServiceCount = 1,
                ),
            themeColorState = defaultThemeColorState(),
            hideButtonText = true,
            onActionClick = {},
        )
    }
}

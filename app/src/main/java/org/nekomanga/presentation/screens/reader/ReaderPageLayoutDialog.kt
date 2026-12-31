package org.nekomanga.presentation.screens.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import eu.kanade.tachiyomi.ui.reader.settings.PageLayout
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

private val PageLayoutOptions =
    listOf(
        PageLayout.SINGLE_PAGE,
        PageLayout.DOUBLE_PAGES,
        PageLayout.SPLIT_PAGES,
    )

/** Displays a single-choice dialog to select the reader page layout. */
@Composable
fun ReaderPageLayoutDialog(
    selectedLayout: PageLayout,
    onSelectLayout: (PageLayout) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(Size.tiny),
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.page_layout)) },
        text = {
            Column(modifier = Modifier.selectableGroup()) {
                PageLayoutOptions.forEach { layout ->
                    val isSelected = layout == selectedLayout
                    PageLayoutOptionRow(
                        label = stringResource(layout.stringRes),
                        isSelected = isSelected,
                        onClick = {
                            onSelectLayout(layout)
                            onDismiss()
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun PageLayoutOptionRow(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .selectable(
                    selected = isSelected,
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .minimumInteractiveComponentSize()
                .padding(horizontal = Size.small),
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Gap(Size.medium)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview
@Composable
private fun ReaderPageLayoutDialogPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        ReaderPageLayoutDialog(
            selectedLayout = PageLayout.SINGLE_PAGE,
            onSelectLayout = {},
            onDismiss = {},
        )
    }
}

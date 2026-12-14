package org.nekomanga.presentation.components.dialog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.extensions.runOnEnterKeyPressed
import org.nekomanga.presentation.screens.browse.SavedFilterUiModel
import org.nekomanga.presentation.theme.Size

/** Simple Dialog to save a filter */
@Composable
fun SaveFilterDialog(
    themeColorState: ThemeColorState,
    currentSavedFilters: List<SavedFilterUiModel>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val context = LocalContext.current
    var saveFilterText by remember { mutableStateOf("") }
    var saveEnabled by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    CompositionLocalProvider(
        LocalRippleConfiguration provides themeColorState.rippleConfiguration,
        LocalTextSelectionColors provides themeColorState.textSelectionColors,
    ) {
        LaunchedEffect(saveFilterText, currentSavedFilters) {
            if (saveFilterText.isEmpty()) {
                saveEnabled = false
                errorMessage = ""
            } else if (currentSavedFilters.any { it.name.equals(saveFilterText, true) }) {
                saveEnabled = false
                errorMessage = context.getString(R.string.filter_with_name_exists)
            } else {
                saveEnabled = true
                errorMessage = ""
            }
        }

        val saveAction = {
            if (saveEnabled) {
                onConfirm(saveFilterText)
                onDismiss()
            }
        }

        AlertDialog(
            title = { Text(text = stringResource(id = R.string.save_filter)) },
            text = {
                Column {
                    OutlinedTextField(
                        modifier = Modifier.runOnEnterKeyPressed(saveAction),
                        value = saveFilterText,
                        onValueChange = { saveFilterText = it },
                        label = { Text(text = stringResource(id = R.string.name)) },
                        singleLine = true,
                        maxLines = 1,
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                cursorColor = themeColorState.primaryColor,
                                focusedLabelColor = themeColorState.primaryColor,
                                focusedBorderColor = themeColorState.primaryColor,
                            ),
                    )
                    Gap(Size.extraTiny)
                    Text(
                        text = errorMessage,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.error,
                            ),
                    )
                }
            },
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    onClick = saveAction,
                    enabled = saveEnabled,
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = themeColorState.primaryColor,
                        ),
                ) {
                    Text(text = stringResource(id = R.string.save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismiss,
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = themeColorState.primaryColor,
                        ),
                ) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            },
        )
    }
}

package org.nekomanga.presentation.components.dialog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import org.nekomanga.R
import org.nekomanga.presentation.components.ExpressivePicker
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.theme.Size

@Composable
fun TrackingChapterDialog(
    themeColorState: ThemeColorState,
    currentChapter: Int,
    totalChapters: Int,
    onDismiss: () -> Unit,
    trackChapterChanged: (Int) -> Unit,
) {
    CompositionLocalProvider(
        LocalRippleConfiguration provides themeColorState.rippleConfiguration,
        LocalTextSelectionColors provides themeColorState.textSelectionColors,
    ) {
        var selectedChapter by remember(currentChapter) { mutableStateOf(currentChapter) }

        val range =
            maxOf(if (totalChapters > 0) totalChapters else 10000, currentChapter.coerceAtLeast(0))
        val items = remember(range) { (0..range).toList() }

        AlertDialog(
            title = {
                Text(
                    text = stringResource(id = R.string.chapters),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            text = {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(Size.medium).fillMaxWidth(),
                ) {
                    ExpressivePicker(
                        value = selectedChapter,
                        themeColorState = themeColorState,
                        items = items,
                        onValueChange = { newChapter -> selectedChapter = newChapter },
                        modifier = Modifier.fillMaxWidth(.4f),
                    )
                }
            },
            onDismissRequest = onDismiss,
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
            confirmButton = {
                TextButton(
                    onClick = {
                        trackChapterChanged(selectedChapter)
                        onDismiss()
                    },
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = themeColorState.primaryColor,
                        ),
                ) {
                    Text(text = stringResource(id = android.R.string.ok))
                }
            },
        )
    }
}

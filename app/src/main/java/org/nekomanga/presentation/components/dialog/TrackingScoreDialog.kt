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
fun TrackingScoreDialog(
    themeColorState: ThemeColorState,
    currentScore: String,
    scoreList: List<String>,
    onDismiss: () -> Unit,
    trackScoreChange: (Int) -> Unit,
) {
    CompositionLocalProvider(
        LocalRippleConfiguration provides themeColorState.rippleConfiguration,
        LocalTextSelectionColors provides themeColorState.textSelectionColors,
    ) {
        val initialIndex =
            when {
                currentScore == "-" -> 0
                scoreList.indexOf(currentScore) != -1 -> scoreList.indexOf(currentScore)
                else -> 0
            }

        var currentIndex by remember(currentScore, scoreList) { mutableStateOf(initialIndex) }

        AlertDialog(
            title = {
                Text(
                    text = stringResource(id = R.string.score),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            text = {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(Size.medium).fillMaxWidth(),
                ) {
                    if (scoreList.isNotEmpty()) {
                        ExpressivePicker(
                            modifier = Modifier.fillMaxWidth(.4f),
                            themeColorState = themeColorState,
                            items = scoreList,
                            value = scoreList[currentIndex.coerceIn(0, scoreList.lastIndex)],
                            onValueChange = { newScore ->
                                val newIndex = scoreList.indexOf(newScore)
                                if (newIndex >= 0) {
                                    currentIndex = newIndex
                                }
                            },
                        )
                    }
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
                        trackScoreChange(currentIndex)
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

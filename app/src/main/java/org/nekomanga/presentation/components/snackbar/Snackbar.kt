package org.nekomanga.presentation.components.snackbar

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.presentation.theme.Size

@Composable
fun NekoSnackbarHost(snackbarHostState: SnackbarHostState, snackbarColor: SnackbarColor? = null) {
    SwipeableSnackbarHost(snackbarHostState) { data ->
        Snackbar(
            dismissAction = {},
            action = {
                data.visuals.actionLabel?.let {
                    TextButton(onClick = { data.performAction() }) {
                        Text(
                            text = data.visuals.actionLabel!!,
                            color =
                                snackbarColor?.let { Color(it.actionColor) }
                                    ?: MaterialTheme.colorScheme.onSurface,
                            style =
                                MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                        )
                    }
                }
            },
            dismissActionContentColor = MaterialTheme.colorScheme.onSurface,
            containerColor =
                snackbarColor?.let { Color(it.containerColor) }
                    ?: MaterialTheme.colorScheme.surfaceColorAtElevation(Size.small),
            contentColor =
                snackbarColor?.let { Color(it.contentColor) }
                    ?: MaterialTheme.colorScheme.onSurface,
        ) {
            Text(text = data.visuals.message)
        }
    }
}

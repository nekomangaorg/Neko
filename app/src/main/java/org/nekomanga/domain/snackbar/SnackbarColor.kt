package org.nekomanga.domain.snackbar

import androidx.annotation.ColorInt

/** ARGB colors for snackbar styling without Compose UI dependencies. */
data class SnackbarColor(
    @param:ColorInt val actionColor: Int,
    @param:ColorInt val containerColor: Int,
    @param:ColorInt val contentColor: Int,
)

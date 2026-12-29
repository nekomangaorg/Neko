package eu.kanade.tachiyomi.ui.manga

import org.nekomanga.R
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarDuration
import org.nekomanga.domain.snackbar.SnackbarState

/**
 * The snackbar for a failed refresh. With [localNetworkHint] it gets an Allow access action that
 * calls [openMergeSettings], and a long duration so there is time to tap it.
 */
internal fun MangaResult.Error.toSnackbarState(
    snackbarColor: SnackbarColor?,
    localNetworkHint: Boolean,
    openMergeSettings: () -> Unit,
): SnackbarState {
    val state = SnackbarState(message = text, messageRes = id, snackBarColor = snackbarColor)
    if (!localNetworkHint) return state
    return state.copy(
        actionLabelRes = R.string.local_network_access_allow,
        snackbarDuration = SnackbarDuration.Long,
        action = openMergeSettings,
    )
}

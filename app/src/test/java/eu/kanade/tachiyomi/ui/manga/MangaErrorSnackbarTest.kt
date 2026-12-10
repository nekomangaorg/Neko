package eu.kanade.tachiyomi.ui.manga

import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import org.nekomanga.R
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarState

class MangaErrorSnackbarTest {

    private val color = SnackbarColor(Color.Red, Color.Black, Color.White)
    private val error = MangaResult.Error(id = 1, text = "Failed to fetch from Komga: timeout")

    @Test
    fun `given the local network hint then the snackbar offers Allow access`() {
        var opened = 0
        val state =
            error.toSnackbarState(color, localNetworkHint = true, openMergeSettings = { opened++ })

        assertEquals(R.string.local_network_access_allow, state.actionLabelRes)
        assertEquals(SnackbarDuration.Long, state.snackbarDuration)
        assertEquals(error.text, state.message)
        assertEquals(error.id, state.messageRes)
        assertEquals(color, state.snackBarColor)
        assertEquals(0, opened)
        state.action!!.invoke()
        assertEquals(1, opened)
    }

    @Test
    fun `given no hint then the snackbar only shows the error`() {
        var opened = 0
        val state =
            error.toSnackbarState(color, localNetworkHint = false, openMergeSettings = { opened++ })

        assertEquals(
            SnackbarState(message = error.text, messageRes = error.id, snackBarColor = color),
            state,
        )
        assertEquals(0, opened)
    }
}

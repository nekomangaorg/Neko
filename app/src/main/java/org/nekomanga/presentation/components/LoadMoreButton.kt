package org.nekomanga.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.nekomanga.R
import org.nekomanga.presentation.theme.Size

/** The last item of a list that has more pages, but loads them only when the user asks. */
@Composable
fun LoadMoreButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = Size.small),
        contentAlignment = Alignment.Center,
    ) {
        ElevatedButton(onClick = onClick) { Text(text = stringResource(id = R.string.load_more)) }
    }
}

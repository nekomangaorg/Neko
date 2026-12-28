package org.nekomanga.presentation.screens.settings

import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.nekomanga.presentation.components.listcard.ExpressiveListCard
import org.nekomanga.presentation.screens.settings.Preference.PreferenceItem
import org.nekomanga.presentation.screens.settings.screens.SearchableSettings
import org.nekomanga.presentation.screens.settings.widgets.PreferenceGroupHeader
import org.nekomanga.presentation.theme.Size

/**
 * Preference Screen composable which contains a list of [Preference] items
 *
 * @param titleRes the title of the page. A search result with this title belongs to the page
 * @param items [Preference] items which should be displayed on the preference screen. An item can
 *   be a single [PreferenceItem] or a group ([Preference.PreferenceGroup])
 * @param modifier [Modifier] to be applied to the preferenceScreen layout
 */
@Composable
fun PreferenceScreen(
    @StringRes titleRes: Int,
    items: List<Preference>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val state = rememberLazyListState()
    val rows = remember(items) { items.toRows() }
    val currentRows by rememberUpdatedState(rows)
    var highlightedRow by remember { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current

    // With two panes, the page that closes and the page that opens are on screen together
    val result = SearchableSettings.openedResult?.takeIf { it.pageTitleRes == titleRes }
    LaunchedEffect(result) {
        if (result == null) return@LaunchedEffect
        try {
            // The page opens with an animation, and some pages load their settings in this time
            delay(0.5.seconds)
            val index = currentRows.indexOfSetting(result.term)
            if (index >= 0) {
                highlightedRow = currentRows[index].key
                // A touch stops the scroll, but not the highlight
                launch { state.animateScrollToItem(index) }
                delay(3.seconds)
            }
        } finally {
            highlightedRow = null
            // After a rotation the new page shows the result
            if (
                SearchableSettings.openedResult == result &&
                    activity?.isChangingConfigurations != true
            ) {
                SearchableSettings.openedResult = null
            }
        }
    }

    LazyColumn(
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(Size.tiny),
    ) {
        items(items = rows, key = { it.key }) { row ->
            val highlighted = row.key == highlightedRow
            when (row) {
                is PreferenceRow.Header ->
                    PreferenceGroupHeader(title = row.title, highlighted = highlighted)
                is PreferenceRow.Setting ->
                    ExpressiveListCard(
                        listCardType = row.cardType,
                        modifier = Modifier.padding(horizontal = Size.medium),
                    ) {
                        PreferenceItem(item = row.item, highlighted = highlighted)
                    }
            }
        }
    }
}

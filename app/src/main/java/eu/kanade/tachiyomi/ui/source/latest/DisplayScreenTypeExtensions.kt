package eu.kanade.tachiyomi.ui.source.latest

import org.nekomanga.R
import org.nekomanga.domain.browse.DisplayScreenType
import org.nekomanga.presentation.components.UiText

fun DisplayScreenType.title(): UiText {
    return when (this) {
        is DisplayScreenType.LatestChapters -> UiText.StringResource(R.string.latest)
        is DisplayScreenType.FeedUpdates -> UiText.StringResource(R.string.feed_updates)
        is DisplayScreenType.RecentlyAdded -> UiText.StringResource(R.string.recently_added)
        is DisplayScreenType.PopularNewTitles -> UiText.StringResource(R.string.popular_new_titles)
        is DisplayScreenType.List -> UiText.String(title)
        is DisplayScreenType.AuthorByName -> UiText.String(title)
        is DisplayScreenType.Tag -> UiText.String(title)
        is DisplayScreenType.AuthorWithUuid -> UiText.String(title)
        is DisplayScreenType.GroupByName -> UiText.String(title)
        is DisplayScreenType.GroupByUuid -> UiText.String(title)
    }
}

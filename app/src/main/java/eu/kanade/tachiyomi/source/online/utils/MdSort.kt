package eu.kanade.tachiyomi.source.online.utils

import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.details.SortState

enum class MdSort(val displayName: String, val key: String, val state: SortState) {
    Best("Best Match", MdConstants.Sort.relevance, SortState.Descending),
    LatestUploads("Latest uploads", MdConstants.Sort.latest, SortState.Descending),
    OldestUploads("Oldest uploads", MdConstants.Sort.latest, SortState.Ascending),
    TitleDescending("Title asc", MdConstants.Sort.title, SortState.Ascending),
    TitleAscending("Title desc", MdConstants.Sort.title, SortState.Descending),
    HighestRating("Highest rating", MdConstants.Sort.rating, SortState.Descending),
    LowestRating("lowest rating", MdConstants.Sort.rating, SortState.Ascending),
    MostFollows("Most follows", MdConstants.Sort.followCount, SortState.Descending),
    LeastFollows(
        "Fewest follows",
        MdConstants.Sort.followCount,
        SortState.Ascending,
    ),
    RecentlyAdded(
        "Recently added",
        MdConstants.Sort.createdAt,
        SortState.Descending,
    ),
    OldestAdded("Oldest added", MdConstants.Sort.createdAt, SortState.Descending),
    YearAscending("Year asc", MdConstants.Sort.year, SortState.Ascending),
    YearDescending("Year desc", MdConstants.Sort.year, SortState.Descending),
    // updatedAt("Information updated", MdConstants.Sort.updatedAt),
}

package eu.kanade.tachiyomi.ui.source.latest

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.nekomanga.R
import org.nekomanga.domain.browse.DisplayScreenType
import org.nekomanga.presentation.components.UiText

class DisplayScreenTypeMappingTest {

    @Test
    fun `given all DisplayScreenType variants when calling title then returns expected UiText`() {
        // Given
        val expectedTitles =
            listOf(
                DisplayScreenType.LatestChapters to UiText.StringResource(R.string.latest),
                DisplayScreenType.FeedUpdates to UiText.StringResource(R.string.feed_updates),
                DisplayScreenType.RecentlyAdded to UiText.StringResource(R.string.recently_added),
                DisplayScreenType.PopularNewTitles to
                    UiText.StringResource(R.string.popular_new_titles),
                DisplayScreenType.List(title = "My List", listUUID = "list-uuid-1") to
                    UiText.String("My List"),
                DisplayScreenType.AuthorByName(title = "Author Name") to
                    UiText.String("Author Name"),
                DisplayScreenType.Tag(title = "Action") to UiText.String("Action"),
                DisplayScreenType.AuthorWithUuid(
                    title = "Author UUID",
                    authorUUID = "author-uuid-1",
                ) to UiText.String("Author UUID"),
                DisplayScreenType.GroupByName(title = "Group Name") to UiText.String("Group Name"),
                DisplayScreenType.GroupByUuid(title = "Group UUID", groupUUID = "group-uuid-1") to
                    UiText.String("Group UUID"),
            )

        // When / Then
        assertEquals(10, expectedTitles.size)
        expectedTitles.forEach { (screenType, expectedUiText) ->
            assertEquals(expectedUiText, screenType.title())
        }
    }

    @Test
    fun `given all DisplayScreenType variants when round-tripping toSerializable and toDomain then preserves titles and UUIDs`() {
        // Given
        val allVariants =
            listOf(
                DisplayScreenType.LatestChapters,
                DisplayScreenType.FeedUpdates,
                DisplayScreenType.RecentlyAdded,
                DisplayScreenType.PopularNewTitles,
                DisplayScreenType.List(title = "Reading List", listUUID = "uuid-list-123"),
                DisplayScreenType.AuthorByName(title = "Oda"),
                DisplayScreenType.Tag(title = "Comedy"),
                DisplayScreenType.AuthorWithUuid(title = "Oda", authorUUID = "uuid-author-456"),
                DisplayScreenType.GroupByName(title = "Scan Group"),
                DisplayScreenType.GroupByUuid(title = "Scan Group", groupUUID = "uuid-group-789"),
            )

        // When / Then
        allVariants.forEach { original ->
            val serializable = original.toSerializable()
            val jsonEncoded = Json.encodeToString(serializable)
            val jsonDecoded = Json.decodeFromString<SerializableDisplayScreenType>(jsonEncoded)
            val roundTripped = jsonDecoded.toDomain()
            assertEquals(original, roundTripped)
        }
    }

    @Test
    fun `given DisplayScreenType data objects when checking equality then singleton instances are equal`() {
        // Given / When / Then
        assertEquals(DisplayScreenType.LatestChapters, DisplayScreenType.LatestChapters)
        assertEquals(DisplayScreenType.FeedUpdates, DisplayScreenType.FeedUpdates)
        assertEquals(DisplayScreenType.RecentlyAdded, DisplayScreenType.RecentlyAdded)
        assertEquals(DisplayScreenType.PopularNewTitles, DisplayScreenType.PopularNewTitles)
    }
}

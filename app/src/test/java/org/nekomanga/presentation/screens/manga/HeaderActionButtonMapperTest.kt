package org.nekomanga.presentation.screens.manga

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.nekomanga.R
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.icons.AccountTreeIcon
import org.nekomanga.presentation.components.icons.ArtTrackIcon
import org.nekomanga.presentation.components.icons.MergeCheckIcon
import org.nekomanga.presentation.components.icons.Numeric0BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric1BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric2BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric3BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric4BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric5BoxOutlineIcon
import org.nekomanga.presentation.components.icons.Numeric6BoxOutlineIcon

class HeaderActionButtonMapperTest {

    @Test
    fun `given initialized is false when mapped then returns emptyList regardless of library merge or tracker flags`() {
        // Given / When
        val result =
            HeaderActionButtonMapper.map(
                initialized = false,
                inLibrary = true,
                mergedCount = 3,
                loggedIntoTrackers = true,
                trackServiceCount = 2,
            )

        // Then
        result.shouldBeEmpty()
    }

    @Test
    fun `given initialized manga not in library when mapped then Favorite action is unchecked without dropdown`() {
        // Given / When
        val actions =
            HeaderActionButtonMapper.map(
                initialized = true,
                inLibrary = false,
                mergedCount = 0,
                loggedIntoTrackers = false,
                trackServiceCount = 0,
            )

        // Then
        val favorite = actions.first { it.id == HeaderActionId.Favorite }
        favorite shouldBe
            HeaderActionButtonUiModel(
                id = HeaderActionId.Favorite,
                icon = Icons.Filled.FavoriteBorder,
                label = UiText.String(""),
                contentDescription = UiText.StringResource(R.string.add_to_library),
                isChecked = false,
                isEnabled = true,
                dropdownItems = emptyList(),
            )
    }

    @Test
    fun `given initialized manga in library when mapped then Favorite action is checked with Favorite and Categories dropdown`() {
        // Given / When
        val actions =
            HeaderActionButtonMapper.map(
                initialized = true,
                inLibrary = true,
                mergedCount = 0,
                loggedIntoTrackers = false,
                trackServiceCount = 0,
            )

        // Then
        val favorite = actions.first { it.id == HeaderActionId.Favorite }
        favorite shouldBe
            HeaderActionButtonUiModel(
                id = HeaderActionId.Favorite,
                icon = Icons.Filled.Favorite,
                label = UiText.String(""),
                contentDescription = UiText.StringResource(R.string.remove_from_library),
                isChecked = true,
                isEnabled = true,
                dropdownItems =
                    listOf(
                        HeaderActionDropdownItemUiModel(
                            id = HeaderActionId.Favorite,
                            label = UiText.StringResource(R.string.remove_from_library),
                        ),
                        HeaderActionDropdownItemUiModel(
                            id = HeaderActionId.Categories,
                            label = UiText.StringResource(R.string.edit_categories),
                        ),
                    ),
            )
    }

    @Test
    fun `given not logged into trackers when mapped then Tracking action is hidden even if trackServiceCount is positive`() {
        // Given / When
        val actions =
            HeaderActionButtonMapper.map(
                initialized = true,
                inLibrary = false,
                mergedCount = 0,
                loggedIntoTrackers = false,
                trackServiceCount = 4,
            )

        // Then
        actions.map { it.id } shouldContainExactly
            listOf(
                HeaderActionId.Favorite,
                HeaderActionId.Artwork,
                HeaderActionId.Similar,
                HeaderActionId.Merge,
                HeaderActionId.Links,
                HeaderActionId.Share,
            )
    }

    @Test
    fun `given logged into trackers with zero or negative trackServiceCount when mapped then Tracking action is unchecked with Sync icon`() {
        // Given
        val counts = listOf(0, -1)

        // When / Then
        counts.forEach { count ->
            val actions =
                HeaderActionButtonMapper.map(
                    initialized = true,
                    inLibrary = false,
                    mergedCount = 0,
                    loggedIntoTrackers = true,
                    trackServiceCount = count,
                )

            actions.map { it.id } shouldContainExactly
                listOf(
                    HeaderActionId.Favorite,
                    HeaderActionId.Tracking,
                    HeaderActionId.Artwork,
                    HeaderActionId.Similar,
                    HeaderActionId.Merge,
                    HeaderActionId.Links,
                    HeaderActionId.Share,
                )

            val tracking = actions.first { it.id == HeaderActionId.Tracking }
            tracking shouldBe
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Tracking,
                    icon = Icons.Filled.Sync,
                    label = UiText.StringResource(R.string.tracking),
                    isChecked = false,
                    isEnabled = true,
                    dropdownItems = emptyList(),
                )
        }
    }

    @Test
    fun `given logged into trackers with trackServiceCount 1 through 6 when mapped then Tracking uses matching numeric box icons`() {
        // Given
        val expectedIcons =
            mapOf(
                1 to Numeric1BoxOutlineIcon,
                2 to Numeric2BoxOutlineIcon,
                3 to Numeric3BoxOutlineIcon,
                4 to Numeric4BoxOutlineIcon,
                5 to Numeric5BoxOutlineIcon,
                6 to Numeric6BoxOutlineIcon,
            )

        // When / Then
        expectedIcons.forEach { (count, expectedIcon) ->
            val tracking =
                HeaderActionButtonMapper.map(
                        initialized = true,
                        inLibrary = false,
                        mergedCount = 0,
                        loggedIntoTrackers = true,
                        trackServiceCount = count,
                    )
                    .first { it.id == HeaderActionId.Tracking }

            tracking.icon shouldBe expectedIcon
            tracking.label shouldBe UiText.StringResource(R.string.tracked)
            tracking.isChecked shouldBe true
        }
    }

    @Test
    fun `given logged into trackers with trackServiceCount 7 or more when mapped then Tracking uses Check icon and never Numeric0BoxOutlineIcon`() {
        // Given
        val highCounts = listOf(7, 8, 25)

        // When / Then
        highCounts.forEach { count ->
            val tracking =
                HeaderActionButtonMapper.map(
                        initialized = true,
                        inLibrary = true,
                        mergedCount = 0,
                        loggedIntoTrackers = true,
                        trackServiceCount = count,
                    )
                    .first { it.id == HeaderActionId.Tracking }

            tracking.icon shouldNotBe Numeric0BoxOutlineIcon
            tracking.icon shouldBe Icons.Filled.Check
            tracking.label shouldBe UiText.StringResource(R.string.tracked)
            tracking.isChecked shouldBe true
        }
    }

    @Test
    fun `given mergedCount is zero or negative when mapped then Merge action is unchecked with Numeric0BoxOutlineIcon`() {
        // Given
        val nonPositiveCounts = listOf(0, -1, -10)

        // When / Then
        nonPositiveCounts.forEach { count ->
            val merge =
                HeaderActionButtonMapper.map(
                        initialized = true,
                        inLibrary = false,
                        mergedCount = count,
                        loggedIntoTrackers = false,
                        trackServiceCount = 0,
                    )
                    .first { it.id == HeaderActionId.Merge }

            merge shouldBe
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Merge,
                    icon = Numeric0BoxOutlineIcon,
                    label = UiText.StringResource(R.string.is_not_merged),
                    isChecked = false,
                    isEnabled = true,
                    dropdownItems = emptyList(),
                )
        }
    }

    @Test
    fun `given mergedCount is 1 through 6 when mapped then Merge action is checked with matching numeric box icons`() {
        // Given
        val expectedIcons =
            mapOf(
                1 to Numeric1BoxOutlineIcon,
                2 to Numeric2BoxOutlineIcon,
                3 to Numeric3BoxOutlineIcon,
                4 to Numeric4BoxOutlineIcon,
                5 to Numeric5BoxOutlineIcon,
                6 to Numeric6BoxOutlineIcon,
            )

        // When / Then
        expectedIcons.forEach { (count, expectedIcon) ->
            val merge =
                HeaderActionButtonMapper.map(
                        initialized = true,
                        inLibrary = false,
                        mergedCount = count,
                        loggedIntoTrackers = false,
                        trackServiceCount = 0,
                    )
                    .first { it.id == HeaderActionId.Merge }

            merge.icon shouldBe expectedIcon
            merge.label shouldBe UiText.StringResource(R.string.is_merged)
            merge.isChecked shouldBe true
        }
    }

    @Test
    fun `given mergedCount is 7 or more when mapped then Merge action is checked with MergeCheckIcon and never Numeric0BoxOutlineIcon`() {
        // Given
        val highCounts = listOf(7, 9, 42)

        // When / Then
        highCounts.forEach { count ->
            val merge =
                HeaderActionButtonMapper.map(
                        initialized = true,
                        inLibrary = false,
                        mergedCount = count,
                        loggedIntoTrackers = false,
                        trackServiceCount = 0,
                    )
                    .first { it.id == HeaderActionId.Merge }

            merge.icon shouldNotBe Numeric0BoxOutlineIcon
            merge.icon shouldBe MergeCheckIcon
            merge.label shouldBe UiText.StringResource(R.string.is_merged)
            merge.isChecked shouldBe true
        }
    }

    @Test
    fun `given initialized manga when mapped then Artwork Similar Links and Share actions have expected icons labels and defaults`() {
        // Given / When
        val actions =
            HeaderActionButtonMapper.map(
                initialized = true,
                inLibrary = false,
                mergedCount = 0,
                loggedIntoTrackers = false,
                trackServiceCount = 0,
            )
        val byId = actions.associateBy { it.id }

        // Then
        byId[HeaderActionId.Artwork] shouldBe
            HeaderActionButtonUiModel(
                id = HeaderActionId.Artwork,
                icon = ArtTrackIcon,
                label = UiText.StringResource(R.string.artwork),
                contentDescription = null,
                isChecked = false,
                isEnabled = true,
                dropdownItems = emptyList(),
            )
        byId[HeaderActionId.Similar] shouldBe
            HeaderActionButtonUiModel(
                id = HeaderActionId.Similar,
                icon = AccountTreeIcon,
                label = UiText.StringResource(R.string.similar_work),
                contentDescription = null,
                isChecked = false,
                isEnabled = true,
                dropdownItems = emptyList(),
            )
        byId[HeaderActionId.Links] shouldBe
            HeaderActionButtonUiModel(
                id = HeaderActionId.Links,
                icon = Icons.Filled.OpenInBrowser,
                label = UiText.StringResource(R.string.links),
                contentDescription = null,
                isChecked = false,
                isEnabled = true,
                dropdownItems = emptyList(),
            )
        byId[HeaderActionId.Share] shouldBe
            HeaderActionButtonUiModel(
                id = HeaderActionId.Share,
                icon = Icons.Filled.Share,
                label = UiText.StringResource(R.string.share),
                contentDescription = null,
                isChecked = false,
                isEnabled = true,
                dropdownItems = emptyList(),
            )
    }
}

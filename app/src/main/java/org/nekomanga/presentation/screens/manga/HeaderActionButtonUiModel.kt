package org.nekomanga.presentation.screens.manga

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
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

/** Identifiers for manga details header actions. */
enum class HeaderActionId {
    Favorite,
    Tracking,
    Artwork,
    Similar,
    Merge,
    Links,
    Share,
    Categories,
}

/** Represents a dropdown item attached to a header action button. */
@Immutable
data class HeaderActionDropdownItemUiModel(
    val id: HeaderActionId,
    val label: UiText,
)

/** Immutable UI model for a single button in the manga details header. */
@Immutable
data class HeaderActionButtonUiModel(
    val id: HeaderActionId,
    val icon: ImageVector,
    val label: UiText,
    val contentDescription: UiText? = null,
    val isChecked: Boolean = false,
    val isEnabled: Boolean = true,
    val dropdownItems: List<HeaderActionDropdownItemUiModel> = emptyList(),
)

/** Maps manga header state into ordered [HeaderActionButtonUiModel] items. */
object HeaderActionButtonMapper {

    fun map(
        initialized: Boolean,
        inLibrary: Boolean,
        mergedCount: Int,
        loggedIntoTrackers: Boolean,
        trackServiceCount: Int,
    ): List<HeaderActionButtonUiModel> {
        if (!initialized) return emptyList()

        return buildList {
            add(
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Favorite,
                    icon = if (inLibrary) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    label = UiText.String(""),
                    contentDescription =
                        if (inLibrary) {
                            UiText.StringResource(R.string.remove_from_library)
                        } else {
                            UiText.StringResource(R.string.add_to_library)
                        },
                    isChecked = inLibrary,
                    dropdownItems =
                        if (inLibrary) {
                            listOf(
                                HeaderActionDropdownItemUiModel(
                                    id = HeaderActionId.Favorite,
                                    label = UiText.StringResource(R.string.remove_from_library),
                                ),
                                HeaderActionDropdownItemUiModel(
                                    id = HeaderActionId.Categories,
                                    label = UiText.StringResource(R.string.edit_categories),
                                ),
                            )
                        } else {
                            emptyList()
                        },
                ),
            )

            if (loggedIntoTrackers) {
                val isTracked = trackServiceCount > 0
                val trackerIcon =
                    when {
                        isTracked ->
                            when (trackServiceCount) {
                                1 -> Numeric1BoxOutlineIcon
                                2 -> Numeric2BoxOutlineIcon
                                3 -> Numeric3BoxOutlineIcon
                                4 -> Numeric4BoxOutlineIcon
                                5 -> Numeric5BoxOutlineIcon
                                6 -> Numeric6BoxOutlineIcon
                                else -> Icons.Filled.Check
                            }

                        else -> Icons.Filled.Sync
                    }
                add(
                    HeaderActionButtonUiModel(
                        id = HeaderActionId.Tracking,
                        icon = trackerIcon,
                        label =
                            if (isTracked) {
                                UiText.StringResource(R.string.tracked)
                            } else {
                                UiText.StringResource(R.string.tracking)
                            },
                        isChecked = isTracked,
                    ),
                )
            }

            add(
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Artwork,
                    icon = ArtTrackIcon,
                    label = UiText.StringResource(R.string.artwork),
                ),
            )

            add(
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Similar,
                    icon = AccountTreeIcon,
                    label = UiText.StringResource(R.string.similar_work),
                ),
            )

            add(
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Merge,
                    icon =
                        when {
                            mergedCount <= 0 -> Numeric0BoxOutlineIcon
                            mergedCount == 1 -> Numeric1BoxOutlineIcon
                            mergedCount == 2 -> Numeric2BoxOutlineIcon
                            mergedCount == 3 -> Numeric3BoxOutlineIcon
                            mergedCount == 4 -> Numeric4BoxOutlineIcon
                            mergedCount == 5 -> Numeric5BoxOutlineIcon
                            mergedCount == 6 -> Numeric6BoxOutlineIcon
                            else -> MergeCheckIcon
                        },
                    label =
                        UiText.StringResource(
                            if (mergedCount > 0) R.string.is_merged else R.string.is_not_merged,
                        ),
                    isChecked = mergedCount > 0,
                ),
            )

            add(
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Links,
                    icon = Icons.Filled.OpenInBrowser,
                    label = UiText.StringResource(R.string.links),
                ),
            )

            add(
                HeaderActionButtonUiModel(
                    id = HeaderActionId.Share,
                    icon = Icons.Filled.Share,
                    label = UiText.StringResource(R.string.share),
                ),
            )
        }
    }
}

package org.nekomanga.presentation.components.sheets

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import eu.kanade.tachiyomi.data.database.models.MergeType
import org.nekomanga.R
import org.nekomanga.presentation.components.icons.AtsumaruLogo
import org.nekomanga.presentation.components.icons.ComixLogo
import org.nekomanga.presentation.components.icons.KaganeLogo
import org.nekomanga.presentation.components.icons.KomgaLogo
import org.nekomanga.presentation.components.icons.MangaballLogo
import org.nekomanga.presentation.components.icons.ProjectsukiLogo
import org.nekomanga.presentation.components.icons.SuwayomiLogo
import org.nekomanga.presentation.components.icons.Toonily
import org.nekomanga.presentation.components.icons.WeebcentralLogo

/** Immutable UI state for [MergeSheet]. */
@Immutable
data class MergeSheetUiState(
    val isMerged: Boolean = false,
    val title: String = "",
    val altTitles: List<String> = emptyList(),
    val mergedItems: List<MergedItemUiModel> = emptyList(),
    val availableSources: List<MergeSourceUiModel> = emptyList(),
    val searchResults: MergeSheetSearchResult = MergeSheetSearchResult.Initial,
)

/** Immutable UI model for a currently merged manga entry. */
@Immutable
data class MergedItemUiModel(
    val id: Long? = null,
    val mangaId: Long = 0L,
    val title: String,
    val sourceName: String = "",
    val coverUrl: String = "",
    val url: String = "",
    val webUrl: String,
    val mergeType: MergeType,
)

/** Immutable UI model for a selectable merge source. */
@Immutable
data class MergeSourceUiModel(
    val mergeType: MergeType,
    val name: String = mergeType.name,
    val scanlatorName: String = mergeType.scanlatorName,
    val homeUrl: String = "",
    val isAvailable: Boolean = true,
) {
    val icon: MergeSourceIcon
        get() = mergeType.toIcon()
}

/** Immutable UI model for a merge search candidate with a pre-resolved web URL. */
@Immutable
data class MergeSearchItemUiModel(
    val title: String,
    val coverUrl: String,
    val url: String,
    val webUrl: String,
    val mergeType: MergeType,
    val language: String? = null,
)

/** Search state rendered inside [MergeSheet]. */
@Immutable
sealed interface MergeSheetSearchResult {
    data object Initial : MergeSheetSearchResult

    data object Loading : MergeSheetSearchResult

    data object NoResult : MergeSheetSearchResult

    @Immutable data class Success(val items: List<MergeSearchItemUiModel>) : MergeSheetSearchResult

    @Immutable data class Error(val errorMessage: String) : MergeSheetSearchResult
}

@Immutable
sealed interface MergeSourceIcon {
    @Immutable data class Vector(val imageVector: ImageVector) : MergeSourceIcon

    @Immutable data class Resource(@param:DrawableRes val id: Int) : MergeSourceIcon
}

fun MergeType.toIcon(): MergeSourceIcon =
    when (this) {
        MergeType.Komga -> MergeSourceIcon.Vector(KomgaLogo)
        MergeType.Suwayomi -> MergeSourceIcon.Vector(SuwayomiLogo)
        MergeType.Toonily -> MergeSourceIcon.Vector(Toonily)
        MergeType.WeebCentral -> MergeSourceIcon.Vector(WeebcentralLogo)
        MergeType.MangaBall -> MergeSourceIcon.Vector(MangaballLogo)
        MergeType.ProjectSuki -> MergeSourceIcon.Vector(ProjectsukiLogo)
        MergeType.Comix -> MergeSourceIcon.Vector(ComixLogo)
        MergeType.Atsumaru -> MergeSourceIcon.Vector(AtsumaruLogo)
        MergeType.Kagane -> MergeSourceIcon.Vector(KaganeLogo)
        MergeType.Invalid -> MergeSourceIcon.Resource(R.drawable.ic_neko_yokai)
    }

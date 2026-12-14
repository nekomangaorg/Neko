package org.nekomanga.presentation.components.sheets

import androidx.compose.runtime.Immutable
import org.nekomanga.domain.manga.Artwork

@Immutable
data class ArtworkItemUiModel(
    val id: String,
    val mangaId: Long,
    val imageUrl: String,
    val originalCover: String = "",
    val description: String = "",
    val volume: String = "",
    val isActive: Boolean = false,
    val inLibrary: Boolean = false,
)

@Immutable
data class ArtworkSheetUiModel(
    val selectedArtwork: ArtworkItemUiModel? = null,
    val artworks: List<ArtworkItemUiModel> = emptyList(),
    val isInLibrary: Boolean = false,
)

sealed interface ArtworkSheetAction {
    data class SelectArtwork(val artworkId: String) : ArtworkSheetAction

    data class SaveArtwork(val artworkId: String) : ArtworkSheetAction

    data class SetAsCover(val artworkId: String) : ArtworkSheetAction

    data class ShareArtwork(val artworkId: String) : ArtworkSheetAction

    data object ResetCover : ArtworkSheetAction

    data object Dismiss : ArtworkSheetAction
}

/** Maps domain [Artwork] entries and selection state into [ArtworkSheetUiModel]. */
object ArtworkSheetUiModelMapper {

    fun map(
        alternativeArtwork: List<Artwork>,
        selectedArtworkId: String?,
        inLibrary: Boolean,
    ): ArtworkSheetUiModel {
        val items =
            alternativeArtwork
                .groupBy { it.cover }
                .values
                .map { group -> group.firstOrNull { it.active } ?: group.first() }
                .map { artwork ->
                    ArtworkItemUiModel(
                        id = artwork.cover,
                        mangaId = artwork.mangaId,
                        imageUrl = artwork.cover,
                        originalCover = artwork.originalCover,
                        description = artwork.description,
                        volume = artwork.volume,
                        isActive = artwork.active,
                        inLibrary = inLibrary,
                    )
                }

        val selectedArtwork =
            selectedArtworkId?.let { id -> items.firstOrNull { it.id == id } }
                ?: items.firstOrNull { it.isActive }
                ?: items.firstOrNull()

        return ArtworkSheetUiModel(
            selectedArtwork = selectedArtwork,
            artworks = items,
            isInLibrary = inLibrary,
        )
    }
}

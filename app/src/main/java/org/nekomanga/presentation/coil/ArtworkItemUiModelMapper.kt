package org.nekomanga.presentation.coil

import coil3.map.Mapper
import coil3.request.Options
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.presentation.components.sheets.ArtworkItemUiModel

/** Maps [ArtworkItemUiModel] to domain [Artwork] for Coil image loading and caching. */
class ArtworkItemUiModelMapper : Mapper<ArtworkItemUiModel, Artwork> {
    override fun map(data: ArtworkItemUiModel, options: Options): Artwork {
        return Artwork(
            cover = data.imageUrl,
            originalCover = data.originalCover,
            mangaId = data.mangaId,
            inLibrary = data.inLibrary,
            description = data.description,
            volume = data.volume,
            active = data.isActive,
        )
    }
}

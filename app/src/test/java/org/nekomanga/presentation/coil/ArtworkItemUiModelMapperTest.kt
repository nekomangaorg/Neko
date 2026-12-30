package org.nekomanga.presentation.coil

import coil3.request.Options
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.presentation.components.sheets.ArtworkItemUiModel
import org.nekomanga.presentation.components.sheets.ArtworkSheetUiModelMapper

class ArtworkItemUiModelMapperTest {

    private val mapper = ArtworkItemUiModelMapper()

    @Test
    fun `given populated ArtworkItemUiModel when mapped via Coil mapper then produces exact domain Artwork with empty dynamicCover`() {
        // Given
        val options = mockk<Options>(relaxed = true)
        val uiModel =
            ArtworkItemUiModel(
                id = "https://uploads.mangadex.org/covers/manga-1/cover-vol2.jpg",
                mangaId = 512L,
                imageUrl = "https://uploads.mangadex.org/covers/manga-1/cover-vol2.jpg",
                originalCover = "https://uploads.mangadex.org/covers/manga-1/original.jpg",
                description = "Volume 2 Variant",
                volume = "Vol. 2",
                isActive = true,
                inLibrary = true,
            )

        // When
        val mappedArtwork = mapper.map(data = uiModel, options = options)

        // Then
        mappedArtwork shouldBe
            Artwork(
                cover = "https://uploads.mangadex.org/covers/manga-1/cover-vol2.jpg",
                dynamicCover = "",
                originalCover = "https://uploads.mangadex.org/covers/manga-1/original.jpg",
                mangaId = 512L,
                inLibrary = true,
                description = "Volume 2 Variant",
                volume = "Vol. 2",
                active = true,
            )
        mappedArtwork.dynamicCover shouldBe ""
    }

    @Test
    fun `given domain Artwork with dynamicCover when round-tripped through ArtworkSheetUiModelMapper and ArtworkItemUiModelMapper then preserves cover fields and resets dynamicCover to empty`() {
        // Given
        val options = mockk<Options>(relaxed = true)
        val sourceArtwork =
            Artwork(
                cover = "https://uploads.mangadex.org/covers/manga-9/cover-vol1.jpg",
                dynamicCover = "https://uploads.mangadex.org/covers/manga-9/dynamic.jpg",
                originalCover = "https://uploads.mangadex.org/covers/manga-9/orig.jpg",
                mangaId = 909L,
                inLibrary = false,
                description = "First Printing",
                volume = "Vol. 1",
                active = false,
            )

        // When
        val sheetUiModel =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = listOf(sourceArtwork),
                selectedArtworkId = sourceArtwork.cover,
                inLibrary = false,
            )
        val roundTrippedArtwork =
            mapper.map(data = sheetUiModel.selectedArtwork!!, options = options)

        // Then
        roundTrippedArtwork shouldBe sourceArtwork.copy(dynamicCover = "")
        roundTrippedArtwork.cover shouldBe sourceArtwork.cover
        roundTrippedArtwork.originalCover shouldBe sourceArtwork.originalCover
        roundTrippedArtwork.mangaId shouldBe sourceArtwork.mangaId
        roundTrippedArtwork.inLibrary shouldBe sourceArtwork.inLibrary
        roundTrippedArtwork.description shouldBe sourceArtwork.description
        roundTrippedArtwork.volume shouldBe sourceArtwork.volume
        roundTrippedArtwork.active shouldBe sourceArtwork.active
        roundTrippedArtwork.dynamicCover shouldBe ""
    }
}

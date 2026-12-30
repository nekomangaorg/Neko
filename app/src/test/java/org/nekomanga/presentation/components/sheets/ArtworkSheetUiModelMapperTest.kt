package org.nekomanga.presentation.components.sheets

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.domain.manga.Artwork

class ArtworkSheetUiModelMapperTest {

    private fun createArtwork(
        cover: String,
        mangaId: Long = 42L,
        originalCover: String = "",
        dynamicCover: String = "",
        inLibrary: Boolean = false,
        description: String = "",
        volume: String = "",
        active: Boolean = false,
    ): Artwork {
        return Artwork(
            cover = cover,
            dynamicCover = dynamicCover,
            originalCover = originalCover,
            mangaId = mangaId,
            inLibrary = inLibrary,
            description = description,
            volume = volume,
            active = active,
        )
    }

    @Test
    fun `given empty artwork list when mapped then returns null selectedArtwork empty artworks and propagates isInLibrary`() {
        // Given
        val emptyArtworks = emptyList<Artwork>()

        // When
        val inLibraryResult =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = emptyArtworks,
                selectedArtworkId = null,
                inLibrary = true,
            )
        val notInLibraryResult =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = emptyArtworks,
                selectedArtworkId = "https://uploads.mangadex.org/covers/missing.jpg",
                inLibrary = false,
            )

        // Then
        inLibraryResult shouldBe
            ArtworkSheetUiModel(
                selectedArtwork = null,
                artworks = emptyList(),
                isInLibrary = true,
            )
        inLibraryResult.selectedArtwork.shouldBeNull()
        inLibraryResult.artworks.shouldBeEmpty()

        notInLibraryResult shouldBe
            ArtworkSheetUiModel(
                selectedArtwork = null,
                artworks = emptyList(),
                isInLibrary = false,
            )
    }

    @Test
    fun `given matching selectedArtworkId and another active artwork when mapped then matching selectedArtworkId wins`() {
        // Given
        val first = createArtwork(cover = "https://cdn.example/cover-1.jpg", active = false)
        val activeSecond = createArtwork(cover = "https://cdn.example/cover-2.jpg", active = true)
        val explicitThird = createArtwork(cover = "https://cdn.example/cover-3.jpg", active = false)

        // When
        val result =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = listOf(first, activeSecond, explicitThird),
                selectedArtworkId = "https://cdn.example/cover-3.jpg",
                inLibrary = true,
            )

        // Then
        result.selectedArtwork shouldBe result.artworks[2]
        result.selectedArtwork?.id shouldBe "https://cdn.example/cover-3.jpg"
    }

    @Test
    fun `given null or non-matching selectedArtworkId and active artwork present when mapped then falls back to active item`() {
        // Given
        val first = createArtwork(cover = "https://cdn.example/cover-1.jpg", active = false)
        val activeSecond = createArtwork(cover = "https://cdn.example/cover-2.jpg", active = true)
        val third = createArtwork(cover = "https://cdn.example/cover-3.jpg", active = false)
        val artworks = listOf(first, activeSecond, third)

        // When
        val nullSelectionResult =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = artworks,
                selectedArtworkId = null,
                inLibrary = true,
            )
        val missingSelectionResult =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = artworks,
                selectedArtworkId = "https://cdn.example/non-existent.jpg",
                inLibrary = true,
            )

        // Then
        nullSelectionResult.selectedArtwork?.id shouldBe "https://cdn.example/cover-2.jpg"
        nullSelectionResult.selectedArtwork?.isActive shouldBe true
        missingSelectionResult.selectedArtwork?.id shouldBe "https://cdn.example/cover-2.jpg"
        missingSelectionResult.selectedArtwork?.isActive shouldBe true
    }

    @Test
    fun `given null or non-matching selectedArtworkId and no active artwork when mapped then falls back to first item`() {
        // Given
        val first = createArtwork(cover = "https://cdn.example/cover-1.jpg", active = false)
        val second = createArtwork(cover = "https://cdn.example/cover-2.jpg", active = false)
        val artworks = listOf(first, second)

        // When
        val nullSelectionResult =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = artworks,
                selectedArtworkId = null,
                inLibrary = false,
            )
        val missingSelectionResult =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = artworks,
                selectedArtworkId = "https://cdn.example/unknown.jpg",
                inLibrary = false,
            )

        // Then
        nullSelectionResult.selectedArtwork shouldBe nullSelectionResult.artworks.first()
        nullSelectionResult.selectedArtwork?.id shouldBe "https://cdn.example/cover-1.jpg"
        missingSelectionResult.selectedArtwork shouldBe missingSelectionResult.artworks.first()
        missingSelectionResult.selectedArtwork?.id shouldBe "https://cdn.example/cover-1.jpg"
    }

    @Test
    fun `given duplicate cover URLs including active duplicate and blank URLs when mapped then deduplicates preserving insertion order and preferring active entry`() {
        // Given
        val inactiveDupFirst =
            createArtwork(
                cover = "https://cdn.example/dup.jpg",
                description = "Inactive first copy",
                volume = "Vol. 1",
                active = false,
            )
        val uniqueMiddle =
            createArtwork(
                cover = "https://cdn.example/unique.jpg",
                description = "Unique cover",
                volume = "Vol. 2",
                active = false,
            )
        val activeDupLater =
            createArtwork(
                cover = "https://cdn.example/dup.jpg",
                description = "Active duplicate copy",
                volume = "Vol. 1 Special",
                active = true,
            )
        val blankFirst =
            createArtwork(
                cover = "",
                description = "First blank cover",
                volume = "Vol. 3",
                active = false,
            )
        val blankSecond =
            createArtwork(
                cover = "",
                description = "Second blank cover",
                volume = "Vol. 4",
                active = false,
            )

        // When
        val result =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork =
                    listOf(
                        inactiveDupFirst,
                        uniqueMiddle,
                        activeDupLater,
                        blankFirst,
                        blankSecond,
                    ),
                selectedArtworkId = null,
                inLibrary = true,
            )

        // Then
        result.artworks shouldHaveSize 3
        result.artworks.map { it.id } shouldContainExactly
            listOf(
                "https://cdn.example/dup.jpg",
                "https://cdn.example/unique.jpg",
                "",
            )
        result.artworks[0].isActive shouldBe true
        result.artworks[0].description shouldBe "Active duplicate copy"
        result.artworks[0].volume shouldBe "Vol. 1 Special"
        result.artworks[2].imageUrl shouldBe ""
        result.artworks[2].description shouldBe "First blank cover"
        result.selectedArtwork shouldBe result.artworks[0]
    }

    @Test
    fun `given domain Artwork entries when mapped then maps all fields accurately and propagates sheet inLibrary parameter`() {
        // Given
        val domainArtwork =
            createArtwork(
                cover = "https://cdn.example/vol5.jpg",
                mangaId = 777L,
                originalCover = "https://cdn.example/original.jpg",
                dynamicCover = "https://cdn.example/dynamic.jpg",
                inLibrary = false,
                description = "Limited Edition Cover",
                volume = "Volume 5",
                active = true,
            )

        // When
        val inLibraryMapped =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = listOf(domainArtwork),
                selectedArtworkId = null,
                inLibrary = true,
            )
        val notInLibraryMapped =
            ArtworkSheetUiModelMapper.map(
                alternativeArtwork = listOf(domainArtwork.copy(inLibrary = true)),
                selectedArtworkId = null,
                inLibrary = false,
            )

        // Then
        val expectedItemInLibrary =
            ArtworkItemUiModel(
                id = "https://cdn.example/vol5.jpg",
                mangaId = 777L,
                imageUrl = "https://cdn.example/vol5.jpg",
                originalCover = "https://cdn.example/original.jpg",
                description = "Limited Edition Cover",
                volume = "Volume 5",
                isActive = true,
                inLibrary = true,
            )
        inLibraryMapped shouldBe
            ArtworkSheetUiModel(
                selectedArtwork = expectedItemInLibrary,
                artworks = listOf(expectedItemInLibrary),
                isInLibrary = true,
            )

        notInLibraryMapped shouldBe
            ArtworkSheetUiModel(
                selectedArtwork = expectedItemInLibrary.copy(inLibrary = false),
                artworks = listOf(expectedItemInLibrary.copy(inLibrary = false)),
                isInLibrary = false,
            )
    }
}

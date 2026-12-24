package eu.kanade.tachiyomi.ui.manga.controller

import androidx.compose.runtime.Immutable
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.presentation.components.sheets.ArtworkSheetUiModel

/** Holds artwork, cover, dynamic cover, and palette color state for the manga detail screen. */
@Immutable
data class MangaArtworkState(
    val currentArtwork: Artwork,
    val alternativeArtwork: List<Artwork> = emptyList(),
    val artworkSheetUiModel: ArtworkSheetUiModel = ArtworkSheetUiModel(),
    val dynamicCovers: Boolean = false,
    val vibrantColor: Int? = null,
)

/** Manages cover selection, dynamic covers, cover persistence, palette colors, and sharing. */
interface MangaArtworkController {
    val state: StateFlow<MangaArtworkState>

    /** Emits one-off events for launching share sheets and showing share errors. */
    val shareEvents: Flow<MangaConstants.MangaShareEvent>

    /** Selects an alternative artwork entry in the artwork sheet. */
    fun selectArtwork(artworkId: String)

    /** Saves the alternative artwork matching [artworkId] to disk. */
    fun saveCoverById(artworkId: String, destDir: UniFile? = null)

    /** Sets the alternative artwork matching [artworkId] as the custom cover. */
    fun setCoverById(artworkId: String)

    /** Saves [artwork] to [destDir] or the default cover directory. */
    fun saveCover(artwork: Artwork, destDir: UniFile? = null)

    /** Sets [artwork] as the custom cover for this manga. */
    fun setCover(artwork: Artwork)

    /** Removes the custom cover and restores the default cover. */
    fun resetCover()

    /** Stores [vibrantColor] for this manga and updates state. */
    fun updateMangaColor(vibrantColor: Int)

    /** Prepares the manga share payload and emits a share event. */
    fun shareManga()

    /** Prepares a shareable URI for [artworkId] and emits a cover share event. */
    fun shareCover(artworkId: String)
}

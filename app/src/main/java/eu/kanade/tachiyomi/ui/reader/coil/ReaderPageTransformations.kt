package eu.kanade.tachiyomi.ui.reader.coil

import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.transform.Transformation
import eu.kanade.tachiyomi.data.coil.CropBordersTransformation
import eu.kanade.tachiyomi.data.coil.RotateWidePageTransformation
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage

/**
 * The transformations of the reader pages.
 *
 * The viewers and the preloader both get them here. Coil adds the transformations to the memory
 * cache key. If the preloader uses other transformations than the viewer, the viewer does not find
 * the preloaded page and loads it a second time.
 */
internal object ReaderPageTransformations {

    /**
     * The transformations of a whole page in the webtoon viewer.
     *
     * @param cropWidePages Whether a page that is wider than tall is cropped. False if the viewer
     *   splits these pages.
     */
    fun webtoon(cropBorders: Boolean, cropWidePages: Boolean): List<Transformation> =
        if (cropBorders) {
            listOf(CropBordersTransformation(cropTopBottom = false, cropWidePages = cropWidePages))
        } else {
            emptyList()
        }

    /** The transformations of [page] in the paged viewer, and of [extraPage] next to it. */
    fun pager(
        page: ReaderPage,
        extraPage: ReaderPage?,
        cropBorders: Boolean,
        rotateWide: Boolean,
        rotateReverse: Boolean,
    ): List<Transformation> {
        val isPair = extraPage != null
        // SplitPageLayout splits the page at its center, and a crop can move the center
        if (!isPair && page.firstHalf != null) return emptyList()
        return buildList {
            if (cropBorders) add(CropBordersTransformation(cropTopBottom = true))
            if (rotateWide && !isPair) {
                add(RotateWidePageTransformation(rotateWide = true, reverse = rotateReverse))
            }
        }
    }
}

/**
 * Adds [transformations]. Coil adds an empty list to the memory cache key too, so it is left out.
 */
internal fun ImageRequest.Builder.readerPageTransformations(
    transformations: List<Transformation>,
): ImageRequest.Builder = if (transformations.isEmpty()) this else transformations(transformations)

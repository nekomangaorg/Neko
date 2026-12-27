package org.nekomanga.presentation.screens.reader.viewer

import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.maxBitmapSize
import coil3.request.transformations
import coil3.size.Precision
import coil3.size.Size as CoilSize
import eu.kanade.tachiyomi.data.coil.CropBordersTransformation
import eu.kanade.tachiyomi.data.coil.maxBitmapBytes
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import eu.kanade.tachiyomi.util.system.GLUtil
import kotlinx.coroutines.withTimeout
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.theme.Size

/** Strongly typed target for webtoon rendering to avoid untyped Any? smuggling. */
sealed interface WebtoonImageTarget {
    data class Page(val page: ReaderPage) : WebtoonImageTarget

    data class Slice(val split: ReaderPageSplit) : WebtoonImageTarget
}

@Composable
fun WebtoonPageItem(
    page: ReaderPage,
    backgroundColor: Color,
    cropBorders: Boolean = false,
    doublePageSplit: DoublePageSplit? = null,
    colorFilter: ColorFilter? = null,
    onLongClick: (() -> Unit)? = null,
    tapClaim: TapNavigationClaim? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(page) {
        if (page.status == Page.State.QUEUE) {
            page.chapter.pageLoader?.loadPage(page)
        }
    }

    val pageStatus by page.statusFlow.collectAsStateWithLifecycle(Page.State.QUEUE)
    val pageProgress by page.progressFlow.collectAsStateWithLifecycle(0)

    WebtoonPageContent(
        page = page,
        initialRatio = page.aspectRatio,
        onRatioCalculated = { ratio, _ -> page.aspectRatio = ratio },
        target = WebtoonImageTarget.Page(page),
        pageStatus = pageStatus,
        pageProgress = pageProgress,
        backgroundColor = backgroundColor,
        cropBorders = cropBorders,
        doublePageSplit = doublePageSplit,
        colorFilter = colorFilter,
        onLongClick = onLongClick,
        tapClaim = tapClaim,
        modifier = modifier,
    )
}

@Composable
fun WebtoonPageItem(
    split: ReaderPageSplit,
    backgroundColor: Color,
    cropBorders: Boolean = false,
    colorFilter: ColorFilter? = null,
    onLongClick: (() -> Unit)? = null,
    tapClaim: TapNavigationClaim? = null,
    modifier: Modifier = Modifier,
) {
    val page = split.page
    LaunchedEffect(page) {
        if (page.status == Page.State.QUEUE) {
            page.chapter.pageLoader?.loadPage(page)
        }
    }

    val pageStatus by page.statusFlow.collectAsStateWithLifecycle(Page.State.QUEUE)
    val pageProgress by page.progressFlow.collectAsStateWithLifecycle(0)

    WebtoonPageContent(
        page = page,
        initialRatio = split.aspectRatio,
        onRatioCalculated = { ratio, height ->
            split.aspectRatio = ratio
            split.displayedHeight = height
        },
        target = WebtoonImageTarget.Slice(split),
        pageStatus = pageStatus,
        pageProgress = pageProgress,
        backgroundColor = backgroundColor,
        // Sliced vertical tiles must NOT be independently cropped horizontally,
        // otherwise differing crop amounts across slices would cause horizontal step/seam
        // discontinuities when scaled to fillMaxWidth.
        cropBorders = false,
        colorFilter = colorFilter,
        onLongClick = onLongClick,
        tapClaim = tapClaim,
        modifier = modifier,
    )
}

@Composable
private fun WebtoonPageContent(
    page: ReaderPage,
    initialRatio: Float,
    onRatioCalculated: (Float, Int) -> Unit,
    target: WebtoonImageTarget?,
    pageStatus: Page.State,
    pageProgress: Int,
    backgroundColor: Color,
    cropBorders: Boolean,
    doublePageSplit: DoublePageSplit? = null,
    colorFilter: ColorFilter? = null,
    onLongClick: (() -> Unit)?,
    tapClaim: TapNavigationClaim?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val retryGeneration by page.retryGenerationFlow.collectAsStateWithLifecycle()
    var loadError by remember(target, retryGeneration) { mutableStateOf(false) }
    var loadErrorMessage by remember(target, retryGeneration) { mutableStateOf<String?>(null) }
    val isError = pageStatus == Page.State.ERROR || loadError
    var intrinsicRatio by remember(target, cropBorders) { mutableFloatStateOf(initialRatio) }

    // Every slice of the page collects its retry generation, so all of them load again.
    val onRetry: () -> Unit = {
        page.retry()
        page.chapter.pageLoader?.retryPage(page)
    }

    // The split changes the request only while the borders are cropped
    val cropWidePages = !cropBorders || doublePageSplit == null
    val model =
        remember(target, cropBorders, cropWidePages) {
            val modelData =
                when (target) {
                    is WebtoonImageTarget.Page -> target.page
                    is WebtoonImageTarget.Slice -> target.split
                    null -> null
                }
            ImageRequest.Builder(context)
                .data(modelData)
                .size(CoilSize.ORIGINAL)
                .maxBitmapSize(CoilSize(GLUtil.maxTextureSize, GLUtil.maxTextureSize))
                .maxBitmapBytes(GLUtil.MAX_CANVAS_BITMAP_BYTES)
                .precision(Precision.EXACT)
                .crossfade(true)
                .apply {
                    if (cropBorders) {
                        transformations(
                            CropBordersTransformation(
                                cropTopBottom = false,
                                cropWidePages = cropWidePages,
                            ),
                        )
                    }
                }
                .build()
        }

    val pageSplit = doublePageSplit?.takeIf { isDoublePage(intrinsicRatio) }
    val sizeModifier =
        when {
            // The two halves give the height
            pageSplit != null -> Modifier
            intrinsicRatio > 0f -> Modifier.aspectRatio(intrinsicRatio)
            else -> Modifier.heightIn(min = Size.extraLarge * 10)
        }

    // Read through state so a new lambda or claim does not restart the gesture mid press
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val currentTapClaim by rememberUpdatedState(tapClaim)

    val gestureModifier =
        if (onLongClick != null) {
            Modifier.pointerInput(page) {
                val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
                awaitEachGesture {
                    val down =
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                    // Read the slop for each gesture. In the zoomed webtoon list, the slop
                    // changes with the zoom. A pinch during the press does not change the slop
                    // of that press.
                    val touchSlop = viewConfiguration.touchSlop
                    var triggered = false
                    // Summed from each event's own movement. A zoomed page pans with the finger,
                    // so the finger stays near the down point on the page while it moves.
                    var travel = Offset.Zero
                    try {
                        withTimeout(longPressTimeout) {
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                travel += change.positionChangeIgnoreConsumed()
                                if (travel.getDistance() > touchSlop) break
                            }
                        }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        // Holding Retry is not a long press on the page
                        if (currentTapClaim?.isClaimed(down.id) != true) {
                            currentOnLongClick?.invoke()
                            triggered = true
                        }
                    }
                    if (triggered) {
                        down.consume()
                    }
                }
            }
        } else {
            Modifier
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .then(sizeModifier)
                .background(backgroundColor)
                .then(gestureModifier),
        contentAlignment = Alignment.Center,
    ) {
        // A retry does not change the request, and AsyncImage loads again only for a changed
        // request, so each retry gets a new AsyncImage.
        key(retryGeneration) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                filterQuality = FilterQuality.High,
                colorFilter = colorFilter,
                modifier =
                    Modifier.fillMaxWidth()
                        .then(
                            when {
                                pageSplit != null ->
                                    Modifier.stackedHalves(intrinsicRatio, pageSplit)
                                intrinsicRatio > 0f -> Modifier.aspectRatio(intrinsicRatio)
                                else -> Modifier
                            },
                        ),
                onSuccess = { state ->
                    loadError = false
                    val img = state.result.image
                    if (img.width > 0 && img.height > 0) {
                        val ratio = img.width.toFloat() / img.height.toFloat()
                        intrinsicRatio = ratio
                        onRatioCalculated(ratio, img.height)
                    }
                },
                onError = { state ->
                    TimberKt.e(state.result.throwable) {
                        "Failed to load webtoon image for page ${page.number}"
                    }
                    loadErrorMessage =
                        state.result.throwable.message
                            ?: state.result.throwable.javaClass.simpleName
                    loadError = true
                },
            )
        }

        ReaderPageLoadingOverlay(status = pageStatus, progress = pageProgress)

        ReaderPageErrorOverlay(
            visible = isError,
            onRetry = onRetry,
            message = page.errorMessage ?: loadErrorMessage,
            tapClaim = tapClaim,
        )
    }
}

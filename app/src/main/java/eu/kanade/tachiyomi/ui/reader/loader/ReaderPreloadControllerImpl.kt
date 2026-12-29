package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import coil3.transform.Transformation
import eu.kanade.tachiyomi.data.coil.RotateWidePageTransformation
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.coil.ReaderPageTransformations
import eu.kanade.tachiyomi.ui.reader.domain.CheckTallPageUseCase
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import eu.kanade.tachiyomi.ui.reader.model.ReaderViewerPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.pager.ReaderPagerController
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.nekomanga.logging.TimberKt

/**
 * Headless implementation of [ReaderPreloadController] managing a two-tier execution pipeline: Tier
 * 1: Network -> Disk Cache via [PageLoader.loadPage] with bounded concurrency. Tier 2: Disk -> RAM
 * via [MemoryCacheWarmManager] strictly bounded to reading horizon.
 */
class ReaderPreloadControllerImpl(
    private val context: Context,
    private val scope: CoroutineScope,
    private val memoryCacheWarmManager: MemoryCacheWarmManager = MemoryCacheWarmManager(context),
    private val checkTallPage: CheckTallPageUseCase = CheckTallPageUseCase(),
    override var onPageSplit: ((ReaderPage, List<ReaderPageSplit>) -> Unit)? = null,
    private val isSplitTallPagesEnabled: () -> Boolean = { false },
    private val getScreenHeight: () -> Int = {
        val config = context.resources.configuration
        val density = context.resources.displayMetrics.density
        val windowHeightPx = (config.screenHeightDp * density).toInt()
        if (windowHeightPx > 0) windowHeightPx else context.resources.displayMetrics.heightPixels
    },
    private val viewerPreferences: () -> ReaderViewerPreferences = { ReaderViewerPreferences() },
    private val onRequestPreloadChapter: ((ReaderChapter) -> Unit)? = null,
    private val maxConcurrentDownloads: Int = MAX_CONCURRENT_DOWNLOADS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReaderPreloadController {

    companion object {
        const val MAX_CONCURRENT_DOWNLOADS = 3
        const val MAX_MEMORY_PRELOAD_PAGES = 4
        const val MAX_MEMORY_PRELOAD_SLICES = 12
        const val DEBOUNCE_DELAY_MS = 50L
        const val DOWNLOAD_TIMEOUT_MS = 60_000L
        const val DOMAIN_KEY_PREFIX = "domain"
    }

    private val _state = MutableStateFlow(ReaderPreloadState())
    override val state: StateFlow<ReaderPreloadState> = _state.asStateFlow()

    private val preloadedDiskKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private val preloadedMemoryKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private val checkedTallPages = Collections.synchronizedSet(mutableSetOf<ReaderPage>())
    private val activeDownloads = ConcurrentHashMap<String, Job>()
    private val retryCounts = ConcurrentHashMap<String, Int>()

    private val downloadSemaphore = Semaphore(maxConcurrentDownloads)

    private var activeOrchestratorJob: Job? = null
    private var lastActiveIndex: Int = -1
    private var lastItems: List<ReaderUiItem>? = null
    private var lastPreloadAmount: Int = -1
    private var lastIsRtl: Boolean = false
    private var lastIsWebtoon: Boolean = false

    fun isJobActive(): Boolean =
        activeOrchestratorJob?.isActive == true || activeDownloads.values.any { it.isActive }

    internal fun itemDomainKey(item: ReaderUiItem): String = item.key(DOMAIN_KEY_PREFIX)

    /** The transformations that the viewer uses for [item]. */
    private fun transformationsOf(item: ReaderUiItem, isWebtoon: Boolean): List<Transformation> {
        if (item !is ReaderUiItem.Page) return emptyList()
        val preferences = viewerPreferences()
        if (isWebtoon) {
            return ReaderPageTransformations.webtoon(
                cropBorders = preferences.cropBordersWebtoon,
                cropWidePages = !preferences.webtoonSplitDoublePages,
            )
        }
        val screen = context.resources.configuration
        return ReaderPageTransformations.pager(
            page = item.page,
            extraPage = item.extraPage,
            cropBorders = preferences.cropBorders,
            rotateWide =
                RotateWidePageTransformation.shouldRotateForViewport(
                    rotateWide = preferences.doublePageRotate,
                    viewportWidth = screen.screenWidthDp.toFloat(),
                    viewportHeight = screen.screenHeightDp.toFloat(),
                ),
            rotateReverse = preferences.doublePageRotateReverse,
        )
    }

    /**
     * The key of the memory preload of [item]. The transformations are part of it, so the item is
     * preloaded again after a setting or the screen orientation changes them.
     */
    private fun memoryKey(item: ReaderUiItem, transformations: List<Transformation>): String =
        transformations.joinToString(separator = "", prefix = itemDomainKey(item)) {
            "_${it.cacheKey}"
        }

    override fun onPositionChanged(
        currentIndex: Int,
        items: List<ReaderUiItem>,
        preloadAmount: Int,
        isRtl: Boolean,
        isWebtoon: Boolean,
    ) {
        if (items.isEmpty()) {
            _state.update {
                it.copy(
                    activeIndex = 0,
                    windowRange = IntRange.EMPTY,
                    memoryRange = IntRange.EMPTY,
                    isIdle = true,
                )
            }
            return
        }

        if (
            activeOrchestratorJob?.isActive == true &&
                lastActiveIndex == currentIndex &&
                lastItems === items &&
                lastPreloadAmount == preloadAmount &&
                lastIsRtl == isRtl &&
                lastIsWebtoon == isWebtoon
        ) {
            return
        }

        val isInitial = (lastActiveIndex == -1)

        lastActiveIndex = currentIndex
        lastItems = items
        lastPreloadAmount = preloadAmount
        lastIsRtl = isRtl
        lastIsWebtoon = isWebtoon

        activeOrchestratorJob?.cancel()
        activeOrchestratorJob =
            scope.launch(ioDispatcher) {
                if (!isInitial) {
                    delay(DEBOUNCE_DELAY_MS) // Debounce rapid swiping/scroll flings
                }

                val safeStart = currentIndex.coerceIn(0, items.lastIndex)

                // 1. Calculate disk and memory windows based on viewer layout mode
                val windowIndices =
                    if (isWebtoon) {
                        resolveWebtoonIndices(safeStart, items, preloadAmount)
                    } else {
                        resolvePagerIndices(safeStart, items, preloadAmount, isRtl)
                    }

                // 2. Update state with current active index and ranges
                _state.update { current ->
                    current.copy(
                        activeIndex = currentIndex,
                        windowRange = windowIndices.diskRange,
                        memoryRange = windowIndices.memoryRange,
                        isIdle = false,
                    )
                }

                // 3. Priority Re-ordering & Demotion of superseded requests
                val windowItems =
                    windowIndices.orderedIndices.mapNotNull { index ->
                        items.getOrNull(index)?.let { it to (index in windowIndices.memoryIndices) }
                    } + windowIndices.pagesPastItems.map { ReaderUiItem.Page(it) to false }
                val activeDiskKeys = windowItems.map { (item, _) -> itemDomainKey(item) }.toSet()
                val activeMemoryKeys = mutableSetOf<String>()
                for (it in windowIndices.memoryIndices) {
                    val item = items.getOrNull(it) ?: continue
                    val key = memoryKey(item, transformationsOf(item, isWebtoon))
                    activeMemoryKeys.add(key)
                    if (item is ReaderUiItem.Page && item.extraPage != null) {
                        activeMemoryKeys.add("${key}_extra")
                    }
                    if (
                        item is ReaderUiItem.Page &&
                            item.page.precomputedSplits?.isNotEmpty() == true
                    ) {
                        item.page.precomputedSplits?.forEach { split ->
                            activeMemoryKeys.add(
                                "${DOMAIN_KEY_PREFIX}_split_${split.page.chapter.chapter.id ?: 0}_${split.page.index}_${split.topOffset}",
                            )
                        }
                    }
                }

                // Cancel downloads for items that fall outside the new window
                val downloadIterator = activeDownloads.entries.iterator()
                val keysToPrune = mutableSetOf<String>()
                while (downloadIterator.hasNext()) {
                    val entry = downloadIterator.next()
                    if (entry.key !in activeDiskKeys) {
                        entry.value.cancel()
                        downloadIterator.remove()
                        keysToPrune.add(entry.key)
                    }
                }
                if (keysToPrune.isNotEmpty()) {
                    _state.update { current ->
                        val updated = current.pageStatuses.toMutableMap()
                        keysToPrune.forEach { updated.remove(it) }
                        current.copy(pageStatuses = updated)
                    }
                }

                // Prune memory tracking and cancel memory decodes outside sliding memory window
                preloadedMemoryKeys.retainAll(activeMemoryKeys)
                memoryCacheWarmManager.cancelAllExcept(activeMemoryKeys)

                // 4. Bounded Priority Execution: Network -> Disk -> Memory
                for ((item, shouldWarmMemory) in windowItems) {
                    val key = itemDomainKey(item)

                    val isReadyOnDisk =
                        when (item) {
                            is ReaderUiItem.Page ->
                                item.page.status == Page.State.READY &&
                                    (item.extraPage == null ||
                                        item.extraPage.status == Page.State.READY)
                            is ReaderUiItem.SplitPage -> item.page.status == Page.State.READY
                            is ReaderUiItem.Transition -> true
                        }

                    if (isReadyOnDisk) {
                        preloadedDiskKeys.add(key)
                        updatePageStatus(key, PreloadPageStatus.DiskReady)

                        if (isWebtoon && isSplitTallPagesEnabled() && item is ReaderUiItem.Page) {
                            checkAndSplitTallPage(
                                scope,
                                item,
                                preloadMemory = shouldWarmMemory,
                            )
                        } else if (shouldWarmMemory) {
                            warmItemMemory(item, key, isWebtoon)
                        }
                        continue
                    }

                    // If already on disk, check if it needs memory warm
                    if (preloadedDiskKeys.contains(key)) {
                        if (shouldWarmMemory) {
                            warmItemMemory(item, key, isWebtoon)
                        }
                        continue
                    }

                    // If already actively downloading, let it continue
                    if (activeDownloads[key]?.isActive == true) {
                        continue
                    }

                    updatePageStatus(key, PreloadPageStatus.DiskQueued)

                    val job =
                        scope.launch(ioDispatcher) {
                            try {
                                downloadSemaphore.withPermit {
                                    updatePageStatus(key, PreloadPageStatus.DiskDownloading)
                                    val success = loadItemToDisk(item, key)
                                    if (success) {
                                        preloadedDiskKeys.add(key)
                                        updatePageStatus(key, PreloadPageStatus.DiskReady)

                                        // Tall page check if in Webtoon mode
                                        if (
                                            isWebtoon &&
                                                isSplitTallPagesEnabled() &&
                                                item is ReaderUiItem.Page
                                        ) {
                                            checkAndSplitTallPage(
                                                this,
                                                item,
                                                preloadMemory = shouldWarmMemory,
                                            )
                                        } else if (shouldWarmMemory) {
                                            warmItemMemory(item, key, isWebtoon)
                                        }
                                    } else {
                                        preloadedDiskKeys.remove(key)
                                    }
                                }
                            } finally {
                                activeDownloads.remove(key)
                                _state.update { current ->
                                    if (
                                        activeDownloads.isEmpty() &&
                                            memoryCacheWarmManager.activeCount() == 0
                                    ) {
                                        current.copy(isIdle = true)
                                    } else {
                                        current
                                    }
                                }
                            }
                        }
                    activeDownloads[key] = job
                }

                _state.update { current ->
                    if (activeDownloads.isEmpty() && memoryCacheWarmManager.activeCount() == 0) {
                        current.copy(isIdle = true)
                    } else {
                        current
                    }
                }
            }
    }

    private suspend fun loadItemToDisk(item: ReaderUiItem, key: String): Boolean {
        return try {
            when (item) {
                is ReaderUiItem.Page -> {
                    val page = item.page
                    val extra = item.extraPage

                    val pageNeedsLoad = page.status != Page.State.READY
                    val extraNeedsLoad = extra != null && extra.status != Page.State.READY

                    if (!pageNeedsLoad && !extraNeedsLoad) {
                        return true
                    }

                    coroutineScope {
                        val pageJob =
                            if (pageNeedsLoad) {
                                page.chapter.pageLoader?.let { loader ->
                                    launch(ioDispatcher) {
                                        try {
                                            loader.loadPage(page)
                                        } catch (e: Exception) {
                                            if (e !is CancellationException) {
                                                TimberKt.e(e) {
                                                    "Failed to load page ${page.index}"
                                                }
                                            }
                                        }
                                    }
                                }
                            } else null

                        val extraJob =
                            if (extra != null && extraNeedsLoad) {
                                extra.chapter.pageLoader?.let { loader ->
                                    launch(ioDispatcher) {
                                        try {
                                            loader.loadPage(extra)
                                        } catch (e: Exception) {
                                            if (e !is CancellationException) {
                                                TimberKt.e(e) {
                                                    "Failed to load extra page ${extra.index}"
                                                }
                                            }
                                        }
                                    }
                                }
                            } else null

                        try {
                            if (pageNeedsLoad) {
                                val pageStatus =
                                    withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                                        page.statusFlow.first {
                                            it == Page.State.READY || it == Page.State.ERROR
                                        }
                                    }
                                if (pageStatus != Page.State.READY) {
                                    val count = retryCounts.getOrDefault(key, 0)
                                    val error =
                                        if (pageStatus == null) {
                                            TimeoutException(
                                                "Timeout downloading page ${page.index}",
                                            )
                                        } else {
                                            Exception("Failed to load page ${page.index}")
                                        }
                                    updatePageStatus(key, PreloadPageStatus.Error(error, count))
                                    return@coroutineScope false
                                }
                            }

                            if (extra != null && extraNeedsLoad) {
                                val extraStatus =
                                    withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                                        extra.statusFlow.first {
                                            it == Page.State.READY || it == Page.State.ERROR
                                        }
                                    }
                                if (extraStatus != Page.State.READY) {
                                    val count = retryCounts.getOrDefault(key, 0)
                                    val error =
                                        if (extraStatus == null) {
                                            TimeoutException(
                                                "Timeout downloading extra page ${extra.index}",
                                            )
                                        } else {
                                            Exception("Failed to load extra page ${extra.index}")
                                        }
                                    updatePageStatus(key, PreloadPageStatus.Error(error, count))
                                    return@coroutineScope false
                                }
                            }

                            true
                        } finally {
                            pageJob?.cancel()
                            extraJob?.cancel()
                        }
                    }
                }
                is ReaderUiItem.SplitPage -> {
                    val page = item.page
                    if (page.status == Page.State.READY) {
                        return true
                    }

                    coroutineScope {
                        val pageJob =
                            page.chapter.pageLoader?.let { loader ->
                                launch(ioDispatcher) {
                                    try {
                                        loader.loadPage(page)
                                    } catch (e: Exception) {
                                        if (e !is CancellationException) {
                                            TimberKt.e(e) { "Failed to load parent page for split" }
                                        }
                                    }
                                }
                            }

                        try {
                            val pageStatus =
                                withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                                    page.statusFlow.first {
                                        it == Page.State.READY || it == Page.State.ERROR
                                    }
                                }
                            if (pageStatus != Page.State.READY) {
                                val count = retryCounts.getOrDefault(key, 0)
                                val error =
                                    if (pageStatus == null) {
                                        TimeoutException(
                                            "Timeout downloading parent page for split",
                                        )
                                    } else {
                                        Exception(
                                            "Failed to load parent page for split ${item.split.topOffset}",
                                        )
                                    }
                                updatePageStatus(key, PreloadPageStatus.Error(error, count))
                                false
                            } else {
                                true
                            }
                        } finally {
                            pageJob?.cancel()
                        }
                    }
                }
                is ReaderUiItem.Transition -> true
            }
        } catch (e: Exception) {
            if (e !is CancellationException) {
                val count = retryCounts.getOrDefault(key, 0)
                updatePageStatus(key, PreloadPageStatus.Error(e, count))
            }
            false
        }
    }

    private fun warmItemMemory(item: ReaderUiItem, key: String, isWebtoon: Boolean) {
        val transformations = transformationsOf(item, isWebtoon)
        val memoryKey = memoryKey(item, transformations)
        if (!preloadedMemoryKeys.add(memoryKey)) return

        updatePageStatus(key, PreloadPageStatus.MemoryDecoding)

        when (item) {
            is ReaderUiItem.Page -> {
                memoryCacheWarmManager.warmMemoryCache(
                    key = memoryKey,
                    data = item.page,
                    crossfade = !isWebtoon,
                    transformations = transformations,
                    onSuccess = { updatePageStatus(key, PreloadPageStatus.MemoryReady) },
                    onError = { throwable ->
                        preloadedMemoryKeys.remove(memoryKey)
                        val count = retryCounts.getOrDefault(key, 0)
                        updatePageStatus(key, PreloadPageStatus.Error(throwable, count))
                    },
                )
                item.extraPage?.let { extra ->
                    val extraKey = "${memoryKey}_extra"
                    memoryCacheWarmManager.warmMemoryCache(
                        key = extraKey,
                        data = extra,
                        crossfade = !isWebtoon,
                        transformations = transformations,
                    )
                }
            }
            is ReaderUiItem.SplitPage -> {
                memoryCacheWarmManager.warmMemoryCache(
                    key = memoryKey,
                    data = item.split,
                    crossfade = false,
                    onSuccess = { updatePageStatus(key, PreloadPageStatus.MemoryReady) },
                    onError = { throwable ->
                        preloadedMemoryKeys.remove(memoryKey)
                        val count = retryCounts.getOrDefault(key, 0)
                        updatePageStatus(key, PreloadPageStatus.Error(throwable, count))
                    },
                )
            }
            is ReaderUiItem.Transition -> {
                updatePageStatus(key, PreloadPageStatus.Idle)
            }
        }
    }

    private fun checkAndSplitTallPage(
        itemScope: CoroutineScope,
        item: ReaderUiItem.Page,
        preloadMemory: Boolean,
    ) {
        val page = item.page
        val precomputed = page.precomputedSplits
        if (precomputed != null) {
            checkedTallPages.add(page)
            if (precomputed.isNotEmpty()) {
                if (preloadMemory) {
                    precomputed.forEach { split ->
                        val splitKey =
                            "${DOMAIN_KEY_PREFIX}_split_${split.page.chapter.chapter.id ?: 0}_${split.page.index}_${split.topOffset}"
                        if (preloadedMemoryKeys.add(splitKey)) {
                            updatePageStatus(splitKey, PreloadPageStatus.MemoryDecoding)
                            memoryCacheWarmManager.warmMemoryCache(
                                key = splitKey,
                                data = split,
                                crossfade = false,
                                onSuccess = {
                                    updatePageStatus(splitKey, PreloadPageStatus.MemoryReady)
                                },
                                onError = { throwable ->
                                    preloadedMemoryKeys.remove(splitKey)
                                    val count = retryCounts.getOrDefault(splitKey, 0)
                                    updatePageStatus(
                                        splitKey,
                                        PreloadPageStatus.Error(throwable, count),
                                    )
                                },
                            )
                        }
                    }
                }
                onPageSplit?.invoke(page, precomputed)
            } else if (preloadMemory) {
                warmItemMemory(item, itemDomainKey(item), isWebtoon = true)
            }
            return
        }

        if (!checkedTallPages.add(page)) return

        itemScope.launch(ioDispatcher) {
            try {
                page.statusFlow.first { it == Page.State.READY }
                val screenHeight = getScreenHeight()
                val splits = checkTallPage(page, screenHeight)
                page.precomputedSplits = splits ?: emptyList()
                // The setting can be turned off while the page is measured. Keep the result for
                // when it comes back on, but treat the page as whole now.
                if (splits != null && splits.isNotEmpty() && isSplitTallPagesEnabled()) {
                    if (preloadMemory) {
                        splits.forEach { split ->
                            val splitKey =
                                "${DOMAIN_KEY_PREFIX}_split_${split.page.chapter.chapter.id ?: 0}_${split.page.index}_${split.topOffset}"
                            if (preloadedMemoryKeys.add(splitKey)) {
                                updatePageStatus(splitKey, PreloadPageStatus.MemoryDecoding)
                                memoryCacheWarmManager.warmMemoryCache(
                                    key = splitKey,
                                    data = split,
                                    crossfade = false,
                                    onSuccess = {
                                        updatePageStatus(splitKey, PreloadPageStatus.MemoryReady)
                                    },
                                    onError = { throwable ->
                                        preloadedMemoryKeys.remove(splitKey)
                                        val count = retryCounts.getOrDefault(splitKey, 0)
                                        updatePageStatus(
                                            splitKey,
                                            PreloadPageStatus.Error(throwable, count),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    onPageSplit?.invoke(page, splits)
                } else if (preloadMemory) {
                    warmItemMemory(item, itemDomainKey(item), isWebtoon = true)
                }
            } catch (e: Exception) {
                if (e is CancellationException) {
                    checkedTallPages.remove(page)
                }
            }
        }
    }

    private fun updatePageStatus(key: String, status: PreloadPageStatus) {
        _state.update { current ->
            if (current.pageStatuses[key] == status) return@update current
            val updatedStatuses = current.pageStatuses.toMutableMap()
            if (status is PreloadPageStatus.Idle) {
                updatedStatuses.remove(key)
            } else {
                updatedStatuses[key] = status
            }
            current.copy(pageStatuses = updatedStatuses)
        }
    }

    override fun requestPreloadChapter(chapter: ReaderChapter) {
        onRequestPreloadChapter?.invoke(chapter)
    }

    override fun retryPage(item: ReaderUiItem) {
        val key = itemDomainKey(item)
        val count = (retryCounts[key] ?: 0) + 1
        retryCounts[key] = count
        val isWebtoon = item is ReaderUiItem.SplitPage || lastIsWebtoon
        preloadedDiskKeys.remove(key)
        preloadedMemoryKeys.remove(memoryKey(item, transformationsOf(item, isWebtoon)))
        when (item) {
            is ReaderUiItem.Page -> {
                item.page.chapter.pageLoader?.retryPage(item.page)
                item.extraPage?.let { extra -> extra.chapter.pageLoader?.retryPage(extra) }
            }
            is ReaderUiItem.SplitPage -> {
                item.page.chapter.pageLoader?.retryPage(item.page)
            }
            is ReaderUiItem.Transition -> Unit
        }
        val retryJob =
            scope.launch(ioDispatcher) {
                updatePageStatus(key, PreloadPageStatus.DiskQueued)
                try {
                    downloadSemaphore.withPermit {
                        updatePageStatus(key, PreloadPageStatus.DiskDownloading)
                        val success = loadItemToDisk(item, key)
                        if (success) {
                            preloadedDiskKeys.add(key)
                            updatePageStatus(key, PreloadPageStatus.DiskReady)
                            warmItemMemory(item, key, isWebtoon)
                        }
                    }
                } finally {
                    activeDownloads.remove(key)
                    _state.update { current ->
                        if (
                            activeDownloads.isEmpty() && memoryCacheWarmManager.activeCount() == 0
                        ) {
                            current.copy(isIdle = true)
                        } else {
                            current
                        }
                    }
                }
            }
        activeDownloads[key] = retryJob
    }

    override fun release() {
        activeOrchestratorJob?.cancel()
        activeOrchestratorJob = null
        lastActiveIndex = -1
        lastItems = null
        lastPreloadAmount = -1
        activeDownloads.values.forEach { it.cancel() }
        activeDownloads.clear()
        memoryCacheWarmManager.release()
        preloadedDiskKeys.clear()
        preloadedMemoryKeys.clear()
        checkedTallPages.clear()
        retryCounts.clear()
        _state.value = ReaderPreloadState(isIdle = true)
    }

    /** [pagesPastItems] are in the window, but the viewer has no item for them yet. */
    internal data class WindowIndices(
        val orderedIndices: List<Int>,
        val memoryIndices: Set<Int>,
        val diskRange: IntRange,
        val memoryRange: IntRange,
        val pagesPastItems: List<ReaderPage> = emptyList(),
    )

    internal fun resolveWebtoonIndices(
        safeStart: Int,
        items: List<ReaderUiItem>,
        preloadAmount: Int,
    ): WindowIndices {
        val windowStart =
            calculateWindowStart(
                startIndex = safeStart,
                items = items,
                pageBudget = 1,
                minItems = 3,
            )
        val windowEnd =
            calculateWindowEnd(
                startIndex = safeStart,
                items = items,
                pageBudget = maxOf(1, preloadAmount),
            )
        val memoryEnd =
            minOf(
                windowEnd,
                calculateWindowEnd(
                    startIndex = safeStart,
                    items = items,
                    pageBudget = MAX_MEMORY_PRELOAD_PAGES,
                    maxItems = MAX_MEMORY_PRELOAD_SLICES,
                ),
            )

        val forward = (safeStart..windowEnd).toList()
        val backward =
            if (safeStart > windowStart) (safeStart - 1 downTo windowStart).toList()
            else emptyList()
        val ordered = forward + backward
        val memory = (safeStart..memoryEnd).toSet()

        return WindowIndices(
            orderedIndices = ordered,
            memoryIndices = memory,
            diskRange = windowStart..windowEnd,
            memoryRange = safeStart..memoryEnd,
        )
    }

    internal fun resolvePagerIndices(
        safeStart: Int,
        items: List<ReaderUiItem>,
        preloadAmount: Int,
        isRtl: Boolean,
    ): WindowIndices {
        // The amount is in pages. An item can hold two pages, half of one, or none.
        val itemsAhead =
            if (isRtl) items.take(safeStart).asReversed() else items.drop(safeStart + 1)
        var lastPage = items.getOrNull(safeStart)?.pages()?.lastOrNull()
        var itemsTaken = 0
        var pagesTaken = 0
        for (item in itemsAhead) {
            if (pagesTaken >= preloadAmount) break
            itemsTaken++
            for (page in item.pages()) {
                if (lastPage?.isFromSamePage(page) != true) pagesTaken++
                lastPage = page
            }
        }
        // The items hold only the first pages of the next chapter, so take the rest from it.
        val pagesPastItems =
            lastPage
                ?.let { it.chapter.pages?.drop(it.index + 1) }
                ?.take(maxOf(0, preloadAmount - pagesTaken))
                .orEmpty()

        val ordered =
            ReaderPagerController.getPreloadIndices(
                currentIndex = safeStart,
                preloadAmount = itemsTaken,
                totalItems = items.size,
                isRtl = isRtl,
            )
        val memory =
            ReaderPagerController.getPreloadIndices(
                    currentIndex = safeStart,
                    preloadAmount = minOf(2, itemsTaken),
                    totalItems = items.size,
                    isRtl = isRtl,
                )
                .toSet()

        val diskRange = if (ordered.isEmpty()) IntRange.EMPTY else ordered.min()..ordered.max()
        val memoryRange = if (memory.isEmpty()) IntRange.EMPTY else memory.min()..memory.max()

        return WindowIndices(
            orderedIndices = ordered,
            memoryIndices = memory,
            diskRange = diskRange,
            memoryRange = memoryRange,
            pagesPastItems = pagesPastItems,
        )
    }

    private fun ReaderUiItem.pages(): List<ReaderPage> =
        when (this) {
            is ReaderUiItem.Page -> listOfNotNull(page, extraPage)
            is ReaderUiItem.SplitPage -> listOf(page)
            is ReaderUiItem.Transition -> emptyList()
        }

    internal fun calculateWindowStart(
        startIndex: Int,
        items: List<ReaderUiItem>,
        pageBudget: Int = 1,
        minItems: Int = 3,
    ): Int {
        if (items.isEmpty()) return 0
        val safeStart = startIndex.coerceIn(0, items.lastIndex)
        var distinctPages = 0
        var lastPage: ReaderPage? = null
        var lastIdx = safeStart
        for (i in safeStart downTo 0) {
            val item = items[i]
            val page =
                when (item) {
                    is ReaderUiItem.Page -> item.page
                    is ReaderUiItem.SplitPage -> item.page
                    is ReaderUiItem.Transition -> null
                }
            if (page != null && lastPage?.isFromSamePage(page) != true) {
                distinctPages++
                lastPage = page
            }
            lastIdx = i
            if (distinctPages > pageBudget && (safeStart - i) >= minItems) {
                break
            }
        }
        return lastIdx
    }

    internal fun calculateWindowEnd(
        startIndex: Int,
        items: List<ReaderUiItem>,
        pageBudget: Int,
        maxItems: Int = Int.MAX_VALUE,
    ): Int {
        if (items.isEmpty()) return 0
        val safeStart = startIndex.coerceIn(0, items.lastIndex)
        var distinctPages = 0
        var lastPage: ReaderPage? = null
        var lastIdx = safeStart
        for (i in safeStart..items.lastIndex) {
            val item = items[i]
            val page =
                when (item) {
                    is ReaderUiItem.Page -> item.page
                    is ReaderUiItem.SplitPage -> item.page
                    is ReaderUiItem.Transition -> null
                }
            if (page != null && lastPage?.isFromSamePage(page) != true) {
                distinctPages++
                lastPage = page
            }
            lastIdx = i
            if (distinctPages > pageBudget || (i - safeStart) >= maxItems) {
                break
            }
        }
        return lastIdx
    }
}

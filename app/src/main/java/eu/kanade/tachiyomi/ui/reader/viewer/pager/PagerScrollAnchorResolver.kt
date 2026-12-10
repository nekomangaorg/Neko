package eu.kanade.tachiyomi.ui.reader.viewer.pager

import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import eu.kanade.tachiyomi.ui.reader.model.isEquivalentTo
import eu.kanade.tachiyomi.ui.reader.model.isSameChapter

/**
 * Pure domain resolver that computes the target scroll index needed to preserve the user's reading
 * position across dynamic list updates (chapter prepends, appends, dual-page shift re-chunking, or
 * transition seam pruning) in paginated viewers.
 */
object PagerScrollAnchorResolver {

    data class AnchorTarget(
        val index: Int,
        val item: ReaderUiItem,
    )

    enum class ChapterBoundary {
        START,
        END,
    }

    /**
     * Resolves the target item index at the specified [boundary] (START or END) for [chapterId],
     * taking the viewer reading direction [isRtl] into account.
     */
    fun resolveChapterBoundaryIndex(
        items: List<ReaderUiItem>,
        chapterId: Long?,
        isRtl: Boolean,
        boundary: ChapterBoundary = ChapterBoundary.START,
    ): Int? {
        if (items.isEmpty() || chapterId == null || chapterId <= 0L) return null
        val isForward = (boundary == ChapterBoundary.START) xor isRtl
        val index =
            if (isForward) {
                items.indexOfFirst { it.chapterId == chapterId }
            } else {
                items.indexOfLast { it.chapterId == chapterId }
            }
        return index.takeIf { it != -1 }
    }

    /**
     * Calculates the new target index when [items] changes, to seamlessly anchor the viewport to
     * the previously read item. Returns null if Compose already maintained the anchor or no
     * re-anchoring is required.
     *
     * The pages of a spread can end up in two items of the new list. The spread's first page is the
     * one that stays on screen, or its second page with [followSecondPage].
     */
    fun resolveReanchorTarget(
        items: List<ReaderUiItem>,
        lastActiveItem: ReaderUiItem?,
        currentVisibleIndex: Int,
        previousItems: List<ReaderUiItem>? = null,
        isRtl: Boolean = false,
        activeChapterId: Long? = null,
        followSecondPage: Boolean = false,
    ): AnchorTarget? {
        if (items.isEmpty()) return null

        val currentItem = items.getOrNull(currentVisibleIndex)
        val activeItem = lastActiveItem?.followedPage(followSecondPage)

        // If target item belongs to an obsolete chapter, anchor directly to active chapter start
        if (
            activeChapterId != null &&
                activeItem?.chapterId != null &&
                activeItem.chapterId != activeChapterId
        ) {
            val boundaryIndex =
                resolveChapterBoundaryIndex(
                    items = items,
                    chapterId = activeChapterId,
                    isRtl = isRtl,
                    boundary = ChapterBoundary.START,
                )
            if (boundaryIndex != null && boundaryIndex != currentVisibleIndex) {
                return AnchorTarget(boundaryIndex, items[boundaryIndex])
            }
        }

        // Fast-path 1: Native Compose key tracking or caller already positioned at equivalent item.
        if (currentItem != null && activeItem != null && currentItem.isEquivalentTo(activeItem)) {
            return null
        }

        // Fast-path 2: When items are appended/updated without shifting the current viewport item
        // (e.g. next chapter pages appended to end while reading current chapter).
        val previousItemAtCurrent = previousItems?.getOrNull(currentVisibleIndex)
        if (
            currentItem != null &&
                previousItemAtCurrent != null &&
                currentItem.key("pager") == previousItemAtCurrent.key("pager") &&
                currentItem.isEquivalentTo(previousItemAtCurrent)
        ) {
            return null
        }

        val targetItem = activeItem ?: currentItem ?: return null
        // A half of a split wide page has no equivalent once the layout stops splitting pages, so
        // fall back to the item that shows the whole page
        val newIndex =
            items.indexOfFirst { it.isEquivalentTo(targetItem) }.takeIf { it != -1 }
                ?: items.indexOfFirst { it.showsPageOf(targetItem) }

        if (newIndex != -1 && newIndex != currentVisibleIndex) {
            return AnchorTarget(newIndex, items[newIndex])
        }

        // Fallback: If target was an adjacent transition that was replaced by newly loaded pages,
        // anchor directly to the appropriate boundary page of that newly loaded chapter.
        if (newIndex == -1 && targetItem is ReaderUiItem.Transition) {
            val trans = targetItem.transition
            val toChapter = trans.to
            if (toChapter != null) {
                val toChapterId = toChapter.chapter.id
                val boundary =
                    if (trans is ChapterTransition.Next) {
                        ChapterBoundary.START
                    } else {
                        ChapterBoundary.END
                    }
                val boundaryIndex =
                    resolveChapterBoundaryIndex(
                        items = items,
                        chapterId = toChapterId,
                        isRtl = isRtl,
                        boundary = boundary,
                    )
                if (boundaryIndex != null) {
                    return AnchorTarget(boundaryIndex, items[boundaryIndex])
                }
            }
        }

        // Fallback: If target was obsolete or not found, anchor to the start boundary of the active
        // chapter
        if (newIndex == -1 && activeChapterId != null) {
            val boundaryIndex =
                resolveChapterBoundaryIndex(
                    items = items,
                    chapterId = activeChapterId,
                    isRtl = isRtl,
                    boundary = ChapterBoundary.START,
                )
            if (boundaryIndex != null && boundaryIndex != currentVisibleIndex) {
                return AnchorTarget(boundaryIndex, items[boundaryIndex])
            }
        }

        return null
    }

    /** The page to follow when this item is a spread, else the item itself. */
    private fun ReaderUiItem.followedPage(second: Boolean): ReaderUiItem =
        if (this is ReaderUiItem.Page && extraPage != null) {
            ReaderUiItem.Page(if (second) extraPage else page)
        } else {
            this
        }

    /**
     * True when this item shows a page that [target] shows, counting either half of a split page.
     */
    private fun ReaderUiItem.showsPageOf(target: ReaderUiItem): Boolean {
        if (this !is ReaderUiItem.Page || target !is ReaderUiItem.Page) return false
        val targetPages = listOfNotNull(target.page, target.extraPage)
        return listOfNotNull(page, extraPage).any { shown ->
            targetPages.any { it.index == shown.index && isSameChapter(it.chapter, shown.chapter) }
        }
    }
}

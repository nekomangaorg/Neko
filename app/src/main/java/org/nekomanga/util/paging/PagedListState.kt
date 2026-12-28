package org.nekomanga.util.paging

/** A list waits for the user each time that this many pages in a row add no visible item. */
private const val MAX_PAGES_WITHOUT_NEW_ITEM = 10

/**
 * The state of a list that loads its next page when the user scrolls to its end. A filter can hide
 * every item of a page, and then there is nothing to scroll to, so the list must load the next page
 * itself.
 */
interface PagedListState {
    /** The number of loaded items that the filter does not hide. */
    val visibleItemCount: Int

    val pageLoading: Boolean

    val endReached: Boolean

    /** The number of pages in a row that added no visible item. */
    val pagesWithoutNewItem: Int

    /**
     * The list ends with a button that loads more pages. The button stays while they load, so that
     * it does not move away from the user.
     */
    val showLoadMore: Boolean
        get() = !endReached && pagesWithoutNewItem >= MAX_PAGES_WITHOUT_NEW_ITEM

    /**
     * The list loads its next page only when the user asks for it. MangaDex answers with errors
     * after about 70 pages in a row.
     */
    val loadingPaused: Boolean
        get() =
            showLoadMore && !pageLoading && pagesWithoutNewItem % MAX_PAGES_WITHOUT_NEW_ITEM == 0

    /** The list must load its next page itself. */
    val needsNextPage: Boolean
        get() = !endReached && !loadingPaused && (visibleItemCount == 0 || pagesWithoutNewItem > 0)
}

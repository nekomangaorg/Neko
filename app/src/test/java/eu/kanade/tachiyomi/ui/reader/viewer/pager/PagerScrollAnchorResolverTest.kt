package eu.kanade.tachiyomi.ui.reader.viewer.pager

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.ui.reader.domain.BuildPagerItemsUseCase
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PagerScrollAnchorResolverTest {

    private fun createChapter(id: Long, pageCount: Int = 10): ReaderChapter {
        val dbChapter =
            Chapter.create().apply {
                this.id = id
                this.url = "/chapter/$id"
                this.name = "Chapter $id"
                this.chapter_number = id.toFloat()
            }
        val readerChapter = ReaderChapter(dbChapter)
        val pages =
            (0 until pageCount).map { index ->
                ReaderPage(index = index, url = "url_$index", imageUrl = "img_$index").apply {
                    this.chapter = readerChapter
                }
            }
        readerChapter.state = ReaderChapter.State.Loaded(pages)
        return readerChapter
    }

    /** The pager items for [pages] as a page layout change or a shift builds them. */
    private fun buildItems(
        pages: List<ReaderPage>,
        doublePages: Boolean = false,
        splitPages: Boolean = false,
        shiftDoublePage: Boolean = false,
        isRtl: Boolean = false,
    ): List<ReaderUiItem> =
        BuildPagerItemsUseCase()
            .joinItems(
                items = pages.map { ReaderUiItem.Page(it) },
                doublePages = doublePages,
                splitPages = splitPages,
                shiftDoublePage = shiftDoublePage,
                isRtl = isRtl,
            )

    /**
     * Pages the right-to-left pager shows after [items] replaces [previousItems], while it showed
     * the spread that starts at [firstPage].
     */
    private fun rtlPagesAfter(
        items: List<ReaderUiItem>,
        previousItems: List<ReaderUiItem>,
        firstPage: Int,
    ): List<Int> {
        val currentIndex = previousItems.indexOfFirst { it.pageIndex == firstPage }
        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = items,
                lastActiveItem = previousItems[currentIndex],
                currentVisibleIndex = currentIndex,
                previousItems = previousItems,
                isRtl = true,
                activeChapterId = 1L,
            )
        val shown = items[target?.index ?: currentIndex] as ReaderUiItem.Page
        return listOfNotNull(shown.page, shown.extraPage).map { it.index }
    }

    @Test
    fun `resolveReanchorTarget returns null when native key tracking already maintained equivalent item`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val items = ch1.pages!!.map { ReaderUiItem.Page(it) }

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = items,
                lastActiveItem = items[4],
                currentVisibleIndex = 4,
            )

        assertNull(target)
    }

    @Test
    fun `resolveReanchorTarget returns null on unshifted append of next chapter pages`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val ch2 = createChapter(2L, pageCount = 10)

        val initialItems = ch1.pages!!.map { ReaderUiItem.Page(it) }
        val updatedItems = initialItems + ch2.pages!!.map { ReaderUiItem.Page(it) }

        // User is reading page 5 of chapter 1
        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = updatedItems,
                lastActiveItem = initialItems[5],
                currentVisibleIndex = 5,
                previousItems = initialItems,
            )

        assertNull(target)
    }

    @Test
    fun `resolveReanchorTarget stays on the spread the pager just turned to when that spread did not change`() {
        val items = buildItems(createChapter(1L, pageCount = 10).pages!!, doublePages = true)
        val nextItems = buildItems(createChapter(2L, pageCount = 2).pages!!, doublePages = true)

        // The pager turned from index 1 to 2 and has not reported the new item yet
        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = items + nextItems,
                lastActiveItem = items[1],
                currentVisibleIndex = 2,
                previousItems = items,
            )

        assertNull(target)
    }

    @Test
    fun `resolveReanchorTarget re-anchors correctly when previous chapter is prepended`() {
        val ch1 = createChapter(1L, pageCount = 20)
        val ch2 = createChapter(2L, pageCount = 20)

        val ch2Items = ch2.pages!!.map { ReaderUiItem.Page(it) }
        val activeItem = ch2Items[3] // User on Ch2 Page 3

        // Prepend Ch1 pages (20 pages) + Transition
        val prependedItems = mutableListOf<ReaderUiItem>()
        prependedItems.addAll(ch1.pages!!.map { ReaderUiItem.Page(it) })
        prependedItems.add(ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)))
        prependedItems.addAll(ch2Items)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = prependedItems,
                lastActiveItem = activeItem,
                currentVisibleIndex = 3, // Old index
                previousItems = ch2Items,
            )

        assertNotNull(target)
        // 20 prev pages + 1 transition + index 3 = 24
        assertEquals(24, target!!.index)
        assertEquals(2L, (target.item as ReaderUiItem.Page).page.chapter.chapter.id)
        assertEquals(3, (target.item as ReaderUiItem.Page).page.index)
    }

    @Test
    fun `resolveReanchorTarget preserves position when dual page pairs are shifted`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val pages = ch1.pages!!

        // Before shift: [p4, p5] at index 2
        val activeItem = ReaderUiItem.Page(pages[4], pages[5])

        // After shift: [p3, p4] at index 2, [p5, p6] at index 3
        val shiftedItems =
            listOf(
                ReaderUiItem.Page(pages[0], null),
                ReaderUiItem.Page(pages[1], pages[2]),
                ReaderUiItem.Page(pages[3], pages[4]),
                ReaderUiItem.Page(pages[5], pages[6]),
            )

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = shiftedItems,
                lastActiveItem = activeItem,
                currentVisibleIndex = 2,
            )

        // Item at index 2 has p4 which matches activeItem's p4 (first-path fast check matches index
        // 2)
        // If currentItem at index 2 is equivalent, it returns null (position preserved!)
        assertNull(target)
    }

    @Test
    fun `resolveReanchorTarget re-anchors to pair containing constituent page when shifted to different index`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val pages = ch1.pages!!

        // User was viewing spread [p4, p5]
        val activeItem = ReaderUiItem.Page(pages[4], pages[5])

        // Assume prepending an extra item moved [p3, p4] to index 5 and [p5, p6] to index 6
        val items =
            listOf(
                ReaderUiItem.Page(pages[0], null),
                ReaderUiItem.Page(pages[1], null),
                ReaderUiItem.Page(pages[2], null),
                ReaderUiItem.Page(pages[3], null),
                ReaderUiItem.Page(pages[4], null),
                ReaderUiItem.Page(pages[4], pages[5]),
            )

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = items,
                lastActiveItem = activeItem,
                currentVisibleIndex = 0, // Old viewport was at 0
            )

        assertNotNull(target)
        assertEquals(4, target!!.index) // First item matching p4 or p5
    }

    @Test
    fun `resolveReanchorTarget keeps the page when leaving split pages on its second half`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val pages = ch1.pages!!
        pages[4].fullPage = true // A wide page, which split pages shows as two halves

        // The halves of page 4 sit at index 4 and 5
        val splitItems = buildItems(pages, splitPages = true)
        assertEquals(11, splitItems.size)
        val singleItems = buildItems(pages)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = singleItems,
                lastActiveItem = splitItems[5],
                currentVisibleIndex = 5,
                previousItems = splitItems,
                activeChapterId = 1L,
            )

        assertEquals(4, target?.index)
    }

    @Test
    fun `resolveReanchorTarget keeps the page when leaving split pages on its first half`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val pages = ch1.pages!!
        pages[4].fullPage = true

        val splitItems = buildItems(pages, splitPages = true)
        assertEquals(11, splitItems.size)
        val singleItems = buildItems(pages)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = singleItems,
                lastActiveItem = splitItems[4],
                currentVisibleIndex = 4,
                previousItems = splitItems,
                activeChapterId = 1L,
            )

        // Index 4 of the single pages is page 4, so the pager stays
        assertNull(target)
    }

    @Test
    fun `resolveReanchorTarget moves to the page when leaving split pages for double pages`() {
        val ch1 = createChapter(1L, pageCount = 10)
        val pages = ch1.pages!!
        pages[4].fullPage = true

        val splitItems = buildItems(pages, splitPages = true)
        assertEquals(11, splitItems.size)
        // Double pages show the wide page alone: [p0, p1], [p2, p3], [p4], [p5, p6], ...
        val doubleItems = buildItems(pages, doublePages = true)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = doubleItems,
                lastActiveItem = splitItems[5],
                currentVisibleIndex = 5,
                previousItems = splitItems,
                activeChapterId = 1L,
            )

        assertEquals(2, target?.index)
    }

    @Test
    fun `resolveReanchorTarget moves to the spread's first page when double pages become single pages`() {
        val ch1 = createChapter(1L, pageCount = 20)
        val pages = ch1.pages!!

        // The spread at index 6 shows pages 12 and 13, and index 6 of the single pages is page 6
        val doubleItems = buildItems(pages, doublePages = true)
        val singleItems = buildItems(pages)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = singleItems,
                lastActiveItem = doubleItems[6],
                currentVisibleIndex = 6,
                previousItems = doubleItems,
                activeChapterId = 1L,
            )

        assertEquals(12, target?.index)
    }

    @Test
    fun `resolveReanchorTarget moves to the page's spread when single pages become double pages`() {
        val ch1 = createChapter(1L, pageCount = 20)
        val pages = ch1.pages!!

        // Page 7 is in the spread at index 3, and index 7 of the double pages is pages 14 and 15
        val singleItems = buildItems(pages)
        val doubleItems = buildItems(pages, doublePages = true)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = doubleItems,
                lastActiveItem = singleItems[7],
                currentVisibleIndex = 7,
                previousItems = singleItems,
                activeChapterId = 1L,
            )

        assertEquals(3, target?.index)
    }

    @Test
    fun `resolveReanchorTarget with followSecondPage moves to the spread's second page`() {
        val pages = createChapter(1L, pageCount = 20).pages!!

        // The spread at index 6 shows pages 12 and 13
        val doubleItems = buildItems(pages, doublePages = true)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = buildItems(pages),
                lastActiveItem = doubleItems[6],
                currentVisibleIndex = 6,
                previousItems = doubleItems,
                activeChapterId = 1L,
                followSecondPage = true,
            )

        assertEquals(13, target?.index)
    }

    @Test
    fun `resolveReanchorTarget with followSecondPage follows a page that has no second page`() {
        val pages = createChapter(1L, pageCount = 20).pages!!

        // Page 7 is in the spread at index 3
        val singleItems = buildItems(pages)

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = buildItems(pages, doublePages = true),
                lastActiveItem = singleItems[7],
                currentVisibleIndex = 7,
                previousItems = singleItems,
                activeChapterId = 1L,
                followSecondPage = true,
            )

        assertEquals(3, target?.index)
    }

    @Test
    fun `resolveReanchorTarget in RTL mode moves to the spread's first page when double pages become single pages`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        val doubleItems = buildItems(pages, doublePages = true, isRtl = true)
        val singleItems = buildItems(pages, isRtl = true)

        assertEquals(listOf(12), rtlPagesAfter(singleItems, doubleItems, firstPage = 12))
        // Page 19 takes the index of the last spread, pages 18 and 19
        assertEquals(listOf(18), rtlPagesAfter(singleItems, doubleItems, firstPage = 18))
    }

    @Test
    fun `resolveReanchorTarget in RTL mode stays on the page before a wide page found in its spread`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        val doubleItems = buildItems(pages, doublePages = true, isRtl = true)

        pages[1].fullPage = true
        val splitItems = buildItems(pages, doublePages = true, isRtl = true)

        assertEquals(listOf(0), rtlPagesAfter(splitItems, doubleItems, firstPage = 0))
    }

    @Test
    fun `resolveReanchorTarget in RTL mode stays on a wide page found at the start of its spread`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        val doubleItems = buildItems(pages, doublePages = true, isRtl = true)

        pages[4].fullPage = true
        val splitItems = buildItems(pages, doublePages = true, isRtl = true)

        assertEquals(listOf(4), rtlPagesAfter(splitItems, doubleItems, firstPage = 4))
    }

    @Test
    fun `resolveReanchorTarget in RTL mode keeps the spread's first page when the pages are shifted`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        val doubleItems = buildItems(pages, doublePages = true, isRtl = true)
        val shiftedItems =
            buildItems(pages, doublePages = true, shiftDoublePage = true, isRtl = true)

        assertEquals(listOf(7, 8), rtlPagesAfter(shiftedItems, doubleItems, firstPage = 8))
    }

    @Test
    fun `resolveReanchorTarget returns null for empty items`() {
        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = emptyList(),
                lastActiveItem = null,
                currentVisibleIndex = 0,
            )

        assertNull(target)
    }

    @Test
    fun `resolveReanchorTarget falls back to first page of next chapter when transition is replaced`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch2 = createChapter(2L, pageCount = 5)

        val nextTransition = ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2))

        // New items no longer have Transition.Next, but have Ch2 pages loaded
        val newItems = ch2.pages!!.map { ReaderUiItem.Page(it) }

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = newItems,
                lastActiveItem = nextTransition,
                currentVisibleIndex = 5,
            )

        assertNotNull(target)
        assertEquals(0, target!!.index)
        assertEquals(2L, (target.item as ReaderUiItem.Page).page.chapter.chapter.id)
        assertEquals(0, (target.item as ReaderUiItem.Page).page.index)
    }

    @Test
    fun `resolveReanchorTarget falls back to last page of prev chapter when transition is replaced`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch2 = createChapter(2L, pageCount = 5)

        val prevTransition = ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1))

        // New items no longer have Transition.Prev, but have Ch1 pages loaded followed by Ch2 pages
        val newItems = (ch1.pages!! + ch2.pages!!).map { ReaderUiItem.Page(it) }

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = newItems,
                lastActiveItem = prevTransition,
                currentVisibleIndex = 0,
            )

        assertNotNull(target)
        // Last page of Ch1 is at index 4
        assertEquals(4, target!!.index)
        assertEquals(1L, (target.item as ReaderUiItem.Page).page.chapter.chapter.id)
        assertEquals(4, (target.item as ReaderUiItem.Page).page.index)
    }

    @Test
    fun `resolveReanchorTarget in RTL mode falls back to page 0 of next chapter at last index when Next transition is replaced`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch2 = createChapter(2L, pageCount = 5)

        val nextTransition = ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2))

        // In RTL, items are reversed: [Ch2 Page 4, Ch2 Page 3, ..., Ch2 Page 0]
        val rtlNewItems = ch2.pages!!.reversed().map { ReaderUiItem.Page(it) }

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = rtlNewItems,
                lastActiveItem = nextTransition,
                currentVisibleIndex = 0,
                isRtl = true,
                activeChapterId = 2L,
            )

        assertNotNull(target)
        // Page 0 of Ch2 is at the last index (4) in RTL list
        assertEquals(4, target!!.index)
        val targetPage1 = target.item as ReaderUiItem.Page
        assertEquals(2L, targetPage1.page.chapter.chapter.id)
        assertEquals(0, targetPage1.page.index)
    }

    @Test
    fun `resolveReanchorTarget in RTL mode falls back to last page of prev chapter at first index when Prev transition is replaced`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch2 = createChapter(2L, pageCount = 5)

        val prevTransition = ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1))

        // In RTL, items are reversed: [Ch2 pages reversed, Ch1 pages reversed]
        val rtlNewItems =
            (ch2.pages!!.reversed() + ch1.pages!!.reversed()).map { ReaderUiItem.Page(it) }

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = rtlNewItems,
                lastActiveItem = prevTransition,
                currentVisibleIndex = 0,
                isRtl = true,
                activeChapterId = 1L,
            )

        assertNotNull(target)
        // Last page of Ch1 (Page 4) is at index 5 in the combined reversed list
        assertEquals(5, target!!.index)
        val targetPage2 = target.item as ReaderUiItem.Page
        assertEquals(1L, targetPage2.page.chapter.chapter.id)
        assertEquals(4, targetPage2.page.index)
    }

    @Test
    fun `resolveReanchorTarget anchors to activeChapterId start when activeItem belongs to obsolete chapter`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch2 = createChapter(2L, pageCount = 5)

        val ch1LastPage = ch1.pages!!.last()
        val ch1ActiveItem = ReaderUiItem.Page(ch1LastPage)

        // Prepended 2 pages of ch1 + transition + ch2 pages
        val items =
            listOf(
                ReaderUiItem.Page(ch1.pages!![3]),
                ReaderUiItem.Page(ch1.pages!![4]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch2.pages!![0]),
                ReaderUiItem.Page(ch2.pages!![1]),
            )

        // Target should anchor to start of Chapter 2 (index 3), NOT index 1 (the prepended Ch1
        // page)!
        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = items,
                lastActiveItem = ch1ActiveItem,
                currentVisibleIndex = 1,
                isRtl = false,
                activeChapterId = 2L,
            )

        assertNotNull(target)
        assertEquals(3, target!!.index)
        val targetPage3 = target.item as ReaderUiItem.Page
        assertEquals(2L, targetPage3.page.chapter.chapter.id)
        assertEquals(0, targetPage3.page.index)
    }

    @Test
    fun `resolveReanchorTarget in RTL mode anchors to activeChapterId start at last index when activeItem belongs to obsolete chapter`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch2 = createChapter(2L, pageCount = 5)

        val ch1LastPage = ch1.pages!!.last()
        val ch1ActiveItem = ReaderUiItem.Page(ch1LastPage)

        // In RTL, Chapter 2 pages reversed + Transition + Chapter 1 pages reversed
        val items =
            listOf(
                ReaderUiItem.Page(ch2.pages!![1]),
                ReaderUiItem.Page(ch2.pages!![0]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch1.pages!![4]),
                ReaderUiItem.Page(ch1.pages!![3]),
            )

        // Target should anchor to start of Chapter 2 (Page 0, index 1 in RTL list)
        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = items,
                lastActiveItem = ch1ActiveItem,
                currentVisibleIndex = 3,
                isRtl = true,
                activeChapterId = 2L,
            )

        assertNotNull(target)
        assertEquals(1, target!!.index)
        val targetPage = target.item as ReaderUiItem.Page
        assertEquals(2L, targetPage.page.chapter.chapter.id)
        assertEquals(0, targetPage.page.index)
    }

    @Test
    fun `resolveReanchorTarget in RTL mode preserves reading position when next chapter is appended to front`() {
        val ch2 = createChapter(2L, pageCount = 3)
        val ch3 = createChapter(3L, pageCount = 3)

        // Initial RTL items for Ch2: [Ch2 P2, Ch2 P1, Ch2 P0]
        val initialItems = ch2.pages!!.reversed().map { ReaderUiItem.Page(it) }
        val activeItem = initialItems[2] // User reading Ch2 P0 (index 2)

        // Next chapter Ch3 appended: in RTL, next chapter is at the beginning of the list
        // [Ch3 P2, Ch3 P1, Ch3 P0, NextTrans, Ch2 P2, Ch2 P1, Ch2 P0]
        val updatedItems =
            ch3.pages!!.reversed().map { ReaderUiItem.Page(it) } +
                listOf(ReaderUiItem.Transition(ChapterTransition.Next(ch2, ch3))) +
                initialItems

        val target =
            PagerScrollAnchorResolver.resolveReanchorTarget(
                items = updatedItems,
                lastActiveItem = activeItem,
                currentVisibleIndex = 2,
                previousItems = initialItems,
                isRtl = true,
                activeChapterId = 2L,
            )

        assertNotNull(target)
        // Shifted by 3 Ch3 pages + 1 transition = index 2 + 4 = 6
        assertEquals(6, target!!.index)
        val targetPage = target.item as ReaderUiItem.Page
        assertEquals(2L, targetPage.page.chapter.chapter.id)
        assertEquals(0, targetPage.page.index)
    }

    @Test
    fun `resolveChapterBoundaryIndex returns correct boundary indices in LTR and RTL`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)

        // LTR items: [Ch1 P0 (0), Ch1 P1 (1), Ch1 P2 (2), Trans (3), Ch2 P0 (4), Ch2 P1 (5), Ch2 P2
        // (6)]
        val ltrItems =
            ch1.pages!!.map { ReaderUiItem.Page(it) } +
                listOf(ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2))) +
                ch2.pages!!.map { ReaderUiItem.Page(it) }

        // In LTR:
        // Ch2 START is at index 4
        assertEquals(
            4,
            PagerScrollAnchorResolver.resolveChapterBoundaryIndex(
                ltrItems,
                2L,
                isRtl = false,
                PagerScrollAnchorResolver.ChapterBoundary.START,
            ),
        )
        // Ch2 END is at index 6
        assertEquals(
            6,
            PagerScrollAnchorResolver.resolveChapterBoundaryIndex(
                ltrItems,
                2L,
                isRtl = false,
                PagerScrollAnchorResolver.ChapterBoundary.END,
            ),
        )

        // RTL items: [Ch2 P2 (0), Ch2 P1 (1), Ch2 P0 (2), Trans (3), Ch1 P2 (4), Ch1 P1 (5), Ch1 P0
        // (6)]
        val rtlItems =
            ch2.pages!!.reversed().map { ReaderUiItem.Page(it) } +
                listOf(ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1))) +
                ch1.pages!!.reversed().map { ReaderUiItem.Page(it) }

        // In RTL:
        // Ch2 START (page 0) is at index 2
        assertEquals(
            2,
            PagerScrollAnchorResolver.resolveChapterBoundaryIndex(
                rtlItems,
                2L,
                isRtl = true,
                PagerScrollAnchorResolver.ChapterBoundary.START,
            ),
        )
        // Ch2 END (page 2) is at index 0
        assertEquals(
            0,
            PagerScrollAnchorResolver.resolveChapterBoundaryIndex(
                rtlItems,
                2L,
                isRtl = true,
                PagerScrollAnchorResolver.ChapterBoundary.END,
            ),
        )

        // Non-existent chapter returns null
        assertNull(
            PagerScrollAnchorResolver.resolveChapterBoundaryIndex(
                rtlItems,
                999L,
                isRtl = true,
                PagerScrollAnchorResolver.ChapterBoundary.START,
            ),
        )
    }
}

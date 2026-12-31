package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.domain.CheckTallPageUseCase
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.testing.MainDispatcherExtension

class ReaderPreloadControllerTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val context = mockk<Context>(relaxed = true)
    private lateinit var testScope: TestScope
    private val checkTallPage = mockk<CheckTallPageUseCase>(relaxed = true)
    private val memoryWarmManager = mockk<MemoryCacheWarmManager>(relaxed = true)
    private val onPreloadChapter = mockk<(ReaderChapter) -> Unit>(relaxed = true)

    private lateinit var controller: ReaderPreloadControllerImpl

    @BeforeEach
    fun setUp() {
        testScope = TestScope(mainDispatcherExtension.testDispatcher)
        controller =
            ReaderPreloadControllerImpl(
                context = context,
                scope = testScope,
                memoryCacheWarmManager = memoryWarmManager,
                checkTallPage = checkTallPage,
                onRequestPreloadChapter = onPreloadChapter,
                getScreenHeight = { 2000 },
                ioDispatcher = mainDispatcherExtension.testDispatcher,
            )
    }

    @AfterEach
    fun tearDown() {
        controller.release()
    }

    private fun createChapter(id: Long, pageCount: Int): ReaderChapter {
        val dbChapter =
            Chapter.create().apply {
                this.id = id
                this.url = "/chapter/$id"
                this.name = "Chapter $id"
                this.chapter_number = id.toFloat()
            }
        val readerChapter = ReaderChapter(dbChapter)
        val mockLoader = mockk<PageLoader>(relaxed = true)
        val pages =
            (0 until pageCount).map { index ->
                ReaderPage(index = index, url = "url_$index", imageUrl = "img_$index").apply {
                    this.chapter = readerChapter
                    this.renderedHeight = 1000
                    this.status = Page.State.READY
                }
            }
        readerChapter.state = ReaderChapter.State.Loaded(pages)
        readerChapter.pageLoader = mockLoader
        return readerChapter
    }

    @Test
    fun `onPositionChanged on empty items resets state to idle and empty ranges`() {
        controller.onPositionChanged(
            currentIndex = 5,
            items = emptyList(),
            preloadAmount = 4,
            isRtl = false,
            isWebtoon = false,
        )

        val state = controller.state.value
        assertEquals(0, state.activeIndex)
        assertEquals(IntRange.EMPTY, state.windowRange)
        assertEquals(IntRange.EMPTY, state.memoryRange)
        assertTrue(state.isIdle)
    }

    @Test
    fun `resolvePagerIndices in LTR mode returns ahead window and bounds memory window to 2`() {
        val chapter = createChapter(1L, 10)
        val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

        val result =
            controller.resolvePagerIndices(
                safeStart = 2,
                items = items,
                preloadAmount = 5,
                isRtl = false,
            )

        // Preload indices should include current (2), ahead (3..7), and behind (1, 0)
        assertTrue(result.orderedIndices.contains(2))
        assertTrue(result.orderedIndices.contains(3))
        assertTrue(result.orderedIndices.contains(7))
        assertEquals(0..7, result.diskRange)

        // Memory window is strictly 2 ahead and 2 behind: 0..4
        assertTrue(result.memoryIndices.contains(2))
        assertTrue(result.memoryIndices.contains(3))
        assertTrue(result.memoryIndices.contains(4))
        assertFalse(result.memoryIndices.contains(5))
        assertEquals(0..4, result.memoryRange)
    }

    @Test
    fun `resolvePagerIndices in RTL mode returns ahead indices stepping backwards`() {
        val chapter = createChapter(1L, 10)
        val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

        val result =
            controller.resolvePagerIndices(
                safeStart = 5,
                items = items,
                preloadAmount = 3,
                isRtl = true,
            )

        // In RTL, ahead goes down (4, 3, 2), behind goes up (6, 7)
        assertTrue(result.orderedIndices.contains(5))
        assertTrue(result.orderedIndices.contains(4))
        assertTrue(result.orderedIndices.contains(3))
        assertTrue(result.orderedIndices.contains(2))
        assertEquals(2..7, result.diskRange)

        // Memory window: ahead 2 (4, 3), behind 2 (6, 7)
        assertTrue(result.memoryIndices.contains(5))
        assertTrue(result.memoryIndices.contains(4))
        assertTrue(result.memoryIndices.contains(3))
        assertFalse(result.memoryIndices.contains(2))
        assertEquals(3..7, result.memoryRange)
    }

    @Test
    fun `resolvePagerIndices counts both pages of a spread`() {
        val pages = createChapter(1L, 21).pages!!
        // The cover is alone, then (1, 2), (3, 4) and so on.
        val items =
            listOf(ReaderUiItem.Page(pages[0])) +
                pages.drop(1).chunked(2).map { ReaderUiItem.Page(it[0], it.getOrNull(1)) }

        val ltr = controller.resolvePagerIndices(0, items, preloadAmount = 6, isRtl = false)
        assertEquals(0..3, ltr.diskRange)

        val rtl =
            controller.resolvePagerIndices(
                items.lastIndex,
                items.reversed(),
                preloadAmount = 6,
                isRtl = true,
            )
        assertEquals(items.lastIndex - 3..items.lastIndex, rtl.diskRange)

        // Nothing is ahead of the last spread.
        val last = controller.resolvePagerIndices(items.lastIndex, items, 6, isRtl = false)
        assertEquals(emptyList<ReaderPage>(), last.pagesPastItems)
    }

    @Test
    fun `resolvePagerIndices loads one page more than set when the last spread needs it`() {
        val pages = createChapter(1L, 20).pages!!
        val items = pages.chunked(2).map { ReaderUiItem.Page(it[0], it[1]) }

        val result = controller.resolvePagerIndices(0, items, preloadAmount = 5, isRtl = false)

        assertEquals(0..3, result.diskRange)
    }

    @Test
    fun `resolvePagerIndices counts the halves of a split page once`() {
        val pages = createChapter(1L, 20).pages!!
        val items = pages.flatMap { page ->
            listOf(true, false).map { half ->
                ReaderUiItem.Page(InsertPage(page).apply { firstHalf = half })
            }
        }

        // One half is enough to load its page, so the window ends at the first half of page 6.
        val firstHalf = controller.resolvePagerIndices(0, items, preloadAmount = 6, isRtl = false)
        assertEquals(0..12, firstHalf.diskRange)
        // The second half of page 0 has the same pages ahead.
        val secondHalf = controller.resolvePagerIndices(1, items, preloadAmount = 6, isRtl = false)
        assertEquals(0..12, secondHalf.diskRange)
    }

    @Test
    fun `resolvePagerIndices returns empty windows for an empty list`() {
        val empty =
            ReaderPreloadControllerImpl.WindowIndices(
                orderedIndices = emptyList(),
                memoryIndices = emptySet(),
                diskRange = IntRange.EMPTY,
                memoryRange = IntRange.EMPTY,
            )

        for (isRtl in listOf(false, true)) {
            assertEquals(empty, controller.resolvePagerIndices(0, emptyList(), 6, isRtl))
        }
    }

    @Test
    fun `resolveWebtoonIndices ends the disk window at the set amount of pages`() {
        val items = createChapter(1L, 60).pages!!.map { ReaderUiItem.Page(it) }

        for (preloadAmount in listOf(4, 6, 20)) {
            val result = controller.resolveWebtoonIndices(10, items, preloadAmount)

            assertEquals(7..10 + preloadAmount, result.diskRange)
        }
    }

    @Test
    fun `resolveWebtoonIndices keeps MAX_MEMORY_PRELOAD_PAGES whole pages ahead in memory`() {
        val items = createChapter(1L, 60).pages!!.map { ReaderUiItem.Page(it) }

        for (preloadAmount in listOf(4, 6, 20)) {
            val result = controller.resolveWebtoonIndices(10, items, preloadAmount)

            assertEquals(10..14, result.memoryRange)
            assertEquals((10..14).toSet(), result.memoryIndices)
        }
    }

    @Test
    fun `resolveWebtoonIndices keeps MAX_MEMORY_PRELOAD_SLICES slices ahead in memory`() {
        val items =
            createChapter(1L, 20).pages!!.flatMap { page ->
                List(5) { slice ->
                    ReaderUiItem.SplitPage(
                        ReaderPageSplit(page = page, topOffset = slice * 1000, splitHeight = 1000),
                    )
                }
            }

        val result = controller.resolveWebtoonIndices(0, items, preloadAmount = 6)

        // One slice is enough to load its page, so the window ends at the first slice of page 6.
        assertEquals(0..30, result.diskRange)
        assertEquals(0..12, result.memoryRange)
    }

    @Test
    fun `the memory window ends inside the disk window when one page is preloaded`() {
        val items = createChapter(1L, 10).pages!!.map { ReaderUiItem.Page(it) }

        val webtoon = controller.resolveWebtoonIndices(5, items, preloadAmount = 1)
        assertEquals(2..6, webtoon.diskRange)
        assertEquals(5..6, webtoon.memoryRange)

        val ltr = controller.resolvePagerIndices(5, items, preloadAmount = 1, isRtl = false)
        assertEquals(3..6, ltr.diskRange)
        assertEquals(3..6, ltr.memoryRange)

        val rtl = controller.resolvePagerIndices(5, items, preloadAmount = 1, isRtl = true)
        assertEquals(4..7, rtl.diskRange)
        assertEquals(4..7, rtl.memoryRange)
    }

    @Test
    fun `calculateWindowStart and calculateWindowEnd count copies of a page once`() {
        val items =
            createChapter(1L, 4).pages!!.flatMap { page ->
                List(2) { ReaderUiItem.Page(InsertPage(page)) }
            }

        assertEquals(2, controller.calculateWindowEnd(0, items, pageBudget = 1))
        assertEquals(5, controller.calculateWindowStart(7, items, pageBudget = 1, minItems = 1))
    }

    @Test
    fun `onPositionChanged executes disk prefetch and warms memory cache`() = testScope.runTest {
        val chapter = createChapter(1L, 10)
        chapter.pages!!.forEach { it.status = Page.State.QUEUE }
        val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

        val loader = chapter.pageLoader!!
        coEvery { loader.loadPage(any()) } answers
            {
                val page = firstArg<ReaderPage>()
                page.status = Page.State.READY
            }

        controller.onPositionChanged(
            currentIndex = 0,
            items = items,
            preloadAmount = 4,
            isRtl = false,
            isWebtoon = false,
        )

        advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
        runCurrent()

        // Verify disk loader was called for items
        coVerify(atLeast = 1) { loader.loadPage(any()) }

        // Verify memory cache was warmed for pages within memory window
        verify(atLeast = 1) {
            memoryWarmManager.warmMemoryCache(
                key = any(),
                data = any(),
                crossfade = any(),
                onSuccess = any(),
                onError = any(),
            )
        }
    }

    private fun createQueuedChapter(id: Long, pageCount: Int): ReaderChapter =
        createChapter(id, pageCount).also { chapter ->
            chapter.pages!!.forEach { it.status = Page.State.QUEUE }
            coEvery { chapter.pageLoader!!.loadPage(any()) } answers
                {
                    firstArg<ReaderPage>().status = Page.State.READY
                }
        }

    private fun ReaderChapter.loadedPages(): List<Int> =
        pages!!.filter { it.status == Page.State.READY }.map { it.index }

    /** Shows [items] at [index] in the pager with six pages to preload, and lets them load. */
    private fun TestScope.showInPager(
        items: List<ReaderUiItem>,
        index: Int,
        isRtl: Boolean = false,
    ) {
        controller.onPositionChanged(
            currentIndex = index,
            items = items,
            preloadAmount = 6,
            isRtl = isRtl,
            isWebtoon = false,
        )
        advanceTimeBy(1_000L)
        runCurrent()
    }

    @Test
    fun `pager loads the set amount of pages past the end of a chapter`() = testScope.runTest {
        for (isRtl in listOf(false, true)) {
            val next = createQueuedChapter(2L, 20)
            // The pager has items for two pages of the next chapter.
            val pages = createChapter(1L, 10).pages!! + next.pages!!.take(2)
            val items = pages.map { ReaderUiItem.Page(it) }

            // On page 8 of 0..9, so one page of this chapter and five of the next one are ahead.
            if (isRtl) {
                showInPager(items.reversed(), items.lastIndex - 8, isRtl = true)
            } else {
                showInPager(items, 8)
            }

            assertEquals((0..4).toList(), next.loadedPages())
            controller.release()
        }
    }

    @Test
    fun `pager loads the set amount of pages past the end of a chapter with spreads`() =
        testScope.runTest {
            val next = createQueuedChapter(2L, 20)
            val pages = createChapter(1L, 10).pages!! + next.pages!!.take(2)
            val items = pages.chunked(2).map { ReaderUiItem.Page(it[0], it[1]) }

            // On pages 6 and 7 of 0..9, so two pages of this chapter are ahead.
            showInPager(items, 3)

            assertEquals((0..3).toList(), next.loadedPages())
        }

    @Test
    fun `pager keeps pages after the next two out of memory`() = testScope.runTest {
        val next = createQueuedChapter(2L, 20)
        val pages = createChapter(1L, 10).pages!! + next.pages!!.take(2)

        // The next two pages are the last page of this chapter and the first of the next one.
        showInPager(pages.map { ReaderUiItem.Page(it) }, 8)

        assertEquals((0..4).toList(), next.loadedPages())
        for (page in next.pages!!) {
            verify(exactly = if (page.index == 0) 1 else 0) {
                memoryWarmManager.warmMemoryCache(any(), page, any(), any(), any())
            }
        }
    }

    @Test
    fun `turning a page does not restart downloads past the end of a chapter`() =
        testScope.runTest {
            val next = createQueuedChapter(2L, 20)
            val loader = next.pageLoader!!
            coEvery { loader.loadPage(match { it.index >= 2 }) } coAnswers
                {
                    delay(10_000L)
                    firstArg<ReaderPage>().status = Page.State.READY
                }
            val pages = createChapter(1L, 10).pages!! + next.pages!!.take(2)
            val items = pages.map { ReaderUiItem.Page(it) }

            showInPager(items, 8)
            showInPager(items, 9)

            coVerify(exactly = 1) { loader.loadPage(next.pages!![2]) }
        }

    @Test
    fun `rapid scrubs cancel previous jobs and debounce safely`() = testScope.runTest {
        val chapter = createChapter(1L, 20)
        val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

        controller.onPositionChanged(
            currentIndex = 2,
            items = items,
            preloadAmount = 4,
            isRtl = false,
            isWebtoon = false,
        )
        advanceTimeBy(20L) // Less than debounce delay

        // Scrub jumps to page 15
        controller.onPositionChanged(
            currentIndex = 15,
            items = items,
            preloadAmount = 4,
            isRtl = false,
            isWebtoon = false,
        )
        advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
        runCurrent()

        assertEquals(15, controller.state.value.activeIndex)
    }

    @Test
    fun `failed download sets status to Error and retryPage triggers retry`() = testScope.runTest {
        val chapter = createChapter(1L, 5)
        val failingPage = chapter.pages!![0]
        failingPage.status = Page.State.ERROR

        val loader = chapter.pageLoader!!
        coEvery { loader.loadPage(failingPage) } answers { failingPage.status = Page.State.ERROR }

        val item = ReaderUiItem.Page(failingPage)
        val items = listOf(item)

        controller.onPositionChanged(
            currentIndex = 0,
            items = items,
            preloadAmount = 1,
            isRtl = false,
            isWebtoon = false,
        )
        advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
        runCurrent()

        val errorKey = controller.itemDomainKey(item)
        val status = controller.state.value.pageStatuses[errorKey]
        assertTrue(status is PreloadPageStatus.Error, "Expected Error status but got $status")

        // Now retry
        failingPage.status = Page.State.READY
        coEvery { loader.loadPage(failingPage) } answers { failingPage.status = Page.State.READY }

        controller.retryPage(item)
        runCurrent()

        coVerify(atLeast = 1) { loader.retryPage(failingPage) }
    }

    @Test
    fun `requestPreloadChapter invokes onRequestPreloadChapter callback`() {
        val chapter = createChapter(2L, 5)
        controller.requestPreloadChapter(chapter)
        verify(exactly = 1) { onPreloadChapter.invoke(chapter) }
    }

    @Test
    fun `tall page splitting invokes onPageSplit callback in webtoon mode`() = testScope.runTest {
        val chapter = createChapter(1L, 5)
        val page = chapter.pages!![0]
        val splits =
            listOf(
                ReaderPageSplit(page = page, topOffset = 0, splitHeight = 1000),
                ReaderPageSplit(page = page, topOffset = 1000, splitHeight = 1000),
            )
        every { checkTallPage.invoke(page, any(), any()) } returns splits

        var splitInvoked = false
        controller =
            ReaderPreloadControllerImpl(
                context = context,
                scope = testScope,
                memoryCacheWarmManager = memoryWarmManager,
                checkTallPage = checkTallPage,
                isSplitTallPagesEnabled = { true },
                onPageSplit = { _, _ -> splitInvoked = true },
                getScreenHeight = { 2000 },
                ioDispatcher = mainDispatcherExtension.testDispatcher,
            )

        val items = listOf(ReaderUiItem.Page(page))
        controller.onPositionChanged(
            currentIndex = 0,
            items = items,
            preloadAmount = 1,
            isRtl = false,
            isWebtoon = true,
        )

        advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
        runCurrent()

        assertTrue(splitInvoked)
    }

    @Test
    fun `tall page check finishing after split is turned off does not invoke onPageSplit`() =
        testScope.runTest {
            val chapter = createChapter(1L, 5)
            val page = chapter.pages!![0]
            val splits =
                listOf(
                    ReaderPageSplit(page = page, topOffset = 0, splitHeight = 1000),
                    ReaderPageSplit(page = page, topOffset = 1000, splitHeight = 1000),
                )
            var splitEnabled = true
            // The user turns Split tall images off while the page is still being measured.
            every { checkTallPage.invoke(page, any(), any()) } answers
                {
                    splitEnabled = false
                    splits
                }

            var splitInvoked = false
            controller =
                ReaderPreloadControllerImpl(
                    context = context,
                    scope = testScope,
                    memoryCacheWarmManager = memoryWarmManager,
                    checkTallPage = checkTallPage,
                    isSplitTallPagesEnabled = { splitEnabled },
                    onPageSplit = { _, _ -> splitInvoked = true },
                    getScreenHeight = { 2000 },
                    ioDispatcher = mainDispatcherExtension.testDispatcher,
                )

            controller.onPositionChanged(
                currentIndex = 0,
                items = listOf(ReaderUiItem.Page(page)),
                preloadAmount = 1,
                isRtl = false,
                isWebtoon = true,
            )
            advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
            runCurrent()

            assertFalse(splitInvoked)
            // The result is still cached for when the setting comes back on.
            assertEquals(splits, page.precomputedSplits)
            // The whole page is what the reader shows now, so that is what gets warmed.
            verify(exactly = 1) {
                memoryWarmManager.warmMemoryCache(
                    key = any(),
                    data = page,
                    crossfade = false,
                    onSuccess = any(),
                    onError = any(),
                )
            }
        }

    @Test
    fun `release clears all state and resets to idle`() = testScope.runTest {
        val chapter = createChapter(1L, 5)
        val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

        controller.onPositionChanged(
            currentIndex = 0,
            items = items,
            preloadAmount = 2,
            isRtl = false,
            isWebtoon = false,
        )
        advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
        runCurrent()

        controller.release()

        val state = controller.state.value
        assertTrue(state.isIdle)
        assertTrue(state.pageStatuses.isEmpty())
        verify(atLeast = 1) { memoryWarmManager.release() }
    }

    @Test
    fun `itemDomainKey generates consistent key for Page items across modes`() {
        val chapter = createChapter(10L, 2)
        val page = chapter.pages!![0]
        val item = ReaderUiItem.Page(page)

        val domainKey = controller.itemDomainKey(item)
        assertEquals("domain_page_10_0", domainKey)
    }

    @Test
    fun `in-flight downloads for pages remaining in window survive onPositionChanged cancellation`() =
        testScope.runTest {
            val chapter = createChapter(1L, 10)
            val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

            val page1 = chapter.pages!![1]
            page1.status = Page.State.LOAD_PAGE
            val loader = chapter.pageLoader!!
            coEvery { loader.loadPage(page1) } coAnswers
                {
                    kotlinx.coroutines.delay(500L)
                    page1.status = Page.State.READY
                }

            controller.onPositionChanged(
                currentIndex = 0,
                items = items,
                preloadAmount = 3,
                isRtl = false,
                isWebtoon = false,
            )
            advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
            runCurrent()

            val key1 = controller.itemDomainKey(items[1])
            val statusBefore = controller.state.value.pageStatuses[key1]
            assertTrue(
                statusBefore is PreloadPageStatus.DiskDownloading ||
                    statusBefore is PreloadPageStatus.DiskQueued,
                "Expected DiskDownloading or DiskQueued but got $statusBefore",
            )

            controller.onPositionChanged(
                currentIndex = 1,
                items = items,
                preloadAmount = 3,
                isRtl = false,
                isWebtoon = false,
            )
            advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
            runCurrent()

            advanceTimeBy(500L)
            runCurrent()

            val statusAfter = controller.state.value.pageStatuses[key1]
            assertTrue(
                statusAfter is PreloadPageStatus.DiskReady ||
                    statusAfter is PreloadPageStatus.MemoryReady ||
                    statusAfter is PreloadPageStatus.MemoryDecoding,
                "Expected DiskReady or MemoryReady after surviving re-scroll but got $statusAfter",
            )
        }

    @Test
    fun `scrolling forward and then backward re-warms memory cache for revisited pages`() =
        testScope.runTest {
            val chapter = createChapter(1L, 20)
            val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

            controller.onPositionChanged(
                currentIndex = 0,
                items = items,
                preloadAmount = 2,
                isRtl = false,
                isWebtoon = false,
            )
            advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
            runCurrent()

            val key0 = controller.itemDomainKey(items[0])
            verify(atLeast = 1) {
                memoryWarmManager.warmMemoryCache(key = key0, any(), any(), any(), any())
            }

            controller.onPositionChanged(
                currentIndex = 10,
                items = items,
                preloadAmount = 2,
                isRtl = false,
                isWebtoon = false,
            )
            advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
            runCurrent()

            io.mockk.clearMocks(memoryWarmManager, answers = false)

            controller.onPositionChanged(
                currentIndex = 0,
                items = items,
                preloadAmount = 2,
                isRtl = false,
                isWebtoon = false,
            )
            advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
            runCurrent()

            verify(atLeast = 1) {
                memoryWarmManager.warmMemoryCache(key = key0, any(), any(), any(), any())
            }
        }

    @Test
    fun `download timeout sets status to Error without deadlocking`() = testScope.runTest {
        val chapter = createChapter(1L, 5)
        val hangingPage = chapter.pages!![0]
        hangingPage.status = Page.State.LOAD_PAGE

        val loader = chapter.pageLoader!!
        coEvery { loader.loadPage(hangingPage) } answers {}

        val item = ReaderUiItem.Page(hangingPage)
        controller.onPositionChanged(
            currentIndex = 0,
            items = listOf(item),
            preloadAmount = 1,
            isRtl = false,
            isWebtoon = false,
        )
        advanceTimeBy(ReaderPreloadControllerImpl.DEBOUNCE_DELAY_MS + 10L)
        runCurrent()

        advanceTimeBy(ReaderPreloadControllerImpl.DOWNLOAD_TIMEOUT_MS + 1000L)
        runCurrent()

        val key = controller.itemDomainKey(item)
        val status = controller.state.value.pageStatuses[key]
        assertTrue(
            status is PreloadPageStatus.Error,
            "Expected Error on timeout but got $status",
        )
    }

    @Test
    fun `suspending pageLoader does not deadlock and warms memory cache when status becomes READY`() =
        testScope.runTest {
            val chapter = createChapter(1L, 5)
            val page = chapter.pages!![0]
            page.status = Page.State.QUEUE

            val loader = chapter.pageLoader!!
            coEvery { loader.loadPage(page) } coAnswers { suspendCancellableCoroutine<Nothing> {} }

            val item = ReaderUiItem.Page(page)
            controller.onPositionChanged(
                currentIndex = 0,
                items = listOf(item),
                preloadAmount = 1,
                isRtl = false,
                isWebtoon = false,
            )
            runCurrent()

            // Page is downloading
            val key = controller.itemDomainKey(item)
            val downloadingStatus = controller.state.value.pageStatuses[key]
            assertTrue(
                downloadingStatus is PreloadPageStatus.DiskDownloading ||
                    downloadingStatus is PreloadPageStatus.DiskQueued,
                "Expected DiskDownloading but got $downloadingStatus",
            )

            // Simulate download finishing in background
            page.status = Page.State.READY
            runCurrent()

            // Verify status transitioned to DiskReady or MemoryReady and memory cache was warmed
            val finalStatus = controller.state.value.pageStatuses[key]
            assertTrue(
                finalStatus is PreloadPageStatus.DiskReady ||
                    finalStatus is PreloadPageStatus.MemoryReady ||
                    finalStatus is PreloadPageStatus.MemoryDecoding,
                "Expected DiskReady or MemoryReady but got $finalStatus",
            )
            verify(atLeast = 1) {
                memoryWarmManager.warmMemoryCache(
                    key = key,
                    data = page,
                    crossfade = true,
                    onSuccess = any(),
                    onError = any(),
                )
            }
        }

    @Test
    fun `initial onPositionChanged warms memory immediately without debounce delay`() =
        testScope.runTest {
            val chapter = createChapter(1L, 5)
            val items = chapter.pages!!.map { ReaderUiItem.Page(it) }

            // Brand new controller call without advanceTimeBy(DEBOUNCE_DELAY_MS)
            controller.onPositionChanged(
                currentIndex = 0,
                items = items,
                preloadAmount = 2,
                isRtl = false,
                isWebtoon = false,
            )
            runCurrent()

            val key0 = controller.itemDomainKey(items[0])
            // Should be invoked immediately because isInitial == true bypasses debounce
            verify(atLeast = 1) {
                memoryWarmManager.warmMemoryCache(
                    key = key0,
                    data = items[0].page,
                    crossfade = any(),
                    onSuccess = any(),
                    onError = any(),
                )
            }
        }

    @Test
    fun `extra page memory cache key is retained and not cancelled by sliding window`() =
        testScope.runTest {
            val chapter = createChapter(1L, 5)
            val page = chapter.pages!![0]
            val extraPage = chapter.pages!![1]
            val doublePageItem = ReaderUiItem.Page(page = page, extraPage = extraPage)
            val items = listOf(doublePageItem)

            controller.onPositionChanged(
                currentIndex = 0,
                items = items,
                preloadAmount = 2,
                isRtl = false,
                isWebtoon = false,
            )
            runCurrent()

            val baseKey = controller.itemDomainKey(doublePageItem)
            val extraKey = "${baseKey}_extra"

            // Verify both base page and extraPage were sent to memory warming
            verify(atLeast = 1) {
                memoryWarmManager.warmMemoryCache(
                    key = baseKey,
                    data = page,
                    crossfade = any(),
                    onSuccess = any(),
                    onError = any(),
                )
            }
            verify(atLeast = 1) {
                memoryWarmManager.warmMemoryCache(
                    key = extraKey,
                    data = extraPage,
                    crossfade = any(),
                    onSuccess = any(),
                    onError = any(),
                )
            }

            // Verify cancelAllExcept was called with a set that includes extraKey
            verify { memoryWarmManager.cancelAllExcept(match { extraKey in it && baseKey in it }) }
        }
}

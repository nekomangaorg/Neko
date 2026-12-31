package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.graphics.Color
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.ui.reader.domain.BuildPagerItemsUseCase
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderNavCommand
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.model.isEquivalentTo
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPanDelegate
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ComposePagerViewerResolutionTest {

    private fun createChapter(id: Long, pageCount: Int = 5): ReaderChapter {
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

    @Test
    fun `resolveItemIndexForPage resolves target chapter page 0 correctly when previous chapter is prepended`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)

        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        // Items containing ch1 (prev chapter) + transition + ch2 (current chapter)
        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Page(ch2Pages[1]),
                ReaderUiItem.Page(ch2Pages[2]),
            )

        // When navigating to Chapter 2 Page 0, it MUST resolve to index 4, NOT index 0!
        val resolved = resolveItemIndexForPage(items = items, targetChapterId = 2L, pageIndex = 0)
        assertEquals(4, resolved)
    }

    @Test
    fun `resolveItemIndexForPage resolves paired extraPage correctly`() {
        val ch2 = createChapter(2L, pageCount = 4)
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(page = ch2Pages[0], extraPage = ch2Pages[1]),
                ReaderUiItem.Page(page = ch2Pages[2], extraPage = ch2Pages[3]),
            )

        // Page 1 is the extraPage of item 0
        val resolvedPage1 =
            resolveItemIndexForPage(items = items, targetChapterId = 2L, pageIndex = 1)
        assertEquals(0, resolvedPage1)

        // Page 3 is the extraPage of item 1
        val resolvedPage3 =
            resolveItemIndexForPage(items = items, targetChapterId = 2L, pageIndex = 3)
        assertEquals(1, resolvedPage3)
    }

    @Test
    fun `resolveItemIndexForPage resolves SplitPage items correctly`() {
        val ch2 = createChapter(2L, pageCount = 2)
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val split = ReaderPageSplit(page = ch2Pages[1], topOffset = 0, splitHeight = 500)
        val items =
            listOf(
                ReaderUiItem.Page(page = ch2Pages[0]),
                ReaderUiItem.SplitPage(split = split),
            )

        val resolved = resolveItemIndexForPage(items = items, targetChapterId = 2L, pageIndex = 1)
        assertEquals(1, resolved)
    }

    @Test
    fun `resolveItemIndexForPage returns null when target chapter is not yet present in items`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages

        // Items only contain ch1, but ViewModel requests Chapter 2 Page 0
        val items = ch1Pages.map { ReaderUiItem.Page(it) }

        val resolved = resolveItemIndexForPage(items = items, targetChapterId = 2L, pageIndex = 0)
        // Must return null to defer navigation instead of mistakenly jumping to ch1 page 0
        assertNull(resolved)
    }

    @Test
    fun `resolveItemIndexForPage returns null for empty items`() {
        val resolved =
            resolveItemIndexForPage(items = emptyList(), targetChapterId = 2L, pageIndex = 0)
        assertNull(resolved)
    }

    @Test
    fun `resolveTransitionIndexForChapter finds transition item leading to targetChapterId`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2)),
            )

        val transitionIndex = resolveTransitionIndexForChapter(items = items, targetChapterId = 2L)
        assertEquals(3, transitionIndex)
    }

    @Test
    fun `resolveTransitionIndexForChapter returns null when transition does not lead to targetChapterId`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2)),
            )

        // Target chapter 1 is 'from', not 'to'
        assertNull(resolveTransitionIndexForChapter(items = items, targetChapterId = 1L))
        // Target chapter 3 has no transition
        assertNull(resolveTransitionIndexForChapter(items = items, targetChapterId = 3L))
    }

    @Test
    fun `resolveTransitionIndexForChapter returns null when transition destination is null`() {
        val ch1 = createChapter(1L, pageCount = 2)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Transition(ChapterTransition.Next(ch1, null)),
            )

        assertNull(resolveTransitionIndexForChapter(items = items, targetChapterId = 2L))
    }

    @Test
    fun `resolveTransitionIndexForChapter returns null for empty items or non-positive target ids`() {
        assertNull(resolveTransitionIndexForChapter(items = emptyList(), targetChapterId = 2L))
        assertNull(resolveTransitionIndexForChapter(items = emptyList(), targetChapterId = null))
        assertNull(resolveTransitionIndexForChapter(items = emptyList(), targetChapterId = 0L))
        assertNull(resolveTransitionIndexForChapter(items = emptyList(), targetChapterId = -1L))
    }

    @Test
    fun `resolveItemIndexForPage returns null when target chapter exists but page index is not in chapter`() {
        val ch1 = createChapter(1L, pageCount = 15)
        val ch2 = createChapter(2L, pageCount = 3)

        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[10]), // Ch1 has page 10
                ReaderUiItem.Page(ch2Pages[0]), // Ch2 has page 0
                ReaderUiItem.Page(ch2Pages[1]), // Ch2 has page 1
                ReaderUiItem.Page(ch2Pages[2]), // Ch2 has page 2
            )

        // Target Chapter 2 Page 10 does not exist in Chapter 2, even though Chapter 1 has page 10.
        // It MUST return null, NOT navigate to Chapter 1 Page 10!
        val resolved = resolveItemIndexForPage(items = items, targetChapterId = 2L, pageIndex = 10)
        assertNull(resolved)
    }

    @Test
    fun `resolveItemIndexForPage falls back to page index match and clamping when targetChapterId is null`() {
        val ch1 = createChapter(1L, pageCount = 5)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages

        val items = ch1Pages.map { ReaderUiItem.Page(it) }

        // Matches page index across items when targetChapterId is null
        assertEquals(
            3,
            resolveItemIndexForPage(items = items, targetChapterId = null, pageIndex = 3),
        )
        // Clamps within bounds when out of range and targetChapterId is null
        assertEquals(
            4,
            resolveItemIndexForPage(items = items, targetChapterId = null, pageIndex = 99),
        )
    }

    private fun createConfig(
        activeChapterId: Long = 1L,
        animatedTransitions: Boolean = true,
        isRtl: Boolean = false,
        isVertical: Boolean = false,
        navigateToPan: Boolean = false,
    ): PagerViewerConfigUiModel {
        return PagerViewerConfigUiModel(
            activeChapterId = activeChapterId,
            animatedTransitions = animatedTransitions,
            isRtl = isRtl,
            isVertical = isVertical,
            navigateToPan = navigateToPan,
            backgroundColor = Color.Black,
        )
    }

    @Test
    fun `executeNavCommand catches CancellationException when animateScrollToPage is interrupted and returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L, animatedTransitions = true)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0
            coEvery { mockPagerState.animateScrollToPage(any(), any()) } throws
                CancellationException("Interrupted by subsequent tap")

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.ScrollToItem(itemIndex = 2, animated = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result, "Interrupted scroll animation must return true and not throw")
        }

    @Test
    fun `executeNavCommand returns false when target chapter is not yet loaded in items`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command =
                        ReaderNavCommand.ScrollToPage(
                            pageIndex = 0,
                            chapterId = 2L,
                            animated = true,
                        ),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertFalse(
                result,
                "Unresolved chapter target must return false to allow pending queueing",
            )
        }

    @Test
    fun `executeNavCommand navigates to target item successfully when chapter exists`() = runTest {
        val ch1 = createChapter(1L, pageCount = 5)
        val items = (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
        val config = createConfig(activeChapterId = 1L, animatedTransitions = false)

        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        val result =
            executeNavCommand(
                command = ReaderNavCommand.ScrollToItem(itemIndex = 3, animated = false),
                pagerState = mockPagerState,
                items = items,
                config = config,
            )

        assertTrue(result)
        coVerify { mockPagerState.scrollToPage(3) }
    }

    @Test
    fun `executeNavCommand with StepPage forward in LTR animates scroll to currentPage + 1`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.animateScrollToPage(page = 2, animationSpec = any()) }
        }

    @Test
    fun `executeNavCommand with StepPage forward in RTL animates scroll to currentPage - 1`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = true)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 3

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.animateScrollToPage(page = 2, animationSpec = any()) }
        }

    @Test
    fun `executeNavCommand with StepPage backward in LTR animates scroll to currentPage - 1`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 3

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.animateScrollToPage(page = 2, animationSpec = any()) }
        }

    @Test
    fun `executeNavCommand with StepPage backward in RTL animates scroll to currentPage + 1`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = true)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 2

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.animateScrollToPage(page = 3, animationSpec = any()) }
        }

    @Test
    fun `executeNavCommand with StepPage backward at start boundary does not scroll and returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage forward at end boundary does not scroll and returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 4 // lastIndex

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage with animatedTransitions disabled calls scrollToPage`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = false, isRtl = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.scrollToPage(2) }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
        }

    @Test
    fun `executeNavCommand with StepPage catches CancellationException when rapid tapping interrupts animation`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config =
                createConfig(activeChapterId = 1L, animatedTransitions = true, isRtl = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1
            coEvery { mockPagerState.animateScrollToPage(any(), any()) } throws
                CancellationException("Interrupted by rapid user tap")

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result, "StepPage interruption must not escape or return false")
        }

    @Test
    fun `executeNavCommand with SnapToPage calls scrollToPage when target page is found and returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.SnapToPage(pageIndex = 3, chapterId = 1L),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.scrollToPage(3) }
        }

    @Test
    fun `executeNavCommand with SnapToPage scrolls to transition when chapter is not loaded and returns false`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 2)
            val ch2 = createChapter(2L, pageCount = 2)
            val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
            val items =
                listOf(
                    ReaderUiItem.Page(ch1Pages[0]),
                    ReaderUiItem.Page(ch1Pages[1]),
                    ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2)),
                )
            val config = createConfig(activeChapterId = 1L)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.SnapToPage(pageIndex = 0, chapterId = 2L),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertFalse(
                result,
                "Must return false so pending command is preserved until chapter loads",
            )
            coVerify { mockPagerState.scrollToPage(2) }
        }

    @Test
    fun `executeNavCommand with SnapToPage returns false when neither target page nor transition exists`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.SnapToPage(pageIndex = 0, chapterId = 99L),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertFalse(result)
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with ScrollToPage animates to transition when chapter is not loaded and returns false`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 2)
            val ch2 = createChapter(2L, pageCount = 2)
            val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
            val items =
                listOf(
                    ReaderUiItem.Page(ch1Pages[0]),
                    ReaderUiItem.Page(ch1Pages[1]),
                    ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2)),
                )
            val config = createConfig(activeChapterId = 1L, animatedTransitions = true)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command =
                        ReaderNavCommand.ScrollToPage(
                            pageIndex = 0,
                            chapterId = 2L,
                            animated = true,
                        ),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertFalse(result)
            coVerify { mockPagerState.animateScrollToPage(page = 2, animationSpec = any()) }
        }

    @Test
    fun `executeNavCommand with ScrollToPage calls scrollToPage when animatedTransitions is false and returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 5)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L, animatedTransitions = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command =
                        ReaderNavCommand.ScrollToPage(
                            pageIndex = 3,
                            chapterId = 1L,
                            animated = true,
                        ),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.scrollToPage(3) }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
        }

    @Test
    fun `executeNavCommand with ScrollToItem clamps target index when out of bounds`() = runTest {
        val ch1 = createChapter(1L, pageCount = 3)
        val items = (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
        val config = createConfig(activeChapterId = 1L, animatedTransitions = false)

        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        val result =
            executeNavCommand(
                command = ReaderNavCommand.ScrollToItem(itemIndex = 10, animated = false),
                pagerState = mockPagerState,
                items = items,
                config = config,
            )

        assertTrue(result)
        coVerify { mockPagerState.scrollToPage(2) } // clamped to lastIndex 2
    }

    @Test
    fun `executeNavCommand with ScrollToItem does not scroll when already on target page`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L, animatedTransitions = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 2

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.ScrollToItem(itemIndex = 2, animated = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
        }

    @Test
    fun `executeNavCommand with ScrollByDelta returns true`() = runTest {
        val ch1 = createChapter(1L, pageCount = 3)
        val items = (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
        val config = createConfig(activeChapterId = 1L)
        val mockPagerState = mockk<PagerState>(relaxed = true)

        val result =
            executeNavCommand(
                command = ReaderNavCommand.ScrollByDelta(delta = 100f),
                pagerState = mockPagerState,
                items = items,
                config = config,
            )

        assertTrue(result)
    }

    @Test
    fun `executeNavCommand with ScrollToItem navigates to page 0 when jumping back to page one`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 20)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val config = createConfig(activeChapterId = 1L, animatedTransitions = false)

            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 5 // User was at page 5

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.ScrollToItem(itemIndex = 0, animated = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                )

            assertTrue(result)
            coVerify { mockPagerState.scrollToPage(0) }
        }

    @Test
    fun `resolveItemIndexForPage in RTL resolves target chapter page 0 correctly when previous chapter is prepended`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)

        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        // In RTL, list is reversed: [Ch2 P2, Ch2 P1, Ch2 P0, PrevTrans, Ch1 P2, Ch1 P1, Ch1 P0]
        val rtlItems =
            listOf(
                ReaderUiItem.Page(ch2Pages[2]),
                ReaderUiItem.Page(ch2Pages[1]),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[0]),
            )

        // Chapter 2 Page 0 is at index 2
        val resolvedCh2P0 =
            resolveItemIndexForPage(items = rtlItems, targetChapterId = 2L, pageIndex = 0)
        assertEquals(2, resolvedCh2P0)

        // Chapter 2 Page 2 is at index 0
        val resolvedCh2P2 =
            resolveItemIndexForPage(items = rtlItems, targetChapterId = 2L, pageIndex = 2)
        assertEquals(0, resolvedCh2P2)

        // Chapter 1 Page 0 is at index 6
        val resolvedCh1P0 =
            resolveItemIndexForPage(items = rtlItems, targetChapterId = 1L, pageIndex = 0)
        assertEquals(6, resolvedCh1P0)
    }

    @Test
    fun `executeNavCommand with SnapToPage in RTL scrolls to correct page index`() = runTest {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val rtlItems =
            listOf(
                ReaderUiItem.Page(ch2Pages[2]),
                ReaderUiItem.Page(ch2Pages[1]),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[0]),
            )
        val config = createConfig(activeChapterId = 2L, isRtl = true)

        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        // Snap to Chapter 2 Page 0 in RTL (should navigate to item index 2)
        val result =
            executeNavCommand(
                command = ReaderNavCommand.SnapToPage(pageIndex = 0, chapterId = 2L),
                pagerState = mockPagerState,
                items = rtlItems,
                config = config,
            )

        assertTrue(result)
        coVerify { mockPagerState.scrollToPage(2) }
    }

    @Test
    fun `executeNavCommand with ScrollToPage in RTL animates to correct page index`() = runTest {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val rtlItems =
            listOf(
                ReaderUiItem.Page(ch2Pages[2]),
                ReaderUiItem.Page(ch2Pages[1]),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[0]),
            )
        val config = createConfig(activeChapterId = 2L, isRtl = true, animatedTransitions = true)

        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        val result =
            executeNavCommand(
                command =
                    ReaderNavCommand.ScrollToPage(pageIndex = 0, chapterId = 2L, animated = true),
                pagerState = mockPagerState,
                items = rtlItems,
                config = config,
            )

        assertTrue(result)
        coVerify { mockPagerState.animateScrollToPage(page = 2, animationSpec = any()) }
    }

    @Test
    fun `executeNavCommand with ScrollToItem in RTL scrolls to exact item index`() = runTest {
        val ch2 = createChapter(2L, pageCount = 5)
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages
        val rtlItems = ch2Pages.reversed().map { ReaderUiItem.Page(it) }
        val config = createConfig(activeChapterId = 2L, isRtl = true, animatedTransitions = false)

        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        // User dragged slider to page 1 (which in RTL maps to item index 4)
        val result =
            executeNavCommand(
                command = ReaderNavCommand.ScrollToItem(itemIndex = 4, animated = false),
                pagerState = mockPagerState,
                items = rtlItems,
                config = config,
            )

        assertTrue(result)
        coVerify { mockPagerState.scrollToPage(4) }
    }

    @Test
    fun `executeNavCommand with StepPage in LTR pans right when navigateToPan is enabled and canPanRight returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanRight() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify { mockPanDelegate.panRight() }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage in LTR advances page when canPanRight returns false`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanRight() } returns false

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                    animatedTransitions = false,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPanDelegate.panRight() }
            coVerify { mockPagerState.scrollToPage(1) }
        }

    @Test
    fun `executeNavCommand with StepPage in RTL pans left when forward and canPanLeft returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanLeft() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    isRtl = true,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify { mockPanDelegate.panLeft() }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage in RTL pans right when backward and canPanRight returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanRight() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    isRtl = true,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify { mockPanDelegate.panRight() }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage in Vertical pans down when forward and canPanDown returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanDown() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    isVertical = true,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify { mockPanDelegate.panDown() }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage in LTR backward pans left when canPanLeft returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanLeft() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify { mockPanDelegate.panLeft() }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage in LTR backward advances to previous page when canPanLeft returns false`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanLeft() } returns false

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                    animatedTransitions = false,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 2

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPanDelegate.panLeft() }
            coVerify { mockPagerState.scrollToPage(1) }
        }

    @Test
    fun `executeNavCommand with StepPage when navigateToPan is false does not pan even if canPanRight is true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanRight() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = false,
                    animatedTransitions = false,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPanDelegate.panRight() }
            coVerify { mockPagerState.scrollToPage(1) }
        }

    @Test
    fun `executeNavCommand with StepPage when panDelegate is null advances page safely without NPE`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                    animatedTransitions = false,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = null,
                )

            assertTrue(result)
            coVerify { mockPagerState.scrollToPage(1) }
        }

    @Test
    fun `executeNavCommand with StepPage in Vertical backward pans up when canPanUp returns true`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanUp() } returns true

            val config =
                createConfig(
                    activeChapterId = 1L,
                    isVertical = true,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify { mockPanDelegate.panUp() }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
        }

    @Test
    fun `executeNavCommand with StepPage in Vertical backward moves to previous page when canPanUp returns false`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }
            val mockPanDelegate = mockk<PagerPanDelegate>(relaxed = true)
            every { mockPanDelegate.canPanUp() } returns false

            val config =
                createConfig(
                    activeChapterId = 1L,
                    isVertical = true,
                    navigateToPan = true,
                    animatedTransitions = false,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 2

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = mockPanDelegate,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPanDelegate.panUp() }
            coVerify { mockPagerState.scrollToPage(1) }
        }

    @Test
    fun `executeNavCommand with StepPage at first page backward when cannot pan does not scroll past 0`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = false),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = null,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
        }

    @Test
    fun `executeNavCommand with StepPage at last page forward when cannot pan does not scroll past lastIndex`() =
        runTest {
            val ch1 = createChapter(1L, pageCount = 3)
            val items =
                (ch1.state as ReaderChapter.State.Loaded).pages.map { ReaderUiItem.Page(it) }

            val config =
                createConfig(
                    activeChapterId = 1L,
                    navigateToPan = true,
                )
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 2

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.StepPage(forward = true),
                    pagerState = mockPagerState,
                    items = items,
                    config = config,
                    panDelegate = null,
                )

            assertTrue(result)
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
        }

    @Test
    fun `calculateDefaultPagerIndex resolves requested page in active chapter`() {
        val ch1 = createChapter(1L, pageCount = 3)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Page(ch2Pages[1]),
                ReaderUiItem.Page(ch2Pages[2]),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 2L, requestedPage = 1)
        assertEquals(5, index)
    }

    @Test
    fun `calculateDefaultPagerIndex defaults to first page of active chapter when requested page is null`() {
        val ch1 = createChapter(1L, pageCount = 2)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Page(ch2Pages[1]),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 2L, requestedPage = null)
        assertEquals(3, index)
    }

    @Test
    fun `calculateDefaultPagerIndex returns 0 for empty items`() {
        val index =
            calculateDefaultPagerIndex(
                items = emptyList(),
                currentChapterId = 1L,
                requestedPage = null,
            )
        assertEquals(0, index)
    }

    @Test
    fun `calculateDefaultPagerIndex resolves paired extraPage when requestedPage matches extraPage`() {
        val ch = createChapter(1L, pageCount = 4)
        val pages = (ch.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(page = pages[0], extraPage = pages[1]),
                ReaderUiItem.Page(page = pages[2], extraPage = pages[3]),
            )

        val indexPage1 =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = 1)
        assertEquals(0, indexPage1)

        val indexPage3 =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = 3)
        assertEquals(1, indexPage3)
    }

    @Test
    fun `calculateDefaultPagerIndex resolves SplitPage when requestedPage matches split page index`() {
        val ch = createChapter(1L, pageCount = 2)
        val pages = (ch.state as ReaderChapter.State.Loaded).pages

        val split1 = ReaderPageSplit(page = pages[1], topOffset = 0, splitHeight = 500)
        val split2 = ReaderPageSplit(page = pages[1], topOffset = 500, splitHeight = 500)

        val items =
            listOf(
                ReaderUiItem.Page(pages[0]),
                ReaderUiItem.SplitPage(split1),
                ReaderUiItem.SplitPage(split2),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = 1)
        // Resolves to first item representing page 1
        assertEquals(1, index)
    }

    @Test
    fun `calculateDefaultPagerIndex falls back to active chapter first page when requestedPage does not exist`() {
        val ch1 = createChapter(1L, pageCount = 2)
        val ch2 = createChapter(2L, pageCount = 3)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Page(ch2Pages[1]),
            )

        // Request non-existent page 99 for chapter 2 -> falls back to chapter 2's page 0 (index 3)
        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 2L, requestedPage = 99)
        assertEquals(3, index)
    }

    @Test
    fun `calculateDefaultPagerIndex falls back to first page item when currentChapterId is not present`() {
        val ch = createChapter(1L, pageCount = 2)
        val pages = (ch.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Transition(ChapterTransition.Prev(ch, null)),
                ReaderUiItem.Page(pages[0]),
                ReaderUiItem.Page(pages[1]),
            )

        // currentChapterId 999 does not exist in items -> falls back to first page item (index 1)
        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 999L, requestedPage = null)
        assertEquals(1, index)
    }

    @Test
    fun `calculateDefaultPagerIndex finds minimum page index when active chapter has non-zero start page`() {
        val ch = createChapter(1L, pageCount = 5)
        val pages = (ch.state as ReaderChapter.State.Loaded).pages

        // Chapter items starting at page 3 (pages 0, 1, 2 trimmed or missing)
        val items =
            listOf(
                ReaderUiItem.Page(pages[3]),
                ReaderUiItem.Page(pages[4]),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = null)
        assertEquals(0, index)
    }

    @Test
    fun `calculateDefaultPagerIndex handles negative requested page safely`() {
        val ch = createChapter(1L, pageCount = 3)
        val pages = (ch.state as ReaderChapter.State.Loaded).pages

        val items =
            listOf(
                ReaderUiItem.Page(pages[0]),
                ReaderUiItem.Page(pages[1]),
                ReaderUiItem.Page(pages[2]),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = -1)
        assertEquals(0, index)
    }

    @Test
    fun `calculateDefaultPagerIndex returns 0 when items contain only transitions`() {
        val ch1 = createChapter(1L, pageCount = 1)
        val ch2 = createChapter(2L, pageCount = 1)

        val items =
            listOf(
                ReaderUiItem.Transition(ChapterTransition.Prev(ch1, null)),
                ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2)),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = 1)
        assertEquals(0, index)
    }

    @Test
    fun `calculateDefaultPagerIndex resolves SplitPage when requestedPage is 0`() {
        val ch = createChapter(1L, pageCount = 2)
        val pages = (ch.state as ReaderChapter.State.Loaded).pages

        val split1 = ReaderPageSplit(page = pages[0], topOffset = 0, splitHeight = 500)
        val split2 = ReaderPageSplit(page = pages[0], topOffset = 500, splitHeight = 500)

        val items =
            listOf(
                ReaderUiItem.Transition(ChapterTransition.Prev(ch, null)),
                ReaderUiItem.SplitPage(split1),
                ReaderUiItem.SplitPage(split2),
                ReaderUiItem.Page(pages[1]),
            )

        val index =
            calculateDefaultPagerIndex(items = items, currentChapterId = 1L, requestedPage = 0)
        assertEquals(1, index)
    }

    /**
     * Paging back from chapter 2 into chapter 1. The list on screen was built while chapter 2 was
     * active; PagerViewer then rebuilt it for chapter 1 and asked for chapter 1's last page, by its
     * index in the rebuilt list.
     */
    private fun chapterSwitchLists(): Pair<List<ReaderUiItem>, List<ReaderUiItem>> {
        val ch1 = createChapter(1L, pageCount = 4)
        val ch2 = createChapter(2L, pageCount = 4)
        val ch1Pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages
        val composed =
            listOf(
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Page(ch1Pages[3]),
                ReaderUiItem.Transition(ChapterTransition.Prev(ch2, ch1)),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Page(ch2Pages[1]),
                ReaderUiItem.Page(ch2Pages[2]),
                ReaderUiItem.Page(ch2Pages[3]),
            )
        val rebuilt =
            listOf(
                ReaderUiItem.Transition(ChapterTransition.Prev(ch1, null)),
                ReaderUiItem.Page(ch1Pages[0]),
                ReaderUiItem.Page(ch1Pages[1]),
                ReaderUiItem.Page(ch1Pages[2]),
                ReaderUiItem.Page(ch1Pages[3]),
                ReaderUiItem.Transition(ChapterTransition.Next(ch1, ch2)),
                ReaderUiItem.Page(ch2Pages[0]),
                ReaderUiItem.Page(ch2Pages[1]),
            )
        return composed to rebuilt
    }

    @Test
    fun `executeNavCommand defers ScrollToItem whose index belongs to a list not yet composed`() =
        runTest {
            val (composed, rebuilt) = chapterSwitchLists()
            val config = createConfig(activeChapterId = 2L, animatedTransitions = false)
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 1

            // Index 4 is chapter 1's last page in the rebuilt list but chapter 2's second page in
            // the composed one. Scrolling there selected chapter 2 again and the reader switched
            // chapters back and forth.
            val result =
                executeNavCommand(
                    command =
                        ReaderNavCommand.ScrollToItem(
                            itemIndex = 4,
                            animated = false,
                            item = rebuilt[4],
                        ),
                    pagerState = mockPagerState,
                    items = composed,
                    config = config,
                )

            assertFalse(result)
            coVerify(exactly = 0) { mockPagerState.scrollToPage(any()) }
            coVerify(exactly = 0) { mockPagerState.animateScrollToPage(any(), any()) }
        }

    @Test
    fun `resolvePendingNavTarget resolves a deferred ScrollToItem once its list is composed`() {
        val (_, rebuilt) = chapterSwitchLists()

        val target =
            resolvePendingNavTarget(
                pending =
                    ReaderNavCommand.ScrollToItem(
                        itemIndex = 4,
                        animated = false,
                        item = rebuilt[4],
                    ),
                items = rebuilt,
                activeChapterId = 1L,
            )

        assertEquals(4, target)
    }

    @Test
    fun `resolvePendingNavTarget follows the ScrollToItem item when the list shifted`() {
        val (_, rebuilt) = chapterSwitchLists()
        // Chapter 1's previous chapter finished loading and its last two pages were prepended.
        val ch0 = createChapter(0L, pageCount = 2)
        val ch0Pages = (ch0.state as ReaderChapter.State.Loaded).pages
        val shifted =
            listOf(ReaderUiItem.Page(ch0Pages[0]), ReaderUiItem.Page(ch0Pages[1])) + rebuilt.drop(1)

        val target =
            resolvePendingNavTarget(
                pending =
                    ReaderNavCommand.ScrollToItem(
                        itemIndex = 4,
                        animated = false,
                        item = rebuilt[4],
                    ),
                items = shifted,
                activeChapterId = 1L,
            )

        assertTrue(shifted[5].isEquivalentTo(rebuilt[4]))
        assertEquals(5, target)
    }

    @Test
    fun `resolvePendingNavTarget waits when the item is only another chapter's preview`() {
        val (composed, rebuilt) = chapterSwitchLists()

        // Chapter 1's last page sits at index 1 of the composed list as a preview of the previous
        // chapter. Landing there would select chapter 1 from chapter 2's list again.
        val target =
            resolvePendingNavTarget(
                pending =
                    ReaderNavCommand.ScrollToItem(
                        itemIndex = 4,
                        animated = false,
                        item = rebuilt[4],
                    ),
                items = composed,
                activeChapterId = 2L,
            )

        assertTrue(composed[1].isEquivalentTo(rebuilt[4]))
        assertNull(target)
    }

    @Test
    fun `resolvePendingNavTarget waits on another chapter's preview when that chapter has no id`() {
        val noId = createChapter(1L, pageCount = 4).apply { chapter.id = null }
        val noIdPages = (noId.state as ReaderChapter.State.Loaded).pages
        val ch2 = createChapter(2L, pageCount = 4)
        val ch2Pages = (ch2.state as ReaderChapter.State.Loaded).pages
        val composed =
            listOf(ReaderUiItem.Page(noIdPages[2]), ReaderUiItem.Page(noIdPages[3])) +
                ch2Pages.map { ReaderUiItem.Page(it) }

        val target =
            resolvePendingNavTarget(
                pending =
                    ReaderNavCommand.ScrollToItem(
                        itemIndex = 4,
                        animated = false,
                        item = ReaderUiItem.Page(noIdPages[3]),
                    ),
                items = composed,
                activeChapterId = 2L,
            )

        assertNull(target)
    }

    @Test
    fun `executeNavCommand follows the ScrollToItem item when the list shifted`() = runTest {
        val (_, rebuilt) = chapterSwitchLists()
        val ch0 = createChapter(0L, pageCount = 2)
        val ch0Pages = (ch0.state as ReaderChapter.State.Loaded).pages
        val shifted =
            listOf(ReaderUiItem.Page(ch0Pages[0]), ReaderUiItem.Page(ch0Pages[1])) + rebuilt.drop(1)
        val config = createConfig(activeChapterId = 1L, animatedTransitions = false)
        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        val result =
            executeNavCommand(
                command =
                    ReaderNavCommand.ScrollToItem(
                        itemIndex = 4,
                        animated = false,
                        item = rebuilt[4],
                    ),
                pagerState = mockPagerState,
                items = shifted,
                config = config,
            )

        assertTrue(result)
        coVerify(exactly = 1) { mockPagerState.scrollToPage(5) }
    }

    @Test
    fun `executeNavCommand follows a transition card when the list shifted`() = runTest {
        val (_, rebuilt) = chapterSwitchLists()
        val ch0 = createChapter(0L, pageCount = 2)
        val ch0Pages = (ch0.state as ReaderChapter.State.Loaded).pages
        val shifted =
            listOf(ReaderUiItem.Page(ch0Pages[0]), ReaderUiItem.Page(ch0Pages[1])) + rebuilt.drop(1)
        val config = createConfig(activeChapterId = 1L, animatedTransitions = false)
        val mockPagerState = mockk<PagerState>(relaxed = true)
        every { mockPagerState.currentPage } returns 0

        val result =
            executeNavCommand(
                command =
                    ReaderNavCommand.ScrollToItem(
                        itemIndex = 5,
                        animated = false,
                        item = rebuilt[5],
                    ),
                pagerState = mockPagerState,
                items = shifted,
                config = config,
            )

        assertTrue(result)
        coVerify(exactly = 1) { mockPagerState.scrollToPage(6) }
    }

    @Test
    fun `executeNavCommand defers ScrollToItem without an item while the list is empty`() =
        runTest {
            val config = createConfig(activeChapterId = 1L, animatedTransitions = false)
            val mockPagerState = mockk<PagerState>(relaxed = true)
            every { mockPagerState.currentPage } returns 0

            val result =
                executeNavCommand(
                    command = ReaderNavCommand.ScrollToItem(itemIndex = 2, animated = false),
                    pagerState = mockPagerState,
                    items = emptyList(),
                    config = config,
                )

            assertFalse(result)
        }

    @Test
    fun `PagerLayoutSyncAnchor moves to the page it showed when double pages become single pages`() {
        val ch1 = createChapter(1L, pageCount = 20)
        val pages = (ch1.state as ReaderChapter.State.Loaded).pages
        val doubleItems = pages.chunked(2).map { ReaderUiItem.Page(it[0], it[1]) }
        val singleItems = pages.map { ReaderUiItem.Page(it) }
        // The pager shows pages 12 and 13 at index 6, and index 6 of the single pages is page 6
        val anchor =
            PagerLayoutSyncAnchor(
                lastProcessedItems = doubleItems,
                lastProcessedChapterId = 1L,
                lastActiveItem = doubleItems[6],
            )

        anchor.markProcessed(singleItems, createConfig())
        val target = anchor.reanchorTarget(currentPage = 6, isRtl = false, activeChapterId = 1L)

        assertEquals(12, target?.index)
    }

    /** The pager items for [pages] in the layout of [config]. */
    private fun buildItems(
        pages: List<ReaderPage>,
        config: PagerViewerConfigUiModel,
    ): List<ReaderUiItem> =
        BuildPagerItemsUseCase()
            .joinItems(
                items = pages.map { ReaderUiItem.Page(it) },
                doublePages = config.doublePages,
                splitPages = false,
                shiftDoublePage = config.shiftDoublePage,
                isRtl = config.isRtl,
            )

    /** Replaces the items as ComposePagerViewer does and returns the pages the pager then shows. */
    private fun PagerLayoutSyncAnchor.pagesAfter(
        items: List<ReaderUiItem>,
        config: PagerViewerConfigUiModel,
    ): List<Int> {
        val currentPage = lastProcessedItems.indexOf(lastActiveItem)
        markProcessed(items, config)
        val target = reanchorTarget(currentPage, config.isRtl, config.activeChapterId)
        val shown = items[target?.index ?: currentPage] as ReaderUiItem.Page
        lastActiveItem = shown
        return listOfNotNull(shown.page, shown.extraPage).map { it.index }
    }

    @Test
    fun `PagerLayoutSyncAnchor returns to the same spread when the shift is turned on and off`() {
        val previousPages = createChapter(2L, pageCount = 2).pages!!
        val pages = createChapter(1L, pageCount = 20).pages!!
        listOf(false, true).forEach { isRtl ->
            val single = createConfig(isRtl = isRtl)
            val paired = single.copy(doublePages = true)
            val shifted = paired.copy(shiftDoublePage = true)
            val singleItems = buildItems(previousPages + pages, single)
            val pairedItems = buildItems(previousPages + pages, paired)
            val shiftedItems = buildItems(previousPages + pages, shifted)
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = pairedItems,
                    lastProcessedChapterId = 1L,
                    lastActiveItem = ReaderUiItem.Page(pages[8], pages[9]),
                )

            assertEquals(listOf(7, 8), anchor.pagesAfter(shiftedItems, shifted))
            assertEquals(listOf(8, 9), anchor.pagesAfter(pairedItems, paired))
            // The next change follows the first page again
            assertEquals(listOf(8), anchor.pagesAfter(singleItems, single))
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor keeps the spread's first page when shifted double pages become single pages`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        listOf(false, true).forEach { isRtl ->
            val single = createConfig(isRtl = isRtl)
            val shifted = single.copy(doublePages = true, shiftDoublePage = true)
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = buildItems(pages, shifted),
                    lastProcessedChapterId = 1L,
                    lastActiveItem = ReaderUiItem.Page(pages[7], pages[8]),
                    isShifted = true,
                )

            assertEquals(listOf(7), anchor.pagesAfter(buildItems(pages, single), single))
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor keeps the spread's first page when its second page turns out wide`() {
        listOf(false, true).forEach { isRtl ->
            listOf(false, true).forEach { isShifted ->
                val pages = createChapter(1L, pageCount = 20).pages!!
                val config =
                    createConfig(isRtl = isRtl)
                        .copy(doublePages = true, shiftDoublePage = isShifted)
                val firstPage = if (isShifted) 7 else 8
                val anchor =
                    PagerLayoutSyncAnchor(
                        lastProcessedItems = buildItems(pages, config),
                        lastProcessedChapterId = 1L,
                        lastActiveItem = ReaderUiItem.Page(pages[firstPage], pages[firstPage + 1]),
                        isShifted = isShifted,
                    )

                pages[firstPage + 1].fullPage = true

                assertEquals(
                    listOf(firstPage),
                    anchor.pagesAfter(buildItems(pages, config), config),
                )
            }
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor fallback returns from the spread's second page to its first page`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        listOf(false, true).forEach { isRtl ->
            val single = createConfig(isRtl = isRtl)
            val singleItems = buildItems(pages, single)
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = buildItems(pages, single.copy(doublePages = true)),
                    lastProcessedChapterId = 1L,
                    lastActiveItem = ReaderUiItem.Page(pages[18], pages[19]),
                )

            anchor.markProcessed(singleItems, single)
            val target =
                anchor.fallbackTarget(
                    currentPage = singleItems.indexOf(ReaderUiItem.Page(pages[19])),
                    isRtl = isRtl,
                    activeChapterId = 1L,
                )

            assertEquals(ReaderUiItem.Page(pages[18]), target?.item)
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor fallback stays on the next chapter's page the reader turned to`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        val nextPages = createChapter(2L, pageCount = 2).pages!!
        listOf(false, true).forEach { isRtl ->
            val config = createConfig(activeChapterId = 1L, isRtl = isRtl)
            val newItems = buildItems(pages + nextPages, config)
            val nextPage = ReaderUiItem.Page(nextPages[0])
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = buildItems(pages + nextPages, config),
                    lastProcessedChapterId = 1L,
                    lastActiveItem = ReaderUiItem.Page(pages[19]),
                )

            // The list changes as the pager turns, and chapter 1 is still the active one
            anchor.markProcessed(newItems, config)
            anchor.lastActiveItem = nextPage

            assertNull(
                anchor.fallbackTarget(
                    currentPage = newItems.indexOf(nextPage),
                    isRtl = isRtl,
                    activeChapterId = 1L,
                ),
            )
        }
    }

    /** [pages] as double pages, then the card to [next] and the first two pages of [next]. */
    private fun itemsWithNextPreview(
        pages: List<ReaderPage>,
        next: ReaderChapter,
        isRtl: Boolean,
    ): List<ReaderUiItem> =
        BuildPagerItemsUseCase()
            .joinItems(
                items =
                    pages.map { ReaderUiItem.Page(it) } +
                        ReaderUiItem.Transition(ChapterTransition.Next(pages[0].chapter, next)) +
                        next.pages!!.take(2).map { ReaderUiItem.Page(it) },
                doublePages = true,
                splitPages = false,
                shiftDoublePage = false,
                isRtl = isRtl,
            )

    @Test
    fun `PagerLayoutSyncAnchor keeps a page turn when the next chapter's first page turns out wide`() {
        listOf(false, true).forEach { isRtl ->
            val pages = createChapter(1L, pageCount = 20).pages!!
            val next = createChapter(2L, pageCount = 4)
            val oldItems = itemsWithNextPreview(pages, next, isRtl)
            val leaving = ReaderUiItem.Page(pages[16], pages[17])
            val turningTo = ReaderUiItem.Page(pages[18], pages[19])
            // The pager shows the page it leaves, then the page it turns to. lastActiveItem still
            // names the page it leaves.
            listOf(leaving, turningTo).forEach { shown ->
                val anchor =
                    PagerLayoutSyncAnchor(
                        lastProcessedItems = oldItems,
                        lastProcessedChapterId = 1L,
                        lastActiveItem = leaving,
                    )

                next.pages!!.first().fullPage = true
                anchor.markProcessed(
                    itemsWithNextPreview(pages, next, isRtl),
                    createConfig(isRtl = isRtl).copy(doublePages = true),
                )

                assertTrue(
                    anchor.pagerKeepsScroll(
                        currentPage = oldItems.indexOf(shown),
                        isScrollInProgress = true,
                    ),
                )
            }
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor re-anchors a list change when no scroll runs`() {
        val pages = createChapter(1L, pageCount = 20).pages!!
        val next = createChapter(2L, pageCount = 4)
        val oldItems = itemsWithNextPreview(pages, next, isRtl = true)
        val anchor =
            PagerLayoutSyncAnchor(
                lastProcessedItems = oldItems,
                lastProcessedChapterId = 1L,
                lastActiveItem = ReaderUiItem.Page(pages[18], pages[19]),
            )
        val currentPage = oldItems.indexOf(ReaderUiItem.Page(pages[18], pages[19]))
        assertTrue(currentPage >= 0)

        next.pages!!.first().fullPage = true
        anchor.markProcessed(
            itemsWithNextPreview(pages, next, isRtl = true),
            createConfig(isRtl = true).copy(doublePages = true),
        )

        assertFalse(anchor.pagerKeepsScroll(currentPage = currentPage, isScrollInProgress = false))
    }

    @Test
    fun `PagerLayoutSyncAnchor re-anchors a page turn to the page it turns to when that spread breaks up`() {
        listOf(false, true).forEach { isRtl ->
            val pages = createChapter(1L, pageCount = 20).pages!!
            val next = createChapter(2L, pageCount = 4)
            val oldItems = itemsWithNextPreview(pages, next, isRtl)
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = oldItems,
                    lastProcessedChapterId = 1L,
                    lastActiveItem = ReaderUiItem.Page(pages[16], pages[17]),
                )
            val currentPage = oldItems.indexOf(ReaderUiItem.Page(pages[18], pages[19]))
            assertTrue(currentPage >= 0)

            // The pager is past half of the turn. The spread it turns to breaks up, so the pager
            // cannot find that spread by its key. lastActiveItem still names the spread it leaves.
            pages[19].fullPage = true
            val newItems = itemsWithNextPreview(pages, next, isRtl)
            anchor.markProcessed(newItems, createConfig(isRtl = isRtl).copy(doublePages = true))

            assertFalse(
                anchor.pagerKeepsScroll(currentPage = currentPage, isScrollInProgress = true),
            )
            val target = anchor.reanchorTarget(currentPage, isRtl = isRtl, activeChapterId = 1L)
            assertEquals(ReaderUiItem.Page(pages[18]), newItems[target?.index ?: currentPage])
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor stays in the active chapter when a turn into the next chapter re-anchors`() {
        listOf(false, true).forEach { isRtl ->
            val pages = createChapter(1L, pageCount = 20).pages!!
            val next = createChapter(2L, pageCount = 4)
            val oldItems = itemsWithNextPreview(pages, next, isRtl)
            val card = oldItems.first { it is ReaderUiItem.Transition }
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = oldItems,
                    lastProcessedChapterId = 1L,
                    lastActiveItem = card,
                )
            val currentPage = oldItems.indexOf(ReaderUiItem.Page(next.pages!![0], next.pages!![1]))
            assertTrue(currentPage >= 0)

            // The pager turns from the card to the next chapter's first spread, which breaks up.
            // That spread is not in the active chapter, so the re-anchor does not follow it.
            next.pages!!.first().fullPage = true
            val newItems = itemsWithNextPreview(pages, next, isRtl)
            anchor.markProcessed(newItems, createConfig(isRtl = isRtl).copy(doublePages = true))

            assertFalse(
                anchor.pagerKeepsScroll(currentPage = currentPage, isScrollInProgress = true),
            )
            val target = anchor.reanchorTarget(currentPage, isRtl = isRtl, activeChapterId = 1L)
            assertEquals(card.key("pager"), newItems[target?.index ?: currentPage].key("pager"))
        }
    }

    @Test
    fun `PagerLayoutSyncAnchor goes on to the next chapter when its pages replace the card a turn moves to`() {
        listOf(false, true).forEach { isRtl ->
            val current = createChapter(1L, pageCount = 20)
            val pages = current.pages!!
            val next = createChapter(2L, pageCount = 4)
            val nextPages = next.pages!!
            next.state = ReaderChapter.State.Loading
            fun pagerItems() =
                BuildPagerItemsUseCase()(
                    chapters = ViewerChapters(current, prevChapter = null, nextChapter = next),
                    doublePages = true,
                    splitPages = false,
                    shiftDoublePage = false,
                    isRtl = isRtl,
                )
            val oldItems = pagerItems()
            val card = oldItems.first {
                it is ReaderUiItem.Transition && it.transition is ChapterTransition.Next
            }
            val anchor =
                PagerLayoutSyncAnchor(
                    lastProcessedItems = oldItems,
                    lastProcessedChapterId = 1L,
                    lastActiveItem = ReaderUiItem.Page(pages[18], pages[19]),
                )
            val currentPage = oldItems.indexOf(card)
            assertTrue(currentPage >= 0)

            // The pager is past half of the turn to the card. The next chapter loads, and without
            // "Always show chapter transition" its pages replace the card. The pager cannot find
            // the card by its key.
            next.state = ReaderChapter.State.Loaded(nextPages)
            val newItems = pagerItems()
            anchor.markProcessed(newItems, createConfig(isRtl = isRtl).copy(doublePages = true))

            assertFalse(
                anchor.pagerKeepsScroll(currentPage = currentPage, isScrollInProgress = true),
            )
            val target = anchor.reanchorTarget(currentPage, isRtl = isRtl, activeChapterId = 1L)
            assertEquals(
                ReaderUiItem.Page(nextPages[0], nextPages[1]),
                newItems[target?.index ?: currentPage],
            )
        }
    }
}

package org.nekomanga.presentation.screens.feed

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.online.HttpSource
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedItem
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.feed.FeedScreenType
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.SimpleManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/** The entries that the Feed shows, with a repository that keeps its chapters in memory. */
@ExtendWith(InjektResetExtension::class)
class FeedViewModelListsTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private val repository = FakeFeedRepository()

    private val feedViewType = InMemoryPreference("feed_view_type", FeedScreenType.Updates)
    private val historyGrouping = InMemoryPreference("history_grouping", FeedHistoryGroup.No)
    private val sortFetchedTime = InMemoryPreference("sort_fetched_time", false)
    private val downloadStatus = MutableSharedFlow<Download>()

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        FeedViewModel.onLowMemory()

        val preferences = mockk<PreferencesHelper>()
        every { preferences.feedViewType() } returns feedViewType
        every { preferences.historyChapterGrouping() } returns historyGrouping
        every { preferences.sortFetchedTime() } returns sortFetchedTime
        every { preferences.feedViewOutlineCards() } returns off()
        every { preferences.groupChaptersUpdates() } returns off()
        every { preferences.downloadOnlyOverUnmetered() } returns off()
        every { preferences.swipeRefreshFeedScreen() } returns off()
        every { preferences.useVividColorHeaders() } returns off()
        every { preferences.removeAfterMarkedAsRead() } returns off()

        val libraryPreferences = mockk<LibraryPreferences>()
        every { libraryPreferences.outlineOnCovers() } returns off()
        val mangaDetailsPreferences = mockk<MangaDetailsPreferences>()
        every { mangaDetailsPreferences.dynamicCovers() } returns off()
        val securityPreferences = mockk<SecurityPreferences>()
        every { securityPreferences.incognitoMode() } returns off()

        val downloadManager = mockk<DownloadManager>()
        every { downloadManager.queueState } returns MutableStateFlow(emptyList())
        every { downloadManager.isDownloaderRunning } returns MutableStateFlow(false)
        every { downloadManager.networkStateFlow() } returns MutableSharedFlow()
        every { downloadManager.statusFlow() } returns downloadStatus
        every { downloadManager.progressFlow() } returns MutableSharedFlow()

        Injekt.addSingleton(preferences)
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(mangaDetailsPreferences)
        Injekt.addSingleton(securityPreferences)
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton<FeedRepository>(repository)
    }

    @AfterEach
    fun tearDown() {
        FeedViewModel.onLowMemory()
        unmockkStatic(Dispatchers::class)
    }

    @Test
    fun `given sort by fetched time is off when Updates opens then the newest upload is first`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 1, mangaId = 1, uploaded = 1, fetched = 2),
                    StoredChapter(id = 2, mangaId = 2, uploaded = 2, fetched = 1),
                )

            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.updatesScreenPagingState.value.updatesSortedByFetch shouldBe false
            viewModel.updates() shouldContainExactly listOf(2L, 1L)
        }

    @Test
    fun `given sort by fetched time is on when Updates opens then the newest fetch is first`() =
        runTest {
            sortFetchedTime.set(true)
            repository.chapters +=
                listOf(
                    StoredChapter(id = 1, mangaId = 1, uploaded = 1, fetched = 2),
                    StoredChapter(id = 2, mangaId = 2, uploaded = 2, fetched = 1),
                )

            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.updatesScreenPagingState.value.updatesSortedByFetch shouldBe true
            viewModel.updates() shouldContainExactly listOf(1L, 2L)
        }

    @Test
    fun `given two entries of a manga when the chapter of the second is removed then the first stays`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, lastRead = 4),
                    StoredChapter(id = 21, mangaId = 2, lastRead = 3),
                    StoredChapter(id = 12, mangaId = 1, lastRead = 2),
                    StoredChapter(id = 31, mangaId = 3, lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)

            viewModel.removeFromHistory(chapterId = 12)
            advanceUntilIdle()

            viewModel.history() shouldContainExactly listOf(listOf(11L), listOf(21L), listOf(31L))
        }

    @Test
    fun `given a manga read on two days when a chapter of the older day is removed then it is gone`() =
        runTest {
            historyGrouping.set(FeedHistoryGroup.Day)
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, lastRead = 2 * DAY + 2),
                    StoredChapter(id = 12, mangaId = 1, lastRead = 2 * DAY + 1),
                    StoredChapter(id = 13, mangaId = 1, lastRead = DAY + 2),
                    StoredChapter(id = 14, mangaId = 1, lastRead = DAY + 1),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.history() shouldContainExactly listOf(listOf(11L, 12L), listOf(13L, 14L))

            viewModel.removeFromHistory(chapterId = 13)
            advanceUntilIdle()

            viewModel.history() shouldContainExactly listOf(listOf(11L, 12L), listOf(14L))
        }

    @Test
    fun `given history by series when the latest chapter is removed then the series moves down`() =
        runTest {
            historyGrouping.set(FeedHistoryGroup.Series)
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, lastRead = 4),
                    StoredChapter(id = 21, mangaId = 2, lastRead = 3),
                    StoredChapter(id = 12, mangaId = 1, lastRead = 2),
                    StoredChapter(id = 13, mangaId = 1, lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.search("Manga")
            advanceUntilIdle()

            viewModel.removeFromHistory(chapterId = 11)
            advanceUntilIdle()

            viewModel.history() shouldContainExactly listOf(listOf(21L), listOf(12L, 13L))
            viewModel.historySearch() shouldContainExactly listOf(listOf(21L), listOf(12L, 13L))
        }

    @Test
    fun `given chapters were removed when the next page loads then no entry is left out`() =
        runTest {
            repository.chapters += historyOf(40)
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.removeFromHistory(chapterId = 2)
            advanceUntilIdle()
            viewModel.removeFromHistory(chapterId = 5)
            advanceUntilIdle()
            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.history().flatten() shouldContainExactly (1L..40L) - setOf(2L, 5L)
        }

    @Test
    fun `given a history search when a chapter is removed then it is gone before the refresh`() =
        runTest {
            historyGrouping.set(FeedHistoryGroup.Series)
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, lastRead = 3),
                    StoredChapter(id = 12, mangaId = 1, lastRead = 2),
                    StoredChapter(id = 21, mangaId = 2, lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.search("Manga")
            advanceUntilIdle()

            viewModel.removeFromHistory(chapterId = 12)
            advanceTimeBy(LOAD_TIME / 2)
            viewModel.history() shouldContainExactly listOf(listOf(11L), listOf(21L))
            viewModel.historySearch() shouldContainExactly listOf(listOf(11L), listOf(21L))

            viewModel.removeFromHistory(chapterId = 11)
            advanceTimeBy(LOAD_TIME / 2)
            viewModel.history() shouldContainExactly listOf(listOf(21L))
            viewModel.historySearch() shouldContainExactly listOf(listOf(21L))
        }

    @Test
    fun `given a manga fills the loaded history when it is removed then the other manga show`() =
        runTest {
            repository.chapters +=
                (1L..20L).map { id -> StoredChapter(id = id, mangaId = 1, lastRead = 100 - id) }
            repository.chapters += StoredChapter(id = 21, mangaId = 2, lastRead = 1)
            val viewModel = openFeed(FeedScreenType.History)

            viewModel.deleteAllHistory(viewModel.historyScreenPagingState.value.entryWith(1))
            advanceTimeBy(LOAD_TIME / 2)
            viewModel.history().shouldBeEmpty()
            advanceUntilIdle()

            viewModel.history() shouldContainExactly listOf(listOf(21L))
        }

    @Test
    fun `given no history when the first chapter is read then it shows after the Feed resumes`() =
        runTest {
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.history().shouldBeEmpty()

            repository.chapters += StoredChapter(id = 11, mangaId = 1, lastRead = 1)
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            viewModel.history() shouldContainExactly listOf(listOf(11L))
        }

    @Test
    fun `given the Feed closed without history when it opens again then it shows what was read`() =
        runTest {
            openFeed(FeedScreenType.History).saveItems()

            repository.chapters += historyOf(20)
            val viewModel = openFeed(FeedScreenType.History)

            viewModel.history().flatten() shouldContainExactly (1L..15L).toList()
        }

    @Test
    fun `given the Feed closed without updates when it opens again then it shows the new ones`() =
        runTest {
            openFeed(FeedScreenType.Updates).saveItems()

            repository.chapters += updates(250)
            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.updates() shouldContainExactly (1L..200L).toList()
        }

    @Test
    fun `given the Feed closed with loaded lists when it opens again then it shows and refreshes them`() =
        runTest {
            repository.chapters += updates(450).map { it.copy(lastRead = it.uploaded) }
            val closed = openFeed(FeedScreenType.History)
            closed.switchViewType(FeedScreenType.Updates)
            advanceUntilIdle()
            closed.loadNextPage()
            advanceUntilIdle()
            closed.saveItems()

            repository.chapters +=
                StoredChapter(id = 1000, mangaId = 1000, uploaded = 1000, lastRead = 1000)
            val viewModel = startFeed(FeedScreenType.Summary)
            viewModel.updates() shouldContainExactly (1L..400L).toList()
            viewModel.history().flatten() shouldContainExactly (1L..15L).toList()

            advanceUntilIdle()
            viewModel.updates() shouldContainExactly listOf(1000L) + (1L..399L)
            viewModel.history().flatten() shouldContainExactly listOf(1000L) + (1L..14L)
        }

    @Test
    fun `given a history search when a chapter is removed then it leaves the results`() = runTest {
        repository.chapters +=
            listOf(
                StoredChapter(id = 11, mangaId = 1, title = "One", lastRead = 3),
                StoredChapter(id = 12, mangaId = 1, title = "One", lastRead = 2),
                StoredChapter(id = 21, mangaId = 2, title = "Two", lastRead = 1),
            )
        val viewModel = openFeed(FeedScreenType.History)
        viewModel.search("One")
        advanceUntilIdle()

        viewModel.removeFromHistory(chapterId = 12)
        advanceUntilIdle()

        viewModel.historySearch() shouldContainExactly listOf(listOf(11L))
        viewModel.history() shouldContainExactly listOf(listOf(11L), listOf(21L))
    }

    @Test
    fun `given a history search when a manga is removed then it leaves the results`() = runTest {
        repository.chapters +=
            listOf(
                StoredChapter(id = 11, mangaId = 1, title = "One", lastRead = 3),
                StoredChapter(id = 12, mangaId = 1, title = "One", lastRead = 2),
                StoredChapter(id = 21, mangaId = 2, title = "One more", lastRead = 1),
            )
        val viewModel = openFeed(FeedScreenType.History)
        viewModel.search("One")
        advanceUntilIdle()

        viewModel.deleteAllHistory(viewModel.historyScreenPagingState.value.entryWith(12))
        advanceUntilIdle()

        viewModel.historySearch() shouldContainExactly listOf(listOf(21L))
        viewModel.history() shouldContainExactly listOf(listOf(21L))
    }

    @Test
    fun `given entries when a search has no match then no entry is shown`() = runTest {
        repository.chapters += StoredChapter(id = 11, mangaId = 1, uploaded = 1, lastRead = 1)
        val viewModel = openFeed(FeedScreenType.History)
        viewModel.search("Nothing")
        advanceUntilIdle()
        viewModel.shownHistory().shouldBeEmpty()
        viewModel.historyScreenPagingState.value.shownHasMoreResults shouldBe false

        viewModel.switchViewType(FeedScreenType.Updates)
        advanceUntilIdle()
        viewModel.shownUpdates() shouldContainExactly listOf(11L)
        viewModel.search("Nothing")
        advanceUntilIdle()
        viewModel.shownUpdates().shouldBeEmpty()
        viewModel.updatesScreenPagingState.value.shownHasMoreResults shouldBe false

        viewModel.search("")
        advanceUntilIdle()
        viewModel.shownUpdates() shouldContainExactly listOf(11L)
    }

    @Test
    fun `given a search with many results when the Feed resumes then it keeps them all`() =
        runTest {
            repository.chapters += historyOf(60)
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.search("Manga")
            advanceUntilIdle()

            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            viewModel.shownHistory().flatten() shouldContainExactly (1L..60L).toList()
        }

    @Test
    fun `given a new search is running when the Feed resumes then the new one is shown`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, title = "One", lastRead = 2),
                    StoredChapter(id = 21, mangaId = 2, title = "Two", lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.search("One")
            advanceUntilIdle()
            viewModel.updateMangaForChanges()
            advanceTimeBy(REFRESH_DELAY - LOAD_TIME / 2)

            viewModel.search("Two")
            advanceUntilIdle()

            viewModel.shownHistory() shouldContainExactly listOf(listOf(21L))
        }

    @Test
    fun `given a history search when the grouping changes then the results are grouped again`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 12, mangaId = 1, title = "One", lastRead = 2),
                    StoredChapter(id = 11, mangaId = 1, title = "One", lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.search("One")
            advanceUntilIdle()

            viewModel.toggleGroupHistoryType(FeedHistoryGroup.Series)
            advanceUntilIdle()

            viewModel.shownHistory() shouldContainExactly listOf(listOf(12L, 11L))
        }

    @Test
    fun `given an updates search when the sort order changes then the results are sorted again`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 1, mangaId = 1, title = "One", uploaded = 1, fetched = 2),
                    StoredChapter(id = 2, mangaId = 1, title = "One", uploaded = 2, fetched = 1),
                    StoredChapter(id = 3, mangaId = 3, title = "Two", uploaded = 3, fetched = 3),
                )
            val viewModel = openFeed(FeedScreenType.Updates)
            viewModel.search("One")
            advanceUntilIdle()

            viewModel.toggleUploadsSortOrder()
            advanceUntilIdle()

            viewModel.shownUpdates() shouldContainExactly listOf(1L, 2L)
        }

    @Test
    fun `given two updates of a manga when the older chapter downloads then its row shows it`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 12, mangaId = 1, uploaded = 2, lastRead = 2),
                    StoredChapter(id = 11, mangaId = 1, uploaded = 1, lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.switchViewType(FeedScreenType.Updates)
            advanceUntilIdle()

            downloadStatus.emit(download(chapterId = 11, mangaId = 1))
            advanceUntilIdle()

            val expected =
                listOf(12L to Download.State.NOT_DOWNLOADED, 11L to Download.State.DOWNLOADING)
            viewModel.updatesScreenPagingState.value.updatesFeedMangaList
                .flatMap { it.chapters }
                .map { it.chapter.id to it.downloadState } shouldContainExactly expected
            viewModel.historyScreenPagingState.value.historyFeedMangaList
                .flatMap { it.chapters }
                .map { it.chapter.id to it.downloadState } shouldContainExactly expected
        }

    @Test
    fun `given a chapter in every list when it downloads then every list shows it`() = runTest {
        repository.chapters += StoredChapter(id = 11, mangaId = 1, uploaded = 1, lastRead = 1)
        val viewModel = openFeed(FeedScreenType.History)
        viewModel.search("Manga")
        advanceUntilIdle()
        viewModel.switchViewType(FeedScreenType.Updates)
        advanceUntilIdle()
        viewModel.search("Manga")
        advanceUntilIdle()

        downloadStatus.emit(download(chapterId = 11, mangaId = 1))
        advanceUntilIdle()

        val history = viewModel.historyScreenPagingState.value
        val updates = viewModel.updatesScreenPagingState.value
        val summary = viewModel.summaryScreenPagingState.value
        listOf(
                history.historyFeedMangaList,
                history.searchHistoryFeedMangaList,
                updates.updatesFeedMangaList,
                updates.searchUpdatesFeedMangaList,
                summary.updatesFeedMangaList,
                summary.continueReadingList,
                summary.newlyAddedFeedMangaList,
            )
            .forEach { list ->
                list.single().chapters.single().downloadState shouldBe Download.State.DOWNLOADING
            }
    }

    @Test
    fun `given a chapter that downloads when the download is cancelled then its row shows it`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 12, mangaId = 1, uploaded = 2),
                    StoredChapter(id = 11, mangaId = 1, uploaded = 1),
                )
            val viewModel = openFeed(FeedScreenType.Updates)
            downloadStatus.emit(download(chapterId = 11, mangaId = 1))
            advanceUntilIdle()

            val row = viewModel.updatesScreenPagingState.value.updatesFeedMangaList.last()
            row.chapters.single().downloadState shouldBe Download.State.DOWNLOADING
            viewModel.downloadChapter(row.chapters.single(), row, DownloadAction.Cancel)
            advanceUntilIdle()

            viewModel.updatesScreenPagingState.value.updatesFeedMangaList
                .last()
                .chapters
                .single()
                .downloadState shouldBe Download.State.NOT_DOWNLOADED
        }

    @Test
    fun `given a history entry with more chapters when one is marked as read then it keeps the rest`() =
        runTest {
            historyGrouping.set(FeedHistoryGroup.Series)
            repository.chapters +=
                listOf(
                    StoredChapter(id = 13, mangaId = 1, uploaded = 3, lastRead = 30),
                    StoredChapter(id = 12, mangaId = 1, uploaded = 2, lastRead = 20),
                    StoredChapter(id = 11, mangaId = 1, uploaded = 1, lastRead = 10),
                )
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.switchViewType(FeedScreenType.Updates)
            advanceUntilIdle()

            viewModel.toggleChapterRead(
                viewModel.updatesScreenPagingState.value.updatesFeedMangaList
                    .first()
                    .chapters
                    .first(),
            )
            advanceUntilIdle()

            viewModel.historyScreenPagingState.value.historyFeedMangaList
                .flatMap { it.chapters }
                .map { Triple(it.chapter.id, it.chapter.lastRead, it.chapter.read) }
                .shouldContainExactly(
                    Triple(13L, 30L, true),
                    Triple(12L, 20L, false),
                    Triple(11L, 10L, false),
                )
        }

    @Test
    fun `given the Summary shows a chapter when it is marked as read then the Summary drops it`() =
        runTest {
            repository.chapters += updates(2)
            val viewModel = openFeed(FeedScreenType.Summary)
            val chapter = viewModel.summaryScreenPagingState.value.updatesFeedMangaList.first()

            viewModel.toggleChapterRead(chapter.chapters.single())
            advanceUntilIdle()

            viewModel.summaryScreenPagingState.value.updatesFeedMangaList.chapterIds() shouldBe
                listOf(listOf(2L))
        }

    @Test
    fun `given the Summary shows a manga when its history is removed then the Summary drops it`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, lastRead = 2),
                    StoredChapter(id = 21, mangaId = 2, lastRead = 1),
                )
            val viewModel = openFeed(FeedScreenType.History)

            viewModel.deleteAllHistory(viewModel.historyScreenPagingState.value.entryWith(11))
            advanceUntilIdle()

            viewModel.summaryScreenPagingState.value.continueReadingList.chapterIds() shouldBe
                listOf(listOf(21L))
        }

    @Test
    fun `given two pages of updates when the library update changes a manga then both pages stay`() =
        runTest {
            repository.chapters += updates(450)
            val viewModel = openFeed(FeedScreenType.Updates)
            viewModel.loadNextPage()
            advanceUntilIdle()

            repository.chapters += StoredChapter(id = 1000, mangaId = 1000, uploaded = 1000)
            LibraryUpdateJob.updateMutableFlow.tryEmit(1000)
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly listOf(1000L) + (1L..399L)
        }

    @Test
    fun `given Updates is loading when the library update changes a manga then the change shows`() =
        runTest {
            repository.chapters += updates(3)
            val viewModel = startFeed(FeedScreenType.Updates)

            repository.chapters += StoredChapter(id = 1000, mangaId = 1000, uploaded = 1000)
            LibraryUpdateJob.updateMutableFlow.tryEmit(1000)
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly listOf(1000L, 1L, 2L, 3L)
        }

    @Test
    fun `given many manga change at once when the library updates then Updates is read twice`() =
        runTest {
            repository.chapters += updates(3)
            val viewModel = openFeed(FeedScreenType.Updates)
            repository.updatesRequests = 0

            (1L..5L).forEach { mangaId ->
                LibraryUpdateJob.updateMutableFlow.tryEmit(mangaId)
                advanceTimeBy(LOAD_TIME / 10)
            }
            advanceUntilIdle()

            repository.updatesRequests shouldBe 2
            viewModel.updates() shouldContainExactly listOf(1L, 2L, 3L)
        }

    @Test
    fun `given no updates when the library update adds two pages then both can load`() = runTest {
        val viewModel = openFeed(FeedScreenType.Updates)
        viewModel.updatesScreenPagingState.value.hasMoreResults shouldBe false

        repository.chapters += updates(250)
        LibraryUpdateJob.updateMutableFlow.tryEmit(1)
        advanceUntilIdle()
        viewModel.updatesScreenPagingState.value.hasMoreResults shouldBe true
        viewModel.loadNextPage()
        advanceUntilIdle()

        viewModel.updates() shouldContainExactly (1L..250L).toList()
    }

    @Test
    fun `given the Summary is open when the library update adds two pages then both can load`() =
        runTest {
            val viewModel = openFeed(FeedScreenType.Summary)
            repository.chapters += updates(250)
            LibraryUpdateJob.updateMutableFlow.tryEmit(1)
            advanceUntilIdle()

            viewModel.switchViewType(FeedScreenType.Updates)
            advanceUntilIdle()
            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly (1L..250L).toList()
        }

    @Test
    fun `given the Summary is open when the library update adds a chapter then it shows it`() =
        runTest {
            val viewModel = openFeed(FeedScreenType.Summary)

            repository.chapters += updates(1)
            LibraryUpdateJob.updateMutableFlow.tryEmit(1)
            advanceUntilIdle()

            viewModel.summaryUpdates() shouldContainExactly listOf(1L)
        }

    @Test
    fun `given the library update refreshes the Summary when a chapter is read then it stays read`() =
        runTest {
            repository.chapters += updates(2)
            val viewModel = openFeed(FeedScreenType.Summary)
            val chapter = viewModel.summaryScreenPagingState.value.updatesFeedMangaList.first()
            LibraryUpdateJob.updateMutableFlow.tryEmit(1)
            advanceTimeBy(LOAD_TIME + LOAD_TIME / 2)

            repository.summaryLoadTime = LOAD_TIME / 10
            viewModel.toggleChapterRead(chapter.chapters.single())
            advanceUntilIdle()

            viewModel.summaryUpdates() shouldContainExactly listOf(2L)
        }

    @Test
    fun `given the end of History is loaded when more chapters are read then more can load`() =
        runTest {
            repository.chapters += historyOf(40).takeLast(10)
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.loadNextPage()
            advanceUntilIdle()
            viewModel.historyScreenPagingState.value.hasMoreResults shouldBe false

            repository.chapters += historyOf(40).take(30)
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            viewModel.historyScreenPagingState.value.hasMoreResults shouldBe true
        }

    @Test
    fun `given the first page has only blocked chapters when Updates opens then the next page shows`() =
        runTest {
            repository.chapters += updates(250)
            repository.block(1L..200L)

            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.updates() shouldContainExactly (201L..250L).toList()
        }

    @Test
    fun `given the second page has only blocked chapters when it is asked for then the third shows`() =
        runTest {
            repository.chapters += updates(650)
            repository.block(201L..400L)
            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.loadNextPage()
            advanceUntilIdle()
            viewModel.updates() shouldContainExactly (1L..200L) + (401L..600L)

            viewModel.loadNextPage()
            advanceUntilIdle()
            viewModel.updates() shouldContainExactly (1L..200L) + (401L..650L)
        }

    @Test
    fun `given the loaded chapters get blocked when Updates refreshes then the next page shows`() =
        runTest {
            repository.chapters += updates(250)
            val viewModel = openFeed(FeedScreenType.Updates)

            repository.block(1L..200L)
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly (201L..250L).toList()
        }

    @Test
    fun `given the second page fails when Updates refreshes then both pages stay`() = runTest {
        repository.chapters += updates(450)
        val viewModel = openFeed(FeedScreenType.Updates)
        viewModel.loadNextPage()
        advanceUntilIdle()

        repository.failingOffset = 200
        viewModel.updateMangaForChanges()
        advanceUntilIdle()

        viewModel.updates() shouldContainExactly (1L..400L).toList()
    }

    @Test
    fun `given three loaded pages when most updates are gone then a refresh stops at the last page`() =
        runTest {
            repository.chapters += updates(650)
            val viewModel = openFeed(FeedScreenType.Updates)
            repeat(2) {
                viewModel.loadNextPage()
                advanceUntilIdle()
            }

            repository.chapters.removeAll { it.id > 250 }
            repository.updatesRequests = 0
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly (1L..250L).toList()
            repository.updatesRequests shouldBe 2
        }

    @Test
    fun `given all chapters are blocked when Updates opens then it stops at the last page`() =
        runTest {
            repository.chapters += updates(250)
            repository.block(1L..250L)

            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.updates().shouldBeEmpty()
            viewModel.updatesScreenPagingState.value.hasMoreResults shouldBe false
            repository.updatesRequests shouldBe 2
        }

    @Test
    fun `given the first matches are blocked when Updates is searched then the matches after them show`() =
        runTest {
            repository.chapters += updates(150)
            repository.block(1L..100L)
            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.search("Manga")
            advanceUntilIdle()

            viewModel.shownUpdates() shouldContainExactly (101L..150L).toList()
        }

    @Test
    fun `given updates when the sort order changes then the old order is gone while it loads`() =
        runTest {
            repository.chapters += updates(3)
            val viewModel = openFeed(FeedScreenType.Updates)

            viewModel.toggleUploadsSortOrder()
            advanceTimeBy(LOAD_TIME / 2)

            viewModel.updates().shouldBeEmpty()
            viewModel.updatesScreenPagingState.value.pageLoading shouldBe true
        }

    @Test
    fun `given history when the grouping changes then the old groups are gone while it loads`() =
        runTest {
            repository.chapters += historyOf(3)
            val viewModel = openFeed(FeedScreenType.History)

            viewModel.toggleGroupHistoryType(FeedHistoryGroup.Series)
            advanceTimeBy(LOAD_TIME / 2)

            viewModel.history().shouldBeEmpty()
            viewModel.historyScreenPagingState.value.pageLoading shouldBe true
        }

    @Test
    fun `given Updates is loading when the sort order changes then the list has the new order`() =
        runTest {
            sortFetchedTime.set(true)
            repository.chapters +=
                listOf(
                    StoredChapter(id = 1, mangaId = 1, uploaded = 1, fetched = 2),
                    StoredChapter(id = 2, mangaId = 2, uploaded = 2, fetched = 1),
                )
            val viewModel = startFeed(FeedScreenType.Updates)

            viewModel.toggleUploadsSortOrder()
            advanceUntilIdle()

            viewModel.updatesScreenPagingState.value.updatesSortedByFetch shouldBe false
            viewModel.updates() shouldContainExactly listOf(2L, 1L)
        }

    @Test
    fun `given History is loading when the grouping changes then the list has the new grouping`() =
        runTest {
            repository.chapters +=
                listOf(
                    StoredChapter(id = 11, mangaId = 1, lastRead = 3),
                    StoredChapter(id = 21, mangaId = 2, lastRead = 2),
                    StoredChapter(id = 12, mangaId = 1, lastRead = 1),
                )
            val viewModel = startFeed(FeedScreenType.History)

            viewModel.toggleGroupHistoryType(FeedHistoryGroup.Series)
            advanceUntilIdle()

            viewModel.history() shouldContainExactly listOf(listOf(11L, 12L), listOf(21L))
        }

    @Test
    fun `given Updates is refreshing when the next page is asked for then it loads afterwards`() =
        runTest {
            repository.chapters += updates(450)
            val viewModel = openFeed(FeedScreenType.Updates)
            viewModel.updateMangaForChanges()
            advanceTimeBy(REFRESH_DELAY + LOAD_TIME / 2)

            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly (1L..400L).toList()
        }

    @Test
    fun `given the next page of Updates is loading when a refresh starts then no entry is left out`() =
        runTest {
            repository.chapters += updates(450)
            val viewModel = openFeed(FeedScreenType.Updates)
            viewModel.updateMangaForChanges()
            advanceTimeBy(REFRESH_DELAY - LOAD_TIME / 2)

            viewModel.loadNextPage()
            advanceUntilIdle()
            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.updates() shouldContainExactly (1L..450L).toList()
        }

    @Test
    fun `given the next page of History is loading when a refresh starts then no entry is left out`() =
        runTest {
            repository.chapters += historyOf(40)
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.updateMangaForChanges()
            advanceTimeBy(REFRESH_DELAY - LOAD_TIME / 2)

            viewModel.loadNextPage()
            advanceUntilIdle()
            viewModel.loadNextPage()
            advanceUntilIdle()

            viewModel.history().flatten() shouldContainExactly (1L..40L).toList()
        }

    @Test
    fun `given History is refreshing when all history is cleared then the list stays empty`() =
        runTest {
            repository.chapters += StoredChapter(id = 11, mangaId = 1, lastRead = 1)
            val viewModel = openFeed(FeedScreenType.History)
            viewModel.updateMangaForChanges()
            advanceTimeBy(REFRESH_DELAY + LOAD_TIME / 2)

            viewModel.deleteAllHistoryForAllManga()
            advanceUntilIdle()

            viewModel.history().shouldBeEmpty()
        }

    /** The Feed on its [type] tab, with the first page on its way. */
    private fun TestScope.startFeed(type: FeedScreenType): FeedViewModel {
        feedViewType.set(type)
        return FeedViewModel(mockk(), mockk()).also { advanceTimeBy(LOAD_TIME / 2) }
    }

    private fun TestScope.openFeed(type: FeedScreenType): FeedViewModel =
        startFeed(type).also { advanceUntilIdle() }

    private fun FeedViewModel.updates(): List<Long> =
        updatesScreenPagingState.value.updatesFeedMangaList.chapterIds().flatten()

    private fun FeedViewModel.history(): List<List<Long>> =
        historyScreenPagingState.value.historyFeedMangaList.chapterIds()

    private fun FeedViewModel.historySearch(): List<List<Long>> =
        historyScreenPagingState.value.searchHistoryFeedMangaList.chapterIds()

    private fun FeedViewModel.summaryUpdates(): List<Long> =
        summaryScreenPagingState.value.updatesFeedMangaList.chapterIds().flatten()

    private fun FeedViewModel.shownUpdates(): List<Long> =
        updatesScreenPagingState.value.shownFeedMangaList.chapterIds().flatten()

    private fun FeedViewModel.shownHistory(): List<List<Long>> =
        historyScreenPagingState.value.shownFeedMangaList.chapterIds()

    private fun List<FeedManga>.chapterIds(): List<List<Long>> = map { feedManga ->
        feedManga.chapters.map { it.chapter.id }
    }

    private fun HistoryScreenPagingState.entryWith(chapterId: Long): FeedManga =
        historyFeedMangaList.first { entry ->
            entry.chapters.any { it.chapter.id == chapterId }
        }

    /** Removes the chapter from the entry that shows it, as the history card does. */
    private fun FeedViewModel.removeFromHistory(chapterId: Long) {
        val entry = historyScreenPagingState.value.entryWith(chapterId)
        deleteHistory(entry, entry.chapters.first { it.chapter.id == chapterId }.chapter)
    }

    /** [count] chapters of different manga, the newest one first. */
    private fun updates(count: Long): List<StoredChapter> =
        (1..count).map { id -> StoredChapter(id = id, mangaId = id, uploaded = count + 1 - id) }

    /** [count] chapters of different manga in the history, the last read one first. */
    private fun historyOf(count: Long): List<StoredChapter> =
        (1..count).map { id -> StoredChapter(id = id, mangaId = id, lastRead = count + 1 - id) }

    private fun download(chapterId: Long, mangaId: Long): Download =
        Download(
                source = mockk<HttpSource>(),
                mangaItem = SimpleManga(title = "Manga $mangaId", id = mangaId),
                chapterItem = SimpleChapter.create().copy(id = chapterId, mangaId = mangaId),
            )
            .apply { status = Download.State.DOWNLOADING }

    private fun off() = InMemoryPreference("", false)

    /** A chapter in the database. It is in the history when [lastRead] is not 0. */
    private data class StoredChapter(
        val id: Long,
        val mangaId: Long,
        val title: String = "Manga $mangaId",
        val uploaded: Long = 0,
        val fetched: Long = 0,
        val lastRead: Long = 0,
        val read: Boolean = false,
        val blocked: Boolean = false,
    ) {
        fun toChapterItem(lastRead: Long = 0): ChapterItem =
            SimpleChapter.create()
                .copy(
                    id = id,
                    mangaId = mangaId,
                    url = "/chapter/$id",
                    read = read,
                    lastRead = lastRead,
                )
                .toChapterItem()
    }

    /**
     * Pages and groups [chapters] as the real repository does. A page holds what was stored when it
     * was asked for, and arrives after [LOAD_TIME].
     */
    private class FakeFeedRepository : FeedRepository by mockk<FeedRepository>(relaxed = true) {
        val chapters = mutableListOf<StoredChapter>()
        var updatesRequests = 0
        var failingOffset: Int? = null
        var summaryLoadTime = LOAD_TIME

        override suspend fun getUpdatesPage(
            searchQuery: String,
            offset: Int,
            limit: Int,
            uploadsFetchSort: Boolean,
        ): Result<FeedPage, ResultError.Generic> {
            updatesRequests++
            if (offset == failingOffset) return Err(ResultError.Generic("Error"))
            val rows =
                chapters
                    .filter { it.title.contains(searchQuery) }
                    .sortedByDescending { if (uploadsFetchSort) it.fetched else it.uploaded }
                    .drop(offset)
                    .take(limit)
            val shownRows = rows.filterNot { it.blocked }
            return page(
                items = shownRows.map { row -> feedItem(listOf(row)) { it.toChapterItem() } },
                hasNextPage = rows.size >= limit,
            )
        }

        override suspend fun getHistoryPage(
            searchQuery: String,
            offset: Int,
            limit: Int,
            group: FeedHistoryGroup,
            seenMangaIds: Set<Long>,
            seenMangaUrls: Set<String>,
        ): Result<FeedPage, ResultError.Generic> {
            val history =
                chapters
                    .filter { it.lastRead > 0 && it.title.contains(searchQuery) }
                    .sortedByDescending { it.lastRead }
            val groups =
                when (group) {
                    FeedHistoryGroup.No ->
                        history.drop(offset).take(limit).map { row -> listOf(row) }
                    FeedHistoryGroup.Series ->
                        history
                            .groupBy { it.mangaId }
                            .values
                            .drop(offset)
                            .take(limit)
                            .filter { it.first().mangaId !in seenMangaIds }
                    FeedHistoryGroup.Day,
                    FeedHistoryGroup.Week ->
                        history
                            .drop(offset)
                            .take(limit)
                            .groupBy { it.mangaId to it.lastRead / DAY }
                            .values
                }
            return page(groups.map { rows -> feedItem(rows) { it.toChapterItem(it.lastRead) } })
        }

        override suspend fun getSummaryUpdatesList(): Result<List<FeedItem>, ResultError.Generic> {
            val items =
                chapters
                    .filter { it.uploaded > 0 && !it.read }
                    .map { row -> feedItem(listOf(row)) { it.toChapterItem() } }
            delay(summaryLoadTime)
            return Ok(items)
        }

        override suspend fun getSummaryContinueReadingList():
            Result<List<FeedItem>, ResultError.Generic> =
            Ok(
                chapters
                    .filter { it.lastRead > 0 }
                    .map { row -> feedItem(listOf(row)) { it.toChapterItem() } },
            )

        override suspend fun getSummaryNewlyAddedList():
            Result<List<FeedItem>, ResultError.Generic> =
            Ok(chapters.map { row -> feedItem(listOf(row)) { it.toChapterItem() } })

        override suspend fun markChapter(
            chapterItem: ChapterItem,
            markAction: ChapterMarkActions,
        ): ChapterItem = chapterItem

        override suspend fun toggleChapterRead(chapterItem: ChapterItem): ChapterItem {
            change({ it.id == chapterItem.chapter.id }) { it.copy(read = !it.read) }
            return chapters.first { it.id == chapterItem.chapter.id }.toChapterItem()
        }

        override suspend fun deleteHistoryForChapter(chapterUrl: String) =
            change({ "/chapter/${it.id}" == chapterUrl }) { it.copy(lastRead = 0) }

        override suspend fun deleteAllHistoryForManga(mangaId: Long, mangaUrl: String) =
            change({ it.mangaId == mangaId }) { it.copy(lastRead = 0) }

        override suspend fun deleteAllHistory() = change({ true }) { it.copy(lastRead = 0) }

        fun block(chapterIds: LongRange) =
            change({ it.id in chapterIds }) { it.copy(blocked = true) }

        private fun change(
            matches: (StoredChapter) -> Boolean,
            transform: (StoredChapter) -> StoredChapter,
        ) = chapters.replaceAll { if (matches(it)) transform(it) else it }

        private fun feedItem(
            rows: List<StoredChapter>,
            toItem: (StoredChapter) -> ChapterItem,
        ): FeedItem =
            FeedItem(
                mangaId = rows.first().mangaId,
                mangaTitle = rows.first().title,
                date = 0,
                artwork = Artwork(mangaId = rows.first().mangaId),
                chapters = rows.map(toItem),
            )

        private suspend fun page(
            items: List<FeedItem>,
            hasNextPage: Boolean = items.isNotEmpty(),
        ): Result<FeedPage, ResultError.Generic> {
            delay(LOAD_TIME)
            return Ok(FeedPage(hasNextPage = hasNextPage, items = items))
        }
    }

    private companion object {
        const val LOAD_TIME = 100L
        const val DAY = 24 * 60 * 60 * 1000L

        /** The Feed waits this long before it refreshes on resume. */
        const val REFRESH_DELAY = 500L
    }
}

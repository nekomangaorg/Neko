package org.nekomanga.presentation.screens.library.controller

import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.library.filter.FilterBookmarked
import org.nekomanga.domain.library.filter.FilterCompleted
import org.nekomanga.domain.library.filter.FilterDownloaded
import org.nekomanga.domain.library.filter.FilterUnread
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreferenceStore

@ExtendWith(InjektResetExtension::class)
class LibraryPreferencesControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var securityPreferences: SecurityPreferences
    private lateinit var mangadexPreferences: MangaDexPreferences
    private lateinit var mangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockPreferences: PreferencesHelper

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        mockkStatic("eu.kanade.tachiyomi.util.system.CoroutinesExtensionsKt")
        every { any<CoroutineScope>().launchIO(any()) } answers
            {
                firstArg<CoroutineScope>()
                    .launch(UnconfinedTestDispatcher(testDispatcher.scheduler), block = secondArg())
            }

        preferenceStore = InMemoryPreferenceStore()
        libraryPreferences = LibraryPreferences(preferenceStore)
        securityPreferences = SecurityPreferences(preferenceStore)
        mangadexPreferences = MangaDexPreferences(preferenceStore)
        mangaDetailsPreferences = MangaDetailsPreferences(preferenceStore)

        mockPreferences = mockk()
        every { mockPreferences.useVividColorHeaders() } returns
            preferenceStore.getBoolean("vivid_color_headers", true)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): LibraryPreferencesControllerImpl {
        return LibraryPreferencesControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            libraryPreferences = libraryPreferences,
            securityPreferences = securityPreferences,
            mangadexPreferences = mangadexPreferences,
            mangaDetailsPreferences = mangaDetailsPreferences,
            preferences = mockPreferences,
        )
    }

    @Nested
    inner class PreferenceObservation {

        @Test
        fun `given preference changes when observing state then state updates reactively`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                advanceUntilIdle()
                val initialVivid = controller.state.value.useVividColorHeaders
                val initialIncognito = controller.state.value.incognitoMode

                // When
                preferenceStore.getBoolean("vivid_color_headers", true).set(!initialVivid)
                securityPreferences.incognitoMode().set(!initialIncognito)
                mangaDetailsPreferences.dynamicCovers().set(false)
                mangadexPreferences.includeUnavailableChapters().set(true)
                advanceUntilIdle()

                // Then
                controller.state.value.useVividColorHeaders shouldBe !initialVivid
                controller.state.value.incognitoMode shouldBe !initialIncognito
                controller.state.value.dynamicCovers shouldBe false
                controller.state.value.showUnavailableFilter shouldBe true
            }

        @Test
        fun `given sorting and group preferences when changed then libraryViewFlow emits updated view preferences`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                libraryPreferences.sortingMode().set(LibrarySort.Title.mainValue)
                libraryPreferences.sortAscending().set(false)
                libraryPreferences.groupBy().set(LibraryGroup.ByStatus)
                libraryPreferences.showDownloadBadge().set(false)
                advanceUntilIdle()

                // When
                val viewPrefs = controller.libraryViewFlow.first()

                // Then
                viewPrefs.sortingMode shouldBe LibrarySort.Title
                viewPrefs.sortAscending shouldBe false
                viewPrefs.groupBy shouldBe LibraryGroup.ByStatus
                viewPrefs.showDownloadBadges shouldBe false
            }

        @Test
        fun `given removeArticles preference when toggled then removeArticlesFlow emits updated value`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                libraryPreferences.removeArticles().set(true)
                advanceUntilIdle()

                // When
                val removeArticles = controller.removeArticlesFlow.first()

                // Then
                removeArticles shouldBe true
            }
    }

    @Nested
    inner class DisplayAndGroupToggles {

        @Test
        fun `given groupByClick when invoked then groupBy preference updates`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()

                // When
                controller.groupByClick(LibraryGroup.ByAuthor)
                advanceUntilIdle()

                // Then
                libraryPreferences.groupBy().get() shouldBe LibraryGroup.ByAuthor
            }

        @Test
        fun `given libraryDisplayModeClick and rawColumnCountChanged when invoked then layout and gridSize update`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()

                // When
                controller.libraryDisplayModeClick(LibraryDisplayMode.List)
                controller.rawColumnCountChanged(4.5f)
                advanceUntilIdle()

                // Then
                controller.state.value.libraryDisplayMode shouldBe LibraryDisplayMode.List
                controller.state.value.rawColumnCount shouldBe 4.5f
            }

        @Test
        fun `given badge and UI toggles when invoked then corresponding boolean preferences flip`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                advanceUntilIdle()
                val initialOutline = controller.state.value.outlineCovers
                val initialDownload = controller.state.value.showDownloadBadges
                val initialUnread = controller.state.value.showUnreadBadges
                val initialStartReading = controller.state.value.showStartReadingButton
                val initialHorizontal = controller.state.value.horizontalCategories
                val initialButtonBar = controller.state.value.showLibraryButtonBar

                // When
                controller.outlineCoversToggled()
                controller.downloadBadgesToggled()
                controller.unreadBadgesToggled()
                controller.startReadingButtonToggled()
                controller.horizontalCategoriesToggled()
                controller.showLibraryButtonBarToggled()
                advanceUntilIdle()

                // Then
                controller.state.value.outlineCovers shouldBe !initialOutline
                controller.state.value.showDownloadBadges shouldBe !initialDownload
                controller.state.value.showUnreadBadges shouldBe !initialUnread
                controller.state.value.showStartReadingButton shouldBe !initialStartReading
                controller.state.value.horizontalCategories shouldBe !initialHorizontal
                controller.state.value.showLibraryButtonBar shouldBe !initialButtonBar
            }
    }

    @Nested
    inner class FilterToggles {

        @Test
        fun `given filterToggled when invoked with active filters then state reflects active filters`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                advanceUntilIdle()
                controller.state.value.hasActiveFilters shouldBe false

                // When
                controller.filterToggled(FilterBookmarked.Bookmarked)
                controller.filterToggled(FilterUnread.Unread)
                controller.filterToggled(FilterDownloaded.Downloaded)
                controller.filterToggled(FilterCompleted.Ongoing)
                advanceUntilIdle()

                // Then
                controller.state.value.hasActiveFilters shouldBe true
                controller.state.value.libraryFilters.filterBookmarked shouldBe
                    FilterBookmarked.Bookmarked
                controller.state.value.libraryFilters.filterUnread shouldBe FilterUnread.Unread
                controller.state.value.libraryFilters.filterDownloaded shouldBe
                    FilterDownloaded.Downloaded
                controller.state.value.libraryFilters.filterCompleted shouldBe
                    FilterCompleted.Ongoing
            }

        @Test
        fun `given active filters when clearActiveFilters is called then all filters reset to inactive`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                controller.filterToggled(FilterBookmarked.Bookmarked)
                controller.filterToggled(FilterUnread.Unread)
                advanceUntilIdle()
                controller.state.value.hasActiveFilters shouldBe true

                // When
                controller.clearActiveFilters()
                advanceUntilIdle()

                // Then
                controller.state.value.hasActiveFilters shouldBe false
                controller.state.value.libraryFilters.filterBookmarked shouldBe
                    FilterBookmarked.Inactive
                controller.state.value.libraryFilters.filterUnread shouldBe FilterUnread.Inactive
            }
    }
}

package org.nekomanga.presentation.screens.library.controller

import eu.kanade.tachiyomi.util.system.launchIO
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.constants.Constants.SEARCH_DEBOUNCE_MILLIS
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreferenceStore

@ExtendWith(InjektResetExtension::class)
class LibrarySearchControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var libraryPreferences: LibraryPreferences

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
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): LibrarySearchControllerImpl {
        return LibrarySearchControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            libraryPreferences = libraryPreferences,
        )
    }

    @Nested
    inner class SearchAndDebounce {

        @Test
        fun `given search query when debounced then emits trimmed query after delay`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val emitted = mutableListOf<String?>()
                val job = backgroundScope.launch {
                    controller.debouncedSearchQueryFlow.take(2).collect { emitted.add(it) }
                }
                advanceTimeBy(SEARCH_DEBOUNCE_MILLIS + 1)

                // When
                controller.search("  berserk  ")
                advanceTimeBy(SEARCH_DEBOUNCE_MILLIS - 1)

                // Then: not emitted yet before debounce expires
                emitted shouldContainExactly listOf(null)

                // When: debounce expires
                advanceTimeBy(2)
                advanceUntilIdle()

                // Then
                emitted shouldContainExactly listOf(null, "berserk")
                job.cancel()
            }

        @Test
        fun `given deepLinkSearch when invoked then emits immediately and clearInitialSearch resets`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val emitted = mutableListOf<String?>()
                val job = backgroundScope.launch {
                    controller.debouncedSearchQueryFlow.take(1).collect { emitted.add(it) }
                }

                // When
                controller.deepLinkSearch("One Piece")
                advanceTimeBy(1)

                // Then
                controller.state.value.searchQuery shouldBe "One Piece"
                controller.state.value.initialSearch shouldBe "One Piece"
                emitted shouldContainExactly listOf("One Piece")

                // When
                controller.clearInitialSearch()

                // Then
                controller.state.value.initialSearch shouldBe ""
                controller.state.value.searchQuery shouldBe "One Piece"
                job.cancel()
            }
    }

    @Nested
    inner class RecentSearches {

        @Test
        fun `given saveSearch when invoked then query is trimmed, deduplicated, moved to top, and capped at 10`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                (1..11).forEach { index -> controller.saveSearch("query $index") }
                controller.saveSearch("   ")
                advanceUntilIdle()

                // When: re-save an older query
                controller.saveSearch("  query 5  ")
                advanceUntilIdle()

                // Then
                controller.state.value.recentSearches.size shouldBe 10
                controller.state.value.recentSearches.first() shouldBe "query 5"
                controller.state.value.recentSearches.contains("query 1") shouldBe false
            }

        @Test
        fun `given recent searches when removeRecentSearch and clearRecentSearches are called then list updates`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                controller.saveSearch("alpha")
                controller.saveSearch("beta")
                controller.saveSearch("gamma")
                advanceUntilIdle()

                // When: remove single
                controller.removeRecentSearch("  beta  ")
                advanceUntilIdle()

                // Then
                controller.state.value.recentSearches shouldContainExactly listOf("gamma", "alpha")

                // When: clear all
                controller.clearRecentSearches()
                advanceUntilIdle()

                // Then
                controller.state.value.recentSearches shouldBe emptyList()
            }
    }
}

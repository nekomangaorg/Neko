package eu.kanade.tachiyomi.ui.setting

import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.updater.AppDownloadInstallJob
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import tachiyomi.core.preference.Preference

@OptIn(ExperimentalCoroutinesApi::class)
class GeneralSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var preferences: PreferencesHelper
    private lateinit var startingTabPref: FakePreference<Int>
    private lateinit var dateFormatPref: FakePreference<String>
    private lateinit var openLinksInBrowserPref: FakePreference<Boolean>
    private lateinit var showSeriesInShortcutsPref: FakePreference<Boolean>
    private lateinit var openChapterInShortcutsPref: FakePreference<Boolean>
    private lateinit var appShouldAutoUpdatePref: FakePreference<Int>

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        startingTabPref = FakePreference("starting_tab", 2)
        dateFormatPref = FakePreference("date_format", "MM/dd/yy")
        openLinksInBrowserPref = FakePreference("open_links_in_browser", true)
        showSeriesInShortcutsPref = FakePreference("show_series_in_shortcuts", false)
        openChapterInShortcutsPref = FakePreference("open_chapter_in_shortcuts", false)
        appShouldAutoUpdatePref =
            FakePreference("app_should_auto_update", AppDownloadInstallJob.ALWAYS)

        preferences = mockk {
            every { startingTab() } returns startingTabPref
            every { dateFormatPreference() } returns dateFormatPref
            every { openLinksInBrowser() } returns openLinksInBrowserPref
            every { showSeriesInShortcuts() } returns showSeriesInShortcutsPref
            every { openChapterInShortcuts() } returns openChapterInShortcutsPref
            every { appShouldAutoUpdate() } returns appShouldAutoUpdatePref
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `given initial preferences when created then uiState reflects initial values`() =
        runTest(testDispatcher) {
            // Given / When
            val viewModel = GeneralSettingsViewModel(preferences)

            // Then
            assertEquals(
                GeneralSettingsUiState(
                    startingTab = 2,
                    dateFormat = "MM/dd/yy",
                    openLinksInBrowser = true,
                    showSeriesInShortcuts = false,
                    openChapterInShortcuts = false,
                    appShouldAutoUpdate = AppDownloadInstallJob.ALWAYS,
                ),
                viewModel.uiState.value,
            )
        }

    @Test
    fun `given all six setters when invoked then updates preferences and uiState`() =
        runTest(testDispatcher) {
            // Given
            val viewModel = GeneralSettingsViewModel(preferences)

            // When
            viewModel.setStartingTab(3)
            viewModel.setDateFormat("yyyy-MM-dd")
            viewModel.setOpenLinksInBrowser(false)
            viewModel.setShowSeriesInShortcuts(true)
            viewModel.setOpenChapterInShortcuts(true)
            viewModel.setAppShouldAutoUpdate(AppDownloadInstallJob.NEVER)
            advanceUntilIdle()

            // Then
            assertEquals(3, startingTabPref.get())
            assertEquals("yyyy-MM-dd", dateFormatPref.get())
            assertEquals(false, openLinksInBrowserPref.get())
            assertEquals(true, showSeriesInShortcutsPref.get())
            assertEquals(true, openChapterInShortcutsPref.get())
            assertEquals(AppDownloadInstallJob.NEVER, appShouldAutoUpdatePref.get())

            assertEquals(
                GeneralSettingsUiState(
                    startingTab = 3,
                    dateFormat = "yyyy-MM-dd",
                    openLinksInBrowser = false,
                    showSeriesInShortcuts = true,
                    openChapterInShortcuts = true,
                    appShouldAutoUpdate = AppDownloadInstallJob.NEVER,
                ),
                viewModel.uiState.value,
            )
        }

    private class FakePreference<T>(private val key: String, private val defaultValue: T) :
        Preference<T> {
        private val state = MutableStateFlow(defaultValue)

        override fun key(): String = key

        override fun get(): T = state.value

        override fun set(value: T) {
            state.value = value
        }

        override fun setAndCommit(value: T): Boolean {
            state.value = value
            return true
        }

        override fun isSet(): Boolean = true

        override fun delete() {
            state.value = defaultValue
        }

        override fun defaultValue(): T = defaultValue

        override fun changes(): Flow<T> = state

        override fun stateIn(scope: CoroutineScope): StateFlow<T> =
            state.stateIn(scope, SharingStarted.Eagerly, state.value)
    }
}

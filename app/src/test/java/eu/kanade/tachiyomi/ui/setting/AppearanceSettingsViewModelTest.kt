package eu.kanade.tachiyomi.ui.setting

import androidx.appcompat.app.AppCompatDelegate
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.domain.navigation.SideNavAlignment
import org.nekomanga.domain.navigation.SideNavMode
import org.nekomanga.domain.theme.Themes
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference

class AppearanceSettingsViewModelTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private lateinit var preferences: PreferencesHelper
    private lateinit var nightModePref: FakePreference<Int>
    private lateinit var lightThemePref: FakePreference<Themes>
    private lateinit var darkThemePref: FakePreference<Themes>
    private lateinit var vividHeadersPref: FakePreference<Boolean>
    private lateinit var sideNavAlignmentPref: FakePreference<SideNavAlignment>
    private lateinit var sideNavModePref: FakePreference<SideNavMode>

    @BeforeEach
    fun setup() {
        nightModePref = FakePreference("night_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        lightThemePref = FakePreference("light_theme", Themes.Neko)
        darkThemePref = FakePreference("dark_theme", Themes.Neko)
        vividHeadersPref = FakePreference("vivid_headers", true)
        sideNavAlignmentPref = FakePreference("side_nav_alignment", SideNavAlignment.Center)
        sideNavModePref = FakePreference("side_nav_mode", SideNavMode.Default)

        preferences = mockk {
            every { nightMode() } returns nightModePref
            every { lightTheme() } returns lightThemePref
            every { darkTheme() } returns darkThemePref
            every { useVividColorHeaders() } returns vividHeadersPref
            every { sideNavIconAlignment() } returns sideNavAlignmentPref
            every { sideNavMode() } returns sideNavModePref
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given follow system when tapping unselected light theme then updates lightTheme and stays follow system`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.selectTheme(Themes.Purple, isDarkTheme = false)
            advanceUntilIdle()

            // Then
            assertEquals(Themes.Purple, lightThemePref.get())
            assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, nightModePref.get())
            assertEquals(Themes.Purple, viewModel.uiState.value.lightTheme)
            assertEquals(
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                viewModel.uiState.value.nightMode,
            )
            assertEquals(listOf(RecreateActivityEvent(nightMode = null)), events)
            collector.cancel()
        }

    @Test
    fun `given follow system when tapping already selected light theme then switches to MODE_NIGHT_NO`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.selectTheme(Themes.Neko, isDarkTheme = false)
            advanceUntilIdle()

            // Then
            assertEquals(AppCompatDelegate.MODE_NIGHT_NO, nightModePref.get())
            assertEquals(AppCompatDelegate.MODE_NIGHT_NO, viewModel.uiState.value.nightMode)
            assertEquals(
                listOf(RecreateActivityEvent(nightMode = AppCompatDelegate.MODE_NIGHT_NO)),
                events,
            )
            collector.cancel()
        }

    @Test
    fun `given light mode when selecting dark theme then flips to MODE_NIGHT_YES and emits recreate event`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            nightModePref.set(AppCompatDelegate.MODE_NIGHT_NO)
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.selectTheme(Themes.Purple, isDarkTheme = true)
            advanceUntilIdle()

            // Then
            assertEquals(Themes.Purple, darkThemePref.get())
            assertEquals(AppCompatDelegate.MODE_NIGHT_YES, nightModePref.get())
            assertEquals(
                listOf(RecreateActivityEvent(nightMode = AppCompatDelegate.MODE_NIGHT_YES)),
                events,
            )

            // When flipping back to Light
            viewModel.selectTheme(Themes.Blue, isDarkTheme = false)
            advanceUntilIdle()

            // Then
            assertEquals(Themes.Blue, lightThemePref.get())
            assertEquals(AppCompatDelegate.MODE_NIGHT_NO, nightModePref.get())
            assertEquals(
                listOf(
                    RecreateActivityEvent(nightMode = AppCompatDelegate.MODE_NIGHT_YES),
                    RecreateActivityEvent(nightMode = AppCompatDelegate.MODE_NIGHT_NO),
                ),
                events,
            )
            collector.cancel()
        }

    @Test
    fun `given fixed dark mode when changing dark theme then emits RecreateActivityEvent`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            nightModePref.set(AppCompatDelegate.MODE_NIGHT_YES)
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.selectTheme(Themes.Purple, isDarkTheme = true)
            advanceUntilIdle()

            // Then
            assertEquals(Themes.Purple, darkThemePref.get())
            assertEquals(
                listOf(RecreateActivityEvent(nightMode = AppCompatDelegate.MODE_NIGHT_YES)),
                events,
            )
            collector.cancel()
        }

    @Test
    fun `given follow system toggled off when setFollowSystemTheme then persists fallbackNightMode without emitting recreate`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.setFollowSystemTheme(
                followSystem = false,
                fallbackNightMode = AppCompatDelegate.MODE_NIGHT_YES,
            )
            advanceUntilIdle()

            // Then
            assertEquals(AppCompatDelegate.MODE_NIGHT_YES, nightModePref.get())
            assertEquals(AppCompatDelegate.MODE_NIGHT_YES, viewModel.uiState.value.nightMode)
            assertTrue(events.isEmpty())
            collector.cancel()
        }

    @Test
    fun `given follow system toggled on when setFollowSystemTheme then persists follow system and emits recreate`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            nightModePref.set(AppCompatDelegate.MODE_NIGHT_NO)
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.setFollowSystemTheme(
                followSystem = true,
                fallbackNightMode = AppCompatDelegate.MODE_NIGHT_NO,
            )
            advanceUntilIdle()

            // Then
            assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, nightModePref.get())
            assertEquals(
                listOf(
                    RecreateActivityEvent(nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
                ),
                events,
            )
            collector.cancel()
        }

    @Test
    fun `given vivid headers, sideNavIconAlignment, and sideNavMode setters when invoked then updates preferences and emits recreate only for sideNavMode`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = AppearanceSettingsViewModel(preferences)
            val events = mutableListOf<RecreateActivityEvent>()
            val collector =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.recreateActivityEvent.collect { events.add(it) }
                }

            // When
            viewModel.setUseVividColorHeaders(false)
            viewModel.setSideNavIconAlignment(SideNavAlignment.Top)
            advanceUntilIdle()

            // Then
            assertEquals(false, viewModel.uiState.value.useVividColorHeaders)
            assertEquals(SideNavAlignment.Top, viewModel.uiState.value.sideNavIconAlignment)
            assertTrue(events.isEmpty())

            // When
            viewModel.setSideNavMode(SideNavMode.Always)
            advanceUntilIdle()

            // Then
            assertEquals(SideNavMode.Always, viewModel.uiState.value.sideNavMode)
            assertEquals(listOf(RecreateActivityEvent(nightMode = null)), events)
            collector.cancel()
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

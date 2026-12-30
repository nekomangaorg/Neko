package eu.kanade.tachiyomi.ui.setting

import android.app.Application
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import tachiyomi.core.preference.Preference

class LibrarySettingsViewModelTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var preferences: PreferencesHelper
    private lateinit var categoryUseCases: CategoryUseCases
    private lateinit var application: Application

    @BeforeEach
    fun setup() {
        libraryPreferences = mockk(relaxed = true)
        preferences = mockk(relaxed = true)
        categoryUseCases = mockk(relaxed = true)
        application = mockk(relaxed = true)

        every { categoryUseCases.getCategories.observe() } returns emptyFlow()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given new interval when onUpdateIntervalChanged then persists preference before scheduling task on ioDispatcher`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val events = mutableListOf<String>()
            val updateIntervalPref = mockk<Preference<Int>>(relaxed = true)
            every { libraryPreferences.updateInterval() } returns updateIntervalPref
            every { updateIntervalPref.set(any()) } answers { events += "set:${firstArg<Int>()}" }

            val viewModel =
                LibrarySettingsViewModel(
                    libraryPreferences = libraryPreferences,
                    preferences = preferences,
                    categoryUseCases = categoryUseCases,
                    applicationContext = application,
                    ioDispatcher = ioDispatcher,
                    setupLibraryUpdateTask = { interval -> events += "setup:$interval" },
                )

            // When
            viewModel.onUpdateIntervalChanged(24)

            // Then — preference is persisted before ioDispatcher runs setupLibraryUpdateTask
            assertEquals(listOf("set:24"), events)

            advanceUntilIdle()

            assertEquals(listOf("set:24", "setup:24"), events)
            verify(exactly = 1) { updateIntervalPref.set(24) }
        }

    @Test
    fun `given new restrictions when onUpdateRestrictionsChanged then persists preference before scheduling task on ioDispatcher`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val ioDispatcher = StandardTestDispatcher(testScheduler)
            val events = mutableListOf<String>()
            val restrictions = setOf("wifi", "ac")
            val restrictionsPref = mockk<Preference<Set<String>>>(relaxed = true)
            every { libraryPreferences.autoUpdateDeviceRestrictions() } returns restrictionsPref
            every { restrictionsPref.set(any()) } answers
                {
                    events += "set:${firstArg<Set<String>>().sorted().joinToString(",")}"
                }

            val viewModel =
                LibrarySettingsViewModel(
                    libraryPreferences = libraryPreferences,
                    preferences = preferences,
                    categoryUseCases = categoryUseCases,
                    applicationContext = application,
                    ioDispatcher = ioDispatcher,
                    setupLibraryUpdateTask = { interval -> events += "setup:$interval" },
                )

            // When
            viewModel.onUpdateRestrictionsChanged(restrictions)

            // Then — preference is persisted before ioDispatcher runs setupLibraryUpdateTask
            assertEquals(listOf("set:ac,wifi"), events)

            advanceUntilIdle()

            assertEquals(listOf("set:ac,wifi", "setup:null"), events)
            verify(exactly = 1) { restrictionsPref.set(restrictions) }
        }
}

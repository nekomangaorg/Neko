package eu.kanade.tachiyomi.ui.setting

import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.merged.suwayomi.LoginMode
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
import kotlinx.coroutines.flow.emptyFlow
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
class MergeSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var preferences: PreferencesHelper
    private lateinit var sourceManager: SourceManager
    private lateinit var suwayomiLoginModePref: FakePreference<LoginMode>
    private lateinit var hasRequestedLocalNetworkAccessPref: FakePreference<Boolean>

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        suwayomiLoginModePref = FakePreference("suwayomi_login_mode", LoginMode.None)
        hasRequestedLocalNetworkAccessPref = FakePreference("has_requested_local_network", false)

        val sourceUrlPref =
            mockk<Preference<String>>(relaxed = true) { every { changes() } returns emptyFlow() }

        preferences =
            mockk(relaxed = true) {
                every { suwayomiLoginMode() } returns suwayomiLoginModePref
                every { hasRequestedLocalNetworkAccess() } returns
                    hasRequestedLocalNetworkAccessPref
                every { sourceUrl(any()) } returns sourceUrlPref
            }

        sourceManager = mockk(relaxed = true)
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
            val viewModel = MergeSettingsViewModel(preferences, sourceManager)

            // Then
            assertEquals(
                MergeSettingsUiState(
                    suwayomiLoginMode = LoginMode.None,
                    hasRequestedLocalNetworkAccess = false,
                ),
                viewModel.uiState.value,
            )
        }

    @Test
    fun `given suwayomiLoginMode and local network setters when invoked then updates preferences and uiState`() =
        runTest(testDispatcher) {
            // Given
            val viewModel = MergeSettingsViewModel(preferences, sourceManager)

            // When
            viewModel.setSuwayomiLoginMode(LoginMode.BasicAuth)
            viewModel.markLocalNetworkAccessRequested()
            advanceUntilIdle()

            // Then
            assertEquals(LoginMode.BasicAuth, suwayomiLoginModePref.get())
            assertEquals(true, hasRequestedLocalNetworkAccessPref.get())
            assertEquals(
                MergeSettingsUiState(
                    suwayomiLoginMode = LoginMode.BasicAuth,
                    hasRequestedLocalNetworkAccess = true,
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

package eu.kanade.tachiyomi.ui.setting

import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.merged.suwayomi.LoginMode
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference

class MergeSettingsViewModelTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private lateinit var preferences: PreferencesHelper
    private lateinit var sourceManager: SourceManager
    private lateinit var suwayomiLoginModePref: FakePreference<LoginMode>
    private lateinit var hasRequestedLocalNetworkAccessPref: FakePreference<Boolean>

    @BeforeEach
    fun setup() {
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

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given initial preferences when created then uiState reflects initial values`() =
        runTest(mainDispatcherExtension.testDispatcher) {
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
        runTest(mainDispatcherExtension.testDispatcher) {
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

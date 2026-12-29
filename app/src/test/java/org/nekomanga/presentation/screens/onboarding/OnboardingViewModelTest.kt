package org.nekomanga.presentation.screens.onboarding

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.R
import org.nekomanga.domain.storage.StoragePreferences
import org.nekomanga.domain.theme.Themes
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.storage.canHostAppDirectories
import org.nekomanga.presentation.theme.nightMode
import tachiyomi.core.preference.Preference
import tachiyomi.core.util.storage.displayablePath
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApp: Application
    private lateinit var mockContentResolver: ContentResolver
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockStoragePreferences: StoragePreferences

    private lateinit var lightThemeFlow: MutableStateFlow<Themes>
    private lateinit var darkThemeFlow: MutableStateFlow<Themes>
    private lateinit var nightModeFlow: MutableStateFlow<Int>
    private lateinit var baseStorageDirFlow: MutableStateFlow<String>

    private lateinit var lightThemePref: Preference<Themes>
    private lateinit var darkThemePref: Preference<Themes>
    private lateinit var nightModePref: Preference<Int>
    private lateinit var baseStorageDirPref: Preference<String>

    private lateinit var viewModel: OnboardingViewModel

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        Dispatchers.setMain(testDispatcher)

        mockApp = mockk(relaxed = true)
        mockContentResolver = mockk(relaxed = true)
        mockPreferences = mockk(relaxed = true)
        mockStoragePreferences = mockk(relaxed = true)

        every { mockApp.contentResolver } returns mockContentResolver

        lightThemeFlow = MutableStateFlow(Themes.Neko)
        darkThemeFlow = MutableStateFlow(Themes.Neko)
        nightModeFlow = MutableStateFlow(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        baseStorageDirFlow = MutableStateFlow("")

        lightThemePref = mockk {
            every { get() } answers { lightThemeFlow.value }
            every { changes() } returns lightThemeFlow
            every { set(any()) } answers { lightThemeFlow.value = firstArg() }
        }
        darkThemePref = mockk {
            every { get() } answers { darkThemeFlow.value }
            every { changes() } returns darkThemeFlow
            every { set(any()) } answers { darkThemeFlow.value = firstArg() }
        }
        nightModePref = mockk {
            every { get() } answers { nightModeFlow.value }
            every { changes() } returns nightModeFlow
            every { set(any()) } answers { nightModeFlow.value = firstArg() }
        }
        baseStorageDirPref = mockk {
            every { get() } answers { baseStorageDirFlow.value }
            every { changes() } returns baseStorageDirFlow
            every { defaultValue() } returns ""
            every { isSet() } answers { baseStorageDirFlow.value.isNotBlank() }
            every { set(any()) } answers { baseStorageDirFlow.value = firstArg() }
        }

        every { mockPreferences.lightTheme() } returns lightThemePref
        every { mockPreferences.darkTheme() } returns darkThemePref
        every { mockPreferences.nightMode() } returns nightModePref
        every { mockStoragePreferences.baseStorageDirectory() } returns baseStorageDirPref

        viewModel = createViewModel()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
    }

    private fun createViewModel(): OnboardingViewModel {
        return OnboardingViewModel(
            app = mockApp,
            preferences = mockPreferences,
            storagePreferences = mockStoragePreferences,
            ioDispatcher = testDispatcher,
        )
    }

    @Test
    fun `given OnboardingViewModel class then public zero-arg constructor exists for ViewModelProvider`() {
        val noArgConstructor = OnboardingViewModel::class.java.getDeclaredConstructor()
        assertNotNull(noArgConstructor)
    }

    @Test
    fun `given Injekt singletons registered when instantiating via zero-arg constructor then ViewModel resolves dependencies cleanly`() {
        Injekt.addSingleton(mockApp)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockStoragePreferences)

        val instance = OnboardingViewModel::class.java.getDeclaredConstructor().newInstance()

        assertEquals(
            UiText.StringResource(R.string.no_location_set),
            instance.uiState.value.storageStepUiState.currentStoragePath,
        )
        assertEquals(Themes.Neko, instance.uiState.value.themeStepUiState.lightTheme)
    }

    @Test
    fun `given initial state when storage is unset then uiState has no_location_set and isStorageConfigured false`() =
        runTest {
            val state = viewModel.uiState.value
            assertEquals(
                UiText.StringResource(R.string.no_location_set),
                state.storageStepUiState.currentStoragePath,
            )
            assertFalse(state.storageStepUiState.isStorageConfigured)
            assertEquals(Themes.Neko, state.themeStepUiState.lightTheme)
            assertEquals(Themes.Neko, state.themeStepUiState.darkTheme)
            assertEquals(
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                state.themeStepUiState.nightMode,
            )
            assertTrue(state.themeStepUiState.followSystemTheme)
        }

    @Test
    fun `given preconfigured storage when initialized then initial state shows loading until IO flow resolves`() =
        runTest {
            mockkStatic(Uri::class)
            mockkStatic(UniFile::class)
            mockkStatic("tachiyomi.core.util.storage.UniFileExtensionsKt")

            val mockUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { Uri.parse("content://storage/Neko") } returns mockUri
            every { UniFile.fromUri(mockApp, mockUri) } returns mockUniFile
            every { mockUniFile.displayablePath } returns "/storage/emulated/0/Neko"

            baseStorageDirFlow.value = "content://storage/Neko"
            val freshViewModel = createViewModel()

            assertEquals(
                UiText.StringResource(R.string.loading),
                freshViewModel.uiState.value.storageStepUiState.currentStoragePath,
            )
            assertFalse(freshViewModel.uiState.value.storageStepUiState.isStorageConfigured)

            val collectJob = launch { freshViewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(
                UiText.String("/storage/emulated/0/Neko"),
                freshViewModel.uiState.value.storageStepUiState.currentStoragePath,
            )
            assertTrue(freshViewModel.uiState.value.storageStepUiState.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given valid storage uri when baseStorageDirectory changes then uiState updates displayable path and configured flag`() =
        runTest {
            mockkStatic(Uri::class)
            mockkStatic(UniFile::class)
            mockkStatic("tachiyomi.core.util.storage.UniFileExtensionsKt")

            val mockUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { Uri.parse("content://storage/Neko") } returns mockUri
            every { UniFile.fromUri(mockApp, mockUri) } returns mockUniFile
            every { mockUniFile.displayablePath } returns "/storage/emulated/0/Neko"

            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            baseStorageDirPref.set("content://storage/Neko")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(
                UiText.String("/storage/emulated/0/Neko"),
                state.storageStepUiState.currentStoragePath,
            )
            assertTrue(state.storageStepUiState.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given unresolvable storage uri when baseStorageDirectory changes then uiState falls back to invalid location and isStorageConfigured false`() =
        runTest {
            mockkStatic(Uri::class)
            mockkStatic(UniFile::class)

            val mockUri = mockk<Uri>()
            every { Uri.parse("content://invalid") } returns mockUri
            every { UniFile.fromUri(mockApp, mockUri) } returns null

            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            baseStorageDirPref.set("content://invalid")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(
                UiText.StringResource(R.string.invalid_location, "content://invalid"),
                state.storageStepUiState.currentStoragePath,
            )
            assertFalse(state.storageStepUiState.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given exception resolving storage uri when baseStorageDirectory changes then uiState falls back to invalid location and isStorageConfigured false`() =
        runTest {
            mockkStatic(Uri::class)
            every { Uri.parse("content://throws") } throws IllegalArgumentException("Bad URI")

            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            baseStorageDirPref.set("content://throws")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(
                UiText.StringResource(R.string.invalid_location, "content://throws"),
                state.storageStepUiState.currentStoragePath,
            )
            assertFalse(state.storageStepUiState.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given valid hostable uri when onStorageLocationSelected then takes permission and saves uri`() =
        runTest {
            mockkStatic(UniFile::class)
            mockkStatic("org.nekomanga.presentation.components.storage.StorageLocationKt")

            val selectedUri = mockk<Uri>()
            val resolvedUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { resolvedUri.toString() } returns "content://tree/neko"
            every { UniFile.fromUri(mockApp, selectedUri) } returns mockUniFile
            every { mockUniFile.canHostAppDirectories() } returns true
            every { mockUniFile.uri } returns resolvedUri

            val events = mutableListOf<OnboardingEvent>()
            val collectJob = launch { viewModel.eventChannel.collect { events.add(it) } }

            viewModel.onStorageLocationSelected(selectedUri)
            advanceUntilIdle()

            val expectedFlags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            verify { mockContentResolver.takePersistableUriPermission(selectedUri, expectedFlags) }
            verify { baseStorageDirPref.set("content://tree/neko") }
            assertTrue(events.isEmpty())

            collectJob.cancel()
        }

    @Test
    fun `given SecurityException on persistable permission when onStorageLocationSelected then emits unsupported toast and still saves hostable uri`() =
        runTest {
            mockkStatic(UniFile::class)
            mockkStatic("org.nekomanga.presentation.components.storage.StorageLocationKt")

            val selectedUri = mockk<Uri>()
            val resolvedUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { resolvedUri.toString() } returns "content://tree/inkbook"
            every { mockContentResolver.takePersistableUriPermission(selectedUri, any()) } throws
                SecurityException("Not supported")
            every { UniFile.fromUri(mockApp, selectedUri) } returns mockUniFile
            every { mockUniFile.canHostAppDirectories() } returns true
            every { mockUniFile.uri } returns resolvedUri

            viewModel.onStorageLocationSelected(selectedUri)
            advanceUntilIdle()

            verify { baseStorageDirPref.set("content://tree/inkbook") }
            assertEquals(
                OnboardingEvent.ShowToast(
                    UiText.StringResource(R.string.file_picker_uri_permission_unsupported),
                ),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given non-hostable directory when onStorageLocationSelected then does not save uri and emits invalid location toast`() =
        runTest {
            mockkStatic(UniFile::class)
            mockkStatic("org.nekomanga.presentation.components.storage.StorageLocationKt")
            mockkStatic("tachiyomi.core.util.storage.UniFileExtensionsKt")

            val selectedUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { UniFile.fromUri(mockApp, selectedUri) } returns mockUniFile
            every { mockUniFile.canHostAppDirectories() } returns false
            every { mockUniFile.displayablePath } returns "/Downloads"

            viewModel.onStorageLocationSelected(selectedUri)
            advanceUntilIdle()

            verify(exactly = 0) { baseStorageDirPref.set(any()) }
            assertEquals(
                OnboardingEvent.ShowToast(
                    UiText.StringResource(R.string.invalid_location, "/Downloads"),
                ),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given following system and unselected dark theme when onThemeSelected then saves theme without changing nightMode and emits recreate`() =
        runTest {
            viewModel.onThemeSelected(Themes.Monet, isDark = true)
            advanceUntilIdle()

            verify { darkThemePref.set(Themes.Monet) }
            verify(exactly = 0) { nightModePref.set(any()) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = null),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given following system and already selected dark theme when onThemeSelected then switches nightMode to MODE_NIGHT_YES and emits recreate`() =
        runTest {
            viewModel.onThemeSelected(Themes.Neko, isDark = true)
            advanceUntilIdle()

            verify { darkThemePref.set(Themes.Neko) }
            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_YES) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = AppCompatDelegate.MODE_NIGHT_YES),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given following system and already selected light theme when onThemeSelected then switches nightMode to MODE_NIGHT_NO and emits recreate`() =
        runTest {
            viewModel.onThemeSelected(Themes.Neko, isDark = false)
            advanceUntilIdle()

            verify { lightThemePref.set(Themes.Neko) }
            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_NO) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = AppCompatDelegate.MODE_NIGHT_NO),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given not following system and light theme selected when onThemeSelected then saves light theme sets MODE_NIGHT_NO and emits recreate`() =
        runTest {
            nightModeFlow.value = AppCompatDelegate.MODE_NIGHT_YES

            viewModel.onThemeSelected(Themes.Purple, isDark = false)
            advanceUntilIdle()

            verify { lightThemePref.set(Themes.Purple) }
            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_NO) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = AppCompatDelegate.MODE_NIGHT_NO),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given follow system toggled true when onFollowSystemToggle then night mode is set to follow system and emits recreate`() =
        runTest {
            nightModeFlow.value = AppCompatDelegate.MODE_NIGHT_YES

            viewModel.onFollowSystemToggle(follow = true, isCurrentlyInNightMode = true)
            advanceUntilIdle()

            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM) }
            assertEquals(
                OnboardingEvent.RecreateActivity(
                    nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                ),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given follow system toggled false in night mode when onFollowSystemToggle then sets MODE_NIGHT_YES without recreating`() =
        runTest {
            val events = mutableListOf<OnboardingEvent>()
            val collectJob = launch { viewModel.eventChannel.collect { events.add(it) } }

            viewModel.onFollowSystemToggle(follow = false, isCurrentlyInNightMode = true)
            advanceUntilIdle()

            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_YES) }
            assertTrue(events.isEmpty())

            collectJob.cancel()
        }

    @Test
    fun `given follow system toggled false in light mode when onFollowSystemToggle then sets MODE_NIGHT_NO without recreating`() =
        runTest {
            val events = mutableListOf<OnboardingEvent>()
            val collectJob = launch { viewModel.eventChannel.collect { events.add(it) } }

            viewModel.onFollowSystemToggle(follow = false, isCurrentlyInNightMode = false)
            advanceUntilIdle()

            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_NO) }
            assertTrue(events.isEmpty())

            collectJob.cancel()
        }

    @Test
    fun `given theme preferences change when uiState collected then themeStepUiState reflects updated values`() =
        runTest {
            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            lightThemePref.set(Themes.Purple)
            darkThemePref.set(Themes.Monet)
            nightModePref.set(AppCompatDelegate.MODE_NIGHT_NO)
            advanceUntilIdle()

            val themeState = viewModel.uiState.value.themeStepUiState
            assertEquals(Themes.Purple, themeState.lightTheme)
            assertEquals(Themes.Monet, themeState.darkTheme)
            assertEquals(AppCompatDelegate.MODE_NIGHT_NO, themeState.nightMode)
            assertFalse(themeState.followSystemTheme)

            collectJob.cancel()
        }

    @Test
    fun `given OnboardingStep enum then next and previous clamp cleanly at boundaries`() {
        assertTrue(OnboardingStep.Welcome.isFirst)
        assertFalse(OnboardingStep.Welcome.isLast)
        assertEquals(OnboardingStep.Welcome, OnboardingStep.Welcome.previous())
        assertEquals(OnboardingStep.Theme, OnboardingStep.Welcome.next())
        assertEquals(OnboardingStep.Storage, OnboardingStep.Theme.next())
        assertEquals(OnboardingStep.Permissions, OnboardingStep.Storage.next())
        assertTrue(OnboardingStep.Permissions.isLast)
        assertEquals(OnboardingStep.Permissions, OnboardingStep.Permissions.next())
        assertEquals(OnboardingStep.Storage, OnboardingStep.Permissions.previous())
    }

    @Test
    fun `given configured storage when cleared back to blank then uiState resets to no_location_set and isStorageConfigured false`() =
        runTest {
            mockkStatic(Uri::class)
            mockkStatic(UniFile::class)
            mockkStatic("tachiyomi.core.util.storage.UniFileExtensionsKt")

            val mockUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { Uri.parse("content://storage/Neko") } returns mockUri
            every { UniFile.fromUri(mockApp, mockUri) } returns mockUniFile
            every { mockUniFile.displayablePath } returns "/storage/emulated/0/Neko"

            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            baseStorageDirPref.set("content://storage/Neko")
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.storageStepUiState.isStorageConfigured)

            baseStorageDirPref.set("")
            advanceUntilIdle()

            val state = viewModel.uiState.value.storageStepUiState
            assertEquals(UiText.StringResource(R.string.no_location_set), state.currentStoragePath)
            assertFalse(state.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given uri matching non-empty defaultValue when baseStorageDirectory changes then uiState treats it as unconfigured`() =
        runTest {
            every { baseStorageDirPref.defaultValue() } returns "default://unset"
            baseStorageDirFlow.value = "default://unset"
            val freshViewModel = createViewModel()

            val collectJob = launch { freshViewModel.uiState.collect {} }
            advanceUntilIdle()

            val state = freshViewModel.uiState.value.storageStepUiState
            assertEquals(UiText.StringResource(R.string.no_location_set), state.currentStoragePath)
            assertFalse(state.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given displayablePath throws when baseStorageDirectory changes then uiState falls back to invalid_location and isStorageConfigured false`() =
        runTest {
            mockkStatic(Uri::class)
            mockkStatic(UniFile::class)
            mockkStatic("tachiyomi.core.util.storage.UniFileExtensionsKt")

            val mockUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { Uri.parse("content://storage/nodisplay") } returns mockUri
            every { UniFile.fromUri(mockApp, mockUri) } returns mockUniFile
            every { mockUniFile.displayablePath } throws IllegalStateException("Path unavailable")

            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            baseStorageDirPref.set("content://storage/nodisplay")
            advanceUntilIdle()

            val state = viewModel.uiState.value.storageStepUiState
            assertEquals(
                UiText.StringResource(R.string.invalid_location, "content://storage/nodisplay"),
                state.currentStoragePath,
            )
            assertFalse(state.isStorageConfigured)

            collectJob.cancel()
        }

    @Test
    fun `given UniFile fromUri returns null when onStorageLocationSelected then does not save and emits invalid location toast with uri string`() =
        runTest {
            mockkStatic(UniFile::class)

            val selectedUri = mockk<Uri>()
            every { selectedUri.toString() } returns "content://tree/missing"
            every { UniFile.fromUri(mockApp, selectedUri) } returns null

            viewModel.onStorageLocationSelected(selectedUri)
            advanceUntilIdle()

            verify(exactly = 0) { baseStorageDirPref.set(any()) }
            assertEquals(
                OnboardingEvent.ShowToast(
                    UiText.StringResource(R.string.invalid_location, "content://tree/missing"),
                ),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given UniFile fromUri throws exception when onStorageLocationSelected then does not save and emits invalid location toast with uri string`() =
        runTest {
            mockkStatic(UniFile::class)

            val selectedUri = mockk<Uri>()
            every { selectedUri.toString() } returns "content://tree/broken"
            every { UniFile.fromUri(mockApp, selectedUri) } throws
                IllegalStateException("Provider crashed")

            viewModel.onStorageLocationSelected(selectedUri)
            advanceUntilIdle()

            verify(exactly = 0) { baseStorageDirPref.set(any()) }
            assertEquals(
                OnboardingEvent.ShowToast(
                    UiText.StringResource(R.string.invalid_location, "content://tree/broken"),
                ),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given SecurityException and non-hostable directory when onStorageLocationSelected then emits both toasts in order and does not save`() =
        runTest {
            mockkStatic(UniFile::class)
            mockkStatic("org.nekomanga.presentation.components.storage.StorageLocationKt")
            mockkStatic("tachiyomi.core.util.storage.UniFileExtensionsKt")

            val selectedUri = mockk<Uri>()
            val mockUniFile = mockk<UniFile>()
            every { mockContentResolver.takePersistableUriPermission(selectedUri, any()) } throws
                SecurityException("Not supported")
            every { UniFile.fromUri(mockApp, selectedUri) } returns mockUniFile
            every { mockUniFile.canHostAppDirectories() } returns false
            every { mockUniFile.displayablePath } returns "/ReadOnly"

            val events = mutableListOf<OnboardingEvent>()
            val collectJob = launch { viewModel.eventChannel.collect { events.add(it) } }

            viewModel.onStorageLocationSelected(selectedUri)
            advanceUntilIdle()

            verify(exactly = 0) { baseStorageDirPref.set(any()) }
            assertEquals(
                listOf(
                    OnboardingEvent.ShowToast(
                        UiText.StringResource(R.string.file_picker_uri_permission_unsupported),
                    ),
                    OnboardingEvent.ShowToast(
                        UiText.StringResource(R.string.invalid_location, "/ReadOnly"),
                    ),
                ),
                events,
            )

            collectJob.cancel()
        }

    @Test
    fun `given following system and unselected light theme when onThemeSelected then saves light theme without changing nightMode and emits recreate`() =
        runTest {
            viewModel.onThemeSelected(Themes.Purple, isDark = false)
            advanceUntilIdle()

            verify { lightThemePref.set(Themes.Purple) }
            verify(exactly = 0) { nightModePref.set(any()) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = null),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given not following system MODE_NIGHT_NO and dark theme selected when onThemeSelected then saves dark theme sets MODE_NIGHT_YES and emits recreate`() =
        runTest {
            nightModeFlow.value = AppCompatDelegate.MODE_NIGHT_NO

            viewModel.onThemeSelected(Themes.Monet, isDark = true)
            advanceUntilIdle()

            verify { darkThemePref.set(Themes.Monet) }
            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_YES) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = AppCompatDelegate.MODE_NIGHT_YES),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given not following system MODE_NIGHT_YES and different dark theme selected when onThemeSelected then saves dark theme sets MODE_NIGHT_YES and emits recreate`() =
        runTest {
            nightModeFlow.value = AppCompatDelegate.MODE_NIGHT_YES

            viewModel.onThemeSelected(Themes.Purple, isDark = true)
            advanceUntilIdle()

            verify { darkThemePref.set(Themes.Purple) }
            verify { nightModePref.set(AppCompatDelegate.MODE_NIGHT_YES) }
            assertEquals(
                OnboardingEvent.RecreateActivity(nightMode = AppCompatDelegate.MODE_NIGHT_YES),
                viewModel.eventChannel.first(),
            )
        }

    @Test
    fun `given ThemeStepUiState with various night modes then followSystemTheme derives accurately`() {
        assertTrue(
            ThemeStepUiState(nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                .followSystemTheme,
        )
        assertFalse(
            ThemeStepUiState(nightMode = AppCompatDelegate.MODE_NIGHT_YES).followSystemTheme,
        )
        assertFalse(ThemeStepUiState(nightMode = AppCompatDelegate.MODE_NIGHT_NO).followSystemTheme)
        assertFalse(
            ThemeStepUiState(nightMode = AppCompatDelegate.MODE_NIGHT_UNSPECIFIED)
                .followSystemTheme,
        )
    }
}

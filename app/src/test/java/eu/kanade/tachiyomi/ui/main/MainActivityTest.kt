package eu.kanade.tachiyomi.ui.main

import android.app.Application
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import eu.kanade.tachiyomi.PreferenceModule
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.nekomanga.BuildConfig
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/** Runs only `onCreate`, so the screen is not drawn. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MainActivityTest {

    private val application = ApplicationProvider.getApplicationContext<Application>()

    private val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    /** The real one needs most of the app. */
    private val viewModel = mockk<MainActivityViewModel>(relaxed = true)

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.importModule(PreferenceModule(application))
        val preferences = Injekt.get<PreferencesHelper>()
        // After an app update, onCreate starts background tasks.
        preferences.lastVersionCode().set(BuildConfig.VERSION_CODE)
        every { viewModel.preferences } returns preferences
        // Android asks for its saved state. There is none.
        every { viewModel.getCloseable<AutoCloseable>(any()) } returns null
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given an open Neko when the launcher starts a second copy then the copy closes`() {
        assertTrue(closesItself(launcherIntent, isTaskRoot = false))
    }

    @Test
    fun `given a closed Neko when the launcher starts it then it stays open`() {
        assertFalse(closesItself(launcherIntent, isTaskRoot = true))
    }

    @Test
    fun `given an open Neko when something other than the launcher starts it then it stays open`() {
        assertFalse(closesItself(Intent(Intent.ACTION_MAIN), isTaskRoot = false))
    }

    @Test
    fun `given an open reader when it opens its settings then they stay open`() {
        val settingsIntent = MainActivity.openReaderSettings(application)

        assertFalse(closesItself(settingsIntent, isTaskRoot = false))
    }

    private fun closesItself(intent: Intent, isTaskRoot: Boolean): Boolean =
        Robolectric.buildActivity(MainActivity::class.java, intent).use { controller ->
            val activity = controller.get()
            shadowOf(activity).setIsTaskRoot(isTaskRoot)
            // The activity takes this view model and does not make its own.
            val factory = viewModelFactory { initializer { viewModel } }
            ViewModelProvider(activity, factory)[MainActivityViewModel::class]
            controller.create()
            activity.isFinishing
        }
}

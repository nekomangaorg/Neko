package eu.kanade.tachiyomi.ui.reader

import androidx.lifecycle.SavedStateHandle
import eu.kanade.tachiyomi.ui.reader.settings.PageLayout
import io.mockk.mockkClass
import java.lang.reflect.Type
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.presentation.screens.reader.ReaderSettingsAction
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@ExtendWith(InjektResetExtension::class)
class ReaderViewModelWebtoonSplitTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val readerPreferences = ReaderPreferences(InMemoryPreferenceStore())

    @BeforeEach
    fun setup() {
        Injekt = InjektScope(RelaxedRegistrar())
        Injekt.addSingleton(readerPreferences)
    }

    @Test
    fun `given Split double pages is stored when the reader opens then the viewer and the sheet use it`() =
        runTest {
            readerPreferences.webtoonPageLayout().set(PageLayout.SPLIT_PAGES.webtoonValue)
            readerPreferences.webtoonInvertDoublePages().set(true)

            val viewModel = ReaderViewModel(SavedStateHandle())

            val viewer = viewModel.state.value.viewerPreferences
            assertTrue(viewer.webtoonSplitDoublePages)
            assertTrue(viewer.webtoonInvertDoublePages)
            val sheet = viewModel.readerSettingsUiState.value
            assertEquals(PageLayout.SPLIT_PAGES, sheet.webtoonPageLayout)
        }

    @Test
    fun `given a page layout is picked in the sheet then the sheet and the open viewer follow`() =
        runTest {
            val viewModel = ReaderViewModel(SavedStateHandle())

            listOf(PageLayout.SPLIT_PAGES, PageLayout.SINGLE_PAGE).forEach { layout ->
                viewModel.onReaderSettingsAction(ReaderSettingsAction.SetWebtoonPageLayout(layout))
                advanceUntilIdle()

                assertEquals(layout, viewModel.readerSettingsUiState.value.webtoonPageLayout)
                assertEquals(
                    layout == PageLayout.SPLIT_PAGES,
                    viewModel.state.value.viewerPreferences.webtoonSplitDoublePages,
                )
            }
        }

    @Test
    fun `given Invert double pages is switched in the sheet then the open viewer follows`() =
        runTest {
            val viewModel = ReaderViewModel(SavedStateHandle())

            listOf(true, false).forEach { invert ->
                viewModel.onReaderSettingsAction(
                    ReaderSettingsAction.ToggleWebtoonInvertDoublePages(invert),
                )
                advanceUntilIdle()

                assertEquals(
                    invert,
                    viewModel.state.value.viewerPreferences.webtoonInvertDoublePages,
                )
            }
        }

    /**
     * Returns a relaxed mock for a class that the test does not add. A new dependency of the view
     * model then needs no change here.
     */
    private class RelaxedRegistrar : DefaultRegistrar() {
        @Suppress("UNCHECKED_CAST")
        override fun <R : Any> getInstance(forType: Type): R =
            getInstanceOrElse(forType) {
                mockkClass((forType as Class<R>).kotlin, relaxed = true)
            }
    }
}

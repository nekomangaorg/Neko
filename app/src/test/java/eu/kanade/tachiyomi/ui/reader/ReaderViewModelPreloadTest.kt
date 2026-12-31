package eu.kanade.tachiyomi.ui.reader

import android.content.res.Configuration
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.transform.Transformation
import eu.kanade.tachiyomi.data.coil.CropBordersTransformation
import eu.kanade.tachiyomi.data.coil.RotateWidePageTransformation
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import eu.kanade.tachiyomi.ui.reader.settings.PageLayout
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkClass
import io.mockk.verify
import java.lang.reflect.Type
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/**
 * Coil finds a preloaded page in the memory cache only when the viewer asks for it with the same
 * transformations.
 */
@OptIn(DelicateCoilApi::class)
@ExtendWith(InjektResetExtension::class)
class ReaderViewModelPreloadTest {

    @JvmField
    @RegisterExtension
    val mainDispatcherExtension = MainDispatcherExtension(UnconfinedTestDispatcher())

    private val readerPreferences = ReaderPreferences(InMemoryPreferenceStore())
    private val preferences = mockk<PreferencesHelper>(relaxed = true)
    private val screen = mockk<Configuration>()
    private val requests = CopyOnWriteArrayList<ImageRequest>()
    private val imageLoader = mockk<ImageLoader>()
    private val viewModels = mutableListOf<ReaderViewModel>()

    private val pages =
        List(6) { index -> ReaderPage(index = index).apply { status = Page.State.READY } }

    @BeforeEach
    fun setup() {
        Injekt = InjektScope(RelaxedRegistrar())
        Injekt.addSingleton(readerPreferences)
        Injekt.addSingleton(preferences)
        val chapter = ReaderChapter(Chapter.create().apply { id = 1L })
        pages.forEach { it.chapter = chapter }
        every { preferences.context.resources.configuration } returns screen
        setScreen(widthDp = 400, heightDp = 800)
        val finished = mockk<Disposable>(relaxed = true) { every { isDisposed } returns true }
        every { imageLoader.enqueue(capture(requests)) } returns finished
        SingletonImageLoader.setUnsafe(imageLoader)
    }

    @AfterEach
    fun tearDown() {
        // The preload runs on Dispatchers.IO. If it still runs after the test, it uses the mocks of
        // the next test, and its exception fails a test in another class.
        runBlocking {
            viewModels.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() }
        }
        SingletonImageLoader.reset()
    }

    @Test
    fun `given Crop borders is on in the webtoon viewer then its pages are preloaded cropped`() {
        readerPreferences.cropBordersWebtoon().set(true)

        listOf(false, true).forEach { splitTallImages ->
            requests.clear()
            readerPreferences.splitTallImagesReader().set(splitTallImages)
            // The reader found out before that this page is not tall
            pages[2].precomputedSplits = emptyList()

            readerWith(pages.map { ReaderUiItem.Page(it) }).updateWebtoonActiveIndex(0)

            assertEquals(listOf(CROP_SIDES), preloadOf(pages[1]).transformations)
            assertEquals(listOf(CROP_SIDES), preloadOf(pages[2]).transformations)
        }
    }

    @Test
    fun `given double pages are split in the webtoon viewer then they are preloaded uncropped`() {
        readerPreferences.cropBordersWebtoon().set(true)
        readerPreferences.webtoonPageLayout().set(PageLayout.SPLIT_PAGES.webtoonValue)

        readerWith(pages.map { ReaderUiItem.Page(it) }).updateWebtoonActiveIndex(0)

        assertEquals(
            listOf(CropBordersTransformation(cropTopBottom = false, cropWidePages = false)),
            preloadOf(pages[1]).transformations,
        )
    }

    @Test
    fun `given a tall page is split in slices then they are preloaded without a transformation`() {
        readerPreferences.cropBordersWebtoon().set(true)
        readerPreferences.splitTallImagesReader().set(true)
        val (first, second) =
            pages.take(2).map { ReaderPageSplit(page = it, topOffset = 0, splitHeight = 1000) }
        pages[1].precomputedSplits = listOf(second)
        val items = listOf(ReaderUiItem.SplitPage(first), ReaderUiItem.Page(pages[1]))

        readerWith(items).updateWebtoonActiveIndex(0)

        assertEquals(emptyList<Transformation>(), preloadOf(first).transformations)
        assertEquals(emptyList<Transformation>(), preloadOf(second).transformations)
    }

    @Test
    fun `given Crop borders is on in the paged viewer then both pages of a pair are preloaded cropped`() {
        readerPreferences.cropBorders().set(true)
        readerPreferences.doublePageRotate().set(true)

        readerWith(listOf(ReaderUiItem.Page(pages[0], extraPage = pages[1])))
            .updatePagerActiveIndex(0, isRtl = false)

        assertEquals(listOf(CROP_ALL), preloadOf(pages[0]).transformations)
        assertEquals(listOf(CROP_ALL), preloadOf(pages[1]).transformations)
    }

    @Test
    fun `given a wide page is split in halves then they are preloaded without a transformation`() {
        readerPreferences.cropBorders().set(true)
        readerPreferences.doublePageRotate().set(true)
        pages[0].firstHalf = true

        readerWith(listOf(ReaderUiItem.Page(pages[0]))).updatePagerActiveIndex(0, isRtl = false)

        assertEquals(emptyList<Transformation>(), preloadOf(pages[0]).transformations)
    }

    @Test
    fun `given a tall screen and wide pages are rotated then pages are preloaded rotated`() {
        readerPreferences.cropBorders().set(true)
        readerPreferences.doublePageRotate().set(true)
        readerPreferences.doublePageRotateReverse().set(true)

        readerWith(pages.map { ReaderUiItem.Page(it) }).updatePagerActiveIndex(0, isRtl = false)

        assertEquals(
            listOf(CROP_ALL, RotateWidePageTransformation(rotateWide = true, reverse = true)),
            preloadOf(pages[1]).transformations,
        )
    }

    @Test
    fun `given the screen is turned then the next page turn preloads pages without the rotation`() {
        readerPreferences.doublePageRotate().set(true)
        val viewModel = readerWith(pages.map { ReaderUiItem.Page(it) })
        viewModel.updatePagerActiveIndex(0, isRtl = false)
        assertEquals(
            listOf(RotateWidePageTransformation()),
            preloadOf(pages[1]).transformations,
        )

        requests.clear()
        setScreen(widthDp = 800, heightDp = 400)
        viewModel.updatePagerActiveIndex(1, isRtl = false)

        assertEquals(emptyList<Transformation>(), preloadOf(pages[1]).transformations)
    }

    @Test
    fun `given Crop borders is switched on while reading then the next page turn preloads pages again`() {
        val viewModel = readerWith(pages.map { ReaderUiItem.Page(it) })
        viewModel.updateWebtoonActiveIndex(0)
        assertEquals(emptyList<Transformation>(), preloadOf(pages[2]).transformations)

        requests.clear()
        readerPreferences.cropBordersWebtoon().set(true)
        viewModel.updateWebtoonActiveIndex(1)

        assertEquals(listOf(CROP_SIDES), preloadOf(pages[2]).transformations)
    }

    @Test
    fun `given Crop borders is on then a page turn does not preload the same pages again`() {
        readerPreferences.cropBordersWebtoon().set(true)
        val viewModel = readerWith(pages.map { ReaderUiItem.Page(it) })
        viewModel.updateWebtoonActiveIndex(0)
        preloadOf(pages[2])

        viewModel.updateWebtoonActiveIndex(1)
        runBlocking {
            withTimeout(5000) {
                viewModel.preloadController.state.first { it.activeIndex == 1 && it.isIdle }
            }
        }

        assertEquals(1, requests.count { it.data == pages[2] })
    }

    @Test
    fun `given Crop borders is on when a page is loaded again then it is preloaded cropped again`() {
        readerPreferences.cropBordersWebtoon().set(true)
        val item = ReaderUiItem.Page(pages[0])
        val viewModel = readerWith(listOf(item))
        viewModel.updateWebtoonActiveIndex(0)
        preloadOf(pages[0])

        requests.clear()
        viewModel.preloadController.retryPage(item)

        assertEquals(listOf(CROP_SIDES), preloadOf(pages[0]).transformations)
    }

    @Test
    fun `given no setting changes the pages then the cache key names no transformations`() {
        readerWith(pages.map { ReaderUiItem.Page(it) }).updateWebtoonActiveIndex(0)

        // Coil adds this entry for an empty list too, and the viewer asks without it
        assertFalse("coil#transformations" in preloadOf(pages[1]).memoryCacheKeyExtras)
    }

    private fun readerWith(items: List<ReaderUiItem>): ReaderViewModel {
        val viewModel = ReaderViewModel(SavedStateHandle())
        viewModels += viewModel
        viewModel.setViewerItems(items)
        return viewModel
    }

    /** Waits until the reader preloads [data] and returns the last request for it. */
    private fun preloadOf(data: Any): ImageRequest {
        verify(timeout = 5000, atLeast = 1) {
            imageLoader.enqueue(match { it.data == data && it in requests })
        }
        return requests.last { it.data == data }
    }

    private fun setScreen(widthDp: Int, heightDp: Int) {
        screen.screenWidthDp = widthDp
        screen.screenHeightDp = heightDp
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

    private companion object {
        val CROP_SIDES = CropBordersTransformation(cropTopBottom = false)
        val CROP_ALL = CropBordersTransformation(cropTopBottom = true)
    }
}

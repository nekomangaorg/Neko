package eu.kanade.tachiyomi.ui.reader

import androidx.lifecycle.SavedStateHandle
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkClass
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import java.lang.reflect.Type
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.screens.reader.ReaderSettingsAction
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@ExtendWith(InjektResetExtension::class)
class ReaderViewModelSettingsSheetTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val store = InMemoryPreferenceStore()
    private val readerPreferences = ReaderPreferences(store)
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val chapterItemFilter: ChapterItemFilter = mockk {
        every { filterChaptersForReader(any(), any(), any(), any()) } answers { firstArg() }
    }

    @BeforeEach
    fun setup() {
        Injekt = InjektScope(RelaxedRegistrar())
        Injekt.addSingleton(readerPreferences)
        Injekt.addSingleton(SecurityPreferences(store))
        Injekt.addSingleton(LibraryPreferences(store))
        Injekt.addSingleton(MangaDetailsPreferences(store))
        Injekt.addSingleton(MangaDexPreferences(store))
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(chapterItemFilter)

        coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns
            listOf(
                Chapter.create().apply {
                    id = CHAPTER_ID
                    manga_id = MANGA_ID
                    url = "/chapter/$CHAPTER_ID"
                    name = "Ch.1"
                    chapter_txt = "Ch.1"
                },
            )

        mockkObject(NotificationReceiver.Companion)
        every { NotificationReceiver.dismissNotification(any(), any(), any()) } just runs
        mockkConstructor(ChapterLoader::class)
        coEvery { anyConstructed<ChapterLoader>().loadChapter(any()) } just runs
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given Disable gaps is on when the reader opens then the sheet shows it on`() = runTest {
        readerPreferences.webtoonDisableGaps().set(true)

        val sheet = ReaderViewModel(SavedStateHandle()).readerSettingsUiState.value

        assertTrue(sheet.webtoonDisableGaps)
    }

    @Test
    fun `given Disable gaps is switched in the sheet then the sheet and the open viewer follow`() =
        runTest {
            val viewModel = ReaderViewModel(SavedStateHandle())

            listOf(true, false).forEach { disabled ->
                viewModel.onReaderSettingsAction(
                    ReaderSettingsAction.ToggleWebtoonDisableGaps(disabled),
                )
                advanceUntilIdle()

                assertEquals(disabled, readerPreferences.webtoonDisableGaps().get())
                assertEquals(disabled, viewModel.readerSettingsUiState.value.webtoonDisableGaps)
                assertEquals(disabled, viewModel.state.value.viewerPreferences.webtoonDisableGaps)
            }
        }

    @Test
    fun `given a manga is open then the sheet knows if it is a long strip`() = runTest {
        mapOf("Action, Long Strip" to true, "Action" to false).forEach { (tags, isLongStrip) ->
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns
                Manga.create("/title/$MANGA_UUID", "Title").apply {
                    id = MANGA_ID
                    viewer_flags = 0
                    genre = tags
                }
            val viewModel = ReaderViewModel(SavedStateHandle())

            assertTrue(viewModel.init(MANGA_ID, CHAPTER_ID).getOrThrow())
            advanceUntilIdle()

            assertEquals(isLongStrip, viewModel.readerSettingsUiState.value.isLongStrip, tags)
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

    private companion object {
        const val MANGA_ID = 1L
        const val CHAPTER_ID = 3L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
    }
}

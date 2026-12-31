package eu.kanade.tachiyomi.ui.setting

import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference

class DownloadSettingsViewModelTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private lateinit var readerPreferences: ReaderPreferences
    private lateinit var preferences: PreferencesHelper
    private lateinit var categoryRepository: CategoryRepository

    private lateinit var downloadOnlyOverUnmeteredPref: Preference<Boolean>
    private lateinit var saveChaptersAsCBZPref: Preference<Boolean>
    private lateinit var removeAfterMarkedAsReadPref: Preference<Boolean>
    private lateinit var removeAfterReadSlotsPref: Preference<Int>
    private lateinit var downloadNewChaptersPref: Preference<Boolean>
    private lateinit var downloadNewChaptersInCategoriesPref: Preference<Set<String>>
    private lateinit var excludeCategoriesInDownloadNewPref: Preference<Set<String>>
    private lateinit var autoDownloadWhileReadingPref: Preference<Int>
    private lateinit var deleteRemovedChaptersPref: Preference<Int>

    @BeforeEach
    fun setup() {
        readerPreferences = mockk(relaxed = true)
        preferences = mockk()
        categoryRepository = mockk()

        downloadOnlyOverUnmeteredPref = mockPreference(true)
        saveChaptersAsCBZPref = mockPreference(true)
        removeAfterMarkedAsReadPref = mockPreference(false)
        removeAfterReadSlotsPref = mockPreference(-1)
        downloadNewChaptersPref = mockPreference(false)
        downloadNewChaptersInCategoriesPref = mockPreference(emptySet())
        excludeCategoriesInDownloadNewPref = mockPreference(emptySet())
        autoDownloadWhileReadingPref = mockPreference(0)
        deleteRemovedChaptersPref = mockPreference(0)

        every { preferences.downloadOnlyOverUnmetered() } returns downloadOnlyOverUnmeteredPref
        every { preferences.saveChaptersAsCBZ() } returns saveChaptersAsCBZPref
        every { preferences.removeAfterMarkedAsRead() } returns removeAfterMarkedAsReadPref
        every { preferences.removeAfterReadSlots() } returns removeAfterReadSlotsPref
        every { preferences.downloadNewChapters() } returns downloadNewChaptersPref
        every { preferences.downloadNewChaptersInCategories() } returns
            downloadNewChaptersInCategoriesPref
        every { preferences.excludeCategoriesInDownloadNew() } returns
            excludeCategoriesInDownloadNewPref
        every { preferences.autoDownloadWhileReading() } returns autoDownloadWhileReadingPref
        every { preferences.deleteRemovedChapters() } returns deleteRemovedChaptersPref
        every { categoryRepository.observeCategories() } returns emptyFlow()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given custom preferences when initialized then uiState maps all initial values and exposes readerPreferences`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { downloadOnlyOverUnmeteredPref.get() } returns false
            every { saveChaptersAsCBZPref.get() } returns false
            every { removeAfterMarkedAsReadPref.get() } returns true
            every { removeAfterReadSlotsPref.get() } returns 3
            every { downloadNewChaptersPref.get() } returns true
            every { downloadNewChaptersInCategoriesPref.get() } returns setOf("1", "2")
            every { excludeCategoriesInDownloadNewPref.get() } returns setOf("5")
            every { autoDownloadWhileReadingPref.get() } returns 4
            every { deleteRemovedChaptersPref.get() } returns 2

            // When
            val viewModel = createViewModel()

            // Then
            assertSame(readerPreferences, viewModel.readerPreferences)
            assertEquals(
                DownloadSettingsUiState(
                    downloadOnlyOverUnmetered = false,
                    saveChaptersAsCBZ = false,
                    removeAfterMarkedAsRead = true,
                    removeAfterReadSlots = 3,
                    downloadNewChapters = true,
                    includedCategories = setOf("1", "2"),
                    excludedCategories = setOf("5"),
                    autoDownloadWhileReading = 4,
                    deleteRemovedChapters = 2,
                ),
                viewModel.uiState.value,
            )
        }

    @Test
    fun `given preference changes flows when new values emit then uiState updates reactively`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val unmeteredChanges = MutableSharedFlow<Boolean>()
            val cbzChanges = MutableSharedFlow<Boolean>()
            val removeReadChanges = MutableSharedFlow<Boolean>()
            val slotsChanges = MutableSharedFlow<Int>()
            val downloadNewChanges = MutableSharedFlow<Boolean>()
            val includedChanges = MutableSharedFlow<Set<String>>()
            val excludedChanges = MutableSharedFlow<Set<String>>()
            val autoDownloadChanges = MutableSharedFlow<Int>()
            val deleteRemovedChanges = MutableSharedFlow<Int>()

            every { downloadOnlyOverUnmeteredPref.changes() } returns unmeteredChanges
            every { saveChaptersAsCBZPref.changes() } returns cbzChanges
            every { removeAfterMarkedAsReadPref.changes() } returns removeReadChanges
            every { removeAfterReadSlotsPref.changes() } returns slotsChanges
            every { downloadNewChaptersPref.changes() } returns downloadNewChanges
            every { downloadNewChaptersInCategoriesPref.changes() } returns includedChanges
            every { excludeCategoriesInDownloadNewPref.changes() } returns excludedChanges
            every { autoDownloadWhileReadingPref.changes() } returns autoDownloadChanges
            every { deleteRemovedChaptersPref.changes() } returns deleteRemovedChanges

            val viewModel = createViewModel()
            advanceUntilIdle()

            // When
            unmeteredChanges.emit(false)
            cbzChanges.emit(false)
            removeReadChanges.emit(true)
            slotsChanges.emit(5)
            downloadNewChanges.emit(true)
            includedChanges.emit(setOf("10", "20"))
            excludedChanges.emit(setOf("30"))
            autoDownloadChanges.emit(2)
            deleteRemovedChanges.emit(1)
            advanceUntilIdle()

            // Then
            assertEquals(
                DownloadSettingsUiState(
                    downloadOnlyOverUnmetered = false,
                    saveChaptersAsCBZ = false,
                    removeAfterMarkedAsRead = true,
                    removeAfterReadSlots = 5,
                    downloadNewChapters = true,
                    includedCategories = setOf("10", "20"),
                    excludedCategories = setOf("30"),
                    autoDownloadWhileReading = 2,
                    deleteRemovedChapters = 1,
                ),
                viewModel.uiState.value,
            )
        }

    @Test
    fun `given viewModel when calling scalar preference setters then delegates to corresponding preferences`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = createViewModel()

            // When
            viewModel.setDownloadOnlyOverUnmetered(false)
            viewModel.setSaveChaptersAsCBZ(false)
            viewModel.setRemoveAfterMarkedAsRead(true)
            viewModel.setRemoveAfterReadSlots(7)
            viewModel.setDownloadNewChapters(true)
            viewModel.setAutoDownloadWhileReading(5)
            viewModel.setDeleteRemovedChapters(2)

            // Then
            verify(exactly = 1) { downloadOnlyOverUnmeteredPref.set(false) }
            verify(exactly = 1) { saveChaptersAsCBZPref.set(false) }
            verify(exactly = 1) { removeAfterMarkedAsReadPref.set(true) }
            verify(exactly = 1) { removeAfterReadSlotsPref.set(7) }
            verify(exactly = 1) { downloadNewChaptersPref.set(true) }
            verify(exactly = 1) { autoDownloadWhileReadingPref.set(5) }
            verify(exactly = 1) { deleteRemovedChaptersPref.set(2) }
        }

    @Test
    fun `given included and excluded category sets when setDownloadNewChapterCategories then updates both preferences`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = createViewModel()
            val included = setOf("0", "2")
            val excluded = setOf("3", "4")

            // When
            viewModel.setDownloadNewChapterCategories(included = included, excluded = excluded)

            // Then
            verify(exactly = 1) { downloadNewChaptersInCategoriesPref.set(included) }
            verify(exactly = 1) { excludeCategoriesInDownloadNewPref.set(excluded) }
        }

    @Test
    fun `given empty category sets when setDownloadNewChapterCategories then clears both preferences`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val viewModel = createViewModel()

            // When
            viewModel.setDownloadNewChapterCategories(
                included = emptySet(),
                excluded = emptySet(),
            )

            // Then
            verify(exactly = 1) { downloadNewChaptersInCategoriesPref.set(emptySet()) }
            verify(exactly = 1) { excludeCategoriesInDownloadNewPref.set(emptySet()) }
        }

    @Test
    fun `given categories flow has not emitted when initialized then allCategories is empty`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { categoryRepository.observeCategories() } returns emptyFlow()

            // When
            val viewModel = createViewModel()
            advanceUntilIdle()

            // Then
            assertTrue(viewModel.allCategories.value.isEmpty())
        }

    @Test
    fun `given unsorted categories from repository when collected then prepends system category and sorts by order`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val categoryB =
                Category.create("Action").apply {
                    id = 2
                    order = 2
                }
            val categoryA =
                Category.create("Pinned").apply {
                    id = 1
                    order = -1
                }
            val categoryC =
                Category.create("Comedy").apply {
                    id = 3
                    order = 1
                }
            val categoriesFlow = MutableStateFlow(listOf(categoryB, categoryA, categoryC))
            every { categoryRepository.observeCategories() } returns categoriesFlow

            // When
            val viewModel = createViewModel()
            advanceUntilIdle()

            // Then
            val result = viewModel.allCategories.value
            assertEquals(listOf(1, 0, 3, 2), result.map { it.id })
            assertEquals(
                listOf("Pinned", CategoryItem.SYSTEM_CATEGORY, "Comedy", "Action"),
                result.map { it.name },
            )
            assertTrue(result[1].isSystemCategory)

            // When repository emits an updated empty list
            categoriesFlow.value = emptyList()
            advanceUntilIdle()

            // Then system category remains
            val updated = viewModel.allCategories.value
            assertEquals(1, updated.size)
            assertEquals(0, updated.first().id)
            assertTrue(updated.first().isSystemCategory)
        }

    private fun createViewModel(): DownloadSettingsViewModel =
        DownloadSettingsViewModel(
            readerPreferences = readerPreferences,
            preferences = preferences,
            categoryRepository = categoryRepository,
        )

    private inline fun <reified T : Any> mockPreference(
        initialValue: T,
        changesFlow: Flow<T> = emptyFlow(),
    ): Preference<T> = mockk {
        every { get() } returns initialValue
        every { changes() } returns changesFlow
        every { set(any()) } just runs
    }
}

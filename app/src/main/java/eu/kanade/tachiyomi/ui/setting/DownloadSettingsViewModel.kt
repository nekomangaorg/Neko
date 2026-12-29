package eu.kanade.tachiyomi.ui.setting

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.category.toCategoryItem
import org.nekomanga.domain.reader.ReaderPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DownloadSettingsViewModel(
    val readerPreferences: ReaderPreferences = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    private val categoryRepository: CategoryRepository = Injekt.get(),
) : ViewModel() {

    private val _allCategories = MutableStateFlow<List<CategoryItem>>(emptyList())
    val allCategories = _allCategories.asStateFlow()

    private val _uiState =
        MutableStateFlow(
            DownloadSettingsUiState(
                downloadOnlyOverUnmetered = preferences.downloadOnlyOverUnmetered().get(),
                saveChaptersAsCBZ = preferences.saveChaptersAsCBZ().get(),
                removeAfterMarkedAsRead = preferences.removeAfterMarkedAsRead().get(),
                removeAfterReadSlots = preferences.removeAfterReadSlots().get(),
                downloadNewChapters = preferences.downloadNewChapters().get(),
                includedCategories = preferences.downloadNewChaptersInCategories().get(),
                excludedCategories = preferences.excludeCategoriesInDownloadNew().get(),
                autoDownloadWhileReading = preferences.autoDownloadWhileReading().get(),
                deleteRemovedChapters = preferences.deleteRemovedChapters().get(),
            ),
        )
    val uiState = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            categoryRepository.observeCategories().distinctUntilChanged().collectLatest { categories
                ->
                _allCategories.value =
                    (listOf(Category.createSystemCategory()) + categories)
                        .sortedBy { it.order }
                        .map { it.toCategoryItem() }
                        .toList()
            }
        }

        preferences.downloadOnlyOverUnmetered().changes().observeAndUpdate(viewModelScope) { enabled
            ->
            _uiState.update { it.copy(downloadOnlyOverUnmetered = enabled) }
        }
        preferences.saveChaptersAsCBZ().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(saveChaptersAsCBZ = enabled) }
        }
        preferences.removeAfterMarkedAsRead().changes().observeAndUpdate(viewModelScope) { enabled
            ->
            _uiState.update { it.copy(removeAfterMarkedAsRead = enabled) }
        }
        preferences.removeAfterReadSlots().changes().observeAndUpdate(viewModelScope) { slots ->
            _uiState.update { it.copy(removeAfterReadSlots = slots) }
        }
        preferences.downloadNewChapters().changes().observeAndUpdate(viewModelScope) { enabled ->
            _uiState.update { it.copy(downloadNewChapters = enabled) }
        }
        preferences.downloadNewChaptersInCategories().changes().observeAndUpdate(viewModelScope) {
            categories ->
            _uiState.update { it.copy(includedCategories = categories) }
        }
        preferences.excludeCategoriesInDownloadNew().changes().observeAndUpdate(viewModelScope) {
            categories ->
            _uiState.update { it.copy(excludedCategories = categories) }
        }
        preferences.autoDownloadWhileReading().changes().observeAndUpdate(viewModelScope) { count ->
            _uiState.update { it.copy(autoDownloadWhileReading = count) }
        }
        preferences.deleteRemovedChapters().changes().observeAndUpdate(viewModelScope) { mode ->
            _uiState.update { it.copy(deleteRemovedChapters = mode) }
        }
    }

    fun setDownloadOnlyOverUnmetered(enabled: Boolean) {
        preferences.downloadOnlyOverUnmetered().set(enabled)
    }

    fun setSaveChaptersAsCBZ(enabled: Boolean) {
        preferences.saveChaptersAsCBZ().set(enabled)
    }

    fun setRemoveAfterMarkedAsRead(enabled: Boolean) {
        preferences.removeAfterMarkedAsRead().set(enabled)
    }

    fun setRemoveAfterReadSlots(slots: Int) {
        preferences.removeAfterReadSlots().set(slots)
    }

    fun setDownloadNewChapters(enabled: Boolean) {
        preferences.downloadNewChapters().set(enabled)
    }

    fun setDownloadNewChapterCategories(included: Set<String>, excluded: Set<String>) {
        preferences.downloadNewChaptersInCategories().set(included)
        preferences.excludeCategoriesInDownloadNew().set(excluded)
    }

    fun setAutoDownloadWhileReading(count: Int) {
        preferences.autoDownloadWhileReading().set(count)
    }

    fun setDeleteRemovedChapters(mode: Int) {
        preferences.deleteRemovedChapters().set(mode)
    }
}

@Immutable
data class DownloadSettingsUiState(
    val downloadOnlyOverUnmetered: Boolean = true,
    val saveChaptersAsCBZ: Boolean = true,
    val removeAfterMarkedAsRead: Boolean = false,
    val removeAfterReadSlots: Int = -1,
    val downloadNewChapters: Boolean = false,
    val includedCategories: Set<String> = emptySet(),
    val excludedCategories: Set<String> = emptySet(),
    val autoDownloadWhileReading: Int = 0,
    val deleteRemovedChapters: Int = 0,
)

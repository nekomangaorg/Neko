package eu.kanade.tachiyomi.ui.setting

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.withIOContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.nekomanga.constants.MdConstants
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.data.database.repository.BrowseFilterRepository
import org.nekomanga.domain.site.MangaDexPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaDexSettingsViewModel
@JvmOverloads
constructor(
    val mangaDexLoginHelper: MangaDexLoginHelper = Injekt.get(),
    val mangaDexPreference: MangaDexPreferences = Injekt.get(),
    val browseFilterRepository: BrowseFilterRepository = Injekt.get(),
) : ViewModel() {

    private val isCreatingLoginUrl = AtomicBoolean(false)

    private val _state = MutableStateFlow(MangaDexSettingsState())

    val state = _state.asStateFlow()

    init {
        mangaDexLoginHelper.isLoggedInFlow().observeAndUpdate(viewModelScope) { loginCheckResult ->
            _state.update { it.copy(isLoggedIn = loginCheckResult) }
        }

        mangaDexPreference.blockedGroups().changes().observeAndUpdate(viewModelScope) {
            blockedGroups ->
            _state.update { it.copy(blockedGroups = blockedGroups.toSet()) }
        }

        mangaDexPreference.blockedUploaders().changes().observeAndUpdate(viewModelScope) {
            blockedUploaders ->
            _state.update { it.copy(blockedUploaders = blockedUploaders.toSet()) }
        }
    }

    suspend fun createLoginUrl(): String? {
        if (!isCreatingLoginUrl.compareAndSet(false, true)) {
            return null
        }
        return try {
            val codeVerifier = withIOContext { mangaDexPreference.generateCodeVerifier() }
            MdConstants.Login.authUrl(codeVerifier)
        } finally {
            isCreatingLoginUrl.set(false)
        }
    }

    fun deleteAllBrowseFilters() {

        viewModelScope.launchIO { browseFilterRepository.deleteAllBrowseFilters() }
    }

    fun logout() {
        viewModelScope.launchIO { mangaDexLoginHelper.logout() }
    }

    @Immutable
    data class MangaDexSettingsState(
        val isLoggedIn: Boolean = false,
        val blockedGroups: Set<String> = setOf(),
        val blockedUploaders: Set<String> = setOf(),
    )
}

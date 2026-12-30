package eu.kanade.tachiyomi.ui.setting

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBakaApi
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeListApi
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toTrackServiceItem
import org.nekomanga.usecases.tracking.TrackUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class TrackingSettingsViewModel(
    private val preferences: PreferencesHelper = Injekt.get(),
    private val trackManager: TrackManager = Injekt.get(),
    private val trackUseCases: TrackUseCases = Injekt.get(),
) : ViewModel() {

    private val _loginEvent = MutableSharedFlow<MergeLoginEvent>()
    val loginEvent = _loginEvent.asSharedFlow()

    private val _state =
        MutableStateFlow(
            TrackingSettingsState(
                autoUpdateTrack = preferences.autoUpdateTrack().get(),
                trackMarkedAsRead = preferences.trackMarkedAsRead().get(),
                syncChaptersWithTracker = preferences.syncChaptersWithTracker().get(),
                autoTrackContentRatingSelections =
                    preferences.autoTrackContentRatingSelections().get(),
                anilist = trackManager.aniList.toTrackServiceItem(),
                kitsu = trackManager.kitsu.toTrackServiceItem(),
                mal = trackManager.myAnimeList.toTrackServiceItem(),
                mangaUpdates = trackManager.mangaUpdates.toTrackServiceItem(),
                mangaBaka = trackManager.mangaBaka.toTrackServiceItem(),
            ),
        )

    val state = _state.asStateFlow()

    init {
        preferences.autoUpdateTrack().changes().observeAndUpdate(viewModelScope) { enabled ->
            _state.update { it.copy(autoUpdateTrack = enabled) }
        }
        preferences.trackMarkedAsRead().changes().observeAndUpdate(viewModelScope) { enabled ->
            _state.update { it.copy(trackMarkedAsRead = enabled) }
        }
        preferences.syncChaptersWithTracker().changes().observeAndUpdate(viewModelScope) { enabled
            ->
            _state.update { it.copy(syncChaptersWithTracker = enabled) }
        }
        preferences.autoTrackContentRatingSelections().changes().observeAndUpdate(viewModelScope) {
            selections ->
            _state.update { it.copy(autoTrackContentRatingSelections = selections) }
        }

        preferences.autoAddTracker().changes().observeAndUpdate(viewModelScope) { set ->
            _state.update {
                it.copy(
                    aniListAutoAddTrack = set.contains(it.anilist.id.toString()),
                    kitsuAutoAddTrack = set.contains(it.kitsu.id.toString()),
                    malAutoAddTrack = set.contains(it.mal.id.toString()),
                    mangaUpdatesAutoAddTrack = set.contains(it.mangaUpdates.id.toString()),
                    mangaBakaAutoAddTrack = set.contains(it.mangaBaka.id.toString()),
                )
            }
        }

        launchTrackerUpdates(
            tracker = trackManager.aniList,
            updateUsername = { username -> _state.update { it.copy(anilistUsername = username) } },
            updateLoggedIn = { loggedIn ->
                _state.update { it.copy(aniListIsLoggedIn = loggedIn) }
            },
        )

        launchTrackerUpdates(
            tracker = trackManager.kitsu,
            updateUsername = { username -> _state.update { it.copy(kitsuUsername = username) } },
            updateLoggedIn = { loggedIn -> _state.update { it.copy(kitsuIsLoggedIn = loggedIn) } },
        )

        launchTrackerUpdates(
            tracker = trackManager.myAnimeList,
            updateUsername = { username -> _state.update { it.copy(malUsername = username) } },
            updateLoggedIn = { loggedIn -> _state.update { it.copy(malIsLoggedIn = loggedIn) } },
        )

        launchTrackerUpdates(
            tracker = trackManager.mangaUpdates,
            updateUsername = { username ->
                _state.update { it.copy(mangaUpdatesUsername = username) }
            },
            updateLoggedIn = { loggedIn ->
                _state.update { it.copy(mangaUpdatesIsLoggedIn = loggedIn) }
            },
        )

        launchTrackerUpdates(
            tracker = trackManager.mangaBaka,
            updateUsername = { username ->
                _state.update { it.copy(mangaBakaUsername = username) }
            },
            updateLoggedIn = { loggedIn ->
                _state.update { it.copy(mangaBakaIsLoggedIn = loggedIn) }
            },
        )
    }

    fun launchTrackerUpdates(
        tracker: TrackService,
        updateUsername: (String) -> Unit,
        updateLoggedIn: (Boolean) -> Unit,
    ) {
        tracker.getUsername().changes().observeAndUpdate(viewModelScope) { username ->
            updateUsername(username)
        }
        viewModelScope.launchIO {
            tracker.isLoggedInFlow().collectLatest { loggedIn -> updateLoggedIn(loggedIn) }
        }
    }

    fun setAutoUpdateTrack(enabled: Boolean) {
        preferences.autoUpdateTrack().set(enabled)
    }

    fun setTrackMarkedAsRead(enabled: Boolean) {
        preferences.trackMarkedAsRead().set(enabled)
    }

    fun setSyncChaptersWithTracker(enabled: Boolean) {
        preferences.syncChaptersWithTracker().set(enabled)
    }

    fun setAutoTrackContentRatingSelections(selections: Set<String>) {
        preferences.autoTrackContentRatingSelections().set(selections)
    }

    /** Generates PKCE credentials, stores the verifier, and returns the MangaBaka auth URL. */
    fun createMangaBakaAuthUrl(): Uri {
        val pkceCodes = MangaBakaApi.getPkceS256ChallengeCode()
        preferences.mangabakaCodeVerifier().set(pkceCodes.codeVerifier)
        return MangaBakaApi.authUrl(pkceCodes.codeChallenge)
    }

    fun login(trackServiceItem: TrackServiceItem, username: String, password: String) {
        viewModelScope.launchIO {
            val loginSuccessful =
                trackUseCases.loginToTrackService(trackServiceItem, username, password)

            when (loginSuccessful) {
                true -> {
                    _loginEvent.emit(MergeLoginEvent.Success)
                }
                false -> {
                    _loginEvent.emit(MergeLoginEvent.Error)
                }
            }
        }
    }

    fun logout(trackServiceItem: TrackServiceItem) {
        viewModelScope.launchIO { trackManager.getService(trackServiceItem.id)?.logout() }
    }

    fun updateAutoAddTrack(enabled: Boolean, trackServiceItem: TrackServiceItem) {
        viewModelScope.launchIO {
            val autoAddTracker = preferences.autoAddTracker().get().toMutableSet()
            when (enabled) {
                true -> autoAddTracker.add(trackServiceItem.id.toString())
                false -> autoAddTracker.remove(trackServiceItem.id.toString())
            }
            preferences.autoAddTracker().set(autoAddTracker)
        }
    }

    @Immutable
    data class TrackingSettingsState(
        val autoUpdateTrack: Boolean = true,
        val trackMarkedAsRead: Boolean = false,
        val syncChaptersWithTracker: Boolean = false,
        val autoTrackContentRatingSelections: Set<String> = emptySet(),
        val anilist: TrackServiceItem,
        val anilistUsername: String = "",
        val aniListIsLoggedIn: Boolean = false,
        val aniListAutoAddTrack: Boolean = false,
        val aniListAuthUrl: Uri = AnilistApi.authUrl(),
        val kitsu: TrackServiceItem,
        val kitsuUsername: String = "",
        val kitsuIsLoggedIn: Boolean = false,
        val kitsuAutoAddTrack: Boolean = false,
        val mal: TrackServiceItem,
        val malUsername: String = "",
        val malIsLoggedIn: Boolean = false,
        val malAutoAddTrack: Boolean = false,
        val malAuthUrl: Uri = MyAnimeListApi.authUrl(),
        val mangaUpdates: TrackServiceItem,
        val mangaUpdatesUsername: String = "",
        val mangaUpdatesIsLoggedIn: Boolean = false,
        val mangaUpdatesAutoAddTrack: Boolean = false,
        val mangaBaka: TrackServiceItem,
        val mangaBakaUsername: String = "",
        val mangaBakaIsLoggedIn: Boolean = false,
        val mangaBakaAutoAddTrack: Boolean = false,
    )
}

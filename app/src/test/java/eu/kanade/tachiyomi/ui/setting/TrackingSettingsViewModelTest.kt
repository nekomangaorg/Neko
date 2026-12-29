package eu.kanade.tachiyomi.ui.setting

import android.net.Uri
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.data.track.kitsu.Kitsu
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBakaApi
import eu.kanade.tachiyomi.data.track.mangaupdates.MangaUpdates
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeListApi
import eu.kanade.tachiyomi.util.PkceCodes
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.nekomanga.usecases.tracking.TrackUseCases
import tachiyomi.core.preference.Preference

@OptIn(ExperimentalCoroutinesApi::class)
class TrackingSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var preferences: PreferencesHelper
    private lateinit var trackManager: TrackManager
    private lateinit var trackUseCases: TrackUseCases
    private lateinit var mangabakaCodeVerifierPref: Preference<String>
    private lateinit var autoUpdateTrackPref: Preference<Boolean>
    private lateinit var trackMarkedAsReadPref: Preference<Boolean>
    private lateinit var syncChaptersWithTrackerPref: Preference<Boolean>
    private lateinit var autoTrackContentRatingPref: Preference<Set<String>>

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        mockkObject(AnilistApi.Companion)
        mockkObject(MyAnimeListApi.Companion)
        mockkObject(MangaBakaApi.Companion)
        every { AnilistApi.authUrl() } returns mockk<Uri>()
        every { MyAnimeListApi.authUrl() } returns mockk<Uri>()

        mangabakaCodeVerifierPref = mockk(relaxed = true)
        autoUpdateTrackPref = mockBoolPref(true)
        trackMarkedAsReadPref = mockBoolPref(false)
        syncChaptersWithTrackerPref = mockBoolPref(false)
        autoTrackContentRatingPref =
            mockk(relaxed = true) {
                every { get() } returns emptySet()
                every { changes() } returns emptyFlow()
            }
        val autoAddTrackerPref =
            mockk<Preference<Set<String>>>(relaxed = true) {
                every { get() } returns emptySet()
                every { changes() } returns emptyFlow()
            }

        preferences =
            mockk(relaxed = true) {
                every { autoUpdateTrack() } returns autoUpdateTrackPref
                every { trackMarkedAsRead() } returns trackMarkedAsReadPref
                every { syncChaptersWithTracker() } returns syncChaptersWithTrackerPref
                every { autoTrackContentRatingSelections() } returns autoTrackContentRatingPref
                every { autoAddTracker() } returns autoAddTrackerPref
                every { mangabakaCodeVerifier() } returns mangabakaCodeVerifierPref
            }

        trackManager =
            mockk(relaxed = true) {
                every { aniList } returns mockTrackService<Anilist>(1)
                every { kitsu } returns mockTrackService<Kitsu>(2)
                every { myAnimeList } returns mockTrackService<MyAnimeList>(3)
                every { mangaUpdates } returns mockTrackService<MangaUpdates>(4)
                every { mangaBaka } returns mockTrackService<MangaBaka>(5)
            }
        trackUseCases = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `given PKCE codes when createMangaBakaAuthUrl then persists verifier and returns auth url`() =
        runTest(testDispatcher) {
            // Given
            val pkceCodes =
                PkceCodes(codeVerifier = "verifier-123", codeChallenge = "challenge-456")
            val expectedUri = mockk<Uri>()
            every { MangaBakaApi.getPkceS256ChallengeCode() } returns pkceCodes
            every { MangaBakaApi.authUrl("challenge-456") } returns expectedUri
            val viewModel =
                TrackingSettingsViewModel(
                    preferences = preferences,
                    trackManager = trackManager,
                    trackUseCases = trackUseCases,
                )

            // When
            val actualUri = viewModel.createMangaBakaAuthUrl()

            // Then
            verify(exactly = 1) { mangabakaCodeVerifierPref.set("verifier-123") }
            verify(exactly = 1) { MangaBakaApi.authUrl("challenge-456") }
            assertSame(expectedUri, actualUri)
        }

    @Test
    fun `given tracking preference setters when invoked then persists values`() =
        runTest(testDispatcher) {
            // Given
            val viewModel =
                TrackingSettingsViewModel(
                    preferences = preferences,
                    trackManager = trackManager,
                    trackUseCases = trackUseCases,
                )

            // When
            viewModel.setAutoUpdateTrack(false)
            viewModel.setTrackMarkedAsRead(true)
            viewModel.setSyncChaptersWithTracker(true)
            viewModel.setAutoTrackContentRatingSelections(setOf("safe", "suggestive"))

            // Then
            verify(exactly = 1) { autoUpdateTrackPref.set(false) }
            verify(exactly = 1) { trackMarkedAsReadPref.set(true) }
            verify(exactly = 1) { syncChaptersWithTrackerPref.set(true) }
            verify(exactly = 1) { autoTrackContentRatingPref.set(setOf("safe", "suggestive")) }
            assertEquals(true, viewModel.state.value.autoUpdateTrack)
        }

    private fun mockBoolPref(initial: Boolean): Preference<Boolean> =
        mockk(relaxed = true) {
            every { get() } returns initial
            every { changes() } returns emptyFlow()
        }

    private inline fun <reified T : TrackService> mockTrackService(serviceId: Int): T =
        mockk(relaxed = true) {
            every { id } returns serviceId
            every { getUsername() } returns
                mockk(relaxed = true) { every { changes() } returns emptyFlow() }
            every { isLoggedInFlow() } returns emptyFlow()
        }
}

package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class TrackManagerTest {

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        // AniList and MangaBaka read their score type preference when they are built
        Injekt.addSingleton(mockk<PreferencesHelper>(relaxed = true))
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `each tracker gives the status it stores while a title is read again`() {
        val services = TrackManager(mockk()).services

        assertEquals(
            mapOf(
                TrackManager.MDLIST to FollowStatus.RE_READING.int,
                // Not in its status list, but bind and refresh store it when MAL says is_rereading
                TrackManager.MYANIMELIST to MyAnimeList.REREADING,
                TrackManager.ANILIST to Anilist.REREADING,
                TrackManager.KITSU to null,
                TrackManager.MANGA_UPDATES to null,
                TrackManager.MANGABAKA to MangaBaka.REREADING,
            ),
            services.mapValues { it.value.rereadingStatus() },
        )
    }
}

package eu.kanade.tachiyomi.data.track.mdlist

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import androidx.core.text.isDigitsOnly
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.logging.TimberKt
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MdList(private val context: Context, id: Int) : TrackService(id) {

    private val mdex by lazy { Injekt.get<SourceManager>().mangaDex }

    private val mangaDexLoginHelper by lazy { Injekt.get<MangaDexLoginHelper>() }

    override fun nameRes() = R.string.mdlist

    override fun canRemoveFromService() = true

    override fun isAutoAddTracker() = true

    override fun getLogoColor(): Int {
        return Color.rgb(43, 48, 53)
    }

    override fun getStatusList(): List<Int> {
        return FollowStatus.values().map { it.int }
    }

    override fun getStatus(status: Int): String =
        context.resources.getStringArray(R.array.follows_options).asList()[status]

    override fun getGlobalStatus(status: Int): String = getStatus(status)

    override fun getScoreList() = IntRange(0, 10).map(Int::toString)

    override fun displayScore(track: Track) = track.score.toInt().toString()

    override suspend fun add(track: Track): Track {
        throw Exception("Not Used")
    }

    /**
     * Sends the score on [track] to MangaDex and saves the track. Throws [MdListScoreUpdateFailed]
     * when MangaDex does not save the score, and saves nothing then. A title still on a numeric v3
     * id gets the score in Neko only, because MangaDex rejects those ids.
     */
    suspend fun updateScore(track: Track) {
        withContext(Dispatchers.IO) {
            if (isV3Id(track)) {
                TimberKt.i { "v3 tracking ${track.tracking_url} score not sent to MangaDex" }
            } else if (!mdex.updateRating(track)) {
                throw MdListScoreUpdateFailed()
            }
            trackRepository.insertTrack(track)
        }
    }

    override suspend fun update(
        track: Track,
        setToRead: Boolean,
        manga: Manga?,
        chapters: List<Chapter>?,
    ): Track {
        return withContext(Dispatchers.IO) {
            updateTrackStatus(
                track,
                setToRead,
                mustReadToComplete = true,
                manga = manga,
                chapters = chapters,
            )
            val mangaDb =
                manga
                    ?: (if (track.manga_id != 0L) mangaRepository.getMangaById(track.manga_id)
                    else null)
                    ?: mangaRepository.getMangaByUrlAndSource(
                        track.tracking_url.substringAfter(".org"),
                        mdex.id,
                    )
                    ?: return@withContext track
            val followStatus = FollowStatus.fromInt(track.status)

            if (followStatus != FollowStatus.UNFOLLOWED) {
                sendFollowStatus(track, followStatus)
                mangaDb.follow_status = followStatus
                mangaRepository.updateManga(mangaDb)
                mdex.updateReadingProgress(track)
            } else if (track.last_chapter_read != 0f) {
                // When followStatus has been changed to unfollowed 0 out read chapters since
                // dex does
                track.last_chapter_read = 0f
                mdex.updateReadingProgress(track)
            }
            trackRepository.insertTrack(track)
            track
        }
    }

    /**
     * Unfollows the title on MangaDex and saves the track and the manga as Unfollowed. [update]
     * sends nothing for Unfollowed. [bind] and chapter reads call [update] with Unfollowed for a
     * title MangaDex follows without a reading status, and sending it from there would drop the
     * follow.
     */
    suspend fun unfollow(track: Track): Track {
        return withContext(Dispatchers.IO) {
            sendFollowStatus(track, FollowStatus.UNFOLLOWED)
            track.status = FollowStatus.UNFOLLOWED.int
            // update also clears last_chapter_read for an Unfollowed track
            track.last_chapter_read = 0f
            trackRepository.insertTrack(track)
            saveUnfollowed(track.manga_id)
            track
        }
    }

    /**
     * Unfollows the title on MangaDex and saves the manga as Unfollowed. It does not save [track],
     * because the caller deletes it. A title still on a numeric v3 id counts as not removed,
     * because MangaDex rejects those ids.
     */
    override suspend fun removeFromService(track: Track): Boolean {
        return withContext(Dispatchers.IO) {
            sendFollowStatus(track, FollowStatus.UNFOLLOWED)
            saveUnfollowed(track.manga_id)
            !isV3Id(track)
        }
    }

    private suspend fun saveUnfollowed(mangaId: Long) {
        val mangaDb = mangaRepository.getMangaById(mangaId)
        if (mangaDb != null && mangaDb.follow_status != FollowStatus.UNFOLLOWED) {
            mangaDb.follow_status = FollowStatus.UNFOLLOWED
            mangaRepository.updateManga(mangaDb)
        }
    }

    /**
     * Sends [status] to MangaDex and throws [MdListStatusUpdateFailed] when MangaDex does not save
     * it. For a title still on a numeric v3 id it sends nothing, because MangaDex rejects those
     * ids, and the caller saves the status in Neko only.
     */
    private suspend fun sendFollowStatus(track: Track, status: FollowStatus) {
        if (isV3Id(track)) {
            TimberKt.i { "v3 tracking ${track.tracking_url} not sent to MangaDex" }
            return
        }
        if (!mdex.updateFollowStatus(MdUtil.getMangaUUID(track.tracking_url), status)) {
            throw MdListStatusUpdateFailed()
        }
    }

    private fun isV3Id(track: Track) = MdUtil.getMangaUUID(track.tracking_url).isDigitsOnly()

    override fun isCompletedStatus(index: Int) =
        getStatusList()[index] == FollowStatus.COMPLETED.int

    override fun completedStatus() = FollowStatus.COMPLETED.int

    override fun readingStatus() = FollowStatus.READING.int

    override fun planningStatus() = FollowStatus.PLAN_TO_READ.int

    override fun rereadingStatus() = FollowStatus.RE_READING.int

    override suspend fun bind(track: Track): Track {
        if (isV3Id(track)) {
            TimberKt.i { "v3 tracking ${track.tracking_url} skipping bind" }
            return track
        }
        val remoteTrack = mdex.fetchTrackingInfo(track.tracking_url)
        track.copyPersonalFrom(remoteTrack)
        return try {
            update(track)
        } catch (_: MdListStatusUpdateFailed) {
            // MangaDex still has the fetched status, so save that one
            track.status = remoteTrack.status
            trackRepository.insertTrack(track)
            track
        }
    }

    override suspend fun refresh(track: Track): Track {
        if (isV3Id(track)) {
            TimberKt.i { "v3 tracking ${track.tracking_url} skipping bind" }
            return track
        }
        val remoteTrack = mdex.fetchTrackingInfo(track.tracking_url)
        track.copyPersonalFrom(remoteTrack)
        track.total_chapters = remoteTrack.total_chapters
        return track
    }

    fun createInitialTracker(manga: Manga): Track {
        val track = Track.create(TrackManager.MDLIST)
        track.manga_id = manga.id!!
        track.status = FollowStatus.UNFOLLOWED.int
        track.tracking_url = MdConstants.baseUrl + manga.url
        track.title = manga.title
        return track
    }

    override suspend fun search(
        query: String,
        manga: Manga,
        wasPreviouslyTracked: Boolean,
    ): List<TrackSearch> {
        val track =
            TrackSearch.create(TrackManager.MDLIST).apply {
                this.manga_id = manga.id!!
                this.status = FollowStatus.UNFOLLOWED.int
                this.tracking_url = MdConstants.baseUrl + manga.url
                this.title = manga.title
            }

        return listOf(track)
    }

    override suspend fun login(username: String, password: String): Boolean =
        throw Exception("not used")

    @SuppressLint("MissingSuperCall") override fun logout() = throw Exception("not used")

    override fun isLogged() = mangaDexLoginHelper.isLoggedIn()

    override fun isLoggedInFlow(): Flow<Boolean> {
        return mangaDexLoginHelper.isLoggedInFlow()
    }

    override fun isMdList() = true

    fun isUnfollowed(track: Track) = track.status == 0
}

/**
 * MangaDex did not save the status that [MdList.update], [MdList.unfollow] or
 * [MdList.removeFromService] sent, and the method saved nothing.
 */
class MdListStatusUpdateFailed : Exception("MangaDex did not save the reading status")

/** MangaDex did not save the score that [MdList.updateScore] sent, and the method saved nothing. */
class MdListScoreUpdateFailed : Exception("MangaDex did not save the score")

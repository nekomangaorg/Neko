package eu.kanade.tachiyomi.source.online.handlers

import androidx.core.text.isDigitsOnly
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.map
import com.skydoves.sandwich.onFailure
import com.skydoves.sandwich.suspendOnFailure
import com.skydoves.sandwich.suspendOnSuccess
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.network.services.MangaDexAuthorizedUserService
import eu.kanade.tachiyomi.network.services.NetworkServices
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.MergedServerSource
import eu.kanade.tachiyomi.source.online.models.dto.MarkStatusDto
import eu.kanade.tachiyomi.source.online.models.dto.asMdMap
import eu.kanade.tachiyomi.util.getOrResultError
import eu.kanade.tachiyomi.util.log
import eu.kanade.tachiyomi.util.system.withIOContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.nekomanga.domain.network.ResultError
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

class StatusHandler {
    val preferences: PreferencesHelper by injectLazy()
    private val authService: MangaDexAuthorizedUserService by lazy {
        Injekt.get<NetworkServices>().authService
    }

    suspend fun fetchReadingStatusForAllManga(): Result<Map<String, String?>, ResultError> {
        return withContext(Dispatchers.IO) {
            return@withContext authService
                .readingStatusAllManga()
                .getOrResultError("getting reading status")
                .map { it.statuses.asMdMap<String?>() }
        }
    }

    /**
     * Mark a list of chapters as read or unread for a manga on MangaDex. Defaults to marking read
     */
    suspend fun markChaptersStatus(
        mangaId: String,
        chapterIds: List<String>,
        read: Boolean = true,
    ) {
        withIOContext {
            val dto =
                when (read) {
                    true -> MarkStatusDto(chapterIdsRead = chapterIds)
                    false -> MarkStatusDto(chapterIdsUnread = chapterIds)
                }
            authService.markStatusForMultipleChapters(mangaId, dto).onFailure {
                this.log("trying to mark chapters read=$read")
            }
        }
    }

    suspend fun markMergedChaptersStatus(chapters: List<SChapter>, read: Boolean = true) {
        val chaptersBySource = chapters.groupBy { it.scanlator }
        chaptersBySource.map { (sourceName, chapters) ->
            val mergeType = MergeType.getMergeTypeFromName(sourceName) ?: return@map
            val source = MergeType.getSource(mergeType, Injekt.get<SourceManager>())
            if (source is MergedServerSource) {
                source.updateStatusChapters(chapters, read)
            }
        }
    }

    suspend fun getReadChapterIds(mangaId: String) =
        flow<Set<String>> {
                if (mangaId.isDigitsOnly()) {
                    emit(emptySet())
                } else {
                    val response = authService.readChaptersForManga(mangaId)
                    response
                        .suspendOnFailure {
                            this.log("trying to get chapterIds")
                            emit(emptySet())
                        }
                        .suspendOnSuccess { emit(this.data.data.toSet()) }
                }
            }
            .flowOn(Dispatchers.IO)
}

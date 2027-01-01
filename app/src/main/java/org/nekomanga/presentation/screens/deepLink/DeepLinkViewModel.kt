package org.nekomanga.presentation.screens.deepLink

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.andThen
import com.github.michaelbull.result.map
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.ui.source.latest.SerializableDisplayScreenType
import eu.kanade.tachiyomi.ui.source.latest.toSerializable
import eu.kanade.tachiyomi.util.manga.MangaMappings
import eu.kanade.tachiyomi.util.manga.toDisplayManga
import java.math.BigInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.browse.DisplayScreenType
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.network.message
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.Screens
import org.nekomanga.presentation.screens.Screens.Browse
import org.nekomanga.presentation.screens.Screens.Manga
import org.nekomanga.presentation.screens.deepLink.DeepLinkState.Error
import org.nekomanga.presentation.screens.deepLink.DeepLinkState.Success
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DeepLinkViewModel
@JvmOverloads
constructor(
    private val mangaMappings: MangaMappings = Injekt.get(),
    private val mangaDex: MangaDex = Injekt.get<SourceManager>().mangaDex,
    private val mangaRepository: MangaRepository = Injekt.get(),
) : ViewModel() {

    private val _deepLinkState = MutableStateFlow<DeepLinkState>(DeepLinkState.Loading)
    val deepLinkState = _deepLinkState.asStateFlow()

    fun handleDeepLink(host: String, path: String, id: String) {
        TimberKt.d { "parseUri: $host, $path, $id" }

        viewModelScope.launch {
            parseUri(host, path, id)
                .andThen { deepLinkType ->
                    when (deepLinkType) {
                        is DeepLinkType.Author ->
                            getDisplayAuthorFromId(deepLinkType.uuid).map {
                                listOf(Browse(), Screens.Display(it))
                            }
                        is DeepLinkType.Group ->
                            getDisplayGroupFromId(deepLinkType.uuid).map {
                                listOf(Browse(), Screens.Display(it))
                            }
                        is DeepLinkType.List -> {
                            getDisplayListFromList(deepLinkType.uuid).map {
                                listOf(Browse(), Screens.Display(it))
                            }
                        }
                        is DeepLinkType.Manga -> {
                            getDeepLinkManga(deepLinkType.uuid).map { displayManga ->
                                listOf(Browse(), Manga(displayManga.mangaId))
                            }
                        }
                    }
                }
                .onErr { _deepLinkState.value = Error(it.message()) }
                .onOk { screens -> _deepLinkState.value = Success(screens) }
        }
    }

    suspend fun getDeepLinkManga(uuid: String): Result<DisplayManga, ResultError> {
        return mangaDex.searchForManga(uuid).andThen { mangaListPage ->
            val sourceManga =
                mangaListPage.sourceManga.firstOrNull()
                    ?: return@andThen Err(ResultError.Generic("Manga not found"))
            val displayManga = sourceManga.toDisplayManga(mangaRepository, mangaDex.id)
            Ok(displayManga)
        }
    }

    suspend fun getDisplayListFromList(
        listUuid: String,
    ): Result<SerializableDisplayScreenType, ResultError> {
        return mangaDex.fetchList(listUuid).map { resultListPage ->
            resultListPage.displayScreenType.toSerializable()
        }
    }

    suspend fun getDisplayAuthorFromId(
        authorUuid: String,
    ): Result<SerializableDisplayScreenType, ResultError> {
        return mangaDex.getAuthorNameByUuid(authorUuid).map { authorName ->
            DisplayScreenType.AuthorWithUuid(authorName, authorUuid).toSerializable()
        }
    }

    suspend fun getDisplayGroupFromId(
        groupUuid: String,
    ): Result<SerializableDisplayScreenType, ResultError> {
        return mangaDex.getScanlatorGroupNameByUuid(groupUuid).map { groupName ->
            DisplayScreenType.GroupByUuid(groupName, groupUuid).toSerializable()
        }
    }

    private fun parseUri(
        host: String,
        path: String,
        id: String,
    ): Result<DeepLinkType, ResultError> {
        return when {
            host.contains("anilist", true) -> resolveMapping(id, "al", "AniList")
            host.contains("myanimelist", true) -> resolveMapping(id, "mal", "MyAnimeList")

            // Combine the Base36 logic
            host.contains("mangaupdates", true) -> {
                val convertedId =
                    runCatching { BigInteger(id, 36).toString() }.getOrNull()
                        ?: return Err(ResultError.Generic("Invalid MangaUpdates ID: $id"))
                resolveMapping(convertedId, "mu_new", "MangaUpdates")
            }
            host.contains("mangabaka", true) -> resolveMapping(id, "mb", "MangaBaka")

            // Direct matches
            path.equals("GROUP", true) -> Ok(DeepLinkType.Group(id))
            path.equals("AUTHOR", true) -> Ok(DeepLinkType.Author(id))
            path.equals("LIST", true) -> Ok(DeepLinkType.List(id))
            else -> Ok(DeepLinkType.Manga(id))
        }
    }

    private fun resolveMapping(
        lookupId: String,
        key: String,
        name: String,
    ): Result<DeepLinkType, ResultError> {
        val dexId = mangaMappings.getMangadexUUID(lookupId, key)
        return if (dexId != null) {
            Ok(DeepLinkType.Manga(dexId))
        } else {
            Err(
                ResultError.Generic(
                    "Unable to map MangaDex manga, no mapping entry found for $name ID",
                ),
            )
        }
    }
}

@Immutable
sealed interface DeepLinkType {
    val uuid: String

    @Immutable data class Author(override val uuid: String) : DeepLinkType

    @Immutable data class Group(override val uuid: String) : DeepLinkType

    @Immutable data class Manga(override val uuid: String) : DeepLinkType

    @Immutable data class List(override val uuid: String) : DeepLinkType
}

@Immutable
sealed class DeepLinkState {
    object Loading : DeepLinkState()

    @Immutable data class Error(val errorMessage: String) : DeepLinkState()

    @Immutable data class Success(val screens: List<NavKey>) : DeepLinkState()
}

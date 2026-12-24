package eu.kanade.tachiyomi.ui.manga.controller

import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.ArtworkImpl
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.online.models.dto.AggregateVolume
import eu.kanade.tachiyomi.source.online.models.dto.asMdMap
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.util.manga.MangaCoverMetadata
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.nekomanga.R
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.manga.uuid
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.sheets.ArtworkSheetUiModelMapper
import org.nekomanga.usecases.manga.MangaUseCases
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [MangaArtworkController] scoped to a manga detail screen. */
class MangaArtworkControllerImpl(
    private val mangaId: Long,
    private val scope: CoroutineScope,
    mangaFlow: Flow<MangaItem>,
    artworkFlow: Flow<List<ArtworkImpl>>,
    historyFlow: Flow<List<History>>,
    allChapterFlow: Flow<List<ChapterItem>>,
    initialManga: MangaItem?,
    private val getSnackbarColor: () -> SnackbarColor?,
    private val preferences: PreferencesHelper = Injekt.get(),
    private val mangaDexPreferences: MangaDexPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val coverCache: CoverCache = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val mangaAggregateRepository: MangaAggregateRepository = Injekt.get(),
    private val storageManager: StorageManager = Injekt.get(),
    private val mangaUseCases: MangaUseCases = Injekt.get(),
    private val appSnackbarManager: AppSnackbarManager = Injekt.get(),
) : MangaArtworkController {

    companion object {
        private const val DYNAMIC_COVER_UPDATE_DELAY_MS = 1000L
        private val VOLUME_NUMBER_REGEX = Regex("[^0-9.]")
    }

    private var shareJob: Job? = null

    private val _selectedArtworkId = MutableStateFlow<String?>(null)
    private val _vibrantColor = MutableStateFlow(MangaCoverMetadata.getVibrantColor(mangaId))

    private val _shareEvents = Channel<MangaConstants.MangaShareEvent>(Channel.BUFFERED)
    override val shareEvents: Flow<MangaConstants.MangaShareEvent> = _shareEvents.receiveAsFlow()

    private val _state =
        MutableStateFlow(
            MangaArtworkState(
                currentArtwork =
                    initialManga?.let { createCurrentArtwork(it) } ?: Artwork(mangaId = mangaId),
                dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
                vibrantColor = _vibrantColor.value,
            ),
        )
    override val state: StateFlow<MangaArtworkState> = _state.asStateFlow()

    init {
        combine(
                mangaFlow,
                artworkFlow.onStart { emit(emptyList()) },
                mangaDetailsPreferences.dynamicCovers().changes(),
                _selectedArtworkId,
                _vibrantColor,
            ) { mangaItem, dbArtwork, dynamicCover, selectedId, vibrantColor ->
                withContext(Dispatchers.Default) {
                    val currentArtwork = createCurrentArtwork(mangaItem)
                    if (!mangaItem.initialized) {
                        val sheetUiModel =
                            ArtworkSheetUiModelMapper.map(
                                alternativeArtwork = emptyList(),
                                selectedArtworkId = selectedId,
                                inLibrary = false,
                            )
                        MangaArtworkState(
                            currentArtwork = currentArtwork,
                            alternativeArtwork = emptyList(),
                            artworkSheetUiModel = sheetUiModel,
                            dynamicCovers = dynamicCover,
                            vibrantColor = vibrantColor,
                        )
                    } else {
                        val alternativeArtwork =
                            createAltArtwork(
                                manga = mangaItem,
                                currentArtwork = currentArtwork,
                                dbArtwork = dbArtwork,
                                useDynamicCover = dynamicCover,
                            )
                        val sheetUiModel =
                            ArtworkSheetUiModelMapper.map(
                                alternativeArtwork = alternativeArtwork,
                                selectedArtworkId = selectedId,
                                inLibrary = mangaItem.favorite,
                            )
                        MangaArtworkState(
                            currentArtwork = currentArtwork,
                            alternativeArtwork = alternativeArtwork,
                            artworkSheetUiModel = sheetUiModel,
                            dynamicCovers = dynamicCover,
                            vibrantColor = vibrantColor,
                        )
                    }
                }
            }
            .distinctUntilChanged()
            .onEach { nextState -> _state.value = nextState }
            .launchIn(scope)

        scope.launchIO {
            combine(
                    mangaFlow,
                    artworkFlow,
                    historyFlow,
                    allChapterFlow,
                    mangaDetailsPreferences.dynamicCovers().changes(),
                ) { mangaItem, artworkList, history, allChapters, dynamicCover ->
                    DynamicCoverInput(
                        mangaItem = mangaItem,
                        artworkList = artworkList,
                        history = history,
                        allChapters = allChapters,
                        dynamicCover = dynamicCover,
                    )
                }
                .distinctUntilChanged()
                .collectLatest { input ->
                    if (
                        input.mangaItem.initialized &&
                            input.dynamicCover &&
                            input.mangaItem.favorite
                    ) {
                        delay(DYNAMIC_COVER_UPDATE_DELAY_MS)
                        val lastReadChapterId =
                            input.history.maxByOrNull { it.last_read }?.chapter_id
                        try {
                            updateDynamicCover(
                                effectiveManga = input.mangaItem,
                                lastReadChapterId = lastReadChapterId,
                                allChapters = input.allChapters,
                                artworkList = input.artworkList,
                            )
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            TimberKt.e(e) { "Failed to update dynamic cover" }
                        }
                    }
                }
        }
    }

    override fun selectArtwork(artworkId: String) {
        _selectedArtworkId.value = artworkId
    }

    override fun saveCoverById(artworkId: String, destDir: UniFile?) {
        resolveArtworkById(artworkId)?.let { saveCover(it, destDir) }
    }

    override fun setCoverById(artworkId: String) {
        resolveArtworkById(artworkId)?.let { artwork ->
            _selectedArtworkId.value = null
            setCover(artwork)
        }
    }

    override fun shareManga() {
        if (shareJob?.isActive == true) return
        shareJob = scope.launchIO {
            val artwork = _state.value.currentArtwork
            mangaUseCases
                .prepareMangaSharePayload(mangaId, artwork)
                .onSuccess { payload ->
                    _shareEvents.send(MangaConstants.MangaShareEvent.LaunchShareManga(payload))
                }
                .onFailure { error ->
                    TimberKt.e(error) { "Error preparing manga share payload" }
                    _shareEvents.send(
                        MangaConstants.MangaShareEvent.ShowError(
                            UiText.StringResource(R.string.unknown_error),
                        ),
                    )
                }
        }
    }

    override fun shareCover(artworkId: String) {
        if (shareJob?.isActive == true) return
        val artwork = resolveArtworkById(artworkId)
        if (artwork == null) {
            TimberKt.w { "Unable to resolve artwork for share: $artworkId" }
            _shareEvents.trySend(
                MangaConstants.MangaShareEvent.ShowError(
                    UiText.StringResource(R.string.unknown_error),
                ),
            )
            return
        }
        shareJob = scope.launchIO {
            mangaUseCases.prepareMangaSharePayload
                .prepareCoverUri(mangaId, artwork)
                .onSuccess { coverUri ->
                    _shareEvents.send(MangaConstants.MangaShareEvent.LaunchShareCover(coverUri))
                }
                .onFailure { error ->
                    TimberKt.e(error) { "Error preparing cover share URI" }
                    _shareEvents.send(
                        MangaConstants.MangaShareEvent.ShowError(
                            UiText.StringResource(R.string.unknown_error),
                        ),
                    )
                }
        }
    }

    override fun saveCover(artwork: Artwork, destDir: UniFile?) {
        scope.launchIO {
            try {
                val directory =
                    destDir
                        ?: storageManager.getCoverDirectory()
                        ?: throw IllegalStateException("Cover directory unavailable")

                val destinationUri = saveCoverToDirectory(directory, artwork)
                preferences.context.let { context ->
                    DiskUtil.scanMedia(context, destinationUri)
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            messageRes = R.string.cover_saved,
                            snackBarColor = getSnackbarColor(),
                        ),
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "error saving cover" }
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.error_saving_cover,
                        snackBarColor = getSnackbarColor(),
                    ),
                )
            }
        }
    }

    override fun setCover(artwork: Artwork) {
        scope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            coverCache.setCustomCoverToCache(dbManga, artwork.cover)
            MangaCoverMetadata.remove(mangaId)
            _vibrantColor.value = MangaCoverMetadata.getVibrantColor(mangaId)
            dbManga.user_cover = artwork.cover
            mangaRepository.updateManga(dbManga)
        }
    }

    override fun resetCover() {
        _selectedArtworkId.value = null
        scope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            coverCache.deleteCustomCover(dbManga)
            MangaCoverMetadata.remove(mangaId)
            _vibrantColor.value = MangaCoverMetadata.getVibrantColor(mangaId)
            dbManga.user_cover = null
            mangaRepository.updateManga(dbManga)
        }
    }

    override fun updateMangaColor(vibrantColor: Int) {
        scope.launchIO {
            MangaCoverMetadata.addVibrantColor(mangaId, vibrantColor)
            _vibrantColor.value = MangaCoverMetadata.getVibrantColor(mangaId)
        }
    }

    private fun resolveArtworkById(artworkId: String): Artwork? {
        return _state.value.alternativeArtwork.firstOrNull { it.cover == artworkId }
    }

    private suspend fun getDbManga(): Manga? {
        val manga = mangaRepository.getMangaById(mangaId)
        if (manga == null) TimberKt.w { "Manga $mangaId not found in database" }
        return manga
    }

    private suspend fun saveCoverToDirectory(directory: UniFile, artwork: Artwork): Uri {
        val dbManga =
            getDbManga() ?: throw IllegalStateException("Manga $mangaId not found in database")
        val cover =
            when (artwork.cover.isBlank() || dbManga.thumbnail_url == artwork.cover) {
                true ->
                    coverCache.getCustomCoverFile(dbManga).takeIf { it.exists() }
                        ?: coverCache.getCoverFile(dbManga.thumbnail_url, dbManga.favorite)

                false -> coverCache.getCoverFile(artwork.cover)
            }

        val type =
            cover.inputStream().use { ImageUtil.findImageType(it) }
                ?: throw IllegalStateException("Not an image")

        // Build destination file.
        val fileNameNoExtension =
            listOfNotNull(dbManga.title, artwork.volume.ifEmpty { null }, dbManga.uuid())
                .joinToString("-")

        val filename = DiskUtil.buildValidFilename("$fileNameNoExtension.${type.extension}")

        val destFile =
            directory.createFile(filename)
                ?: throw IllegalStateException("Failed to create cover file $filename")

        cover.inputStream().use { input ->
            destFile.openOutputStream().use { output -> input.copyTo(output) }
        }
        return destFile.uri
    }

    private fun createCurrentArtwork(manga: MangaItem): Artwork {
        return Artwork(
            cover = manga.userCover,
            dynamicCover = manga.dynamicCover,
            inLibrary = manga.favorite,
            originalCover = manga.coverUrl,
            mangaId = mangaId,
        )
    }

    private fun createAltArtwork(
        manga: MangaItem,
        currentArtwork: Artwork,
        dbArtwork: List<ArtworkImpl>,
        useDynamicCover: Boolean,
    ): List<Artwork> {
        val quality = mangaDexPreferences.coverQuality().get()

        return dbArtwork
            .map { aw ->
                Artwork(
                    mangaId = aw.mangaId,
                    cover = MdUtil.cdnCoverUrl(manga.uuid(), aw.fileName, quality),
                    volume = aw.volume,
                    description = aw.description,
                    active =
                        when {
                            // Priority 1: User custom cover
                            currentArtwork.cover.isNotBlank() ->
                                currentArtwork.cover.contains(aw.fileName)
                            // Priority 2: Dynamic cover when enabled and available
                            useDynamicCover && currentArtwork.dynamicCover.isNotBlank() ->
                                currentArtwork.dynamicCover.contains(aw.fileName)
                            // Priority 3: Default cover
                            else -> currentArtwork.originalCover.contains(aw.fileName)
                        },
                )
            }
            .toList()
    }

    private suspend fun updateDynamicCover(
        effectiveManga: MangaItem,
        lastReadChapterId: Long?,
        allChapters: List<ChapterItem>,
        artworkList: List<ArtworkImpl>,
    ) {
        if (artworkList.isEmpty()) return

        var volumeFromAggregate: String? = null
        if (lastReadChapterId != null) {
            val chapter = allChapters.find { it.chapter.id == lastReadChapterId }?.chapter
            if (chapter != null) {
                val mangaDexChapterId = chapter.mangaDexChapterId
                val chapterNumber = chapter.chapterNumber
                val chapterNumberStr =
                    if (chapterNumber % 1 == 0f) {
                        chapterNumber.toInt().toString()
                    } else {
                        chapterNumber.toString()
                    }

                val mangaId = effectiveManga.id
                var dbAggregate = mangaAggregateRepository.getMangaAggregate(mangaId)

                if (dbAggregate == null) {
                    mangaUseCases.updateMangaAggregate(
                        effectiveManga.id,
                        effectiveManga.url,
                        effectiveManga.favorite,
                    )
                }

                dbAggregate = mangaAggregateRepository.getMangaAggregate(mangaId)

                val volumes: Map<String, AggregateVolume>? =
                    if (dbAggregate != null) {
                        Json.parseToJsonElement(dbAggregate.volumes).asMdMap<AggregateVolume>()
                    } else {
                        null
                    }

                if (volumes != null) {
                    for ((_, volumeInfo) in volumes) {
                        val chaptersInVolume = volumeInfo.chapters.values
                        val matchById = chaptersInVolume.any {
                            it.id == mangaDexChapterId || it.others.contains(mangaDexChapterId)
                        }
                        val matchByNumber = chaptersInVolume.any { it.chapter == chapterNumberStr }

                        if (matchById || matchByNumber) {
                            volumeFromAggregate = volumeInfo.volume
                            break
                        }
                    }
                }
            }
        }

        val targetVolume =
            lastReadChapterId?.let { chapterId ->
                val volume =
                    volumeFromAggregate
                        ?: allChapters.find { it.chapter.id == chapterId }?.chapter?.volume

                when {
                    volume.isNullOrBlank() -> "Vol.1"
                    volume.startsWith("Vol", ignoreCase = true) -> volume
                    else -> "Vol.$volume"
                }
            } ?: "Vol.1"

        val matchedArt = artworkList.firstOrNull { it.volume == targetVolume }

        val dynamicArt =
            matchedArt
                ?: run {
                    // Fallback: Use the lowest numeric volume when no read history exists.
                    if (lastReadChapterId == null) {
                        artworkList.minByOrNull { art ->
                            art.volume.replace(VOLUME_NUMBER_REGEX, "").toFloatOrNull()
                                ?: Float.MAX_VALUE
                        }
                    } else {
                        null
                    }
                }
                ?: return

        val quality = mangaDexPreferences.coverQuality().get()
        val url = MdUtil.cdnCoverUrl(effectiveManga.uuid(), dynamicArt.fileName, quality)

        if (url != effectiveManga.dynamicCover) {
            val dbManga = getDbManga() ?: return
            if (dbManga.dynamic_cover != url) {
                dbManga.dynamic_cover = url
                mangaRepository.updateManga(dbManga)
            }
        }
    }

    private data class DynamicCoverInput(
        val mangaItem: MangaItem,
        val artworkList: List<ArtworkImpl>,
        val history: List<History>,
        val allChapters: List<ChapterItem>,
        val dynamicCover: Boolean,
    )
}

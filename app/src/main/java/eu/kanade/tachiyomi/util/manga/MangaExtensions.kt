package eu.kanade.tachiyomi.util.manga

import androidx.annotation.StringRes
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.utils.MdLang
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.util.lang.capitalizeWords
import kotlin.math.roundToInt
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.library.filter.FilterMangaType
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.domain.manga.SimpleManga
import org.nekomanga.domain.manga.SourceManga
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.browse.HomePageManga
import org.nekomanga.presentation.screens.browse.LibraryEntryVisibility

suspend fun Manga.shouldDownloadNewChapters(
    categoryRepository: CategoryRepository,
    prefs: PreferencesHelper,
): Boolean {
    if (!favorite) return false

    // Boolean to determine if user wants to automatically download new chapters.
    val downloadNewChapters = prefs.downloadNewChapters().get()
    if (!downloadNewChapters) return false

    val includedCategories = prefs.downloadNewChaptersInCategories().get().map(String::toInt)
    val excludedCategories = prefs.excludeCategoriesInDownloadNew().get().map(String::toInt)
    if (includedCategories.isEmpty() && excludedCategories.isEmpty()) return true

    // Get all categories, else default category (0)
    val categoriesForManga =
        categoryRepository
            .getCategoriesForManga(this@shouldDownloadNewChapters.id!!)
            .mapNotNull { it.id }
            .takeUnless { it.isEmpty() } ?: listOf(0)

    if (categoriesForManga.any { it in excludedCategories }) return false

    // Included category not selected
    if (includedCategories.isEmpty()) return true

    return categoriesForManga.any { it in includedCategories }
}

/**
 * Returns the oldest library entry among the rows of one title, or the oldest row when none is in
 * the library. Pull follows, MangaDex links and random manga used to add a second row when a
 * library section refresh had set the first row's source to -1.
 */
internal fun List<Manga>.libraryEntryOrOldest(): Manga? = minWithOrNull(libraryEntryThenOldest)

/**
 * [libraryEntryOrOldest] for each title among these rows, keyed by MangaDex uuid, since a title can
 * be stored as /manga/<uuid> or /title/<uuid> and [MangaRepository.getMangaByUrls] returns both
 * forms.
 */
internal fun List<Manga>.libraryEntryOrOldestByUuid(): MutableMap<String, Manga> {
    val byUuid = HashMap<String, Manga>(size)
    for (manga in this) {
        val uuid = manga.uuid()
        val kept = byUuid[uuid]
        if (kept == null || libraryEntryThenOldest.compare(manga, kept) < 0) {
            byUuid[uuid] = manga
        }
    }
    return byUuid
}

private val libraryEntryThenOldest =
    compareBy<Manga> { !it.favorite }.thenBy { it.id ?: Long.MAX_VALUE }

/** Takes a SourceManga and converts to a display manga */
suspend fun SourceManga.toDisplayManga(
    mangaRepository: MangaRepository,
    sourceId: Long,
): DisplayManga {
    // Looked up without the source: rows a library section refresh damaged have source -1, and a
    // lookup by source missed them and inserted a second row for the same title
    var localManga =
        mangaRepository.getMangaByUrls(listOf(this@toDisplayManga.url)).libraryEntryOrOldest()
    if (localManga == null) {
        val newManga = Manga.create(this.url, this.title, sourceId)
        newManga.apply { this.thumbnail_url = currentThumbnail }
        newManga.id = mangaRepository.insertManga(newManga)
        localManga = newManga
    } else if (localManga.title.isBlank()) {
        localManga.title = this.title
        mangaRepository.updateManga(localManga)
    }
    return localManga.toDisplayManga(this.displayText, this.displayTextRes)
}

/** Takes a list of SourceManga and converts to a list of display manga in bulk */
suspend fun Iterable<SourceManga>.toDisplayManga(
    mangaRepository: MangaRepository,
    sourceId: Long,
): List<DisplayManga> {
    if (!any()) return emptyList()

    val sourceMangas = this.toList()
    val urls = sourceMangas.map { it.url }.distinct()

    // The repository chunks internally to respect the SQLite bind-variable limit.
    val existingMangas = mangaRepository.getMangaByUrls(urls).libraryEntryOrOldestByUuid()

    val newMangasList = mutableListOf<Manga>()
    val updateMangasList = mutableListOf<Manga>()
    val newlyCreatedByUuid = mutableMapOf<String, Manga>()

    for (sourceManga in sourceMangas) {
        val uuid = MdUtil.getMangaUUID(sourceManga.url)
        var localManga = existingMangas[uuid] ?: newlyCreatedByUuid[uuid]
        if (localManga == null) {
            val newManga =
                Manga.create(sourceManga.url, sourceManga.title, sourceId).apply {
                    this.thumbnail_url = sourceManga.currentThumbnail
                }
            newMangasList.add(newManga)
            newlyCreatedByUuid[uuid] = newManga
        } else if (localManga.title.isBlank() && sourceManga.title.isNotBlank()) {
            localManga.title = sourceManga.title
            updateMangasList.add(localManga)
        }
    }

    if (newMangasList.isNotEmpty()) {
        val insertedIds = mangaRepository.insertMangaList(newMangasList)
        newMangasList.forEachIndexed { index, manga -> manga.id = insertedIds[index] }
    }
    if (updateMangasList.isNotEmpty()) {
        mangaRepository.updateMangaList(updateMangasList)
    }

    existingMangas.putAll(newlyCreatedByUuid)
    val allMangasByUuid = existingMangas

    return sourceMangas.mapNotNull { sourceManga ->
        val localManga = allMangasByUuid[MdUtil.getMangaUUID(sourceManga.url)]
        if (localManga == null) {
            TimberKt.e { "Manga not found for url: ${sourceManga.url}" }
            return@mapNotNull null
        }
        localManga.toDisplayManga(sourceManga.displayText, sourceManga.displayTextRes)
    }
}

fun Manga.toDisplayManga(
    displayText: String = "",
    @StringRes displayTextRes: Int? = null,
): DisplayManga {
    return DisplayManga(
        mangaId = this.id!!,
        url = this.url,
        originalTitle = this.title,
        userTitle = this.user_title ?: "",
        inLibrary = this.favorite,
        displayText = displayText.replace("_", " ").capitalizeWords(),
        displayTextRes = displayTextRes,
        currentArtwork =
            Artwork(
                cover = this.user_cover ?: "",
                dynamicCover = this.dynamic_cover ?: "",
                inLibrary = this.favorite,
                mangaId = this.id!!,
                originalCover = this.thumbnail_url ?: MdConstants.noCoverUrl,
            ),
    )
}

fun LibraryManga.toLibraryMangaItem(): LibraryMangaItem {

    val displayManga = this.toDisplayManga()

    this.availableCount

    val mangaRating = this.rating?.toDoubleOrNull() ?: (-1).toDouble()

    val seriesType =
        when (lang_flag) {
            "ko" -> FilterMangaType.Manhwa
            "zh",
            "zh-hk" -> FilterMangaType.Manhua
            else -> FilterMangaType.Manga
        }

    val unknownList = listOf("Unknown")

    val genreList =
        this.genre
            ?.split(",")
            ?.filter { !it.contains("content rating:", true) }
            ?.mapNotNull {
                val tag = it.trim().capitalizeWords()
                tag.ifBlank { null }
            } ?: unknownList

    val authorList =
        when (this.author.isNullOrBlank() && this.artist.isNullOrBlank()) {
            true -> unknownList
            false -> {
                listOfNotNull(
                        author.takeUnless { it.isNullOrBlank() },
                        artist.takeUnless { it.isNullOrBlank() },
                    )
                    .map {
                        it.split(",", "/", " x ", " - ", ignoreCase = true).mapNotNull { name ->
                            val author = name.trim()
                            author.ifBlank { null }
                        }
                    }
                    .flatten()
                    .distinct()
            }
        }
    val contentRating = getContentRating() ?: "Unknown"

    val language = MdLang.fromIsoCode(lang_flag ?: "###")?.prettyPrint ?: "Unknown"

    val status =
        when (status) {
            SManga.LICENSED -> "Licensed"
            SManga.ONGOING -> "Ongoing"
            SManga.COMPLETED -> "Completed"
            SManga.PUBLICATION_COMPLETE -> "Publication Completed"
            SManga.CANCELLED -> "Cancelled"
            SManga.HIATUS -> "Hiatus"
            else -> "Unknown"
        }

    return LibraryMangaItem(
        displayManga = displayManga.copy(inLibrary = false),
        userCover = this.user_cover,
        dynamicCover = this.dynamic_cover,
        url = MdConstants.baseUrl + this.url + "/" + this.getSlug(),
        rating = ((mangaRating * 100).roundToInt() / 100.0),
        addedToLibraryDate = this.date_added,
        latestChapterDate = this.last_update,
        unreadCount = this.unread,
        readCount = this.read,
        category = this.category,
        altTitles = this.getAltTitles(),
        genre = genreList,
        author = authorList,
        contentRating = listOf(contentRating),
        isMerged = this.isMerged,
        hasMissingChapters = !this.missing_chapters.isNullOrBlank(),
        language = listOf(language),
        status = listOf(status),
        seriesType = seriesType,
        bookmarkCount = this.bookmarkCount,
        unavailableCount = this.unavailableCount,
    )
}

fun Manga.toSimpleManga(): SimpleManga {
    return SimpleManga(id = this.id!!, title = this.displayTitle())
}

fun SManga.getSlug(): String {
    val title =
        this.title
            .trim()
            .lowercase()
            .replace("[^a-z0-9]+".toRegex(), "-")
            .replace("-+$".toRegex(), "")

    val wordList = title.split('-')
    val slug = mutableListOf<String>()

    for (i in wordList) {
        if ((slug.joinToString("-", "", "-") + i).count() < 100) {
            slug.add(i)
        } else {
            break
        }
    }

    return slug.joinToString("-")
}

/** resync homepage manga with db manga */
suspend fun List<HomePageManga>.resyncHomePageManga(
    mangaRepository: MangaRepository,
): List<HomePageManga> {
    return this.map { homePageManga ->
            homePageManga.copy(
                displayManga =
                    homePageManga.displayManga.resyncDisplayManga(mangaRepository).toList(),
            )
        }
        .toList()
}

suspend fun List<DisplayManga>.resyncDisplayManga(
    mangaRepository: MangaRepository,
): List<DisplayManga> {
    if (this.isEmpty()) return emptyList()

    // The repository chunks internally to respect the SQLite bind-variable limit.
    val mangaIds = this.map { it.mangaId }.distinct()
    return this.resyncDisplayManga(mangaRepository.getMangaByIds(mangaIds).associateBy { it.id })
}

/** [existingMangas] has the database manga by their ids. Titles that are not in it are dropped. */
fun List<DisplayManga>.resyncDisplayManga(existingMangas: Map<Long?, Manga>): List<DisplayManga> {
    return this.mapNotNull { displayManga ->
        val dbManga = existingMangas[displayManga.mangaId]
        when (dbManga == null) {
            true -> null
            else ->
                displayManga.copy(
                    inLibrary = dbManga.favorite,
                    originalTitle = dbManga.title,
                    userTitle = dbManga.user_title ?: "",
                    currentArtwork =
                        displayManga.currentArtwork.copy(
                            cover = dbManga.user_cover ?: "",
                            originalCover = dbManga.thumbnail_url ?: MdConstants.noCoverUrl,
                        ),
                )
        }
    }
}

fun List<DisplayManga>.unique(): List<DisplayManga> {
    return this.distinctBy { it.url }
}

/** Updates the visibility of HomePageManga display manga */
@JvmName("updateHomePageMangaVisibility")
fun List<HomePageManga>.updateVisibility(prefs: PreferencesHelper): List<HomePageManga> {
    return this.map { homePageManga ->
            homePageManga.copy(
                displayManga = homePageManga.displayManga.updateVisibility(prefs).toList(),
            )
        }
        .toList()
}

/**
 * Marks display manga as visible when show library entries is enabled, otherwise hides library
 * entries
 */
fun List<DisplayManga>.updateVisibility(prefs: PreferencesHelper): List<DisplayManga> {
    return this.map { displayManga ->
        when (prefs.browseDisplayMode().get()) {
            LibraryEntryVisibility.SHOW_IN_LIBRARY ->
                displayManga.copy(isVisible = displayManga.inLibrary)
            LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY ->
                displayManga.copy(isVisible = !displayManga.inLibrary)
            else -> displayManga.copy(isVisible = true)
        }
    }
}

/** Filters out library manga if enabled */
fun List<DisplayManga>.filterVisibility(prefs: PreferencesHelper): List<DisplayManga> {
    return when (prefs.browseDisplayMode().get() % 3) {
        LibraryEntryVisibility.SHOW_IN_LIBRARY -> this.filter { it.inLibrary }
        LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY -> this.filter { !it.inLibrary }
        else -> this
    }
}

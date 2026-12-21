package org.nekomanga.usecases.manga

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.util.manga.getSlug
import eu.kanade.tachiyomi.util.storage.getUriWithAuthority
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.util.system.sharedCacheDir
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.logging.TimberKt
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Holds the title, canonical web URL, and optional shareable cover URI for a manga share sheet. */
data class MangaSharePayload(
    val title: String,
    val canonicalUrl: String,
    val coverUri: Uri?,
)

/** Prepares share payloads and cached cover URIs for the manga details screen. */
class PrepareMangaSharePayloadUseCase(
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val coverCache: CoverCache = Injekt.get(),
    context: Context = Injekt.get<Application>(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sharedCacheDirProvider: (() -> UniFile?)? = null,
    private val uriWithAuthorityResolver: ((Uri) -> Uri)? = null,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
) {
    private val appContext: Context = context.applicationContext ?: context

    /** Builds a share payload containing the manga title, canonical URL, and optional cover URI. */
    suspend operator fun invoke(mangaId: Long, artwork: Artwork?): Result<MangaSharePayload> =
        withContext(ioDispatcher) {
            try {
                val manga =
                    mangaRepository.getMangaById(mangaId)
                        ?: return@withContext Result.failure(
                            IllegalArgumentException("Manga not found for id=$mangaId"),
                        )

                val baseUrl =
                    sourceManager.mangaDex.mangaDetailsRequest(manga).url.toString().trimEnd('/')
                val slug = manga.getSlug().trim()
                val canonicalUrl = if (slug.isNotEmpty()) "$baseUrl/$slug" else baseUrl

                val coverUri =
                    if (artwork != null && sdkIntProvider() >= Build.VERSION_CODES.Q) {
                        prepareCoverUriInternal(manga, artwork)
                            .onFailure {
                                TimberKt.e(it) { "Failed to prepare cover preview for share" }
                            }
                            .getOrNull()
                    } else {
                        null
                    }

                Result.success(
                    MangaSharePayload(
                        title = manga.title,
                        canonicalUrl = canonicalUrl,
                        coverUri = coverUri,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Failed to prepare manga share payload" }
                Result.failure(e)
            }
        }

    /** Copies the given artwork to the shared cache directory and returns a shareable URI. */
    suspend fun prepareCoverUri(mangaId: Long, artwork: Artwork): Result<Uri> =
        withContext(ioDispatcher) {
            try {
                val manga =
                    mangaRepository.getMangaById(mangaId)
                        ?: return@withContext Result.failure(
                            IllegalArgumentException("Manga not found for id=$mangaId"),
                        )

                prepareCoverUriInternal(manga, artwork)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Failed to prepare cover share URI" }
                Result.failure(e)
            }
        }

    private fun prepareCoverUriInternal(manga: Manga, artwork: Artwork): Result<Uri> {
        return try {
            val destDir =
                resolveSharedCacheDir()
                    ?: return Result.failure(IllegalStateException("Error accessing cache dir"))

            val savedUri = saveCoverToDir(manga, destDir, artwork)
            val shareableUri = resolveUriWithAuthority(savedUri)
            if (shareableUri.scheme != ContentResolver.SCHEME_CONTENT) {
                return Result.failure(
                    IllegalStateException("Shareable cover URI must use content scheme"),
                )
            }
            Result.success(shareableUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveSharedCacheDir(): UniFile? {
        return sharedCacheDirProvider?.invoke() ?: appContext.sharedCacheDir()
    }

    private fun resolveUriWithAuthority(uri: Uri): Uri {
        return uriWithAuthorityResolver?.invoke(uri) ?: uri.getUriWithAuthority(appContext)
    }

    private fun saveCoverToDir(manga: Manga, directory: UniFile, artwork: Artwork): Uri {
        val cover =
            when (artwork.cover.isBlank() || manga.thumbnail_url == artwork.cover) {
                true ->
                    coverCache.getCustomCoverFile(manga).takeIf { it.exists() }
                        ?: coverCache.getCoverFile(manga.thumbnail_url, manga.favorite)

                false -> coverCache.getCoverFile(artwork.cover)
            }

        if (!cover.exists() || !cover.isFile) {
            throw FileNotFoundException("Cover file does not exist")
        }

        val type =
            cover.inputStream().use { ImageUtil.findImageType(it) }
                ?: throw IllegalStateException("Not an image")

        val fileNameNoExtension =
            listOfNotNull(manga.title, artwork.volume.ifEmpty { null }, manga.uuid())
                .joinToString("-")

        val filename = DiskUtil.buildValidFilename("$fileNameNoExtension.${type.extension}")

        val destFile =
            directory.createFile(filename)
                ?: throw IllegalStateException("Failed to create share cover file")

        cover.inputStream().use { input ->
            destFile.openOutputStream().use { output -> input.copyTo(output) }
        }
        return destFile.uri
    }
}

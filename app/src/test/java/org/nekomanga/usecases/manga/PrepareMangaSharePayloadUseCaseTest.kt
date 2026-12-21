package org.nekomanga.usecases.manga

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.util.system.ImageUtil
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.manga.Artwork

class PrepareMangaSharePayloadUseCaseTest {

    @get:Rule val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mangaRepository: MangaRepository
    private lateinit var sourceManager: SourceManager
    private lateinit var mangaDex: MangaDex
    private lateinit var coverCache: CoverCache
    private lateinit var context: Context

    @Before
    fun setUp() {
        mangaRepository = mockk()
        sourceManager = mockk()
        mangaDex = mockk()
        coverCache = mockk()
        context = mockk(relaxed = true)
        every { context.applicationContext } returns context
        every { context.cacheDir } returns null
        every { sourceManager.mangaDex } returns mangaDex

        mockkObject(ImageUtil)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given missing manga when invoke is called then returns failure with IllegalArgumentException`() =
        runTest(testDispatcher) {
            // Given
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null
            val useCase = createUseCase()

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = null)

            // Then
            result.isFailure shouldBe true
            result.exceptionOrNull().shouldBeInstanceOf<IllegalArgumentException>()
        }

    @Test
    fun `given non-blank slug and base URL with trailing slash when invoke is called then appends slug without double slash`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Berserk: The Golden Age")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID/").build()
            val useCase = createUseCase()

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = null)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow() shouldBe
                MangaSharePayload(
                    title = "Berserk: The Golden Age",
                    canonicalUrl = "https://mangadex.org/title/$MANGA_UUID/berserk-the-golden-age",
                    coverUri = null,
                )
        }

    @Test
    fun `given blank slug and base URL with trailing slash when invoke is called then omits trailing slash`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "日本語タイトル!!!")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID/").build()
            val useCase = createUseCase()

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = null)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow() shouldBe
                MangaSharePayload(
                    title = "日本語タイトル!!!",
                    canonicalUrl = "https://mangadex.org/title/$MANGA_UUID",
                    coverUri = null,
                )
        }

    @Test
    fun `given Android Q or higher and content cover URI when invoke is called then returns content URI and copies cover bytes`() =
        runTest(testDispatcher) {
            // Given
            val expectedBytes = byteArrayOf(1, 2, 3, 4, 5)
            val manga =
                createManga(
                    title = "Chainsaw Man",
                    thumbnailUrl = "https://uploads.mangadex.org/covers/default.jpg",
                    favorite = true,
                )
            val artwork = Artwork(mangaId = MANGA_ID, cover = "")
            val coverFile =
                tempFolder.newFile("cached_cover.img").apply { writeBytes(expectedBytes) }
            val missingCustomFile = File(tempFolder.root, "no_custom.img")

            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()
            every { coverCache.getCustomCoverFile(manga) } returns missingCustomFile
            every { coverCache.getCoverFile(manga.thumbnail_url, true) } returns coverFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.PNG

            val outputStream = ByteArrayOutputStream()
            val savedFileUri = mockUri(scheme = ContentResolver.SCHEME_FILE)
            val contentUri = mockUri(scheme = ContentResolver.SCHEME_CONTENT)
            val destFile =
                mockk<UniFile> {
                    every { openOutputStream() } returns outputStream
                    every { uri } returns savedFileUri
                }
            val destDir =
                mockk<UniFile> {
                    every { createFile("Chainsaw Man-$MANGA_UUID.png") } returns destFile
                }

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { destDir },
                    uriWithAuthorityResolver = { uri ->
                        uri shouldBe savedFileUri
                        contentUri
                    },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            val payload = result.getOrThrow()
            payload.title shouldBe "Chainsaw Man"
            payload.canonicalUrl shouldBe "https://mangadex.org/title/$MANGA_UUID/chainsaw-man"
            payload.coverUri shouldBe contentUri
            outputStream.toByteArray() shouldBe expectedBytes
        }

    @Test
    fun `given custom cover exists when artwork cover matches thumbnail then copies custom cover over default cover`() =
        runTest(testDispatcher) {
            // Given
            val customBytes = byteArrayOf(9, 8, 7)
            val thumbnailUrl = "https://uploads.mangadex.org/covers/default.jpg"
            val manga =
                createManga(title = "Dandadan", thumbnailUrl = thumbnailUrl, favorite = true)
            val artwork = Artwork(mangaId = MANGA_ID, cover = thumbnailUrl)
            val customFile =
                tempFolder.newFile("custom_cover.img").apply { writeBytes(customBytes) }

            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()
            every { coverCache.getCustomCoverFile(manga) } returns customFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.JPEG

            val outputStream = ByteArrayOutputStream()
            val contentUri = mockUri(scheme = ContentResolver.SCHEME_CONTENT)
            val destFile =
                mockk<UniFile> {
                    every { openOutputStream() } returns outputStream
                    every { uri } returns contentUri
                }
            val destDir =
                mockk<UniFile> {
                    every { createFile("Dandadan-$MANGA_UUID.jpg") } returns destFile
                }

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { destDir },
                    uriWithAuthorityResolver = { it },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow().coverUri shouldBe contentUri
            outputStream.toByteArray() shouldBe customBytes
            verify(exactly = 0) { coverCache.getCoverFile(any(), any()) }
        }

    @Test
    fun `given specific alternative artwork with volume when prepareCoverUri is called then resolves specific cover file and includes volume in filename`() =
        runTest(testDispatcher) {
            // Given
            val altBytes = byteArrayOf(42, 43)
            val altUrl = "https://uploads.mangadex.org/covers/vol2.webp"
            val manga =
                createManga(
                    title = "Frieren",
                    thumbnailUrl = "https://uploads.mangadex.org/covers/vol1.webp",
                )
            val artwork = Artwork(mangaId = MANGA_ID, cover = altUrl, volume = "Vol. 2")
            val altFile = tempFolder.newFile("alt_cover.img").apply { writeBytes(altBytes) }

            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { coverCache.getCoverFile(altUrl) } returns altFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.WEBP

            val outputStream = ByteArrayOutputStream()
            val contentUri = mockUri(scheme = ContentResolver.SCHEME_CONTENT)
            val destFile =
                mockk<UniFile> {
                    every { openOutputStream() } returns outputStream
                    every { uri } returns contentUri
                }
            val destDir =
                mockk<UniFile> {
                    every { createFile("Frieren-Vol. 2-$MANGA_UUID.webp") } returns destFile
                }

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.P,
                    sharedCacheDirProvider = { destDir },
                    uriWithAuthorityResolver = { it },
                )

            // When
            val result = useCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow() shouldBe contentUri
            outputStream.toByteArray() shouldBe altBytes
        }

    @Test
    fun `given Android below Q when invoke is called with artwork then skips cover preparation and returns null coverUri`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Monster")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/c.jpg")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()
            var cacheDirAccessed = false

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.P,
                    sharedCacheDirProvider = {
                        cacheDirAccessed = true
                        null
                    },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow().coverUri.shouldBeNull()
            cacheDirAccessed shouldBe false
        }

    @Test
    fun `given file scheme URI returned by resolver when invoke is called then guards non-content URI and returns null coverUri`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Vagabond")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/v.jpg")
            val coverFile = tempFolder.newFile("vagabond.img").apply { writeBytes(byteArrayOf(1)) }

            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()
            every { coverCache.getCoverFile(artwork.cover) } returns coverFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.JPEG

            val fileSchemeUri = mockUri(scheme = ContentResolver.SCHEME_FILE)
            val destFile =
                mockk<UniFile> {
                    every { openOutputStream() } returns ByteArrayOutputStream()
                    every { uri } returns fileSchemeUri
                }
            val destDir =
                mockk<UniFile> {
                    every { createFile(any()) } returns destFile
                }

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { destDir },
                    uriWithAuthorityResolver = { fileSchemeUri },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            val payload = result.getOrThrow()
            payload.canonicalUrl shouldBe "https://mangadex.org/title/$MANGA_UUID/vagabond"
            payload.coverUri.shouldBeNull()
        }

    @Test
    fun `given null shared cache dir when invoke is called then guards failure and returns null coverUri`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Vinland Saga")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/vs.jpg")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { null },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow().coverUri.shouldBeNull()
        }

    @Test
    fun `given missing cover file when invoke is called then guards missing file and returns null coverUri`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Pluto")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/p.jpg")
            val missingFile = File(tempFolder.root, "does_not_exist.jpg")

            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()
            every { coverCache.getCoverFile(artwork.cover) } returns missingFile

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { mockk() },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow().coverUri.shouldBeNull()
        }

    @Test
    fun `given non-image cover file when invoke is called then guards decode failure and returns null coverUri`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Claymore")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/c.jpg")
            val corruptFile = tempFolder.newFile("corrupt.bin").apply { writeBytes(byteArrayOf(0)) }

            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()
            every { coverCache.getCoverFile(artwork.cover) } returns corruptFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns null

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { mockk() },
                )

            // When
            val result = useCase(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isSuccess shouldBe true
            result.getOrThrow().coverUri.shouldBeNull()
        }

    @Test
    fun `given missing manga when prepareCoverUri is called then returns failure with IllegalArgumentException`() =
        runTest(testDispatcher) {
            // Given
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/c.jpg")
            val useCase = createUseCase()

            // When
            val result = useCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isFailure shouldBe true
            result.exceptionOrNull().shouldBeInstanceOf<IllegalArgumentException>()
        }

    @Test
    fun `given null shared cache dir or null context cacheDir when prepareCoverUri is called then returns failure with IllegalStateException`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Kingdom")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/k.jpg")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            val providerNullUseCase = createUseCase(sharedCacheDirProvider = { null })
            val contextNullCacheDirUseCase = createUseCase(sharedCacheDirProvider = null)

            // When
            val providerNullResult =
                providerNullUseCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)
            val contextNullResult =
                contextNullCacheDirUseCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)

            // Then
            providerNullResult.isFailure shouldBe true
            providerNullResult.exceptionOrNull().shouldBeInstanceOf<IllegalStateException>()
            contextNullResult.isFailure shouldBe true
            contextNullResult.exceptionOrNull().shouldBeInstanceOf<IllegalStateException>()
        }

    @Test
    fun `given missing or directory cover file when prepareCoverUri is called then returns failure with FileNotFoundException`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Real")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/r.jpg")
            val directoryInsteadOfFile = tempFolder.newFolder("not_a_file")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { coverCache.getCoverFile(artwork.cover) } returns directoryInsteadOfFile
            val useCase = createUseCase(sharedCacheDirProvider = { mockk() })

            // When
            val result = useCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isFailure shouldBe true
            result.exceptionOrNull().shouldBeInstanceOf<FileNotFoundException>()
        }

    @Test
    fun `given destination createFile returns null when prepareCoverUri is called then returns failure with IllegalStateException`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Slam Dunk")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/sd.jpg")
            val coverFile = tempFolder.newFile("sd.img").apply { writeBytes(byteArrayOf(1, 2)) }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { coverCache.getCoverFile(artwork.cover) } returns coverFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.JPEG
            val destDir = mockk<UniFile> { every { createFile(any()) } returns null }
            val useCase = createUseCase(sharedCacheDirProvider = { destDir })

            // When
            val result = useCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isFailure shouldBe true
            result.exceptionOrNull().shouldBeInstanceOf<IllegalStateException>()
        }

    @Test
    fun `given non-content file URI when prepareCoverUri is called then returns failure with IllegalStateException`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Akira")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/a.jpg")
            val coverFile = tempFolder.newFile("akira.img").apply { writeBytes(byteArrayOf(1, 2)) }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { coverCache.getCoverFile(artwork.cover) } returns coverFile
            every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.PNG

            val fileUri = mockUri(scheme = ContentResolver.SCHEME_FILE)
            val destFile =
                mockk<UniFile> {
                    every { openOutputStream() } returns ByteArrayOutputStream()
                    every { uri } returns fileUri
                }
            val destDir = mockk<UniFile> { every { createFile(any()) } returns destFile }

            val useCase =
                createUseCase(
                    sharedCacheDirProvider = { destDir },
                    uriWithAuthorityResolver = { fileUri },
                )

            // When
            val result = useCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)

            // Then
            result.isFailure shouldBe true
            result.exceptionOrNull().shouldBeInstanceOf<IllegalStateException>()
        }

    @Test
    fun `given repository throws CancellationException when invoke is called then rethrows CancellationException`() =
        runTest(testDispatcher) {
            // Given
            coEvery { mangaRepository.getMangaById(MANGA_ID) } throws
                CancellationException("cancelled")
            val useCase = createUseCase()

            // When / Then
            shouldThrow<CancellationException> { useCase(mangaId = MANGA_ID, artwork = null) }
        }

    @Test
    fun `given cover preparation throws CancellationException when invoke is called then rethrows instead of returning null coverUri`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Dorohedoro")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/d.jpg")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
            every { mangaDex.mangaDetailsRequest(manga) } returns
                Request.Builder().url("https://mangadex.org/title/$MANGA_UUID").build()

            val useCase =
                createUseCase(
                    sdkInt = Build.VERSION_CODES.Q,
                    sharedCacheDirProvider = { throw CancellationException("cancelled in cover") },
                )

            // When / Then
            shouldThrow<CancellationException> { useCase(mangaId = MANGA_ID, artwork = artwork) }
        }

    @Test
    fun `given CancellationException during prepareCoverUri when called then rethrows CancellationException`() =
        runTest(testDispatcher) {
            // Given
            val manga = createManga(title = "Dorohedoro")
            val artwork = Artwork(mangaId = MANGA_ID, cover = "https://uploads.mangadex.org/d.jpg")
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga

            val useCase =
                createUseCase(
                    sharedCacheDirProvider = {
                        throw CancellationException("cancelled cover share")
                    },
                )

            // When / Then
            shouldThrow<CancellationException> {
                useCase.prepareCoverUri(mangaId = MANGA_ID, artwork = artwork)
            }
        }

    private fun createUseCase(
        sdkInt: Int = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        sharedCacheDirProvider: (() -> UniFile?)? = null,
        uriWithAuthorityResolver: ((Uri) -> Uri)? = null,
    ): PrepareMangaSharePayloadUseCase {
        return PrepareMangaSharePayloadUseCase(
            mangaRepository = mangaRepository,
            sourceManager = sourceManager,
            coverCache = coverCache,
            context = context,
            ioDispatcher = testDispatcher,
            sharedCacheDirProvider = sharedCacheDirProvider,
            uriWithAuthorityResolver = uriWithAuthorityResolver,
            sdkIntProvider = { sdkInt },
        )
    }

    private fun createManga(
        title: String,
        thumbnailUrl: String? = "https://uploads.mangadex.org/covers/default.jpg",
        favorite: Boolean = false,
    ): Manga {
        return Manga.create("/title/$MANGA_UUID", title).apply {
            id = MANGA_ID
            thumbnail_url = thumbnailUrl
            this.favorite = favorite
        }
    }

    private fun mockUri(scheme: String?): Uri {
        return mockk { every { this@mockk.scheme } returns scheme }
    }

    private companion object {
        const val MANGA_ID = 101L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
    }
}

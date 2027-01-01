package eu.kanade.tachiyomi.source.online.handlers

import com.github.michaelbull.result.get
import com.github.michaelbull.result.getError
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.services.NetworkServices
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/** Uses the real MangaDex service with a fake server behind it. */
@ExtendWith(InjektResetExtension::class)
class MangaHandlerFetchChapterListTest {

    /** The number of chapters the title has. A page has only its first chapter in it. */
    private var total = 1

    /** The page size that the server answers with. */
    private var pageSize = PAGE_SIZE

    /** The offsets of the pages that fail. */
    private var failedPages = emptySet<Int>()

    /** The offset of every page the app asked for. */
    private val requestedPages = CopyOnWriteArrayList<Int>()

    private val server = Interceptor { chain ->
        val (code, body) = page(chain.request().url.queryParameter("offset")!!.toInt())
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    @BeforeEach
    fun setup() {
        val okHttpClient = OkHttpClient.Builder().addInterceptor(server).build()
        Injekt.addSingleton(
            mockk<NetworkHelper> {
                every { client } returns okHttpClient
                every { mangadexClient } returns okHttpClient
                every { atHomeClient } returns okHttpClient
                every { authClient } returns okHttpClient
            },
        )
        Injekt.addSingleton(Json { ignoreUnknownKeys = true })
        Injekt.addSingleton(NetworkServices())
        Injekt.addSingleton(ApiMangaParser())
        Injekt.addSingleton(
            mockk<MangaDexPreferences> {
                every { enabledChapterLanguages().get() } returns setOf("en")
            },
        )
    }

    @Test
    fun `every page is loaded`() = runTest {
        total = 1200

        chapterOffsets() shouldBe listOf(0, 500, 1000)
    }

    @Test
    fun `a failed page after the first one fails the list`() = runTest {
        total = 1200
        failedPages = setOf(1000)

        val error = fetchChapterList().getError() as? ResultError.HttpError

        error?.httpCode shouldBe 503
    }

    @Test
    fun `no page is requested after the last chapter`() = runTest {
        total = 1000

        chapterOffsets() shouldBe listOf(0, 500)
        requestedPages.sorted() shouldBe listOf(0, 500)
    }

    @Test
    fun `a list longer than MangaDex can page through is loaded up to that limit`() = runTest {
        total = 10_050

        chapterOffsets() shouldBe (0 until 10_000 step PAGE_SIZE).toList()
    }

    @Test
    fun `an answer without a page size fails the list`() = runTest {
        total = 1200
        pageSize = 0

        fetchChapterList().getError() shouldBe ResultError.Generic("Invalid page size: 0")
    }

    private suspend fun fetchChapterList() =
        MangaHandler()
            .fetchChapterList(
                mangaUUID = "title",
                lastChapterNumber = null,
                lastVolumeNumber = null,
                includeUnavailable = false,
            )

    private suspend fun chapterOffsets(): List<Int>? =
        fetchChapterList().get()?.map { it.url.substringAfterLast("-").toInt() }

    private fun page(offset: Int): Pair<Int, String> {
        requestedPages += offset
        return when {
            offset + PAGE_SIZE > 10_000 -> 400 to ERROR
            offset in failedPages -> 503 to ERROR
            else ->
                200 to
                    """{"result":"ok","limit":$pageSize,"offset":$offset,"total":$total,"data":[${chapter(offset)}]}"""
        }
    }

    private fun chapter(offset: Int) =
        """
        {
          "id": "id-$offset",
          "type": "chapter",
          "attributes": {
            "title": null,
            "volume": null,
            "chapter": "${total - offset}",
            "translatedLanguage": "en",
            "publishAt": "2026-01-01T00:00:00+00:00",
            "readableAt": "2026-01-01T00:00:00+00:00",
            "pages": 20,
            "externalUrl": null,
            "isUnavailable": false
          },
          "relationships": []
        }
        """
            .trimIndent()

    private companion object {
        const val PAGE_SIZE = 500
        const val ERROR = """{"result":"error","errors":[]}"""
    }
}

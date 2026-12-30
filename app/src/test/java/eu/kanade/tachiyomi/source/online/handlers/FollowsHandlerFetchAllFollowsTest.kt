package eu.kanade.tachiyomi.source.online.handlers

import android.util.Log
import com.github.michaelbull.result.get
import com.github.michaelbull.result.getError
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.services.NetworkServices
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/** Uses the real MangaDex service with a fake server behind it. */
@ExtendWith(InjektResetExtension::class)
class FollowsHandlerFetchAllFollowsTest {

    /** The number of titles the account follows. A page has only its first title in it. */
    private var total = 1

    /** The page size in the answers of MangaDex. */
    private var pageSize = PAGE_SIZE

    /** The offsets of the pages that fail. */
    private var failedPages = emptySet<Int>()

    /** The status code and the body of the answer to the status request. */
    private var statuses: () -> Pair<Int, String> = { 200 to """{"result":"ok","statuses":{}}""" }

    /** The offset of every page the app asked for. */
    private val requestedPages = CopyOnWriteArrayList<Int>()

    private val loggedErrors = CopyOnWriteArrayList<String>()

    private val server = Interceptor { chain ->
        val url = chain.request().url
        val (code, body) =
            when (url.encodedPath) {
                MdConstants.Api.readingStatusForAllManga -> statuses()
                else -> page(url.queryParameter("offset")!!.toInt())
            }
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
        Timber.plant(
            object : Timber.Tree() {
                override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                    if (priority == Log.ERROR) loggedErrors += message
                }
            },
        )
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
        Injekt.addSingleton(StatusHandler())
        Injekt.addSingleton(
            mockk<MangaDexPreferences> { every { coverQuality().get() } returns 0 },
        )
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
    }

    @Test
    fun `every page is loaded and each title has its status`() = runTest {
        total = 250
        statuses = {
            200 to
                """{"result":"ok","statuses":{"id-0":"reading","id-200":"dropped","id-9":null}}"""
        }

        assertEquals(
            mapOf(
                "Title 0" to FollowStatus.READING,
                "Title 100" to FollowStatus.UNFOLLOWED,
                "Title 200" to FollowStatus.DROPPED,
            ),
            statusByTitle(),
        )
    }

    @Test
    fun `a failed status request fails the list`() = runTest {
        statuses = { 503 to ERROR }

        assertEquals(503, httpErrorCode())
    }

    @Test
    fun `a failed page after the first one fails the list`() = runTest {
        total = 250
        failedPages = setOf(200)

        assertEquals(503, httpErrorCode())
    }

    @Test
    fun `a failed page does not wait for the other requests`() =
        runTest(timeout = 10.seconds) {
            val testEnded = CountDownLatch(1)
            statuses = {
                testEnded.await()
                200 to """{"result":"ok","statuses":{}}"""
            }
            failedPages = setOf(0)

            try {
                assertEquals(503, httpErrorCode())
            } finally {
                testEnded.countDown()
            }
        }

    @Test
    fun `a load that the user stops logs no error`() =
        runTest(timeout = 10.seconds) {
            val requested = CompletableDeferred<Unit>()
            val testEnded = CountDownLatch(1)
            statuses = {
                requested.complete(Unit)
                testEnded.await()
                200 to """{"result":"ok","statuses":{}}"""
            }

            try {
                val load = launch { FollowsHandler().fetchAllFollows() }
                requested.await()
                load.cancelAndJoin()

                assertEquals(emptyList<String>(), loggedErrors)
            } finally {
                testEnded.countDown()
            }
        }

    @Test
    fun `no page is requested after the last title`() = runTest {
        total = 200

        assertEquals(setOf("Title 0", "Title 100"), statusByTitle()?.keys)
        assertEquals(listOf(0, 100), requestedPages.sorted())
    }

    @Test
    fun `a list longer than MangaDex can page through is loaded up to that limit`() = runTest {
        total = 10_050

        assertEquals(100, statusByTitle()?.size)
    }

    @Test
    fun `a page size of 0 fails the list`() = runTest {
        total = 250
        pageSize = 0

        assertTrue(FollowsHandler().fetchAllFollows().isErr)
    }

    @Test
    fun `an account without statuses loads its follows`() = runTest {
        // MangaDex sends an empty map as an empty array
        statuses = { 200 to """{"result":"ok","statuses":[]}""" }

        assertEquals(mapOf("Title 0" to FollowStatus.UNFOLLOWED), statusByTitle())
    }

    private suspend fun statusByTitle(): Map<String, FollowStatus>? =
        FollowsHandler().fetchAllFollows().get()?.associate {
            it.title to FollowStatus.fromStringRes(it.displayTextRes)
        }

    private suspend fun httpErrorCode(): Int? =
        (FollowsHandler().fetchAllFollows().getError() as? ResultError.HttpError)?.httpCode

    private fun page(offset: Int): Pair<Int, String> {
        requestedPages += offset
        return when {
            offset + PAGE_SIZE > 10_000 -> 400 to ERROR
            offset in failedPages -> 503 to ERROR
            else -> {
                val titles = if (offset < total) title(offset) else ""
                200 to
                    """{"result":"ok","limit":$pageSize,"offset":$offset,"total":$total,"data":[$titles]}"""
            }
        }
    }

    private fun title(offset: Int) =
        """
        {
          "id": "id-$offset",
          "type": "manga",
          "attributes": {
            "title": {"en": "Title $offset"},
            "altTitles": [],
            "description": {},
            "links": null,
            "originalLanguage": "ja",
            "lastVolume": null,
            "lastChapter": null,
            "contentRating": "safe",
            "publicationDemographic": null,
            "status": "ongoing",
            "year": null,
            "tags": []
          },
          "relationships": []
        }
        """
            .trimIndent()

    private companion object {
        const val PAGE_SIZE = 100
        const val ERROR = """{"result":"error","errors":[]}"""
    }
}

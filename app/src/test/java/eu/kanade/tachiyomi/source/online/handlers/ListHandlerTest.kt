package eu.kanade.tachiyomi.source.online.handlers

import com.github.michaelbull.result.Result
import com.github.michaelbull.result.get
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.services.NetworkServices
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/** Uses the real MangaDex service with a fake server behind it. */
class ListHandlerTest {

    /** The number of titles in the list. */
    @Volatile private var total = 0

    /** The path of every request. */
    private val requests = CopyOnWriteArrayList<String>()

    private val server = Interceptor { chain ->
        val url = chain.request().url
        requests += url.encodedPath
        val body =
            when (url.encodedPath) {
                LIST_PATH -> list()
                else -> search(url.queryParameterValues(MdConstants.SearchParameters.mangaIds))
            }
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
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
        Injekt.addSingleton(
            mockk<MangaDexPreferences> {
                every { visibleContentRatings().get() } returns setOf("safe")
                every { coverQuality().get() } returns 0
            },
        )
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `the first page of a list with 20 titles has all of them`() = runTest {
        total = 20

        assertEquals(titlesOfList(), ListHandler().retrieveMangaFromList(LIST_ID, 1).titles())
    }

    @Test
    fun `a list with more than one page is loaded with its last title`() = runTest {
        total = 70

        assertEquals(titlesOfList(), loadedTitles())
    }

    @Test
    fun `a list with one title on its last page has no titles from outside the list`() = runTest {
        total = 21

        assertEquals(titlesOfList(), loadedTitles())
    }

    @Test
    fun `no request is sent after the last page`() = runTest {
        total = 40

        loadedTitles()

        assertEquals(
            listOf(LIST_PATH, MdConstants.Api.manga, LIST_PATH, MdConstants.Api.manga),
            requests,
        )
    }

    @Test
    fun `an empty list has no titles and sends no search`() = runTest {
        total = 0

        assertEmptyLastPage(ListHandler().retrieveMangaFromList(LIST_ID, 1))
    }

    @Test
    fun `a page after the last one has no titles and sends no search`() = runTest {
        total = 20

        assertEmptyLastPage(ListHandler().retrieveMangaFromList(LIST_ID, 2))
    }

    private fun assertEmptyLastPage(page: Result<ListResults, ResultError>) {
        assertEquals(emptyList<String>(), page.titles())
        assertEquals(false, page.get()?.hasNextPage)
        assertEquals(listOf(LIST_PATH), requests)
    }

    private fun titlesOfList() = List(total) { "Title $it" }.sorted()

    private suspend fun loadedTitles() =
        ListHandler().retrieveAllMangaFromList(LIST_ID, false).titles()

    /** The request does not keep the order of the ids. */
    private fun Result<ListResults, ResultError>.titles() =
        get()?.sourceManga?.map { it.title }?.sorted()

    /** MangaDex also puts the owner of the list in the relationships. */
    private fun list(): String {
        val relationships =
            List(total) { """{"id":"$it","type":"manga"}""" } + """{"id":"owner","type":"user"}"""
        return """
            {
              "result": "ok",
              "data": {
                "attributes": {"name": "Seasonal"},
                "relationships": [${relationships.joinToString()}]
              }
            }
            """
            .trimIndent()
    }

    /** Without ids, MangaDex searches all of its titles. */
    private fun search(ids: List<String?>): String {
        val limit = MdConstants.Limits.manga
        val titles = ids.ifEmpty { List(limit) { "from outside $it" } }.map(::title)
        return """{"result":"ok","limit":$limit,"offset":0,"total":${titles.size},"data":[${titles.joinToString()}]}"""
    }

    private fun title(id: String?) =
        """
        {
          "id": "$id",
          "type": "manga",
          "attributes": {
            "title": {"en": "Title $id"},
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
        const val LIST_ID = "list-id"
        const val LIST_PATH = "${MdConstants.Api.list}/$LIST_ID"
    }
}

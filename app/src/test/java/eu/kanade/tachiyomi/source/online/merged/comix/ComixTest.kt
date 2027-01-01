package eu.kanade.tachiyomi.source.online.merged.comix

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.get
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.domain.network.ResultError
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.util.system.EndedPageProcessRule
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class ComixTest {

    @RegisterExtension val pageProcess = EndedPageProcessRule()

    private val requests = mutableListOf<Request>()
    private var answer = "<html><head></head><body></body></html>"

    /** Answers every request with [answer] */
    private val server = Interceptor { chain ->
        requests += chain.request()
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(answer.toResponseBody())
            .build()
    }

    @BeforeEach
    fun setup() {
        val application = mockk<Application>()
        every { application.getString(R.string.information_webview_crashed) } returns
            "WebView stopped working"
        every { application.getString(R.string.check_site_in_web) } returns
            "Check website in WebView"
        val networkHelper = mockk<NetworkHelper>(relaxed = true)
        every { networkHelper.cloudFlareClient } returns
            OkHttpClient.Builder().addInterceptor(server).build()

        Injekt.addSingleton(application)
        Injekt.addSingleton(networkHelper)
    }

    /** The loaded page calls `passPayload` with this [payload], as the script of [Comix] does. */
    private fun pagePasses(payload: String) = onLoadedPage { bridge ->
        bridge.javaClass.getMethod("passPayload", String::class.java).invoke(bridge, payload)
    }

    /** Runs [script] with the object that [Comix] gives to the loaded page. */
    private fun onLoadedPage(script: (bridge: Any) -> Unit) {
        lateinit var bridge: Any
        every { anyConstructed<WebView>().addJavascriptInterface(any(), any()) } answers
            {
                bridge = firstArg()
            }
        every {
            anyConstructed<WebView>().loadDataWithBaseURL(any(), any(), any(), any(), any())
        } answers { script(bridge) }
        every { anyConstructed<WebView>().evaluateJavascript(any(), any()) } answers
            {
                secondArg<ValueCallback<String>?>()?.onReceiveValue("null")
            }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } returns true
    }

    @Test
    fun `a search reads the results from the page`() = runTest {
        // Given
        pagePasses(
            """[{"url":"/title/abc-one","title":"One","cover":"https://comix.li/one.webp"}]""",
        )

        // When
        val results = Comix().searchManga(" one ")

        // Then
        requests.map { it.url.toString() } shouldBe
            listOf("https://comix.li/browse?q=one&sort=relevance%3Adesc&page=1")
        results.map { listOf(it.url, it.title, it.thumbnail_url) } shouldBe
            listOf(listOf("/abc-one", "One", "https://comix.li/one.webp"))
    }

    @Test
    fun `a chapter list without its last page fails`() = runTest {
        // Given
        pagePasses("""{"items":[{"url":"/title/abc/1-chapter-1","number":1}],"complete":false}""")

        // When
        val chapters = Comix().fetchChapters("/title")

        // Then
        chapters shouldBe Err(ResultError.Generic(errorRes = R.string.chapter_list_incomplete))
    }

    @Test
    fun `a chapter list with its last page is loaded`() = runTest {
        // Given
        pagePasses(
            """
            {"items":[
                {"url":"/title/abc/1-chapter-1","number":1},
                {"url":"/title/abc/2-chapter-2","number":2}
            ],"complete":true}
            """
                .trimIndent(),
        )

        // When
        val chapters = Comix().fetchChapters("/title")

        // Then
        chapters.get()?.map { (chapter, _) -> chapter.chapter_txt } shouldBe listOf("Ch.1", "Ch.2")
    }

    @Test
    fun `a chapter is stored under the address of its link`() = runTest {
        // Given
        pagePasses(
            """
            {"items":[
                {"url":"/title/abc-one/7-chapter-1.5","number":1.5,"name":"Start","group":"Team"},
                {"url":"/title/abc-one/8-chapter-1","number":1}
            ],"complete":true}
            """
                .trimIndent(),
        )

        // When
        val chapters = Comix().fetchChapters("/abc-one")

        // Then
        chapters.get()?.map { (chapter, _) ->
            listOf(chapter.url, chapter.name, chapter.scanlator)
        } shouldBe
            listOf(
                listOf("title/abc-one/7-chapter-1.5", "Ch.1.5 - Start", "Comix & Team"),
                listOf("title/abc-one/8-chapter-1", "Ch.1", "Comix & Unknown"),
            )
    }

    @Test
    fun `a check page goes on to the page that was asked for`() = runTest {
        // Given
        answer = "<html><head><title>Security check</title></head><body></body></html>"
        pagePasses("""{"items":[],"complete":true}""")

        // When
        val chapters = Comix().fetchChapters("/abc-one")

        // Then
        chapters shouldBe Ok(emptyList())
        verify {
            anyConstructed<WebView>()
                .loadDataWithBaseURL(
                    "https://comix.li/title/abc-one?return=%2Ftitle%2Fabc-one",
                    any(),
                    any(),
                    any(),
                    any(),
                )
        }
    }

    @Test
    fun `a check that waits for a press sends the user to the site`() = runTest {
        // Given
        onLoadedPage { bridge -> bridge.javaClass.getMethod("failCheck").invoke(bridge) }

        // When
        val error = shouldThrow<Exception> { Comix().searchManga("one") }

        // Then
        error.message shouldBe "Check website in WebView"
    }

    @Test
    fun `a cancelled chapter list stops its page and is not an error`() = runTest {
        // Given
        val pageLoads = CompletableDeferred<Unit>()
        onLoadedPage { pageLoads.complete(Unit) }
        var chapters: Any? = null
        val loading =
            backgroundScope.launch(Dispatchers.IO) {
                chapters = Comix().fetchChapters("/abc-one")
            }
        pageLoads.await()

        // When
        withContext(Dispatchers.IO) { withTimeout(5.seconds) { loading.cancelAndJoin() } }

        // Then
        chapters shouldBe null
        verify(exactly = 1) { anyConstructed<WebView>().destroy() }
    }

    @Test
    fun `a page loads only the site and its check`() = runTest {
        // Given
        lateinit var client: WebViewClient
        every { anyConstructed<WebView>().setWebViewClient(any()) } answers { client = firstArg() }
        pagePasses("[]")
        Comix().searchManga("one")
        val own =
            listOf(
                "https://comix.li/main.js",
                "https://static.comix.li/cover.webp",
                "https://challenges.cloudflare.com/api.js",
                "https://part.challenges.cloudflare.com/image",
            )
        val foreign = listOf("https://ads.example/ad.js", "https://notcomix.li/main.js")

        // When
        val loaded =
            (own + foreign).filter { client.shouldInterceptRequest(mockk(), get(it)) == null }

        // Then
        loaded shouldBe own
    }

    private fun get(address: String): WebResourceRequest {
        val uri = mockk<Uri>()
        every { uri.toString() } returns address
        return mockk {
            every { url } returns uri
            every { requestHeaders } returns emptyMap()
        }
    }

    @Test
    fun `a chapter has the images of the reader in their order`() = runTest {
        // Given
        val images = (1..4).map { "https://images.example/$it.webp" }
        pagePasses(images.joinToString(prefix = "[", postfix = "]") { "\"$it\"" })
        val chapter = SChapter.create().apply { url = "title/abc-one/8-chapter-1" }

        // When
        val pages = Comix().getPageList(chapter)

        // Then
        pages.map { it.index to it.imageUrl } shouldBe
            images.mapIndexed { index, image -> index to image }
    }

    @Test
    fun `an image request does not name the site`() = runTest {
        // Given
        val page = Page(index = 0, imageUrl = "https://images.example/1.webp")

        // When
        Comix().getImage(page).close()

        // Then
        val request = requests.single()
        request.url.toString() shouldBe "https://images.example/1.webp"
        request.header("Referer") shouldBe null
        request.header("Origin") shouldBe null
    }

    @Test
    fun `a chapter fails at once when its page process ends`() = runTest {
        // Given
        val chapter = SChapter.create().apply { url = "title/1-chapter-1" }

        // When
        val error = shouldThrow<Exception> { Comix().getPageList(chapter) }

        // Then
        pageProcess.answers shouldBe listOf(true)
        error.message shouldBe "WebView stopped working"
        verify(exactly = 1) { anyConstructed<WebView>().destroy() }
        verify(exactly = 0) {
            anyConstructed<WebView>().evaluateJavascript(any(), any())
            anyConstructed<WebView>().stopLoading()
        }
    }
}

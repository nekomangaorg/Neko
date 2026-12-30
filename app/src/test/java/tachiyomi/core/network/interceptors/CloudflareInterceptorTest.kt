package tachiyomi.core.network.interceptors

import android.content.Context
import android.os.Handler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Rule
import org.junit.Test
import org.nekomanga.core.R
import org.nekomanga.core.network.GET
import org.nekomanga.core.network.POST
import tachiyomi.core.network.AndroidCookieJar
import tachiyomi.core.util.system.EndedPageProcessRule

// The Cloudflare step waits up to 30 seconds for its page
private const val TIMEOUT = 20_000L

class CloudflareInterceptorTest {

    @get:Rule val pageProcess = EndedPageProcessRule()

    private val context =
        mockk<Context>(relaxed = true) {
            every { packageManager.hasSystemFeature(any()) } returns true
            every { getString(R.string.information_cloudflare_bypass_failure) } returns
                "Failed to bypass Cloudflare"
            every { getString(R.string.information_webview_outdated) } returns "Update WebView"
        }

    /** The clearance in the cookie jar for each host */
    private val clearances = ConcurrentHashMap<String, String>()
    private val passedChecks = AtomicInteger()

    private val cookieJar =
        mockk<AndroidCookieJar>(relaxed = true).also { jar ->
            every { jar.get(any()) } answers
                {
                    val url = firstArg<HttpUrl>()
                    val clearance = clearances[url.host]
                    listOfNotNull(clearance?.let { Cookie.parse(url, "cf_clearance=$it") })
                }
            // The real jar cannot remove the clearance from an address in a folder
            every { jar.remove(any(), any(), any()) } answers
                {
                    val url = firstArg<HttpUrl>()
                    if (url.pathSize == 1) clearances.remove(url.host)
                }
        }

    /** The threads of [requestAtOnce] */
    private val requests = mutableListOf<Thread>()

    /** Runs when the site has refused a request, and before Neko sees the answer */
    @Volatile private var onRefusal: () -> Unit = {}

    /** Answers every request without the clearance of a passed check with a Cloudflare check */
    private val server = Interceptor { chain ->
        val cookies = cookieJar.get(chain.request().url).joinToString { "${it.name}=${it.value}" }
        val sent = chain.request().newBuilder().header("Cookie", cookies).build()
        val isRefused = !cookies.startsWith("cf_clearance=passed")
        val answer = answer(sent, isRefused)
        if (isRefused) onRefusal()

        answer.newBuilder().networkResponse(answer).build()
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(CloudflareInterceptor(context, cookieJar) { "User agent" })
            .addInterceptor(server)
            .build()
    }

    @Test(timeout = TIMEOUT)
    fun `a Cloudflare check fails at once when its page process ends`() {
        // When
        val error = shouldThrow<IOException> { request("https://example.com/") }

        // Then
        pageProcess.answers shouldBe listOf(true)
        error.message shouldBe "Failed to bypass Cloudflare"
        verify(exactly = 1) { anyConstructed<WebView>().destroy() }
        verify(exactly = 0) { anyConstructed<WebView>().stopLoading() }
    }

    @Test(timeout = TIMEOUT)
    fun `a passed check counts when the page behind it is an error`() {
        // Given an address that only takes POST requests, so the WebView gets an error from it
        onLoad {
            showCheck()
            passCheck()
            receiveError()
        }

        // When
        val response = client.newCall(POST("https://example.com/search")).execute()

        // Then
        response.code shouldBe 200
    }

    @Test(timeout = TIMEOUT)
    fun `requests that meet the check at the same time share one WebView`() {
        // Given
        val refusals = CountDownLatch(4)
        onRefusal = { refusals.countDown() }
        onLoad {
            refusals.await(5, TimeUnit.SECONDS)
            showCheck()
            passCheck()
            finish()
        }

        // When
        val codes = requestAtOnce((1..4).map { "https://example.com/$it" })

        // Then
        codes.map { it.getOrThrow() } shouldBe listOf(200, 200, 200, 200)
        verify(exactly = 1) { anyConstructed<WebView>().loadUrl(any(), any()) }
    }

    @Test(timeout = TIMEOUT)
    fun `requests that wait for a check fail with it`() {
        // Given
        onLoad {
            awaitWaitingRequests(3)
            receiveError()
        }

        // When
        val codes = requestAtOnce((1..4).map { "https://example.com/$it" })

        // Then
        codes.map { it.exceptionOrNull()?.message } shouldBe
            List(4) { "Failed to bypass Cloudflare" }
        verify(exactly = 1) { anyConstructed<WebView>().loadUrl(any(), any()) }
    }

    @Test(timeout = TIMEOUT)
    fun `a request after a failed check gets its own check`() {
        // Given
        onLoad { receiveError() }
        shouldThrow<IOException> { request("https://example.com/") }
        onLoad {
            showCheck()
            passCheck()
            finish()
        }

        // When
        val code = request("https://example.com/")

        // Then
        code shouldBe 200
        verify(exactly = 2) { anyConstructed<WebView>().loadUrl(any(), any()) }
    }

    @Test(timeout = TIMEOUT)
    fun `a request tries again when the check was passed while it was on its way`() {
        // Given
        onRefusal = { clearances["example.com"] = "passed" }
        onLoad { finish() }

        // When
        val code = request("https://example.com/")

        // Then
        code shouldBe 200
        verify(exactly = 0) { anyConstructed<WebView>().loadUrl(any(), any()) }
    }

    @Test(timeout = TIMEOUT)
    fun `a clearance that the site refuses leads to a new check`() {
        // Given
        clearances["example.com"] = "expired"
        onLoad {
            showCheck()
            passCheck()
            finish()
        }

        // When
        val code = request("https://example.com/manga/1")

        // Then
        code shouldBe 200
        verify(exactly = 1) { anyConstructed<WebView>().loadUrl(any(), any()) }
    }

    @Test(timeout = TIMEOUT)
    fun `a check fails when it leaves the refused clearance in place`() {
        // Given
        clearances["example.com"] = "expired"
        onLoad { receiveError() }

        // When
        val error = shouldThrow<IOException> { request("https://example.com/manga/1") }

        // Then
        error.message shouldBe "Failed to bypass Cloudflare"
    }

    @Test(timeout = TIMEOUT)
    fun `a check does not hold up requests to another site`() {
        // Given
        val otherIsDone = CountDownLatch(1)
        var wasOtherFirst = false
        onLoad {
            if (url.startsWith("https://slow.example.com")) {
                thread {
                    request("https://example.com/")
                    otherIsDone.countDown()
                }
                wasOtherFirst = otherIsDone.await(5, TimeUnit.SECONDS)
            }
            showCheck()
            passCheck()
            finish()
        }

        // When
        request("https://slow.example.com/")

        // Then
        wasOtherFirst shouldBe true
    }

    @Test(timeout = TIMEOUT)
    fun `only a failed check in an old WebView asks for an update`() {
        // When
        val toasts =
            listOf(
                toastsOnMainThread(webViewVersion = 80) { receiveError() },
                toastsOnMainThread(webViewVersion = 160) { receiveError() },
                toastsOnMainThread(webViewVersion = 80) {
                    showCheck()
                    passCheck()
                    finish()
                },
            )

        // Then
        toasts shouldBe listOf(listOf("Update WebView"), emptyList(), emptyList())
    }

    private fun answer(request: Request, isRefused: Boolean): Response {
        val answer = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        if (isRefused) {
            answer.code(403).message("Forbidden")
            answer.header("cf-mitigated", "challenge").header("Server", "cloudflare")
        } else {
            answer.code(200).message("OK")
        }

        return answer.build()
    }

    private fun request(url: String): Int = client.newCall(GET(url)).execute().use { it.code }

    private fun requestAtOnce(urls: List<String>): List<Result<Int>> {
        val results = ConcurrentHashMap<String, Result<Int>>()
        urls.mapTo(requests) { url ->
            thread(start = false) { results[url] = runCatching { request(url) } }
        }
        requests.forEach { it.start() }
        requests.forEach { it.join() }

        return urls.map { results.getValue(it) }
    }

    /** Waits until [count] requests of [requestAtOnce] do nothing but wait */
    private fun awaitWaitingRequests(count: Int) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        var polls = 0
        while (polls < 3 && System.nanoTime() < end) {
            val waiting = requests.count { it.state == Thread.State.WAITING }
            polls = if (waiting == count) polls + 1 else 0
            Thread.sleep(10)
        }
    }

    /** Makes a request whose WebView does [load], and returns the toasts from the main thread */
    private fun toastsOnMainThread(webViewVersion: Int, load: Page.() -> Unit): List<CharSequence> {
        onLoad(webViewVersion, load)
        var isMainThread = false
        every { anyConstructed<Handler>().post(any()) } answers
            {
                isMainThread = true
                firstArg<Runnable>().run()
                isMainThread = false
                true
            }
        val toasts = mutableListOf<CharSequence>()
        mockkStatic(Toast::class)
        try {
            every { Toast.makeText(any(), any<CharSequence>(), any()) } answers
                {
                    if (isMainThread) toasts += secondArg<CharSequence>()
                    mockk(relaxed = true)
                }
            runCatching { request("https://example.com/") }
        } finally {
            unmockkStatic(Toast::class)
        }

        return toasts
    }

    /** Says what happens when a WebView loads a page. It runs on the thread of the request. */
    private fun onLoad(webViewVersion: Int = 160, load: Page.() -> Unit) {
        val client = ThreadLocal<WebViewClient>()
        every { anyConstructed<WebView>().settings } returns
            mockk(relaxed = true) {
                every { userAgentString } returns "Chrome/$webViewVersion.0.0.0"
            }
        every { anyConstructed<WebView>().setWebViewClient(any()) } answers
            {
                client.set(firstArg())
            }
        every { anyConstructed<WebView>().evaluateJavascript(any(), any()) } just runs
        every { anyConstructed<WebView>().stopLoading() } just runs
        every { anyConstructed<WebView>().loadUrl(any(), any()) } answers
            {
                Page(self as WebView, client.get()!!, firstArg()).load()
            }
    }

    /** A page in a WebView */
    private inner class Page(
        private val view: WebView,
        private val client: WebViewClient,
        val url: String,
    ) {
        private val mainFrame = mockk<WebResourceRequest> { every { isForMainFrame } returns true }

        fun showCheck() {
            receiveError("cf-mitigated" to "challenge")
            finish()
        }

        fun passCheck() {
            val host = url.substringAfter("://").substringBefore("/")
            clearances[host] = "passed ${passedChecks.incrementAndGet()}"
        }

        fun receiveError(vararg headers: Pair<String, String>) {
            client.onReceivedHttpError(
                view,
                mainFrame,
                mockk { every { responseHeaders } returns headers.toMap() },
            )
        }

        fun finish() {
            client.onPageFinished(view, url)
        }
    }
}

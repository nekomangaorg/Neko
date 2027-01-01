package eu.kanade.tachiyomi.source.online.merged.comix

import android.annotation.SuppressLint
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.ReducedHttpSource
import eu.kanade.tachiyomi.source.online.SChapterStatusPair
import eu.kanade.tachiyomi.util.lang.toDisplayMessage
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okio.Buffer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.nekomanga.R
import org.nekomanga.core.network.GET
import org.nekomanga.core.network.interceptor.rateLimit
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.network.ResultError
import org.nekomanga.logging.TimberKt
import tachiyomi.core.network.await
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class Comix : ReducedHttpSource() {

    override val name = Comix.name
    override val baseUrl = Comix.baseUrl

    override val client = network.cloudFlareClient.newBuilder().rateLimit(5).build()

    override val headers =
        Headers.Builder()
            .add("Referer", "$baseUrl/")
            .add("Origin", baseUrl)
            .add("Accept", "*/*")
            .build()

    /**
     * Gets a page of the site. The site can answer with its check page, which goes on to the
     * address in its `return` parameter when it has passed.
     */
    private suspend fun fetchPage(url: String): Document {
        val response = client.newCall(GET(url, headers)).await()
        if (!response.isSuccessful) {
            response.close()
            throw Exception("HTTP error ${response.code}")
        }
        val html = response.body.string()
        val address = response.request.url.newBuilder()
        if (CHECK_PAGE_TITLE in html) {
            address.setQueryParameter("return", url.removePrefix(baseUrl))
        }
        return Jsoup.parse(html, address.build().toString())
    }

    override suspend fun searchManga(query: String): List<SManga> {
        val url =
            baseUrl
                .toHttpUrl()
                .newBuilder()
                .addPathSegment("browse")
                .addQueryParameter("q", query.trim())
                .addQueryParameter("sort", "relevance:desc")
                .addQueryParameter("page", "1")
                .build()

        val payload = readPage(url.toString(), buildScript = ComixScripts::searchResults)
        return Json.decodeFromString<List<SearchResult>>(payload).map { it.toSManga() }
    }

    override suspend fun fetchChapters(
        mangaUrl: String,
    ): Result<List<SChapterStatusPair>, ResultError> {
        try {
            val payload = readPage(getMangaUrl(mangaUrl), buildScript = ComixScripts::chapters)
            val captured = Json.decodeFromString<CapturedChapters>(payload)
            // The sync deletes the stored chapters that are missing from the list
            return if (captured.complete) {
                Ok(captured.items.map { it.toSChapter() to false })
            } else {
                Err(ResultError.Generic(errorRes = R.string.chapter_list_incomplete))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TimberKt.e(e) { "Error fetching chapters for Comix" }
            return Err(ResultError.Generic(e.toDisplayMessage()))
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val payload =
            readPage(
                url = "$baseUrl/${chapter.url}",
                initializationScript = ComixScripts.readerOptions,
                buildScript = ComixScripts::pages,
            )
        return Json.decodeFromString<List<String>>(payload).mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    /** The image servers refuse a request that comes from a page of the site. */
    override fun imageRequest(page: Page): Request =
        super.imageRequest(page).newBuilder().removeHeader("Referer").removeHeader("Origin").build()

    override fun getMangaUrl(url: String): String = "$baseUrl/title$url"

    override fun getChapterUrl(simpleChapter: SimpleChapter): String {
        return "$baseUrl/${simpleChapter.url}"
    }

    /** Opens [url] in a hidden WebView and returns what the script passes to the interface. */
    private suspend fun readPage(
        url: String,
        initializationScript: String? = null,
        buildScript: (interfaceName: String) -> String,
    ): String {
        val document = fetchPage(url)
        // The wait for the script blocks its thread, so only an interrupt can cancel it
        return runInterruptible(Dispatchers.IO) {
            runInWebView(document, initializationScript, buildScript)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun runInWebView(
        document: org.jsoup.nodes.Document,
        initializationScript: String? = null,
        buildScript: (interfaceName: String) -> String,
    ): String {
        val handler = Handler(Looper.getMainLooper())
        val jsInterface = WebViewPayloadInterface()
        val pool = ('a'..'z') + ('A'..'Z')
        val interfaceName = (1..(10..20).random()).map { pool.random() }.joinToString("")
        // A page that comes after the check page needs the initialization script too
        val script =
            initializationScript.orEmpty() +
                ComixScripts.openCheck(interfaceName) +
                buildScript(interfaceName)
        val siteHost = document.location().toHttpUrl().host
        val active = java.util.concurrent.atomic.AtomicBoolean(true)
        val started = Semaphore(0)
        val startupError = java.util.concurrent.atomic.AtomicReference<Throwable?>()

        var webView: WebView? = null
        var injectScript: Runnable? = null
        var lastUrl = document.location()

        handler.post {
            try {
                if (!active.get()) return@post

                val context = Injekt.get<Application>()
                val view = WebView(context)
                webView = view

                with(view.settings) {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    blockNetworkImage = false
                    userAgentString = headers["User-Agent"]
                }

                android.webkit.CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(view, true)
                }

                view.addJavascriptInterface(jsInterface, interfaceName)

                view.webViewClient =
                    object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val requestUrl =
                                request.url?.toString()?.toHttpUrlOrNull() ?: return null

                            val allowedHost =
                                listOf(siteHost, CHECK_HOST).any { host ->
                                    requestUrl.host == host || requestUrl.host.endsWith(".$host")
                                }

                            // With null, the WebView loads the request itself
                            return if (allowedHost) null else blockedResponse(request)
                        }

                        override fun onPageStarted(
                            view: WebView,
                            url: String?,
                            favicon: android.graphics.Bitmap?,
                        ) {
                            super.onPageStarted(view, url, favicon)
                            if (url != null) lastUrl = url
                            if (active.get() && jsInterface.payload == null) {
                                runCatching { view.evaluateJavascript(script, null) }
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            if (url != null) lastUrl = url
                            if (active.get() && jsInterface.payload == null) {
                                runCatching { view.evaluateJavascript(script, null) }
                            }
                        }

                        // Android closes the app when a WebView does not handle this
                        override fun onRenderProcessGone(
                            view: WebView,
                            detail: RenderProcessGoneDetail,
                        ): Boolean {
                            active.set(false)
                            webView = null
                            view.destroy()
                            jsInterface.fail(
                                context.getString(R.string.information_webview_crashed),
                            )
                            return true
                        }
                    }

                val retry =
                    object : Runnable {
                        override fun run() {
                            if (!active.get() || jsInterface.payload != null) return
                            runCatching { view.evaluateJavascript(script, null) }
                            if (active.get() && jsInterface.payload == null) {
                                handler.postDelayed(this, 100L)
                            }
                        }
                    }
                injectScript = retry

                val html =
                    document
                        .clone()
                        .apply {
                            head().prependElement("script").append(initializationScript.orEmpty())
                        }
                        .outerHtml()

                view.loadDataWithBaseURL(
                    document.location(),
                    html,
                    "text/html",
                    "utf-8",
                    null,
                )
                handler.post(retry)
            } catch (error: Throwable) {
                startupError.set(error)
            } finally {
                started.release()
            }
        }

        val completed =
            try {
                if (!started.tryAcquire(120L, TimeUnit.SECONDS)) {
                    throw Exception("Timed out starting WebView (url=$lastUrl)")
                }
                startupError.get()?.let {
                    throw Exception("Failed to start WebView (url=$lastUrl)", it)
                }
                jsInterface.await(90L, TimeUnit.SECONDS)
            } finally {
                active.set(false)
                handler.post {
                    injectScript?.let(handler::removeCallbacks)
                    val view = webView
                    webView = null
                    runCatching { view?.stopLoading() }
                    runCatching { view?.destroy() }
                }
            }

        if (!completed) {
            throw Exception(
                jsInterface.error ?: "Timed out waiting for WebView payload (url=$lastUrl)",
            )
        }
        return jsInterface.payload ?: throw Exception("Failed to capture WebView payload")
    }

    /**
     * Answers a request of the WebView without the network. An image gets an empty image, because
     * the reader of the site asks for the next images only after the earlier ones have loaded.
     */
    private fun blockedResponse(request: WebResourceRequest): WebResourceResponse =
        if (request.requestHeaders["Accept"].orEmpty().startsWith("image/")) {
            WebResourceResponse("image/svg+xml", "utf-8", EMPTY_IMAGE.byteInputStream())
        } else {
            WebResourceResponse("text/plain", "utf-8", Buffer().inputStream())
        }

    private class WebViewPayloadInterface {
        private val signal = Semaphore(0)

        @Volatile
        var payload: String? = null
            private set

        @Volatile
        var error: String? = null
            private set

        @JavascriptInterface
        @Suppress("UNUSED")
        fun passPayload(data: String) {
            if (payload == null) {
                payload = data
                signal.release()
            }
        }

        @JavascriptInterface
        @Suppress("UNUSED")
        fun resetTimer() {
            signal.release()
        }

        @JavascriptInterface
        @Suppress("UNUSED")
        fun failCheck() {
            fail(Injekt.get<Application>().getString(R.string.check_site_in_web))
        }

        fun fail(message: String) {
            error = message
            signal.release()
        }

        fun await(timeout: Long, unit: TimeUnit): Boolean {
            while (payload == null) {
                if (!signal.tryAcquire(timeout, unit) || error != null) return false
            }
            return true
        }
    }

    companion object {
        const val name = "Comix"
        const val baseUrl = "https://comix.li"

        private const val CHECK_PAGE_TITLE = "<title>Security check</title>"
        private const val CHECK_HOST = "challenges.cloudflare.com"
        private const val EMPTY_IMAGE =
            """<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"/>"""
    }
}

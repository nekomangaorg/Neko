package org.nekomanga.core.network.interceptor

import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.util.system.WebViewUtil

class UserAgentInterceptorTest {

    /** The user agent headers of every request, in order. */
    private val sentUserAgents = mutableListOf<List<String>>()

    private val client =
        OkHttpClient.Builder()
            .addInterceptor(UserAgentInterceptor())
            .addInterceptor { chain ->
                sentUserAgents += chain.request().headers("User-Agent")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody())
                    .build()
            }
            .build()

    @BeforeEach
    fun setup() {
        mockkObject(WebViewUtil)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(WebViewUtil)
    }

    private fun send(userAgent: String? = null) {
        val request = Request.Builder().url("https://example.com/")
        userAgent?.let { request.header("User-Agent", it) }
        client.newCall(request.build()).execute().close()
    }

    @Test
    fun `a request without a user agent gets the default one`() {
        every { WebViewUtil.getDefaultUserAgent() } returns "Default agent"

        send()

        sentUserAgents shouldBe listOf(listOf("Default agent"))
    }

    @Test
    fun `a request keeps its own user agent`() {
        every { WebViewUtil.getDefaultUserAgent() } returns "Default agent"

        send(userAgent = "Agent of the source")

        sentUserAgents shouldBe listOf(listOf("Agent of the source"))
    }

    @Test
    fun `a WebView update changes the user agent of the next request`() {
        every { WebViewUtil.getDefaultUserAgent() } returnsMany listOf("Old agent", "New agent")

        send()
        send()

        sentUserAgents shouldBe listOf(listOf("Old agent"), listOf("New agent"))
    }
}

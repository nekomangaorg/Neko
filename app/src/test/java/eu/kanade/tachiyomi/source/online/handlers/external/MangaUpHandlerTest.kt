package eu.kanade.tachiyomi.source.online.handlers.external

import android.app.Application
import android.webkit.WebView
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.nekomanga.core.network.GET
import tachiyomi.core.util.system.EndedPageProcessRule
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class MangaUpHandlerTest {

    @get:Rule val pageProcess = EndedPageProcessRule()

    /** Every secret that the server got. It accepts only a request without one. */
    private val secrets = mutableListOf<String?>()

    private val server = Interceptor { chain ->
        val secret = chain.request().url.queryParameter("secret")
        secrets += secret
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(if (secret == null) 200 else 401)
            .message("")
            .build()
    }

    @Before
    fun setup() {
        val networkHelper = mockk<NetworkHelper>()
        every { networkHelper.client } returns OkHttpClient()

        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(networkHelper)
        Injekt.addSingleton(mockk<Application>())
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    // The handler waits up to 10 seconds for the page that has the new secret
    @Test(timeout = 8_000)
    fun `a request goes on at once without a secret when both page processes end`() {
        // Given
        val client = MangaUpHandler().client.newBuilder().addInterceptor(server).build()

        // When the server refuses the secret, one page removes it and one page gets a new one
        val response = client.newCall(GET("https://example.com/?secret=old")).execute()

        // Then
        pageProcess.answers shouldBe listOf(true, true)
        response.code shouldBe 200
        secrets shouldBe listOf("old", null)
        verify(exactly = 2) { anyConstructed<WebView>().destroy() }
    }
}

package tachiyomi.core.network.interceptors

import android.content.Context
import android.webkit.WebView
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.R
import org.nekomanga.core.network.GET
import tachiyomi.core.util.system.EndedPageProcessRule

class CloudflareInterceptorTest {

    @RegisterExtension val pageProcess = EndedPageProcessRule()

    /** Answers every request with a Cloudflare check */
    private val server = Interceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .header("cf-mitigated", "challenge")
            .header("Server", "cloudflare")
            .build()
    }

    // The Cloudflare step waits up to 30 seconds for its page
    @Test
    @Timeout(value = 20_000, unit = TimeUnit.MILLISECONDS)
    fun `a Cloudflare check fails at once when its page process ends`() {
        // Given
        val context = mockk<Context>()
        every { context.mainLooper } returns mockk()
        every { context.packageManager.hasSystemFeature(any()) } returns true
        every { context.getString(R.string.information_cloudflare_bypass_failure) } returns
            "Failed to bypass Cloudflare"
        val cloudflareInterceptor =
            CloudflareInterceptor(context, mockk(relaxed = true)) { "User agent" }
        val client =
            OkHttpClient.Builder()
                .addInterceptor(cloudflareInterceptor)
                .addInterceptor(server)
                .build()

        // When
        val error =
            shouldThrow<IOException> { client.newCall(GET("https://example.com/")).execute() }

        // Then
        pageProcess.answers shouldBe listOf(true)
        error.message shouldBe "Failed to bypass Cloudflare"
        verify(exactly = 1) { anyConstructed<WebView>().destroy() }
        verify(exactly = 0) { anyConstructed<WebView>().stopLoading() }
    }
}

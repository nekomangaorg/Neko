package eu.kanade.tachiyomi.source.online.merged.comix

import android.app.Application
import android.webkit.WebView
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.SChapter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.nekomanga.R
import tachiyomi.core.util.system.EndedPageProcessRule
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class ComixTest {

    @get:Rule val pageProcess = EndedPageProcessRule()

    /** Answers every request with an empty page */
    private val server = Interceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("<html><head></head><body></body></html>".toResponseBody())
            .build()
    }

    @Before
    fun setup() {
        val application = mockk<Application>()
        every { application.getString(R.string.information_webview_crashed) } returns
            "WebView stopped working"
        val networkHelper = mockk<NetworkHelper>(relaxed = true)
        every { networkHelper.cloudFlareClient } returns
            OkHttpClient.Builder().addInterceptor(server).build()
        val preferences = mockk<PreferencesHelper>()
        every { preferences.sourceWafCookie(any()).get() } returns ""

        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(application)
        Injekt.addSingleton(networkHelper)
        Injekt.addSingleton(preferences)
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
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

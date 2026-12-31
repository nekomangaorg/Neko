package eu.kanade.tachiyomi.source.online.merged.comix

import android.app.Application
import android.webkit.ValueCallback
import android.webkit.WebView
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.get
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

    @BeforeEach
    fun setup() {
        val application = mockk<Application>()
        every { application.getString(R.string.information_webview_crashed) } returns
            "WebView stopped working"
        val networkHelper = mockk<NetworkHelper>(relaxed = true)
        every { networkHelper.cloudFlareClient } returns
            OkHttpClient.Builder().addInterceptor(server).build()
        val preferences = mockk<PreferencesHelper>()
        every { preferences.sourceWafCookie(any()).get() } returns ""

        Injekt.addSingleton(application)
        Injekt.addSingleton(networkHelper)
        Injekt.addSingleton(preferences)
    }

    /** The loaded page calls `passPayload` with this [payload], as the script of [Comix] does. */
    private fun pagePasses(payload: String) {
        lateinit var bridge: Any
        every { anyConstructed<WebView>().addJavascriptInterface(any(), any()) } answers
            {
                bridge = firstArg()
            }
        every {
            anyConstructed<WebView>().loadDataWithBaseURL(any(), any(), any(), any(), any())
        } answers
            {
                bridge.javaClass
                    .getMethod("passPayload", String::class.java)
                    .invoke(bridge, payload)
            }
        every { anyConstructed<WebView>().evaluateJavascript(any(), any()) } answers
            {
                secondArg<ValueCallback<String>?>()?.onReceiveValue("null")
            }
    }

    @Test
    fun `a chapter list without its last page fails`() = runTest {
        // Given
        pagePasses("""{"items":[{"id":1,"number":1}],"complete":false}""")

        // When
        val chapters = Comix().fetchChapters("/title")

        // Then
        chapters shouldBe Err(ResultError.Generic(errorRes = R.string.chapter_list_incomplete))
    }

    @Test
    fun `a chapter list with its last page is loaded`() = runTest {
        // Given
        pagePasses("""{"items":[{"id":1,"number":1},{"id":2,"number":2}],"complete":true}""")

        // When
        val chapters = Comix().fetchChapters("/title")

        // Then
        chapters.get()?.map { (chapter, _) -> chapter.chapter_txt } shouldBe listOf("Ch.1", "Ch.2")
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

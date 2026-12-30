package tachiyomi.core.util.system

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import io.mockk.MockKAnswerScope
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import java.util.IdentityHashMap
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

/**
 * Takes the place of Android's WebView. Work for the main thread runs at once, and the page process
 * of a WebView ends as soon as the WebView loads a page.
 */
class EndedPageProcessRule : BeforeEachCallback, AfterEachCallback {

    /** The answer of each WebView client. Android closes the app when one of them is false. */
    val answers = mutableListOf<Boolean>()

    private val clients = IdentityHashMap<Any, WebViewClient>()

    override fun beforeEach(context: ExtensionContext) {
        mockkStatic(Looper::class, CookieManager::class)
        every { Looper.getMainLooper() } returns mockk()
        every { CookieManager.getInstance() } returns mockk(relaxed = true)

        mockkConstructor(Handler::class, WebView::class)
        every { anyConstructed<Handler>().post(any()) } answers
            {
                firstArg<Runnable>().run()
                true
            }
        every { anyConstructed<Handler>().removeCallbacks(any()) } just runs

        every { anyConstructed<WebView>().settings } returns mockk(relaxed = true)
        every { anyConstructed<WebView>().setLayerType(any(), any()) } just runs
        every { anyConstructed<WebView>().addJavascriptInterface(any(), any()) } just runs
        every { anyConstructed<WebView>().setWebViewClient(any()) } answers
            {
                clients[self] = firstArg()
            }
        every { anyConstructed<WebView>().loadUrl(any(), any()) } answers { endPageProcess() }
        every {
            anyConstructed<WebView>().loadDataWithBaseURL(any(), any(), any(), any(), any())
        } answers { endPageProcess() }
        every { anyConstructed<WebView>().destroy() } just runs
    }

    private fun MockKAnswerScope<*, *>.endPageProcess() {
        answers +=
            clients.getValue(self).onRenderProcessGone(self as WebView, mockk(relaxed = true))
    }

    override fun afterEach(context: ExtensionContext) {
        unmockkConstructor(Handler::class, WebView::class)
        unmockkStatic(Looper::class, CookieManager::class)
    }
}

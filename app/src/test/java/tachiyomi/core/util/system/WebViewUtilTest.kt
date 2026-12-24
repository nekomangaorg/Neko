package tachiyomi.core.util.system

import android.content.pm.PackageInfo
import android.webkit.WebView
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Before
import org.junit.Test

class WebViewUtilTest {

    @Before
    fun setup() {
        mockkStatic(WebView::class)
    }

    @After
    fun tearDown() {
        unmockkStatic(WebView::class)
    }

    private fun installWebView(version: String?) {
        val packageInfo = mockk<PackageInfo>().apply { versionName = version }
        every { WebView.getCurrentWebViewPackage() } returns packageInfo
    }

    private fun userAgent(chromeVersion: Int) =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$chromeVersion.0.0.0 Mobile Safari/537.36"

    @Test
    fun `the user agent has the Chrome version of the installed WebView`() {
        installWebView("175.0.9000.10")

        WebViewUtil.getDefaultUserAgent() shouldBe userAgent(175)
    }

    @Test
    fun `an old WebView gets the minimum Chrome version`() {
        installWebView("133.0.6943.137")

        WebViewUtil.getDefaultUserAgent() shouldBe
            userAgent(WebViewUtil.MINIMUM_USER_AGENT_CHROME_VERSION)
    }

    @Test
    fun `a WebView version that is not a number gets the minimum Chrome version`() {
        for (version in listOf(null, "", "beta", "v175.0")) {
            installWebView(version)

            WebViewUtil.getDefaultUserAgent() shouldBe
                userAgent(WebViewUtil.MINIMUM_USER_AGENT_CHROME_VERSION)
        }
    }

    @Test
    fun `a device without a WebView gets the minimum Chrome version`() {
        every { WebView.getCurrentWebViewPackage() } returns null

        WebViewUtil.getDefaultUserAgent() shouldBe
            userAgent(WebViewUtil.MINIMUM_USER_AGENT_CHROME_VERSION)
    }

    @Test
    fun `a failed WebView lookup gets the minimum Chrome version`() {
        every { WebView.getCurrentWebViewPackage() } throws RuntimeException("No system service")

        WebViewUtil.getDefaultUserAgent() shouldBe
            userAgent(WebViewUtil.MINIMUM_USER_AGENT_CHROME_VERSION)
    }
}

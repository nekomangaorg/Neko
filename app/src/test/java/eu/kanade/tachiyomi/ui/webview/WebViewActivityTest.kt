package eu.kanade.tachiyomi.ui.webview

import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.constants.MdConstants
import tachiyomi.core.util.system.WebViewUtil

class WebViewActivityTest {

    private val nekoUserAgent = "Neko 1.0"

    private fun userAgent(url: String) = WebViewActivity.userAgentFor(url, nekoUserAgent)

    @Test
    fun `MangaDex pages get the user agent of Neko`() {
        for (url in listOf(MdConstants.baseUrl + "/chapter/1", MdConstants.forumUrl + "1")) {
            withClue(url) { userAgent(url) shouldBe nekoUserAgent }
        }
    }

    @Test
    fun `a MangaDex page gets the shared user agent when the source has none`() {
        val url = MdConstants.baseUrl + "/chapter/1"

        WebViewActivity.userAgentFor(url, mangaDexUserAgent = null) shouldBe
            WebViewUtil.getDefaultUserAgent()
    }

    @Test
    fun `pages of other sites get the shared user agent`() {
        val urls =
            listOf(
                "https://example.org/chapter/1",
                "http://192.168.1.2:25600/book/1",
                "https://example.org/mangadex.org/chapter/1",
                "https://notmangadex.org/chapter/1",
            )

        for (url in urls) {
            withClue(url) { userAgent(url) shouldBe WebViewUtil.getDefaultUserAgent() }
        }
    }
}

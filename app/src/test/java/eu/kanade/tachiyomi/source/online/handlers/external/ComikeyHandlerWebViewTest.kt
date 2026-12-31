package eu.kanade.tachiyomi.source.online.handlers.external

import android.app.Application
import android.webkit.WebView
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.util.system.EndedPageProcessRule
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class ComikeyHandlerWebViewTest {

    @RegisterExtension val pageProcess = EndedPageProcessRule()

    @BeforeEach
    fun setup() {
        val application = mockk<Application>()
        every { application.getString(R.string.information_webview_crashed) } returns
            "WebView stopped working"
        Injekt.addSingleton(application)
    }

    @Test
    fun `a chapter fails at once when its page process ends`() {
        // When
        val error =
            shouldThrow<Exception> {
                ComikeyHandler().fetchPageList("https://comikey.com/read/title/chapter/")
            }

        // Then
        pageProcess.answers shouldBe listOf(true)
        error.message shouldBe "WebView stopped working"
        verify(exactly = 1) { anyConstructed<WebView>().destroy() }
    }
}

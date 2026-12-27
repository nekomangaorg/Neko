package eu.kanade.tachiyomi.source.online.handlers.external

import android.app.Application
import android.webkit.WebView
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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

class ComikeyHandlerWebViewTest {

    @get:Rule val pageProcess = EndedPageProcessRule()

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        val application = mockk<Application>()
        every { application.getString(R.string.information_webview_crashed) } returns
            "WebView stopped working"
        Injekt.addSingleton(application)
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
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

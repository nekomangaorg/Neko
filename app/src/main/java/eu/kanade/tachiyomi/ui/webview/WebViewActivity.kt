package eu.kanade.tachiyomi.ui.webview

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.google.common.net.HttpHeaders
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.ui.security.SecureActivityDelegate
import eu.kanade.tachiyomi.util.system.setThemeByPref
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.nekomanga.R
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.presentation.screens.WebViewScreen
import org.nekomanga.presentation.theme.NekoTheme
import org.nekomanga.presentation.theme.nekoThemeColorScheme
import tachiyomi.core.util.system.WebViewUtil
import uy.kohesive.injekt.injectLazy

open class WebViewActivity : AppCompatActivity() {

    private val sourceManager by injectLazy<SourceManager>()
    private val preferences: PreferencesHelper by injectLazy()
    private val securityPreferences: SecurityPreferences by injectLazy()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setThemeByPref(preferences)

        if (!WebViewUtil.supportsWebView(this)) {
            toast(R.string.information_webview_required, Toast.LENGTH_LONG)
            finish()
            return
        }

        securityPreferences
            .incognitoMode()
            .changes()
            .onEach { SecureActivityDelegate.setSecure(this) }
            .launchIn(lifecycleScope)

        WindowCompat.setDecorFitsSystemWindows(window, false)

        title = intent.extras?.getString(TITLE_KEY) ?: ""

        val extras = intent.extras ?: return

        val url = extras.getString(URL_KEY) ?: return

        val userAgent = userAgentFor(url, sourceManager.mangaDex.headers[HttpHeaders.USER_AGENT])

        setContent {
            NekoTheme(
                colorScheme =
                    nekoThemeColorScheme(
                        nightMode = preferences.nightMode().get(),
                        lightTheme = preferences.lightTheme().get(),
                        darkTheme = preferences.darkTheme().get(),
                    ),
            ) {
                WebViewScreen(
                    title = title.toString(),
                    url = url,
                    userAgent = userAgent,
                    onBackPressed = { finish() },
                )
            }
        }
    }

    companion object {
        const val URL_KEY = "url_key"
        const val TITLE_KEY = "title_key"

        private const val MANGADEX_HOST = "mangadex.org"

        /**
         * Returns the user agent for the page at [url]. MangaDex lets [mangaDexUserAgent] pass, but
         * asks a browser for a check first. Other sites get the user agent that the merged sources
         * behind Cloudflare send. With another one, Cloudflare can refuse the clearance cookie from
         * this page.
         */
        internal fun userAgentFor(url: String, mangaDexUserAgent: String?): String {
            val host = url.toHttpUrlOrNull()?.host.orEmpty()
            val isMangaDex = host == MANGADEX_HOST || host.endsWith(".$MANGADEX_HOST")

            return mangaDexUserAgent?.takeIf { isMangaDex } ?: WebViewUtil.getDefaultUserAgent()
        }

        fun newIntent(context: Context, url: String, title: String?): Intent {
            val intent = Intent(context, WebViewActivity::class.java)
            intent.putExtra(URL_KEY, url)
            intent.putExtra(TITLE_KEY, title)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return intent
        }
    }
}

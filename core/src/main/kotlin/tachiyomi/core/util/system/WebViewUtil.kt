package tachiyomi.core.util.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import org.nekomanga.logging.TimberKt

object WebViewUtil {
    private const val CHROME_PACKAGE = "com.android.chrome"
    private const val SYSTEM_SETTINGS_PACKAGE = "com.android.settings"
    const val MINIMUM_WEBVIEW_VERSION = 118

    /**
     * The lowest Chrome version in the default user agent, for devices with an old WebView. Keep it
     * near the current version, because some sites block old ones: in December 2026, MangaUpdates
     * answered 429 to Chrome 150 and older.
     */
    const val MINIMUM_USER_AGENT_CHROME_VERSION = 160

    fun supportsWebView(context: Context): Boolean {
        try {
            // May throw android.webkit.WebViewFactory$MissingWebViewPackageException if WebView
            // is not installed
            CookieManager.getInstance()
        } catch (e: Throwable) {
            TimberKt.e(e) { "Error getting cookie manager" }
            return false
        }

        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_WEBVIEW)
    }

    fun spoofedPackageName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(CHROME_PACKAGE, PackageManager.GET_META_DATA)

            CHROME_PACKAGE
        } catch (_: PackageManager.NameNotFoundException) {
            SYSTEM_SETTINGS_PACKAGE
        }
    }

    /**
     * Returns the user agent for OkHttp and for the WebView. It has the Chrome version of the
     * installed WebView, but not less than [MINIMUM_USER_AGENT_CHROME_VERSION].
     *
     * Both must send the same user agent. If they do not, Cloudflare can refuse the clearance
     * cookie that the WebView gets for OkHttp.
     */
    fun getDefaultUserAgent(): String {
        val webViewVersion =
            try {
                WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toIntOrNull()
            } catch (e: Throwable) {
                TimberKt.e(e) { "Error getting WebView version" }
                null
            }
        val chromeVersion = maxOf(webViewVersion ?: 0, MINIMUM_USER_AGENT_CHROME_VERSION)

        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$chromeVersion.0.0.0 Mobile Safari/537.36"
    }
}

fun WebView.isOutdated(): Boolean {
    return getWebViewMajorVersion() < WebViewUtil.MINIMUM_WEBVIEW_VERSION
}

@SuppressLint("SetJavaScriptEnabled")
fun WebView.setDefaultSettings() {
    with(settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        cacheMode = WebSettings.LOAD_DEFAULT
        allowFileAccess = false
        allowContentAccess = false

        // Allow zooming
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
    }
}

private fun WebView.getWebViewMajorVersion(): Int {
    val uaRegexMatch = """.*Chrome/(\d+)\..*""".toRegex().matchEntire(getDefaultUserAgentString())
    return if (uaRegexMatch != null && uaRegexMatch.groupValues.size > 1) {
        uaRegexMatch.groupValues[1].toInt()
    } else {
        0
    }
}

// Based on https://stackoverflow.com/a/29218966
private fun WebView.getDefaultUserAgentString(): String {
    val originalUA: String = settings.userAgentString

    // Next call to getUserAgentString() will get us the default
    settings.userAgentString = null
    val defaultUserAgentString = settings.userAgentString

    // Revert to original UA string
    settings.userAgentString = originalUA

    return defaultUserAgentString
}

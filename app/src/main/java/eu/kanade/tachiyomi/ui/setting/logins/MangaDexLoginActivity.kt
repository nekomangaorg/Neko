package eu.kanade.tachiyomi.ui.setting.logins

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import eu.kanade.tachiyomi.util.system.withIOContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.nekomanga.R
import org.nekomanga.logging.TimberKt

class MangaDexLoginActivity : BaseOAuthLoginActivity() {

    private var loginJob: Job? = null
    private var hasHandledCallback: Boolean = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleResult(intent.data)
    }

    override fun handleResult(data: Uri?) {
        if (isFinishing || hasHandledCallback || loginJob?.isActive == true) {
            TimberKt.d { "Ignoring duplicate MangaDex login callback" }
            return
        }

        if (dexLoginHelper.isLoggedIn()) {
            hasHandledCallback = true
            TimberKt.w { "Ignoring MangaDex OAuth callback because user is already signed in" }
            returnToSettings()
            return
        }

        hasHandledCallback = true
        val code = data?.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            loginJob = lifecycleScope.launch {
                val success = withIOContext { dexLoginHelper.login(code) }
                if (!success) {
                    Toast.makeText(
                            applicationContext,
                            R.string.could_not_sign_in,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
                returnToSettings()
            }
        } else {
            val oauthError = data?.getQueryParameter("error")
            TimberKt.w { "MangaDex OAuth callback missing authorization code (error=$oauthError)" }
            Toast.makeText(applicationContext, R.string.could_not_sign_in, Toast.LENGTH_SHORT)
                .show()
            dexLoginHelper.invalidate()
            returnToSettings()
        }
    }
}

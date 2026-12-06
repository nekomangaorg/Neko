package org.nekomanga.domain.site

import androidx.annotation.WorkerThread
import eu.kanade.tachiyomi.source.online.utils.MdLang
import java.security.SecureRandom
import java.util.Base64
import org.nekomanga.constants.MdConstants
import org.nekomanga.logging.TimberKt
import tachiyomi.core.preference.Preference
import tachiyomi.core.preference.PreferenceStore

class MangaDexPreferences(private val preferenceStore: PreferenceStore) {

    fun autoAddToMangaDexLibrary() = this.preferenceStore.getInt("auto_add_to_mangadex_library", 0)

    fun visibleContentRatings() =
        this.preferenceStore.getStringSet(
            "content_rating_options",
            setOf(MdConstants.ContentRating.safe, MdConstants.ContentRating.suggestive),
        )

    fun showContentRatingFilter() = this.preferenceStore.getBoolean("show_R18_filter", true)

    fun dataSaver() = this.preferenceStore.getBoolean("data_saver_bool", false)

    fun usePort443ForImageServer() =
        this.preferenceStore.getBoolean("use_port_443_only_for_image_server", true)

    fun coverQuality() = this.preferenceStore.getInt("mangadex_thumbnail_quality", 0)

    fun includeUnavailableChapters() = this.preferenceStore.getBoolean("include_unavailable")

    fun enabledChapterLanguages() =
        this.preferenceStore.getStringSet("mangadex_chapter_languages", setOf(MdLang.ENGLISH.lang))

    fun blockedGroups() = this.preferenceStore.getStringSet("blocked_scanlators", emptySet())

    fun blockedUploaders() = this.preferenceStore.getStringSet("blocked_uploaders", emptySet())

    fun readingSync() = this.preferenceStore.getBoolean("reading_sync_bool", false)

    fun mangaDexUserName() = this.preferenceStore.getString("mangadex_username", "")

    fun removeMangaDexUserName() = mangaDexUserName().delete()

    fun sessionToken() = this.preferenceStore.getString("mangadex_session_token")

    fun refreshToken() = this.preferenceStore.getString("mangadex_refresh_token")

    fun lastRefreshTime() = this.preferenceStore.getLong("mangadex_refresh_token_time", 0)

    fun unexpectedLogout() = this.preferenceStore.getBoolean("mangadex_unexpected_logout", false)

    fun removeTokens() {
        sessionToken().delete()
        refreshToken().delete()
        lastRefreshTime().delete()
        codeVerifier().delete()
    }

    fun setTokens(refresh: String, session: String) {
        val time =
            if (refresh.isBlank() && session.isBlank()) {
                0
            } else {
                System.currentTimeMillis()
            }

        sessionToken().set(session)
        refreshToken().set(refresh)
        lastRefreshTime().set(time)
    }

    fun codeVerifier(): Preference<String> =
        this.preferenceStore.getString("mangadex_code_verifier")

    @WorkerThread
    fun generateCodeVerifier(): String {
        val bytes = ByteArray(64)
        SecureRandom().nextBytes(bytes)
        val newCodeVerifier = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val committed = codeVerifier().setAndCommit(newCodeVerifier)
        if (!committed) {
            TimberKt.w { "Failed to synchronously commit MangaDex code_verifier" }
        }
        return newCodeVerifier
    }

    /** The selected manga a queued follows push is waiting to send */
    fun followsPushIds() =
        this.preferenceStore.getString(Preference.appStateKey("follows_push_ids"))

    fun mangaDexPullToLibraryIndices() =
        this.preferenceStore.getStringSet("pref_mangadex_sync_to_library_indexes", emptySet())
}

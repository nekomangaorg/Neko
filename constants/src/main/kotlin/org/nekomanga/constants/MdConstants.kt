package org.nekomanga.constants

import android.util.Base64
import androidx.core.net.toUri
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object MdConstants {
    const val seasonalApi = "https://antsylich.github.io/mangadex-seasonal/seasonal-list.min.json"
    const val staffPicksId = "805ba886-dd99-4aa4-b460-4bd7c7b71352"
    const val nekoDevPicksId = "4dd69b87-046e-4a85-9dca-ec88d7d314c7"
    const val name = "MangaDex"
    const val baseUrl = "https://mangadex.org"
    const val cdnUrl = "https://uploads.mangadex.org"
    const val forumUrl = "https://forums.mangadex.org/threads/"
    const val noCoverUrl =
        "https://github.com/nekomangaorg/Neko/blob/main/.github/assets/404_logo.png?raw=true"
    const val chapterSuffix = "/chapter/"

    val UnsupportedOfficialGroupList =
        arrayOf("Alpha Manga", "INKR Comics", "J-Novel Club", "Kodansha USA", "Tapas", "K MANGA")

    object Api {
        const val baseUrl = "https://api.mangadex.org"
        const val manga = "/manga"
        const val list = "/list"
        const val statistics = "/statistics"
        const val createThread = "/forums/thread"
        const val chapter = "/chapter"
        const val updates = "/user/follows/manga/feed"
        const val cover = "/cover"
        const val group = "/group"
        const val user = "/user"
        const val author = "/author"
        const val userFollows = "/user/follows/manga"
        const val readingStatusForAllManga = "/manga/status"
        const val rating = "/rating"
        const val atHomeServer = "/at-home/server"

        const val baseAuthUrl = "https://auth.mangadex.org"
        private const val auth = "/realms/mangadex/protocol/openid-connect"
        const val login = "$auth/auth"
        const val logout = "$auth/logout"
        const val token = "$auth/token"
    }

    object Login {
        val redirectUri =
            if (BuildConfig.DEBUG) "neko://mangadex-auth-debug" else "neko://mangadex-auth"
        const val clientId = "neko"
        const val authorizationCode = "authorization_code"
        const val refreshToken = "refresh_token"

        fun authUrl(codeVerifier: String): String {
            val bytes = codeVerifier.toByteArray()
            val messageDigest = MessageDigest.getInstance("SHA-256")
            messageDigest.update(bytes)
            val digest = messageDigest.digest()
            val encoding = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
            val codeChallenge = Base64.encodeToString(digest, encoding)

            return Api.baseAuthUrl +
                Api.login
                    .toUri()
                    .buildUpon()
                    .appendQueryParameter("client_id", clientId)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("redirect_uri", redirectUri)
                    .appendQueryParameter("code_challenge", codeChallenge)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .build()
                    .toString()
        }
    }

    object Limits {
        const val manga = 20
        const val artwork = 100
        const val author = 100
        const val group = 100
        const val latest = 100
        const val user = 100
        const val latestSmaller = 50

        /** MangaDex rejects a request if its offset plus its limit is more than this. */
        const val maxResults = 10_000
    }

    object Sort {
        const val latest = "latestUploadedChapter"
        const val relevance = "relevance"
        const val followCount = "followedCount"
        const val createdAt = "createdAt"
        const val updatedAt = "updatedAt"
        const val title = "title"
        const val rating = "rating"
        const val year = "year"
        const val ascending = "asc"
        const val descending = "desc"
    }

    object Types {
        const val author = "author"
        const val artist = "artist"
        const val coverArt = "cover_art"
        const val manga = "manga"
        const val scanlator = "scanlation_group"
        const val uploader = "user"
    }

    object ContentRating {
        const val safe = "safe"
        const val suggestive = "suggestive"
        const val erotica = "erotica"
        const val pornographic = "pornographic"
        const val unknown = "unknown"
    }

    object Demographic {
        const val none = "none"
        const val shounen = "shounen"
        const val shoujo = "shoujo"
        const val seinen = "seinen"
        const val josei = "josei"
    }

    object Status {
        const val cancelled = "cancelled"
        const val ongoing = "ongoing"
        const val completed = "completed"
        const val hiatus = "hiatus"
    }

    object DeepLinkPrefix {
        const val author = "author:"
        const val group = "group:"
        const val list = "list:"
        const val manga = "manga:"
        const val error = "error:"
    }

    object SearchParameters {
        const val titleParam = "title"
        const val availableTranslatedLanguage = "availableTranslatedLanguage[]"
        const val contentRatingParam = "contentRating[]"
        const val originalLanguageParam = "originalLanguage[]"
        const val publicationDemographicParam = "publicationDemographic[]"
        const val limit = "limit"
        const val offset = "offset"
        const val statusParam = "status[]"
        const val authorOrArtist = "authorOrArtist"
        const val group = "group"
        const val includedTagsParam = "includedTags[]"
        const val mangaIds = "ids[]"

        fun sortParam(sort: String) = "order[$sort]"

        const val excludedTagsParam = "excludedTags[]"
        const val includedTagModeParam = "includedTagsMode"
        const val excludedTagModeParam = "excludedTagsMode"

        object TagMode {
            const val and = "AND"
            const val or = "OR"
        }
    }

    private const val TokenLifespanMinutes = 5L

    val mdAtHomeTokenLifespan = TimeUnit.MINUTES.toMillis(TokenLifespanMinutes)
}

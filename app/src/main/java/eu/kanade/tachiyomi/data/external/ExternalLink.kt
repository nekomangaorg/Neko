package eu.kanade.tachiyomi.data.external

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.text.isDigitsOnly
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.presentation.components.icons.AmazonLogo
import org.nekomanga.presentation.components.icons.AnilistLogo
import org.nekomanga.presentation.components.icons.AnimePlanetLogo
import org.nekomanga.presentation.components.icons.BookwalkerLogo
import org.nekomanga.presentation.components.icons.CdjLogo
import org.nekomanga.presentation.components.icons.EbjLogo
import org.nekomanga.presentation.components.icons.KitsuLogo
import org.nekomanga.presentation.components.icons.MalLogo
import org.nekomanga.presentation.components.icons.MangaUpdatesLogo
import org.nekomanga.presentation.components.icons.MangadexLogo

@Immutable
sealed interface ExternalLinkLogo {
    @Immutable data class Vector(val imageVector: ImageVector) : ExternalLinkLogo

    @Immutable data class Resource(@param:DrawableRes val id: Int) : ExternalLinkLogo

    @Immutable data object None : ExternalLinkLogo
}

data class AnimePlanet(override val id: String) : ExternalLink() {
    override val name = "AnimePlanet"
    override val logo = ExternalLinkLogo.Vector(AnimePlanetLogo)
    override val logoColor: Long = 0xFF182F62

    override fun getUrl() = "https://www.anime-planet.com/manga/$id"
}

data class BookWalker(override val id: String) : ExternalLink() {
    override val name = "Book Walker"
    override val logo = ExternalLinkLogo.Vector(BookwalkerLogo)
    override val logoColor: Long = 0xFFFFFFFF
    override val onLogoColor: Long = 0xFF000000

    override fun getUrl() = "https://bookwalker.jp/$id"
}

data class EBookJapan(override val id: String) : ExternalLink() {
    override val name = "ebook Japan"
    override val logo = ExternalLinkLogo.Vector(EbjLogo)
    override val logoColor: Long = 0xFFFFFFFF
    override val onLogoColor: Long = 0xFF000000

    override fun getUrl() = id
}

data class CdJapan(override val id: String) : ExternalLink() {
    override val name = "CDJapan"
    override val logo = ExternalLinkLogo.Vector(CdjLogo)
    override val logoColor: Long = 0xFF0099CC

    override fun getUrl() = id
}

data class Amazon(override val id: String) : ExternalLink() {
    override val name = "Amazon"
    override val logo = ExternalLinkLogo.Vector(AmazonLogo)
    override val logoColor: Long = 0xFF192F3E

    override fun getUrl() = id
}

data class MangaUpdatesLink(override val id: String) : ExternalLink() {
    override val name = "MangaUpdates"
    override val logo = ExternalLinkLogo.Vector(MangaUpdatesLogo)
    override val logoColor: Long = 0xFF89a4c3

    // 200591 is the last ID of the old IDs
    override fun getUrl() =
        when (id.isDigitsOnly() && id.toLong() <= 200591) {
            true -> "https://www.mangaupdates.com/series.html?id=$id"
            false -> "https://www.mangaupdates.com/series/$id"
        }
}

data class MangaBakaLink(override val id: String) : ExternalLink() {
    override val name = "MangaBaka"
    override val logo = ExternalLinkLogo.Resource(R.drawable.ic_tracker_mangabaka)
    override val logoColor: Long = 0xFF121923

    override fun getUrl() = if (id.isNotBlank()) "https://mangabaka.org/$id" else ""
}

data class Dex(override val id: String) : ExternalLink() {
    override val name = "MangaDex"
    override val logo = ExternalLinkLogo.Vector(MangadexLogo)
    override val logoColor: Long = 0xFF2B3035

    override fun getUrl() = "${MdConstants.baseUrl}/title/$id"
}

data class DexComments(override val id: String) : ExternalLink() {
    override val name = "Comments"
    override val logo = ExternalLinkLogo.Vector(MangadexLogo)
    override val logoColor: Long = 0xFF2B3035

    override fun getUrl() = "${MdConstants.forumUrl}${id}"
}

data class DexCreateThread(
    var createAction: (DexCreateThread) -> Unit = {},
) : ExternalLink() {
    override var id = ""
    override var name = "Create comments thread"
    override val logo = R.drawable.ic_tracker_mangadex_logo
    override val logoColor: Long = 0xFF2B3035

    override fun getUrl(): String {
        if (id.isBlank()) createAction(this)
        if (id.isBlank()) return "data:text/html,<h1>Failed to create comment thread</h1>"

        name = "Comments"
        return "${MdConstants.forumUrl}${id}"
    }
}

data class DexApi(override val id: String) : ExternalLink() {
    override val name = "API"
    override val logo = ExternalLinkLogo.Vector(MangadexLogo)
    override val logoColor: Long = 0xFF2B3035

    override fun getUrl() =
        "${MdConstants.Api.baseUrl}/manga/$id/feed?limit=500&contentRating[]=${MdConstants.ContentRating.safe}&contentRating[]=${MdConstants.ContentRating.suggestive}&contentRating[]=${MdConstants.ContentRating.erotica}&contentRating[]=${MdConstants.ContentRating.pornographic}&includes[]=${MdConstants.Types.scanlator}&order[volume]=desc&order[chapter]=desc"
}

data class Raw(override val id: String) : ExternalLink() {
    override val name = "Raw"
    override val showLogo: Boolean = false
    override val logoColor: Long = 0XFFA52A2A

    override fun getUrl() = id
}

data class Engtl(override val id: String) : ExternalLink() {
    override val name = "English TL"
    override val showLogo: Boolean = false
    override val logoColor: Long = 0xFF2F4F4F

    override fun getUrl() = id
}

data class AniList(override val id: String) : ExternalLink() {
    override val name = "AniList"
    override val logo = ExternalLinkLogo.Vector(AnilistLogo)
    override val logoColor: Long = 0xFF121923

    override fun getUrl() = "https://anilist.co/manga/$id"
}

data class Mal(override val id: String) : ExternalLink() {
    override val name = "MyAnimeList"
    override val logo = ExternalLinkLogo.Vector(MalLogo)
    override val logoColor: Long = 0xFF2E51A2

    override fun getUrl() = "https://myanimelist.net/manga/$id"
}

data class Kitsu(override val id: String) : ExternalLink() {
    override val name = "Kitsu"
    override val logo = ExternalLinkLogo.Vector(KitsuLogo)
    override val logoColor: Long = 0xFF332532

    override fun getUrl() = "https://kitsu.app/manga/$id"
}

sealed class ExternalLink {
    abstract val id: String
    abstract val name: String

    open val logo: ExternalLinkLogo = ExternalLinkLogo.None
    open val showLogo: Boolean = true
    abstract val logoColor: Long
    open val onLogoColor: Long = 0xFFFFFFFF

    abstract fun getUrl(): String
}

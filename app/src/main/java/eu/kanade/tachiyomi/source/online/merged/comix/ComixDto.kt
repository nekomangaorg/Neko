package eu.kanade.tachiyomi.source.online.merged.comix

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.system.formatChapterNumber
import java.util.Calendar
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.nekomanga.constants.Constants

/** A series that the search page shows. */
@Serializable
class SearchResult(
    @SerialName("url") private val url: String,
    @SerialName("title") private val title: String,
    @SerialName("cover") private val cover: String,
) {
    fun toSManga() =
        SManga.create().apply {
            url = this@SearchResult.url.substringAfter("/title")
            title = this@SearchResult.title
            thumbnail_url = this@SearchResult.cover
        }
}

/** The chapters that the script read. [complete] is false if it did not reach the last page. */
@Serializable
class CapturedChapters(
    @SerialName("items") val items: List<Chapter> = emptyList(),
    @SerialName("complete") val complete: Boolean = false,
)

@Serializable
class Chapter(
    @SerialName("url") private val url: String,
    @SerialName("number") private val number: Double,
    @SerialName("name") private val name: String = "",
    @SerialName("createdAtFormatted") private val createdAtFormatted: String = "",
    @SerialName("group") private val group: String = "",
) {
    val createdAt: Long
        get() {
            if (createdAtFormatted.isEmpty()) return 0L
            val trimmed = createdAtFormatted.trim().lowercase().removeSuffix(" ago")
            val match = createdAtRegex.find(trimmed) ?: return 0L
            val amount = match.groupValues[1].toIntOrNull() ?: return 0L
            val unit = match.groupValues[2]
            val calendar = Calendar.getInstance()
            when (unit) {
                "s",
                "sec",
                "secs" -> calendar.add(Calendar.SECOND, -amount)
                "m",
                "min",
                "mins" -> calendar.add(Calendar.MINUTE, -amount)
                "h",
                "hr",
                "hrs" -> calendar.add(Calendar.HOUR_OF_DAY, -amount)
                "d",
                "day",
                "days" -> calendar.add(Calendar.DAY_OF_YEAR, -amount)
                "w",
                "week",
                "weeks" -> calendar.add(Calendar.WEEK_OF_YEAR, -amount)
                "mo",
                "mos",
                "month",
                "months" -> calendar.add(Calendar.MONTH, -amount)
                "y",
                "yr",
                "yrs",
                "year",
                "years" -> calendar.add(Calendar.YEAR, -amount)
            }
            return calendar.timeInMillis
        }

    fun toSChapter() =
        SChapter.create().apply {
            url = "title/" + this@Chapter.url.substringAfter("/title/")
            val chapterText = "Ch." + this@Chapter.number.toFloat().formatChapterNumber()
            chapter_txt = chapterText
            name = buildString {
                append(chapterText)
                this@Chapter.name.takeUnless { it.isEmpty() }?.let { append(" - $it") }
            }
            date_upload = this@Chapter.createdAt
            chapter_number = this@Chapter.number.toFloat()

            val scanGroup =
                when (val group = this@Chapter.group) {
                    "" -> "Unknown"
                    "Official?" -> "Official"
                    else -> group
                }
            scanlator = listOf(Comix.name, scanGroup).joinToString(Constants.SCANLATOR_SEPARATOR)
        }

    companion object {
        val createdAtRegex =
            Regex(
                """^(\d+)\s*(s|m|h|d|w|mo|mos|y|yr|yrs|min|mins|sec|secs|hr|hrs|day|days|week|weeks|month|months|year|years)$""",
            )
    }
}

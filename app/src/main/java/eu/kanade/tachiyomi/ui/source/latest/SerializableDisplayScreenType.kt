package eu.kanade.tachiyomi.ui.source.latest

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.nekomanga.domain.browse.DisplayScreenType

@Serializable
sealed interface SerializableDisplayScreenType {

    @Serializable
    @SerialName("latest_chapters")
    object LatestChapters : SerializableDisplayScreenType

    @Serializable @SerialName("feed_updates") object FeedUpdates : SerializableDisplayScreenType

    @Serializable @SerialName("recently_added") object RecentlyAdded : SerializableDisplayScreenType

    @Serializable
    @SerialName("popular_new_titles")
    object PopularNewTitles : SerializableDisplayScreenType

    @Serializable
    @SerialName("list")
    data class List(val title: String, val listUUID: String) : SerializableDisplayScreenType

    @Serializable
    @SerialName("tag")
    data class Tag(val title: String) : SerializableDisplayScreenType

    @Serializable
    @SerialName("author_name")
    data class AuthorByName(val name: String) : SerializableDisplayScreenType

    @Serializable
    @SerialName("author_uuid")
    data class AuthorByUuid(val name: String, val authorUUID: String) :
        SerializableDisplayScreenType

    @Serializable
    @SerialName("group_name")
    data class GroupByName(val name: String) : SerializableDisplayScreenType

    @Serializable
    @SerialName("group_uuid")
    data class GroupByUuid(val name: String, val groupUUID: String) : SerializableDisplayScreenType
}

/** Converts the domain model to the serializable data model before serialization. */
fun DisplayScreenType.toSerializable(): SerializableDisplayScreenType {
    return when (this) {
        is DisplayScreenType.LatestChapters -> SerializableDisplayScreenType.LatestChapters
        is DisplayScreenType.FeedUpdates -> SerializableDisplayScreenType.FeedUpdates
        is DisplayScreenType.RecentlyAdded -> SerializableDisplayScreenType.RecentlyAdded
        is DisplayScreenType.PopularNewTitles -> SerializableDisplayScreenType.PopularNewTitles
        is DisplayScreenType.List -> {
            SerializableDisplayScreenType.List(title = this.title, listUUID = this.listUUID)
        }
        is DisplayScreenType.Tag -> SerializableDisplayScreenType.Tag(this.title)
        is DisplayScreenType.AuthorByName -> {
            SerializableDisplayScreenType.AuthorByName(name = this.title)
        }
        is DisplayScreenType.AuthorWithUuid -> {
            SerializableDisplayScreenType.AuthorByUuid(
                name = this.title,
                authorUUID = this.authorUUID,
            )
        }
        is DisplayScreenType.GroupByName -> {
            SerializableDisplayScreenType.GroupByName(name = this.title)
        }
        is DisplayScreenType.GroupByUuid -> {
            SerializableDisplayScreenType.GroupByUuid(
                name = this.title,
                groupUUID = this.groupUUID,
            )
        }
    }
}

/** Converts the serializable data model back to the domain model after deserialization. */
fun SerializableDisplayScreenType.toDomain(): DisplayScreenType {
    return when (this) {
        is SerializableDisplayScreenType.LatestChapters -> DisplayScreenType.LatestChapters
        is SerializableDisplayScreenType.FeedUpdates -> DisplayScreenType.FeedUpdates
        is SerializableDisplayScreenType.RecentlyAdded -> DisplayScreenType.RecentlyAdded
        is SerializableDisplayScreenType.PopularNewTitles -> DisplayScreenType.PopularNewTitles
        is SerializableDisplayScreenType.List -> {
            DisplayScreenType.List(title = this.title, listUUID = this.listUUID)
        }
        is SerializableDisplayScreenType.Tag -> DisplayScreenType.Tag(this.title)
        is SerializableDisplayScreenType.AuthorByName -> {
            DisplayScreenType.AuthorByName(title = this.name)
        }
        is SerializableDisplayScreenType.AuthorByUuid -> {
            DisplayScreenType.AuthorWithUuid(
                title = this.name,
                authorUUID = this.authorUUID,
            )
        }
        is SerializableDisplayScreenType.GroupByName -> {
            DisplayScreenType.GroupByName(title = this.name)
        }
        is SerializableDisplayScreenType.GroupByUuid -> {
            DisplayScreenType.GroupByUuid(
                title = this.name,
                groupUUID = this.groupUUID,
            )
        }
    }
}

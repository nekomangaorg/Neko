package eu.kanade.tachiyomi.source.online.merged.suwayomi

import com.github.michaelbull.result.Result
import com.github.michaelbull.result.mapError
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.MergedServerSource
import eu.kanade.tachiyomi.source.online.SChapterStatusPair
import eu.kanade.tachiyomi.source.online.merged.suwayomi.SuwayomiLang.Companion.fromSuwayomiLang
import eu.kanade.tachiyomi.util.lang.toResultError
import eu.kanade.tachiyomi.util.system.formatChapterNumber
import eu.kanade.tachiyomi.util.system.withIOContext
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromStream
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.core.network.GET
import org.nekomanga.core.network.POST
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.network.ResultError
import org.nekomanga.logging.TimberKt
import tachiyomi.core.network.await
import uy.kohesive.injekt.injectLazy

class Suwayomi : MergedServerSource() {

    override val baseUrl: String = ""

    override val name: String = Suwayomi.name

    private val json: Json by injectLazy()
    private val preferences: PreferencesHelper by injectLazy()

    override fun hostUrl() = preferences.sourceUrl(this).get()

    private val apiUrl
        get() = "${hostUrl()}/api/graphql".toHttpUrl().newBuilder().toString()

    private val mode: LoginMode
        get() = preferences.suwayomiLoginMode().get()

    private val username
        get() = preferences.sourceUsername(this).get()

    private val password
        get() = preferences.sourcePassword(this).get()

    private var accessToken: String? = null
    private var refreshToken: String? = null
    private var cookies: String = ""

    override suspend fun loginWithUrl(username: String, password: String, url: String): Boolean {
        return withIOContext {
            try {
                val suwayomiUrl = "$url/api/graphql".toHttpUrlOrNull()!!.newBuilder()
                refresh(username, password, url)
                val headers = getHeaders(username, password)
                val response = createClient().newCall(GET(suwayomiUrl.toString(), headers)).await()
                response.isSuccessful
            } catch (e: Exception) {
                TimberKt.w(e) { "error logging into suwayomi" }
                false
            }
        }
    }

    fun refresh(user: String? = null, pass: String? = null, url: String? = null) {
        when (mode) {
            LoginMode.SimpleLogin -> {
                val formBody =
                    FormBody.Builder()
                        .add("user", user ?: username)
                        .add("pass", pass ?: password)
                        .build()
                val result =
                    client
                        .newBuilder()
                        .followRedirects(false)
                        .build()
                        .newCall(POST("${url ?: hostUrl()}/login.html", body = formBody))
                        .execute()

                // login.html redirects when successful
                if (!result.isRedirect) {
                    val err =
                        result.body.string().replace(
                            ".*<div class=\"error\">([^<]*)</div>.*"
                                .toRegex(RegexOption.DOT_MATCHES_ALL),
                        ) {
                            it.groups[1]!!.value
                        }
                    throw Exception("Login failed: ${result.code} $err")
                }
                cookies = result.header("Set-Cookie", "") ?: return
            }

            LoginMode.UILogin -> {
                refreshToken?.let {
                    val response =
                        client
                            .newCall(
                                POST(
                                    "${url ?: hostUrl()}/api/graphql",
                                    body = refreshTokenFormBuilder(),
                                ),
                            )
                            .execute()
                            .body
                            .use {
                                json.decodeFromString<SuwayomiGraphQLDto<SuwayomiRefreshTokenDto>>(
                                    it.string(),
                                )
                            }

                    if (response.hasErrors()) {
                        this.refreshToken = null
                    }

                    response.data?.refreshToken?.let { this.accessToken = it.accessToken }

                    return
                }

                val response =
                    client
                        .newCall(
                            POST(
                                "${url ?: hostUrl()}/api/graphql",
                                baseHeaders,
                                loginFormBuilder(user, pass),
                            ),
                        )
                        .execute()
                        .body
                        .use {
                            json.decodeFromString<SuwayomiGraphQLDto<SuwayomiLoginDto>>(it.string())
                        }
                if (response.hasErrors()) {
                    return
                }

                response.data?.login?.let {
                    this.accessToken = it.accessToken
                    this.refreshToken = it.refreshToken
                }
            }

            else -> {}
        }
    }

    private fun refreshTokenFormBuilder(): RequestBody {
        val variables = buildJsonObject {
            put("input", buildJsonObject { put("refreshToken", JsonPrimitive(refreshToken)) })
        }
        return buildJsonObject {
                put("operationName", JsonPrimitive("REFRESH_LOGIN_TOKEN"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"mutation REFRESH_LOGIN_TOKEN($input RefreshTokenInput!) {" +
                            $$"refreshToken(input: $input) {" +
                            "accessToken}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    private fun loginFormBuilder(user: String? = null, pass: String? = null): RequestBody {
        val variables = buildJsonObject {
            put(
                "input",
                buildJsonObject {
                    put("username", JsonPrimitive(user ?: username))
                    put("password", JsonPrimitive(pass ?: password))
                },
            )
        }
        return buildJsonObject {
                put("operationName", JsonPrimitive("GET_LOGIN_TOKEN"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"mutation GET_LOGIN_TOKEN ($input: LoginInput!) {" +
                            $$"login(input: $input) {" +
                            "accessToken refreshToken}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    override fun isConfigured(): Boolean {
        return hostUrl().isNotBlank()
    }

    override suspend fun isLoggedIn(): Boolean {
        return withIOContext {
            if (!isConfigured()) return@withIOContext false
            val url = hostUrl()

            return@withIOContext loginWithUrl(username, password, url)
        }
    }

    val baseHeaders =
        Headers.Builder()
            .add("Referer", hostUrl())
            .add("User-Agent", userAgent)
            .add("Accept", "application/json")
            .add("Content-Type", "application/json")
            .build()

    private fun getHeaders(username: String, password: String): Headers {
        return baseHeaders
            .newBuilder()
            .apply {
                when (mode) {
                    LoginMode.None -> {}
                    LoginMode.SimpleLogin -> {
                        if (cookies.isNotBlank()) add("Cookie", cookies)
                    }

                    LoginMode.UILogin -> {
                        accessToken?.let { add("Authorization", "Bearer $accessToken") }
                    }

                    LoginMode.BasicAuth ->
                        add("Authorization", Credentials.basic(username, password))
                }
            }
            .build()
    }

    override val headers: Headers
        get() = getHeaders(username, password)

    override val client: OkHttpClient
        get() = createClient()

    override fun getMangaUrl(url: String): String {
        val separator = if (url.contains(Constants.SEPARATOR)) Constants.SEPARATOR else " "
        return hostUrl() + "/manga/" + url.split(separator, limit = 2)[0]
    }

    override fun getChapterUrl(simpleChapter: SimpleChapter): String {
        return hostUrl() + simpleChapter.url.split(" ", limit = 2)[0]
    }

    private fun createClient(): OkHttpClient {
        return super.client
            .newBuilder()
            .dns(Dns.SYSTEM)
            .addInterceptor { chain ->
                fun Response.isGraphQLUnauthorized(): Boolean {
                    return try {
                        val body =
                            this.peekBody(Long.MAX_VALUE).byteStream().use {
                                json.decodeFromStream<SuwayomiGraphQLErrorsDto>(it)
                            }
                        body.isGraphQLUnauthorized()
                    } catch (_: Exception) {
                        false
                    }
                }

                fun Response.isUnauthorized(): Boolean =
                    this.code == 401 || this.isGraphQLUnauthorized()

                var response = chain.proceed(chain.request())

                if (response.isUnauthorized()) {
                    response.close()
                    refresh()
                    response = chain.proceed(chain.request().newBuilder().headers(headers).build())
                }

                return@addInterceptor response
            }
            .build()
    }

    override suspend fun searchManga(query: String): List<SManga> {
        if (hostUrl().isBlank()) {
            throw Exception("Invalid host name")
        }

        val response = client.newCall(POST(apiUrl, headers, searchMangaFormBuilder(query))).await()
        val responseBody = response.body

        return responseBody.use { body ->
            with(json.decodeFromString<SuwayomiGraphQLDto<SuwayomiSearchMangaDto>>(body.string())) {
                (data ?: throw Exception("Failed to search manga")).mangas.nodes.mapNotNull { manga
                    ->
                    manga.source ?: return@mapNotNull null
                    val title = splitSourceGroup(manga.title, manga.source.name).first
                    SManga.create().apply {
                        this.title = title
                        this.url =
                            listOf(manga.id, manga.source.name, manga.source.lang)
                                .joinToString(Constants.SEPARATOR)
                        this.thumbnail_url = manga.thumbnailUrl?.let { hostUrl() + it }
                        this.lang_flag = fromSuwayomiLang(manga.source.lang)
                    }
                }
            }
        }
    }

    // For multi-merge aggregator sources, that include the original source name at the end
    fun splitSourceGroup(title: String, sourceName: String): Pair<String, String?> {
        if (sourceName !in aggregatorSources) return title to null
        val match = sourceTagRegex.find(title) ?: return title to null
        val group = match.groupValues[1].trim()
        if (group.isEmpty()) return title to null
        val cleaned = title.removeRange(match.range).trim()
        return ("[$group] $cleaned").trim() to group
    }

    fun searchMangaFormBuilder(query: String): RequestBody {
        val variables = buildJsonObject { put("input", JsonPrimitive(query)) }
        return buildJsonObject {
                put("operationName", JsonPrimitive("SEARCH_MANGA"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"query SEARCH_MANGA($input:String){" +
                            "mangas(condition:{inLibrary:true}," +
                            $$"filter:{title:{includesInsensitive:$input}}){" +
                            "nodes{id title thumbnailUrl source{name lang}}}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    override suspend fun fetchChapters(
        mangaUrl: String,
    ): Result<List<SChapterStatusPair>, ResultError> {
        val separator = if (mangaUrl.contains(Constants.SEPARATOR)) Constants.SEPARATOR else " "
        val parts = mangaUrl.split(separator, limit = 3)
        val mangaId = parts[0]
        val lang = parts.getOrNull(2)?.let { fromSuwayomiLang(it) }
        val rawSourceName = parts.getOrElse(1) { "placeholder" }
        val sourceName =
            when (rawSourceName) {
                // Add zero-width space so that it doesn't match in filteredBySource()
                in SourceManager.mergeSourceNames -> rawSourceName + '\u200B'
                else -> rawSourceName
            }

        return withContext(Dispatchers.IO) {
            com.github.michaelbull.result
                .runCatching {
                    if (hostUrl().isBlank()) {
                        throw Exception("Invalid host name")
                    }
                    var mangaTitle: String? = null
                    var chapters =
                        try {
                            client
                                .newCall(
                                    POST(
                                        apiUrl,
                                        headers,
                                        fetchChaptersFormBuilder(mangaId.toLong()),
                                    ),
                                )
                                .await()
                                .body
                                .use {
                                    json
                                        .decodeFromString<
                                            SuwayomiGraphQLDto<SuwayomiFetchChaptersDto>,
                                        >(
                                            it.string(),
                                        )
                                        .data
                                        ?.also {
                                            mangaTitle = it.fetchMangaAndChapters?.manga?.title
                                        }
                                        ?.fetchMangaAndChapters
                                        ?.chapters
                                }
                        } catch (e: Exception) {
                            TimberKt.e(e) {
                                "Error fetching suwayomi chapters, trying backup request"
                            }
                            null
                        }
                    if (chapters == null) {
                        chapters =
                            client
                                .newCall(
                                    POST(apiUrl, headers, getChaptersFormBuilder(mangaId.toLong())),
                                )
                                .await()
                                .body
                                .use {
                                    json
                                        .decodeFromString<
                                            SuwayomiGraphQLDto<SuwayomiGetChaptersDto>,
                                        >(
                                            it.string(),
                                        )
                                        .data
                                        ?.also { mangaTitle = it.manga.title }
                                        ?.chapters
                                        ?.nodes ?: throw Exception("Failed to get chapters")
                                }
                    }
                    chapters = chapters.sortedBy { it.sourceOrder }
                    var sourceGroup = splitSourceGroup(mangaTitle ?: "", rawSourceName).second
                    sourceGroup =
                        when (sourceGroup) {
                            in SourceManager.mergeSourceNames -> sourceGroup + '\u200B'
                            else -> sourceGroup
                        }
                    var previous = Previous()
                    val chapterPairs =
                        chapters
                            .mapIndexed { index, chapter ->
                                chapter to chapters.getOrNull(index + 1)?.chapterNumber
                            }
                            .map { (chapter, next) ->
                                val sanitized =
                                    sanitizeName(
                                        chapter.name,
                                        chapter.chapterNumber,
                                        previous,
                                        next,
                                    )
                                SChapter.create().apply {
                                    if (sanitized is Name.Sanitized) {
                                        name = sanitized.name
                                        vol = sanitized.vol
                                        chapter_number = sanitized.chapter_number
                                        chapter_txt = sanitized.chapter_txt
                                        chapter_title = sanitized.chapter_title
                                        // For next
                                        previous =
                                            Previous(
                                                chapter_number,
                                                sanitized.premiere,
                                                sanitized.vol,
                                            )
                                    } else {
                                        name = chapter.name
                                        chapter_number = chapter.chapterNumber
                                        // Suwayomi gives -1 to a chapter without a number
                                        if (chapter.chapterNumber >= 0f) {
                                            chapter_txt =
                                                "Ch.${chapter.chapterNumber.formatChapterNumber()}"
                                        }
                                    }

                                    this.vol = vol
                                    url =
                                        "/manga/${mangaId}/chapter/${chapter.sourceOrder} ${chapter.id}"
                                    val scanlators = chapter.scanlator?.split(", ") ?: emptyList()
                                    scanlator =
                                        (listOfNotNull(
                                                this@Suwayomi.name,
                                                sourceName,
                                                sourceGroup,
                                            ) + scanlators)
                                            .joinToString(Constants.SCANLATOR_SEPARATOR)
                                    language = lang
                                    date_upload = chapter.uploadDate
                                } to chapter.isRead
                            }
                            .reversed()
                    return@runCatching chapterPairs
                }
                .mapError {
                    TimberKt.e(it) { "Error fetching suwayomi chapters" }
                    (it.localizedMessage ?: "Suwayomi Error").toResultError()
                }
        }
    }

    fun sanitizeName(rawName: String, chapter: Float, previous: Previous, next: Float?): Name {
        var title = rawName.replaceFirst(emojiRegex, "").trimStart()
        var vol = ""
        val chaperNumber =
            if (previous.chapter != null && chapter < previous.chapter && chapter > 0) {
                title.sanitizeVolume(volumePrefixes).apply {
                    vol = first
                    title = second
                }
                if (vol != previous.volume) chapter else -1f
            } else if (
                next == null ||
                    previous.chapter == null ||
                    next <= previous.chapter ||
                    next <= 0 ||
                    chapter <= next
            )
                chapter
            else -1f

        // This is for bato.to normalization, and some other sources
        val edgeCases = edgeCases.toMutableList()
        val isNumberedEdgeCase = numberedEdgeCase.any { rawName.contains(it) }
        if (
            previous.chapter != null &&
                previous.chapter > chaperNumber &&
                (isNumberedEdgeCase || edgeCases.any { rawName.contains(it, true) })
        ) {
            // A source may restart numbering mid-series, opening season 2 at chapter 1.
            // So we anchor on the slot just before the next chapter instead.
            val beforeNext =
                if (next != null && next <= previous.chapter && next > 1) ceil(next).toLong() - 1
                else null
            var chapterNumber = beforeNext ?: previous.chapter.toLong()
            val half =
                if (rawName.contains("season", true) && rawName.contains("announcement", true)) {
                    edgeCases.add("announcement")
                    ".5"
                } else if (rawName.contains("afterword", true)) {
                    ".5"
                } else {
                    if (beforeNext == null && !previous.premiere) chapterNumber += 1
                    ""
                }
            val chtxt = "Ch.$chapterNumber$half"
            val title = removeEndTag(rawName)
            val volume =
                if (half.isNotEmpty()) {
                    previous.volume
                } else {
                    title.sanitizeVolume(volumePrefixes).first.ifEmpty { previous.volume }
                }
            val chapterName = mutableListOf<String>()
            if (volume.isNotEmpty()) chapterName.add("Vol.$volume")
            chapterName.add(chtxt)
            chapterName.add("-")
            chapterName.add(title)
            val name = chapterName.joinToString(" ")
            edgeCases.remove("season")
            val isFinalEdgeCase = isNumberedEdgeCase || edgeCases.any { rawName.contains(it, true) }
            return Name.Sanitized(
                name,
                volume,
                chapterNumber.toFloat(),
                chtxt,
                rawName,
                !isFinalEdgeCase,
            )
        }

        if (chaperNumber < 0) {
            if (rawName.contains("prologue", true)) {
                return Name.Sanitized("Ch.0 - $rawName", "", 0f, "Ch.0", rawName)
            }
            if (next != null && previous.chapter != null) {
                if (next <= previous.chapter + 1) {
                    val chnum = previous.chapter + 0.1f
                    val title = rawName.trimEnd('.')
                    return Name.Sanitized(
                        "Ch.${chnum.formatChapterNumber()} - $title",
                        "",
                        chnum,
                        "Ch.${chnum.formatChapterNumber()}",
                        title,
                    )
                } else if (previous.chapter == next - 2) {
                    val chnum = (next - 1).formatChapterNumber()
                    return Name.Sanitized(
                        "Ch.$chnum - $rawName",
                        "",
                        next - 1,
                        "Ch.$chnum",
                        rawName,
                    )
                }
            }
            // Source info is not sane enough, sanitizing won't work
            if (!rawName.contains("end", true)) return Name.NotSane
        }

        val ch = chaperNumber.formatChapterNumber()

        val chapterName = mutableListOf<String>()

        if (vol.isEmpty())
            title.sanitizeVolume(volumePrefixes).apply {
                vol = first
                title = second
            }
        if (vol.isNotEmpty()) chapterName.add("Vol.$vol")

        val chtxt = "Ch.$ch"
        chapterName.add(chtxt)
        val bareChapterNumber = chapterNumberRegex(ch).find(title)
        var matched =
            if (bareChapterNumber != null) {
                title = title.removeRange(bareChapterNumber.range).trimStart('.', ' ')
                true
            } else {
                chapterPrefixes.any { prefix ->
                    if (title.startsWith(prefix)) {
                        val prefixed = title
                        title = title.replaceFirst(prefix, "").trimStart()
                        if (title.isEmpty() || !title[0].isDigit()) {
                            title = prefixed
                            return@any false
                        }
                        val afterPrefix = chapterNumberRegex(ch).find(title)
                        if (afterPrefix == null) {
                            title = prefixed
                            return@any false
                        }
                        title = title.removeRange(afterPrefix.range).trimStart()
                        // In case the number appears multiple times
                        chapterPrefixes.forEach {
                            if (
                                title.contains(ch) &&
                                    title.contains(it) &&
                                    title.substringAfter(it).substringBefore(ch).trim().isEmpty()
                            ) {
                                val pre = title.substringBefore(it).trimEnd()
                                val pos = title.substringAfter(it).substringAfter(ch).trimStart()
                                title = (pre + pos).replace("()", "")
                            }
                        }
                        title = title.replace(".cbz", "")
                        return@any true
                    }
                    false
                }
            }
        if (Regex(".*\\(ch\\. \\d+\\.?\\d*\\).*").matches(title)) {
            // This is for Webtoon.com normalization
            val note = title.substringAfterLast(")")
            title = title.substringBeforeLast("(") + note
            matched = true
        }

        if (!matched) {
            return Name.NotSane
        }

        title = removeEndTag(title)
        title = title.trimStart(':', '-', '.').trimStart()
        if (title.isNotEmpty()) {
            chapterName.add("-")
            chapterName.add(title)
        }

        return Name.Sanitized(chapterName.joinToString(" "), vol, chaperNumber, chtxt, title)
    }

    fun String.sanitizeVolume(volumePrefixes: Array<String>): Pair<String, String> {
        var title = this
        var vol = ""
        volumePrefixes.any { prefix ->
            if (title.startsWith(prefix)) {
                // "Special", "[Side Story]" and "Season Finale" start with one of these too
                if (prefix in seasonPrefixes && !numberedSeasonRegex.matchesAt(title, 0))
                    return@any false
                if (prefix == "Ep" && title.startsWith("Epilogue")) return@any false
                if (
                    prefix == "Season" &&
                        title.contains("Announcement") &&
                        Regex(".*\\(ch\\. \\d+\\.?\\d*\\).*").matches(title)
                )
                    return@any false
                val delimiter =
                    when (prefix[0]) {
                        '(' -> ")"
                        '[' -> "]"
                        else -> " "
                    }
                title = title.replaceFirst(prefix, "").trimStart()
                vol = title.trimStart('0').substringBefore(delimiter).trimEnd(',', '.', ';', ':')
                title =
                    title.substringAfter(delimiter).trimStart { it.isWhitespace() || it in ":-" }
                return@any true
            }
            false
        }
        return vol to title
    }

    fun removeEndTag(title: String): String {
        var title = title
        if (Regex("\\[end].*", RegexOption.IGNORE_CASE).matches(title)) {
            title = title.substringAfter("]").trimStart()
        } else if (Regex(".*\\[end]", RegexOption.IGNORE_CASE).matches(title)) {
            title = title.substringBefore("[").trimEnd()
        } else if (Regex("\\(end\\).*", RegexOption.IGNORE_CASE).matches(title)) {
            title = title.substringAfter(")").trimStart()
        } else if (Regex(".*\\(end\\)", RegexOption.IGNORE_CASE).matches(title)) {
            title = title.substringBefore("(").trimEnd()
        }
        return title
    }

    // If this mutation fails due to the source, server-side, fetchChapters == null
    fun fetchChaptersFormBuilder(mangaId: Long): RequestBody {
        val variables = buildJsonObject {
            put(
                "input",
                buildJsonObject {
                    put("id", JsonPrimitive(mangaId))
                    put("fetchChapters", JsonPrimitive(true))
                    put("fetchManga", JsonPrimitive(false))
                },
            )
        }
        return buildJsonObject {
                put("operationName", JsonPrimitive("FETCH_MANGA_CHAPTERS"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"mutation FETCH_MANGA_CHAPTERS($input: FetchMangaAndChaptersInput!){" +
                            $$"fetchMangaAndChapters(input: $input) { manga{title} chapters{" +
                            "id name chapterNumber sourceOrder uploadDate isRead scanlator}}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    // Use current server data in case the mutation fails
    fun getChaptersFormBuilder(mangaId: Long): RequestBody {
        val variables = buildJsonObject { put("mangaId", JsonPrimitive(mangaId)) }

        return buildJsonObject {
                put("operationName", JsonPrimitive("GET_MANGA_CHAPTERS"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"query GET_MANGA_CHAPTERS($mangaId: Int!) {" +
                            $$"manga(id: $mangaId){title} " +
                            $$"chapters(filter: {mangaId: {equalTo: $mangaId}}) { nodes {" +
                            "id name chapterNumber sourceOrder uploadDate isRead scanlator}}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (hostUrl().isBlank()) {
            throw Exception("Invalid host name")
        }
        val chapterId = chapter.url.split(" ", limit = 2)[1].toLong()
        val response =
            client.newCall(POST(apiUrl, headers, fetchPagesFormBuilder(chapterId))).await()
        val responseBody = response.body

        val pages = responseBody.use {
            json
                .decodeFromString<SuwayomiGraphQLDto<SuwayomiFetchChapterPagesDto>>(it.string())
                .data
                ?.fetchChapterPages
                ?.pages ?: throw Exception("Failed to get pages")
        }
        return pages.withIndex().map { (index, page) ->
            Page(index, imageUrl = "${hostUrl()}${page}")
        }
    }

    fun fetchPagesFormBuilder(chapterId: Long): RequestBody {
        val variables = buildJsonObject {
            put("input", buildJsonObject { put("chapterId", JsonPrimitive(chapterId)) })
        }
        return buildJsonObject {
                put("operationName", JsonPrimitive("GET_CHAPTER_PAGES_FETCH"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"mutation GET_CHAPTER_PAGES_FETCH($input:FetchChapterPagesInput!){" +
                            $$"fetchChapterPages(input:$input){pages}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    override suspend fun updateStatusChapters(chapters: List<SChapter>, read: Boolean) {
        if (hostUrl().isBlank()) {
            throw Exception("Invalid host name")
        }

        val chapterIds = chapters.map { it.url.split(" ", limit = 2)[1].toLong() }
        try {
            client
                .newCall(POST(apiUrl, headers, updateChapterFormBuilder(chapterIds, read)))
                .await()
        } catch (e: Exception) {
            TimberKt.w(e) { "error updating chapter status in suwayomi" }
        }
    }

    fun updateChapterFormBuilder(chapterIds: List<Long>, read: Boolean): RequestBody {
        val variables = buildJsonObject {
            put(
                "input",
                buildJsonObject {
                    put("ids", JsonArray(chapterIds.map { JsonPrimitive(it) }))
                    put("patch", buildJsonObject { put("isRead", JsonPrimitive(read)) })
                },
            )
        }
        return buildJsonObject {
                put("operationName", JsonPrimitive("UPDATE_CHAPTERS"))
                put(
                    "query",
                    JsonPrimitive(
                        $$"mutation UPDATE_CHAPTERS($input:UpdateChaptersInput!){" +
                            $$"updateChapters(input:$input){__typename}}",
                    ),
                )
                put("variables", variables)
            }
            .toString()
            .toRequestBody("application/json".toMediaType())
    }

    companion object {
        val name = "Suwayomi"
        val emojiRegex = Regex("^[\\p{So}\\p{Cn}\\p{Cs}\\x{1F000}-\\x{1FFFF}]+")

        // Trailing "[source]" tag, e.g. "NARUTO [MANGA Plus]"
        val sourceTagRegex = Regex("\\s*\\[([^\\[\\]]+)]$")

        // 0-tolerant, end-boundary-aware chapter number match
        val chapterNumberRegex = { ch: String ->
            Regex("^0*" + Regex.escape(ch) + "(?=$|[^.\\d]|\\.(?!\\d))")
        }

        val aggregatorSources = arrayOf("Kagane")
        // The long ones come first, because "[Season 2]" also starts with "[S"
        val seasonPrefixes =
            arrayOf(
                "Season",
                "(Season",
                "[Season",
                "S",
                "(S",
                "[S",
                "season",
                "(season",
                "[season",
                "s",
                "(s",
                "[s",
            )
        val numberedSeasonRegex = Regex("""[(\[]?s(eason)?\s*\d""", RegexOption.IGNORE_CASE)
        val volumePrefixes = arrayOf("Volume", "Vol.", "volume", "vol.") + seasonPrefixes
        val chapterPrefixes =
            arrayOf(
                "Chapter",
                "Chap",
                "Ch.",
                "Ch-",
                "Ch",
                "chapter",
                "chap",
                "ch.",
                "ch",
                "#",
                "Episode",
                "Ep.",
                "Ep",
                "episode",
                "ep.",
                "ep",
            )
        val edgeCases =
            listOf(
                "season",
                "end",
                "epilogue",
                "original story",
                "side story",
                "special chapter",
                "special episode",
                "episode special",
                "finale",
                "spin-off",
                "afterword",
            )
        val numberedEdgeCase = listOf(Regex("""(?i)(?:special\s+)?se\s*\d+"""))
    }
}

sealed class Name {
    data class Sanitized(
        val name: String,
        val vol: String,
        val chapter_number: Float,
        val chapter_txt: String,
        val chapter_title: String,
        val premiere: Boolean = false,
    ) : Name()

    data object NotSane : Name()
}

data class Previous(
    val chapter: Float? = null,
    val premiere: Boolean = false,
    val volume: String = "",
)

enum class LoginMode(val titleResId: Int) {
    None(R.string.suwayomi_login_mode_none),
    BasicAuth(R.string.suwayomi_login_mode_basic),
    SimpleLogin(R.string.suwayomi_login_mode_simple),
    UILogin(R.string.suwayomi_login_mode_ui),
}

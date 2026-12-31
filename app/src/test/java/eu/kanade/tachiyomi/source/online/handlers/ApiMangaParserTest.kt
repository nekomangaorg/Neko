package eu.kanade.tachiyomi.source.online.handlers

import com.github.michaelbull.result.get
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.online.models.dto.MangaAttributesDto
import eu.kanade.tachiyomi.source.online.models.dto.MangaDataDto
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.domain.manga.Stats
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class ApiMangaParserTest {

    private val json = MdUtil.jsonParser
    private lateinit var parser: ApiMangaParser

    @BeforeEach
    fun setUp() {
        Injekt.addSingleton(mockk<NetworkHelper>(relaxed = true))
        Injekt.addSingleton(MangaDexPreferences(InMemoryPreferenceStore()))
        parser = ApiMangaParser()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given MangaAttributesDto json with present year when deserialized then year is populated`() {
        // Given
        val payload = attributesJson(yearField = """"year": 2019,""")

        // When
        val dto = json.decodeFromString<MangaAttributesDto>(payload)

        // Then
        dto.year shouldBe 2019
    }

    @Test
    fun `given MangaAttributesDto json with null year when deserialized then year is null`() {
        // Given
        val payload = attributesJson(yearField = """"year": null,""")

        // When
        val dto = json.decodeFromString<MangaAttributesDto>(payload)

        // Then
        dto.year.shouldBeNull()
    }

    @Test
    fun `given MangaAttributesDto json with omitted year key when deserialized then year defaults to null without MissingFieldException`() {
        // Given
        val payload = attributesJson(yearField = "")

        // When
        val dto = json.decodeFromString<MangaAttributesDto>(payload)

        // Then
        dto.year.shouldBeNull()
    }

    @Test
    fun `given positive year in MangaDataDto when mangaDetailsParse then SManga year is preserved`() {
        // Given
        val mangaDto = createMangaDataDto(year = 2019)

        // When
        val result = parser.mangaDetailsParse(mangaDto, Stats())

        // Then
        val manga = result.get().shouldNotBeNull()
        manga.year shouldBe 2019
    }

    @Test
    fun `given null year in MangaDataDto when mangaDetailsParse then SManga year is null`() {
        // Given
        val mangaDto = createMangaDataDto(year = null)

        // When
        val result = parser.mangaDetailsParse(mangaDto, Stats())

        // Then
        val manga = result.get().shouldNotBeNull()
        manga.year.shouldBeNull()
    }

    @Test
    fun `given zero year in MangaDataDto when mangaDetailsParse then SManga year is normalized to null`() {
        // Given
        val mangaDto = createMangaDataDto(year = 0)

        // When
        val result = parser.mangaDetailsParse(mangaDto, Stats())

        // Then
        val manga = result.get().shouldNotBeNull()
        manga.year.shouldBeNull()
    }

    @Test
    fun `given negative year in MangaDataDto when mangaDetailsParse then SManga year is normalized to null`() {
        // Given
        val mangaDto = createMangaDataDto(year = -1)

        // When
        val result = parser.mangaDetailsParse(mangaDto, Stats())

        // Then
        val manga = result.get().shouldNotBeNull()
        manga.year.shouldBeNull()
    }

    private fun attributesJson(yearField: String): String {
        return """
            {
                "title": {"en": "Test Manga"},
                "altTitles": [],
                "description": {"en": "Description"},
                "links": null,
                "originalLanguage": "ja",
                "lastVolume": "1",
                "lastChapter": "10",
                "contentRating": "safe",
                "publicationDemographic": "seinen",
                "status": "ongoing",
                $yearField
                "tags": []
            }
        """
            .trimIndent()
    }

    private fun createMangaDataDto(year: Int?): MangaDataDto {
        return MangaDataDto(
            id = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b",
            type = "manga",
            attributes =
                MangaAttributesDto(
                    title = mapOf("en" to "Test Manga"),
                    altTitles = emptyList(),
                    description = JsonObject(emptyMap()),
                    links = null,
                    originalLanguage = "ja",
                    lastVolume = null,
                    lastChapter = null,
                    contentRating = "safe",
                    publicationDemographic = null,
                    status = "ongoing",
                    year = year,
                    tags = emptyList(),
                ),
            relationships = emptyList(),
        )
    }
}

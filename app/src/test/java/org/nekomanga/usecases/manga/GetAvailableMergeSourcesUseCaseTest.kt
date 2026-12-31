package org.nekomanga.usecases.manga

import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.SourceMergeManga
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.merged.InvalidHttpSource
import eu.kanade.tachiyomi.source.online.merged.atsumaru.Atsumaru
import eu.kanade.tachiyomi.source.online.merged.comix.Comix
import eu.kanade.tachiyomi.source.online.merged.kagane.Kagane
import eu.kanade.tachiyomi.source.online.merged.komga.Komga
import eu.kanade.tachiyomi.source.online.merged.mangaball.MangaBall
import eu.kanade.tachiyomi.source.online.merged.projectsuki.ProjectSuki
import eu.kanade.tachiyomi.source.online.merged.suwayomi.Suwayomi
import eu.kanade.tachiyomi.source.online.merged.toonily.Toonily
import eu.kanade.tachiyomi.source.online.merged.weebcentral.WeebCentral
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSheetSearchResult
import org.nekomanga.presentation.components.sheets.MergeSheetUiState
import org.nekomanga.presentation.components.sheets.MergeSourceUiModel
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import org.nekomanga.presentation.components.sheets.toIcon

class GetAvailableMergeSourcesUseCaseTest {

    private lateinit var sourceManager: SourceManager
    private lateinit var komga: Komga
    private lateinit var suwayomi: Suwayomi
    private lateinit var toonily: Toonily
    private lateinit var weebCentral: WeebCentral
    private lateinit var mangaBall: MangaBall
    private lateinit var projectSuki: ProjectSuki
    private lateinit var comix: Comix
    private lateinit var atsumaru: Atsumaru
    private lateinit var kagane: Kagane
    private lateinit var invalidMergeSource: InvalidHttpSource
    private lateinit var useCase: GetAvailableMergeSourcesUseCase

    @BeforeEach
    fun setup() {
        sourceManager = mockk()
        komga = mockk()
        suwayomi = mockk()
        toonily = mockk()
        weebCentral = mockk()
        mangaBall = mockk()
        projectSuki = mockk()
        comix = mockk()
        atsumaru = mockk()
        kagane = mockk()
        invalidMergeSource = mockk()

        every { sourceManager.komga } returns komga
        every { sourceManager.suwayomi } returns suwayomi
        every { sourceManager.toonily } returns toonily
        every { sourceManager.weebCentral } returns weebCentral
        every { sourceManager.mangaBall } returns mangaBall
        every { sourceManager.projectSuki } returns projectSuki
        every { sourceManager.comix } returns comix
        every { sourceManager.atsumaru } returns atsumaru
        every { sourceManager.kagane } returns kagane
        every { sourceManager.invalidMergeSource } returns invalidMergeSource

        useCase = GetAvailableMergeSourcesUseCase(sourceManager)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    // --- 1) Multi-merge rules ---

    @Test
    fun `given already-merged single-merge types when invoking use case then merged single-merge types are unavailable and unmerged types remain available`() {
        // Given
        val singleMergeTypes =
            listOf(
                MergeType.Toonily,
                MergeType.WeebCentral,
                MergeType.MangaBall,
                MergeType.ProjectSuki,
                MergeType.Comix,
                MergeType.Atsumaru,
            )
        val currentlyMergedTypes = setOf(MergeType.WeebCentral.id, MergeType.Comix.id)

        // When
        val result = useCase(singleMergeTypes, currentlyMergedTypes)

        // Then
        val byType = result.associateBy { it.mergeType }
        assertFalse(byType.getValue(MergeType.WeebCentral).isAvailable)
        assertFalse(byType.getValue(MergeType.Comix).isAvailable)
        assertTrue(byType.getValue(MergeType.Toonily).isAvailable)
        assertTrue(byType.getValue(MergeType.MangaBall).isAvailable)
        assertTrue(byType.getValue(MergeType.ProjectSuki).isAvailable)
        assertTrue(byType.getValue(MergeType.Atsumaru).isAvailable)
    }

    @Test
    fun `given already-merged multiMerge types when invoking use case then Komga Suwayomi and Kagane remain available`() {
        // Given
        every { komga.hostUrl() } returns "https://komga.example.com"
        every { suwayomi.hostUrl() } returns "https://suwayomi.example.com"
        val multiMergeTypes = listOf(MergeType.Komga, MergeType.Suwayomi, MergeType.Kagane)
        val currentlyMergedTypes =
            setOf(MergeType.Komga.id, MergeType.Suwayomi.id, MergeType.Kagane.id)

        // When
        val result = useCase(multiMergeTypes, currentlyMergedTypes)

        // Then
        assertEquals(3, result.size)
        result.forEach { item ->
            assertTrue(item.isAvailable, "Expected ${item.mergeType} to remain available")
        }
    }

    @Test
    fun `given all MergeType entries when calling getConfiguredMergeTypes then MergeType Invalid is excluded`() {
        // Given
        every { komga.isConfigured() } returns true
        every { suwayomi.isConfigured() } returns true

        // When
        val configuredTypes = useCase.getConfiguredMergeTypes()

        // Then
        assertFalse(configuredTypes.contains(MergeType.Invalid))
        assertEquals(9, configuredTypes.size)
    }

    // --- 2) Config filtering ---

    @Test
    fun `given unconfigured Komga and Suwayomi when calling getConfiguredMergeTypes then server sources and Invalid are excluded`() {
        // Given
        every { komga.isConfigured() } returns false
        every { suwayomi.isConfigured() } returns false

        // When
        val configuredTypes = useCase.getConfiguredMergeTypes()

        // Then
        assertEquals(
            listOf(
                MergeType.Toonily,
                MergeType.WeebCentral,
                MergeType.MangaBall,
                MergeType.ProjectSuki,
                MergeType.Comix,
                MergeType.Atsumaru,
                MergeType.Kagane,
            ),
            configuredTypes,
        )
    }

    @Test
    fun `given Komga configured and Suwayomi unconfigured when calling getConfiguredMergeTypes then only Komga server source is included`() {
        // Given
        every { komga.isConfigured() } returns true
        every { suwayomi.isConfigured() } returns false

        // When
        val configuredTypes = useCase.getConfiguredMergeTypes()

        // Then
        assertTrue(configuredTypes.contains(MergeType.Komga))
        assertFalse(configuredTypes.contains(MergeType.Suwayomi))
        assertFalse(configuredTypes.contains(MergeType.Invalid))
    }

    @Test
    fun `given Suwayomi configured and Komga unconfigured when calling getConfiguredMergeTypes then only Suwayomi server source is included`() {
        // Given
        every { komga.isConfigured() } returns false
        every { suwayomi.isConfigured() } returns true

        // When
        val configuredTypes = useCase.getConfiguredMergeTypes()

        // Then
        assertFalse(configuredTypes.contains(MergeType.Komga))
        assertTrue(configuredTypes.contains(MergeType.Suwayomi))
        assertFalse(configuredTypes.contains(MergeType.Invalid))
    }

    @Test
    fun `given configured Komga and Suwayomi when invoking use case then server sources resolve homeUrl from hostUrl and static sources use baseUrl`() {
        // Given
        every { komga.isConfigured() } returns true
        every { suwayomi.isConfigured() } returns true
        every { komga.hostUrl() } returns "https://komga.local:25600"
        every { suwayomi.hostUrl() } returns "http://192.168.1.50:4567"
        val configuredTypes = useCase.getConfiguredMergeTypes()

        // When
        val result = useCase(configuredTypes, emptySet())

        // Then
        val byType = result.associateBy { it.mergeType }
        assertEquals("https://komga.local:25600", byType.getValue(MergeType.Komga).homeUrl)
        assertEquals("http://192.168.1.50:4567", byType.getValue(MergeType.Suwayomi).homeUrl)
        assertEquals(MergeType.WeebCentral.baseUrl, byType.getValue(MergeType.WeebCentral).homeUrl)
        assertEquals(MergeType.Kagane.baseUrl, byType.getValue(MergeType.Kagane).homeUrl)
        assertTrue(byType.getValue(MergeType.WeebCentral).homeUrl.isNotBlank())
        assertTrue(byType.getValue(MergeType.Kagane).homeUrl.isNotBlank())
    }

    // --- 3) URL safety guards ---

    @Test
    fun `given MergeType Invalid when invoking use case then homeUrl resolves to empty string`() {
        // Given
        val types = listOf(MergeType.Invalid)

        // When
        val result = useCase(types, emptySet())

        // Then
        assertEquals(1, result.size)
        assertEquals("", result.single().homeUrl)
        verify(exactly = 0) { sourceManager.invalidMergeSource }
    }

    @Test
    fun `given MergedServerSource with empty or whitespace hostUrl when invoking use case then homeUrl resolves to empty string`() {
        // Given
        every { komga.hostUrl() } returns ""
        every { suwayomi.hostUrl() } returns "   "

        // When
        val result = useCase(listOf(MergeType.Komga, MergeType.Suwayomi), emptySet())

        // Then
        assertEquals("", result[0].homeUrl)
        assertEquals("", result[1].homeUrl)
    }

    @Test
    fun `given MergeType Invalid when mapping merged items and search results then webUrl is empty without calling source getMangaUrl`() {
        // Given
        val mergedItems =
            listOf(
                MergeMangaImpl(
                    id = 10L,
                    mangaId = 1L,
                    coverUrl = "https://example.org/cover.jpg",
                    url = "/manga/123",
                    title = "Legacy Entry",
                    mergeType = MergeType.Invalid,
                ),
            )
        val searchResults =
            listOf(
                SourceMergeManga(
                    coverUrl = "https://example.org/cover.jpg",
                    url = "/manga/123",
                    title = "Legacy Candidate",
                    mergeType = MergeType.Invalid,
                ),
            )

        // When
        val mappedMerged = useCase.mapMergedItems(mergedItems)
        val mappedSearch = useCase.mapSearchResults(searchResults)

        // Then
        assertEquals("", mappedMerged.single().webUrl)
        assertEquals("", mappedSearch.single().webUrl)
        verify(exactly = 0) { invalidMergeSource.getMangaUrl(any()) }
    }

    @Test
    fun `given empty or whitespace url when mapping merged items and search results then webUrl is empty without calling source getMangaUrl`() {
        // Given
        val mergedItems =
            listOf(
                MergeMangaImpl(
                    id = 1L,
                    mangaId = 1L,
                    url = "",
                    title = "Empty Url Static",
                    mergeType = MergeType.WeebCentral,
                ),
                MergeMangaImpl(
                    id = 2L,
                    mangaId = 1L,
                    url = "   ",
                    title = "Blank Url Server",
                    mergeType = MergeType.Komga,
                ),
            )
        val searchResults =
            listOf(
                SourceMergeManga(
                    coverUrl = "",
                    url = "",
                    title = "Empty Search Url",
                    mergeType = MergeType.WeebCentral,
                ),
                SourceMergeManga(
                    coverUrl = "",
                    url = "  \t ",
                    title = "Whitespace Search Url",
                    mergeType = MergeType.Suwayomi,
                ),
            )

        // When
        val mappedMerged = useCase.mapMergedItems(mergedItems)
        val mappedSearch = useCase.mapSearchResults(searchResults)

        // Then
        assertEquals(listOf("", ""), mappedMerged.map { it.webUrl })
        assertEquals(listOf("", ""), mappedSearch.map { it.webUrl })
        verify(exactly = 0) {
            weebCentral.getMangaUrl(any())
            komga.getMangaUrl(any())
            suwayomi.getMangaUrl(any())
        }
    }

    @Test
    fun `given MergedServerSource with blank hostUrl when mapping merged items and search results then webUrl is empty without calling getMangaUrl`() {
        // Given
        every { komga.hostUrl() } returns ""
        every { suwayomi.hostUrl() } returns "   "
        val mergedItems =
            listOf(
                MergeMangaImpl(
                    id = 1L,
                    mangaId = 99L,
                    url = "/series/abc",
                    title = "Komga Series",
                    mergeType = MergeType.Komga,
                ),
                MergeMangaImpl(
                    id = 2L,
                    mangaId = 99L,
                    url = "42",
                    title = "Suwayomi Series",
                    mergeType = MergeType.Suwayomi,
                ),
            )
        val searchResults =
            listOf(
                SourceMergeManga(
                    coverUrl = "",
                    url = "/series/abc",
                    title = "Komga Candidate",
                    mergeType = MergeType.Komga,
                ),
                SourceMergeManga(
                    coverUrl = "",
                    url = "42",
                    title = "Suwayomi Candidate",
                    mergeType = MergeType.Suwayomi,
                ),
            )

        // When
        val mappedMerged = useCase.mapMergedItems(mergedItems)
        val mappedSearch = useCase.mapSearchResults(searchResults)

        // Then
        assertEquals(listOf("", ""), mappedMerged.map { it.webUrl })
        assertEquals(listOf("", ""), mappedSearch.map { it.webUrl })
        verify(exactly = 0) {
            komga.getMangaUrl(any())
            suwayomi.getMangaUrl(any())
        }
    }

    // --- 4) MergedItemUiModel and search result webUrl resolution via source.getMangaUrl() ---

    @Test
    fun `given merged items for static and configured server sources when calling mapMergedItems then fields map accurately and webUrl delegates to source getMangaUrl`() {
        // Given
        every { weebCentral.getMangaUrl("/series/01HXYZ") } returns
            "https://weebcentral.com/series/01HXYZ"
        every { comix.getMangaUrl("/777-sample") } returns "https://comix.to/title/777-sample"
        every { komga.hostUrl() } returns "https://komga.local"
        every { komga.getMangaUrl("/series/komga-1") } returns "https://komga.local/series/komga-1"

        val input =
            listOf(
                MergeMangaImpl(
                    id = 11L,
                    mangaId = 500L,
                    coverUrl = "https://img.example.org/wc.jpg",
                    url = "/series/01HXYZ",
                    title = "Sample WeebCentral",
                    mergeType = MergeType.WeebCentral,
                ),
                MergeMangaImpl(
                    id = 12L,
                    mangaId = 500L,
                    coverUrl = "https://img.example.org/cx.jpg",
                    url = "/777-sample",
                    title = "Sample Comix",
                    mergeType = MergeType.Comix,
                ),
                MergeMangaImpl(
                    id = 13L,
                    mangaId = 500L,
                    coverUrl = "https://komga.local/series/komga-1/thumbnail",
                    url = "/series/komga-1",
                    title = "Sample Komga",
                    mergeType = MergeType.Komga,
                ),
            )

        // When
        val mapped = useCase.mapMergedItems(input)

        // Then
        assertEquals(
            listOf(
                MergedItemUiModel(
                    id = 11L,
                    mangaId = 500L,
                    title = "Sample WeebCentral",
                    sourceName = MergeType.WeebCentral.name,
                    coverUrl = "https://img.example.org/wc.jpg",
                    url = "/series/01HXYZ",
                    webUrl = "https://weebcentral.com/series/01HXYZ",
                    mergeType = MergeType.WeebCentral,
                ),
                MergedItemUiModel(
                    id = 12L,
                    mangaId = 500L,
                    title = "Sample Comix",
                    sourceName = MergeType.Comix.name,
                    coverUrl = "https://img.example.org/cx.jpg",
                    url = "/777-sample",
                    webUrl = "https://comix.to/title/777-sample",
                    mergeType = MergeType.Comix,
                ),
                MergedItemUiModel(
                    id = 13L,
                    mangaId = 500L,
                    title = "Sample Komga",
                    sourceName = MergeType.Komga.name,
                    coverUrl = "https://komga.local/series/komga-1/thumbnail",
                    url = "/series/komga-1",
                    webUrl = "https://komga.local/series/komga-1",
                    mergeType = MergeType.Komga,
                ),
            ),
            mapped,
        )
        verify(exactly = 1) {
            weebCentral.getMangaUrl("/series/01HXYZ")
            comix.getMangaUrl("/777-sample")
            komga.getMangaUrl("/series/komga-1")
        }
    }

    @Test
    fun `given search results for static and configured server sources when calling mapSearchResults then fields map accurately and webUrl delegates to source getMangaUrl`() {
        // Given
        every { atsumaru.getMangaUrl("atsu-slug") } returns "https://atsu.moe/manga/atsu-slug"
        every { suwayomi.hostUrl() } returns "https://suwayomi.local"
        every { suwayomi.getMangaUrl("88◪Source") } returns "https://suwayomi.local/manga/88"

        val searchResults =
            listOf(
                SourceMergeManga(
                    coverUrl = "https://atsu.moe/cover.webp",
                    url = "atsu-slug",
                    title = "Atsumaru Hit",
                    mergeType = MergeType.Atsumaru,
                    language = null,
                ),
                SourceMergeManga(
                    coverUrl = "https://suwayomi.local/thumb/88",
                    url = "88◪Source",
                    title = "Suwayomi Hit",
                    mergeType = MergeType.Suwayomi,
                    language = "en",
                ),
            )

        // When
        val mapped = useCase.mapSearchResults(searchResults)

        // Then
        assertEquals(
            listOf(
                MergeSearchItemUiModel(
                    title = "Atsumaru Hit",
                    coverUrl = "https://atsu.moe/cover.webp",
                    url = "atsu-slug",
                    webUrl = "https://atsu.moe/manga/atsu-slug",
                    mergeType = MergeType.Atsumaru,
                    language = null,
                ),
                MergeSearchItemUiModel(
                    title = "Suwayomi Hit",
                    coverUrl = "https://suwayomi.local/thumb/88",
                    url = "88◪Source",
                    webUrl = "https://suwayomi.local/manga/88",
                    mergeType = MergeType.Suwayomi,
                    language = "en",
                ),
            ),
            mapped,
        )
        verify(exactly = 1) {
            atsumaru.getMangaUrl("atsu-slug")
            suwayomi.getMangaUrl("88◪Source")
        }
    }

    // --- 5) Empty / exhausted availableSources & UI model contracts ---

    @Test
    fun `given all single-merge sources are merged and no multiMerge sources are in validMergeTypes when invoking use case then zero sources remain available`() {
        // Given
        val singleMergeOnlyTypes =
            MergeType.entries.filter { it != MergeType.Invalid && !it.multiMerge }
        val allSingleMergedIds = singleMergeOnlyTypes.map { it.id }.toSet()

        // When
        val availableSources = useCase(singleMergeOnlyTypes, allSingleMergedIds)

        // Then
        assertEquals(6, availableSources.size)
        assertTrue(availableSources.none { it.isAvailable })
        assertTrue(availableSources.filter { it.isAvailable }.isEmpty())
    }

    @Test
    fun `given empty validMergeTypes list when invoking use case then availableSources is empty`() {
        // Given
        val validMergeTypes = emptyList<MergeType>()

        // When
        val availableSources = useCase(validMergeTypes, setOf(MergeType.WeebCentral.id))

        // Then
        assertTrue(availableSources.isEmpty())
    }

    @Test
    fun `given all single-merge sources are merged and Komga and Suwayomi are unconfigured when resolving configured sources then all single-merge sources are exhausted`() {
        // Given
        every { komga.isConfigured() } returns false
        every { suwayomi.isConfigured() } returns false
        val configuredTypes = useCase.getConfiguredMergeTypes()
        val allSingleMergedIds =
            MergeType.entries
                .filter { it != MergeType.Invalid && !it.multiMerge }
                .map { it.id }
                .toSet()

        // When
        val sources = useCase(configuredTypes, allSingleMergedIds)

        // Then
        val singleMergeModels = sources.filterNot { it.mergeType.multiMerge }
        val multiMergeModels = sources.filter { it.mergeType.multiMerge }
        assertEquals(6, singleMergeModels.size)
        assertTrue(singleMergeModels.none { it.isAvailable })
        // Only Kagane (static multiMerge) remains among configured types when Komga/Suwayomi are
        // unconfigured
        assertEquals(listOf(MergeType.Kagane), multiMergeModels.map { it.mergeType })
        assertTrue(multiMergeModels.single().isAvailable)
    }

    @Test
    fun `given MergeSheetUiModels defaults when instantiated then default state and MergeSourceUiModel properties match contract`() {
        // Given / When
        val defaultState = MergeSheetUiState()
        val sourceModel = MergeSourceUiModel(mergeType = MergeType.WeebCentral)

        // Then
        assertFalse(defaultState.isMerged)
        assertEquals("", defaultState.title)
        assertTrue(defaultState.altTitles.isEmpty())
        assertTrue(defaultState.mergedItems.isEmpty())
        assertTrue(defaultState.availableSources.isEmpty())
        assertEquals(MergeSheetSearchResult.Initial, defaultState.searchResults)

        assertEquals(MergeType.WeebCentral.name, sourceModel.name)
        assertEquals(MergeType.WeebCentral.scanlatorName, sourceModel.scanlatorName)
        assertEquals("", sourceModel.homeUrl)
        assertTrue(sourceModel.isAvailable)
        assertEquals(MergeType.WeebCentral.toIcon(), sourceModel.icon)
    }
}

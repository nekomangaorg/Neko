package eu.kanade.tachiyomi.util.chapter

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.constants.Constants

class ChapterUtilTest {

    @Test
    fun `getScanlators returns empty list for null or blank input`() {
        ChapterUtil.getScanlators(null) shouldBe emptyList()
        ChapterUtil.getScanlators("") shouldBe emptyList()
        ChapterUtil.getScanlators("   ") shouldBe emptyList()
    }

    @Test
    fun `getScanlators returns single item list when no separator is present`() {
        ChapterUtil.getScanlators("Group A") shouldBe listOf("Group A")
    }

    @Test
    fun `getScanlators splits scanlators on separator and returns distinct values`() {
        val input =
            "Group A${Constants.SCANLATOR_SEPARATOR}Group B${Constants.SCANLATOR_SEPARATOR}Group A"
        ChapterUtil.getScanlators(input) shouldBe listOf("Group A", "Group B")
    }

    @Test
    fun `getLanguages returns empty list for null or blank input`() {
        ChapterUtil.getLanguages(null) shouldBe emptyList()
        ChapterUtil.getLanguages("") shouldBe emptyList()
    }

    @Test
    fun `getLanguages returns single item list when no separator is present`() {
        ChapterUtil.getLanguages("en") shouldBe listOf("en")
    }

    @Test
    fun `getLanguages splits languages on separator and returns distinct values`() {
        val input = "en${Constants.SCANLATOR_SEPARATOR}ja${Constants.SCANLATOR_SEPARATOR}en"
        ChapterUtil.getLanguages(input) shouldBe listOf("en", "ja")
    }

    @Test
    fun `filterByScanlator returns false when filtered collections are empty`() {
        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A"),
            uploader = "",
            all = false,
            filteredGroups = emptySet(),
            filteredUploaders = emptySet(),
        ) shouldBe false
    }

    @Test
    fun `filterByScanlator match any returns true if any scanlator is filtered`() {
        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", "Group B"),
            uploader = "",
            all = false,
            filteredGroups = setOf("Group B"),
            filteredUploaders = emptySet(),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", "Group B"),
            uploader = "",
            all = false,
            filteredGroups = setOf("Group C"),
            filteredUploaders = emptySet(),
        ) shouldBe false
    }

    @Test
    fun `filterByScanlator match all returns true only if all scanlators are filtered`() {
        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", "Group B"),
            uploader = "",
            all = true,
            filteredGroups = setOf("Group A", "Group B"),
            filteredUploaders = emptySet(),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", "Group B"),
            uploader = "",
            all = true,
            filteredGroups = setOf("Group A"),
            filteredUploaders = emptySet(),
        ) shouldBe false
    }

    @Test
    fun `filterByScanlator ignores merge source names`() {
        ChapterUtil.filterByScanlator(
            scanlators = listOf("Toonily", "Group A"),
            uploader = "",
            all = true,
            filteredGroups = setOf("Group A"),
            filteredUploaders = emptySet(),
        ) shouldBe true
    }

    @Test
    fun `filterByScanlator handles uploader match when NO_GROUP is present under match any`() {
        ChapterUtil.filterByScanlator(
            scanlators = listOf(Constants.NO_GROUP),
            uploader = "Uploader X",
            all = false,
            filteredGroups = emptySet(),
            filteredUploaders = setOf("Uploader X"),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = listOf(Constants.NO_GROUP),
            uploader = "Uploader X",
            all = false,
            filteredGroups = emptySet(),
            filteredUploaders = setOf("Uploader Y"),
        ) shouldBe false
    }

    @Test
    fun `filterByScanlator handles uploader match when NO_GROUP is present under match all`() {
        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", Constants.NO_GROUP),
            uploader = "Uploader X",
            all = true,
            filteredGroups = setOf("Group A"),
            filteredUploaders = setOf("Uploader X"),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", Constants.NO_GROUP),
            uploader = "Uploader X",
            all = true,
            filteredGroups = setOf("Group A"),
            filteredUploaders = setOf("Uploader Y"),
        ) shouldBe false

        // If NO_GROUP is in filteredGroups, it should not skip NO_GROUP
        ChapterUtil.filterByScanlator(
            scanlators = listOf("Group A", Constants.NO_GROUP),
            uploader = "Uploader X",
            all = true,
            filteredGroups = setOf("Group A", Constants.NO_GROUP),
            filteredUploaders = setOf("Uploader X"),
        ) shouldBe true
    }

    @Test
    fun `filterByScanlator returns false for merge-only scanlators with non-empty uploader under match all and match any`() {
        // Given
        val mergeSources = listOf("Weeb Central", "Komga", "Toonily")
        val uploaders = listOf("N/A", "SomeUser")
        val filteredGroups = setOf("MangaDex", "N/A", "SomeUser")
        val filteredUploaders = setOf("N/A", "SomeUser")

        // When / Then
        for (mergeSource in mergeSources) {
            for (uploader in uploaders) {
                ChapterUtil.filterByScanlator(
                    scanlators = listOf(mergeSource),
                    uploader = uploader,
                    all = true,
                    filteredGroups = filteredGroups,
                    filteredUploaders = filteredUploaders,
                ) shouldBe false

                ChapterUtil.filterByScanlator(
                    scanlators = listOf(mergeSource),
                    uploader = uploader,
                    all = false,
                    filteredGroups = filteredGroups,
                    filteredUploaders = filteredUploaders,
                ) shouldBe false
            }
        }
    }

    @Test
    fun `filterByScanlator evaluates non-merge scanlator group on merged chapter`() {
        // Given
        val scanlators = ChapterUtil.getScanlators("Project Suki & Group A")

        // When filteredGroups only contains MangaDex, Then chapter is not filtered
        ChapterUtil.filterByScanlator(
            scanlators = scanlators,
            uploader = "N/A",
            all = true,
            filteredGroups = setOf("MangaDex"),
        ) shouldBe false

        ChapterUtil.filterByScanlator(
            scanlators = scanlators,
            uploader = "N/A",
            all = false,
            filteredGroups = setOf("MangaDex"),
        ) shouldBe false

        // When filteredGroups contains Group A, Then chapter is filtered
        ChapterUtil.filterByScanlator(
            scanlators = scanlators,
            uploader = "N/A",
            all = true,
            filteredGroups = setOf("Group A"),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = scanlators,
            uploader = "N/A",
            all = false,
            filteredGroups = setOf("Group A"),
        ) shouldBe true
    }

    @Test
    fun `filterByScanlator returns false for empty scanlators list with non-empty uploader under match all`() {
        // Given
        val scanlators = emptyList<String>()

        // When / Then
        ChapterUtil.filterByScanlator(
            scanlators = scanlators,
            uploader = "N/A",
            all = true,
            filteredGroups = setOf("MangaDex", "N/A"),
            filteredUploaders = setOf("N/A"),
        ) shouldBe false

        ChapterUtil.filterByScanlator(
            scanlators = scanlators,
            uploader = "SomeUser",
            all = true,
            filteredGroups = setOf("SomeUser"),
            filteredUploaders = setOf("SomeUser"),
        ) shouldBe false
    }

    @Test
    fun `filterByScanlator handles NO_GROUP and uploader across filteredGroups and filteredUploaders for match all and match any`() {
        // Given
        val noGroupScanlators = listOf(Constants.NO_GROUP)

        // When uploader is in filteredGroups (e.g. per-manga filtered_scanlators), Then filtered
        // for both all = true and all = false
        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = true,
            filteredGroups = setOf("Uploader X"),
            filteredUploaders = emptySet(),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = false,
            filteredGroups = setOf("Uploader X"),
            filteredUploaders = emptySet(),
        ) shouldBe true

        // When uploader is in filteredUploaders, Then filtered for both all = true and all = false
        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = true,
            filteredGroups = emptySet(),
            filteredUploaders = setOf("Uploader X"),
        ) shouldBe true

        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = false,
            filteredGroups = emptySet(),
            filteredUploaders = setOf("Uploader X"),
        ) shouldBe true

        // When neither NO_GROUP nor uploader matches filtered sets, Then not filtered for both all
        // = true and all = false
        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = true,
            filteredGroups = setOf("MangaDex"),
            filteredUploaders = setOf("Uploader Y"),
        ) shouldBe false

        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = false,
            filteredGroups = setOf("MangaDex"),
            filteredUploaders = setOf("Uploader Y"),
        ) shouldBe false

        // When NO_GROUP is in filteredGroups but uploader is not filtered, match all requires
        // uploader match while match any matches NO_GROUP
        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = true,
            filteredGroups = setOf(Constants.NO_GROUP),
            filteredUploaders = emptySet(),
        ) shouldBe false

        ChapterUtil.filterByScanlator(
            scanlators = noGroupScanlators,
            uploader = "Uploader X",
            all = false,
            filteredGroups = setOf(Constants.NO_GROUP),
            filteredUploaders = emptySet(),
        ) shouldBe true
    }
}

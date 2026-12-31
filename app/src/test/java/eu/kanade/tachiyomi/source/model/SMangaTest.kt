package eu.kanade.tachiyomi.source.model

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SMangaTest {

    @Test
    fun `given SManga with year 2019 when copyFrom receives year 2020 then year is updated to 2020`() {
        // Given
        val target = createSManga(year = 2019)
        val other = createSManga(year = 2020)

        // When
        target.copyFrom(other)

        // Then
        target.year shouldBe 2020
    }

    @Test
    fun `given SManga with year 2019 when copyFrom receives null year then year is cleared to null`() {
        // Given
        val target = createSManga(year = 2019)
        val other = createSManga(year = null)

        // When
        target.copyFrom(other)

        // Then
        target.year.shouldBeNull()
    }

    @Test
    fun `given SManga with null year when copyFrom receives year 2019 then year is set to 2019`() {
        // Given
        val target = createSManga(year = null)
        val other = createSManga(year = 2019)

        // When
        target.copyFrom(other)

        // Then
        target.year shouldBe 2019
    }

    private fun createSManga(year: Int?): SManga {
        return SManga.create().apply {
            url = "/title/test-id"
            title = "Test Manga"
            this.year = year
        }
    }
}

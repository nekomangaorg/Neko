package org.nekomanga.presentation.screens.manga

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.nekomanga.constants.Constants

class InformationBlockStatusLineTest {

    @Test
    fun `given status, positive year, lastVolume, and lastChapter when formatStatusLine then all parts are joined`() {
        // Given
        val status = "Completed"
        val year = 2019
        val lastVolume = 12
        val lastChapter = 108

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = year,
                lastVolume = lastVolume,
                lastChapter = lastChapter,
            )

        // Then
        result shouldBe
            "Completed${Constants.SEPARATOR}2019${Constants.SEPARATOR}Final: Vol.12 Ch.108"
    }

    @Test
    fun `given status, positive year, and lastVolume only when formatStatusLine then final volume is formatted`() {
        // Given
        val status = "Completed"
        val year = 2019

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = year,
                lastVolume = 12,
                lastChapter = null,
            )

        // Then
        result shouldBe "Completed${Constants.SEPARATOR}2019${Constants.SEPARATOR}Final: Vol.12"
    }

    @Test
    fun `given status and positive year only when formatStatusLine then status and year are joined`() {
        // Given
        val status = "Ongoing"
        val year = 2021

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = year,
                lastVolume = null,
                lastChapter = null,
            )

        // Then
        result shouldBe "Ongoing${Constants.SEPARATOR}2021"
    }

    @Test
    fun `given null statusString and positive year when formatStatusLine then year only is returned`() {
        // Given
        val year = 2020

        // When
        val result =
            formatStatusLine(
                statusString = null,
                year = year,
                lastVolume = null,
                lastChapter = null,
            )

        // Then
        result shouldBe "2020"
    }

    @Test
    fun `given blank statusString and positive year when formatStatusLine then year only is returned`() {
        // Given
        val status = "   "
        val year = 2020

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = year,
                lastVolume = null,
                lastChapter = null,
            )

        // Then
        result shouldBe "2020"
    }

    @Test
    fun `given null year when formatStatusLine then year is omitted`() {
        // Given
        val status = "Ongoing"

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = null,
                lastVolume = null,
                lastChapter = 50,
            )

        // Then
        result shouldBe "Ongoing${Constants.SEPARATOR}Final: Ch.50"
    }

    @Test
    fun `given zero year when formatStatusLine then year is omitted`() {
        // Given
        val status = "Ongoing"

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = 0,
                lastVolume = null,
                lastChapter = null,
            )

        // Then
        result shouldBe "Ongoing"
    }

    @Test
    fun `given negative year when formatStatusLine then year is omitted`() {
        // Given
        val status = "Ongoing"

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = -1,
                lastVolume = null,
                lastChapter = null,
            )

        // Then
        result shouldBe "Ongoing"
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = [0, -1])
    fun `given no status, non-positive or null year, and no final volume or chapter when formatStatusLine then empty string is returned`(
        year: Int?,
    ) {
        formatStatusLine(
            statusString = "  ",
            year = year,
            lastVolume = null,
            lastChapter = null,
        ) shouldBe ""
    }

    @Test
    fun `given custom yearFormatter for TalkBack when formatStatusLine then formatted year is included`() {
        // Given
        val status = "Completed"
        val year = 1989
        val yearFormatter: (Int) -> String = { "Published in $it" }

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = year,
                lastVolume = null,
                lastChapter = null,
                yearFormatter = yearFormatter,
            )

        // Then
        result shouldBe "Completed${Constants.SEPARATOR}Published in 1989"
    }

    @Test
    fun `given custom finalFormatter when formatStatusLine then custom final label is included`() {
        // Given
        val status = "Completed"
        val year = 2019
        val lastVolume = 12
        val lastChapter = 105
        val finalFormatter: (String) -> String = { "End: $it" }

        // When
        val result =
            formatStatusLine(
                statusString = status,
                year = year,
                lastVolume = lastVolume,
                lastChapter = lastChapter,
                finalFormatter = finalFormatter,
            )

        // Then
        result shouldBe
            "Completed${Constants.SEPARATOR}2019${Constants.SEPARATOR}End: Vol.12 Ch.105"
    }

    @Test
    fun `given lastVolume and lastChapter when formatFinalSummary then space-separated summary is returned`() {
        // Given
        val lastVolume = 12
        val lastChapter = 105

        // When
        val result = formatFinalSummary(lastVolume = lastVolume, lastChapter = lastChapter)

        // Then
        result shouldBe "Vol.12 Ch.105"
    }

    @Test
    fun `given lastVolume only when formatFinalSummary then volume only is returned`() {
        // Given
        val lastVolume = 12

        // When
        val result = formatFinalSummary(lastVolume = lastVolume, lastChapter = null)

        // Then
        result shouldBe "Vol.12"
    }

    @Test
    fun `given lastChapter only when formatFinalSummary then chapter only is returned`() {
        // Given
        val lastChapter = 105

        // When
        val result = formatFinalSummary(lastVolume = null, lastChapter = lastChapter)

        // Then
        result shouldBe "Ch.105"
    }

    @Test
    fun `given null lastVolume and null lastChapter when formatFinalSummary then null is returned`() {
        // Given
        val lastVolume: Int? = null
        val lastChapter: Int? = null

        // When
        val result = formatFinalSummary(lastVolume = lastVolume, lastChapter = lastChapter)

        // Then
        result shouldBe null
    }
}

package org.nekomanga.usecases.chapters

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.constants.MdConstants
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase.DownloadEligibility

class ValidateChapterDownloadUseCaseTest {

    private val useCase = ValidateChapterDownloadUseCase()

    @Test
    fun `given supported scanlator and available chapter when validating download then returns Eligible`() {
        // Given
        val scanlator = "Some Scanlation Group"
        val isUnavailable = false

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = isUnavailable)

        // Then
        result shouldBe DownloadEligibility.Eligible
    }

    @Test
    fun `given unsupported official group Kodansha USA when validating download then returns UnsupportedGroup`() {
        // Given
        val scanlator = "Kodansha USA"
        val isUnavailable = false

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = isUnavailable)

        // Then
        result shouldBe DownloadEligibility.UnsupportedGroup("Kodansha USA")
    }

    @Test
    fun `given unsupported official group Tapas when validating download then returns UnsupportedGroup`() {
        // Given
        val scanlator = "Tapas"
        val isUnavailable = false

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = isUnavailable)

        // Then
        result shouldBe DownloadEligibility.UnsupportedGroup("Tapas")
    }

    @Test
    fun `given every official group in UnsupportedOfficialGroupList when validating download then returns matching UnsupportedGroup`() {
        // Given
        val officialGroups = MdConstants.UnsupportedOfficialGroupList.toList()

        // When / Then
        officialGroups.forEach { group ->
            val result = useCase(scanlator = group, isUnavailable = false)
            result shouldBe DownloadEligibility.UnsupportedGroup(group)
        }
    }

    @Test
    fun `given supported scanlator and unavailable chapter when validating download then returns Unavailable`() {
        // Given
        val scanlator = "Some Scanlation Group"
        val isUnavailable = true

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = isUnavailable)

        // Then
        result shouldBe DownloadEligibility.Unavailable
    }

    @Test
    fun `given unsupported official group Tapas and unavailable chapter when validating download then UnsupportedGroup takes precedence over Unavailable`() {
        // Given
        val scanlator = "Tapas"
        val isUnavailable = true

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = isUnavailable)

        // Then
        result shouldBe DownloadEligibility.UnsupportedGroup("Tapas")
    }

    @Test
    fun `given null scanlator when validating download then returns Eligible when available and Unavailable when unavailable`() {
        // Given
        val scanlator: String? = null

        // When
        val availableResult = useCase(scanlator = scanlator, isUnavailable = false)
        val unavailableResult = useCase(scanlator = scanlator, isUnavailable = true)

        // Then
        availableResult shouldBe DownloadEligibility.Eligible
        unavailableResult shouldBe DownloadEligibility.Unavailable
    }

    @Test
    fun `given empty or blank scanlator when validating download then returns Eligible`() {
        // Given
        val emptyScanlator = ""
        val blankScanlator = "   "

        // When
        val emptyResult = useCase(scanlator = emptyScanlator, isUnavailable = false)
        val blankResult = useCase(scanlator = blankScanlator, isUnavailable = false)

        // Then
        emptyResult shouldBe DownloadEligibility.Eligible
        blankResult shouldBe DownloadEligibility.Eligible
    }

    @Test
    fun `given lowercase tapas scanlator when validating download then exact match returns Eligible`() {
        // Given
        val scanlator = "tapas"

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = false)

        // Then
        result shouldBe DownloadEligibility.Eligible
    }

    @Test
    fun `given padded whitespace Tapas scanlator when validating download then exact match returns Eligible`() {
        // Given
        val scanlator = " Tapas "

        // When
        val result = useCase(scanlator = scanlator, isUnavailable = false)

        // Then
        result shouldBe DownloadEligibility.Eligible
    }

    @Test
    fun `given composite Tapas and OtherGroup scanlator string when validating download then exact match returns Eligible`() {
        // Given
        val scanlator = "Tapas ;; OtherGroup"

        // When
        val availableResult = useCase(scanlator = scanlator, isUnavailable = false)
        val unavailableResult = useCase(scanlator = scanlator, isUnavailable = true)

        // Then
        availableResult shouldBe DownloadEligibility.Eligible
        unavailableResult shouldBe DownloadEligibility.Unavailable
    }
}

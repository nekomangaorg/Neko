package org.nekomanga.usecases.chapters

import org.nekomanga.constants.MdConstants

/** Validates whether a chapter can be downloaded by the app. */
class ValidateChapterDownloadUseCase {

    sealed interface DownloadEligibility {
        data object Eligible : DownloadEligibility

        data class UnsupportedGroup(val groupName: String) : DownloadEligibility

        data object Unavailable : DownloadEligibility
    }

    operator fun invoke(scanlator: String?, isUnavailable: Boolean): DownloadEligibility {
        if (scanlator != null && MdConstants.UnsupportedOfficialGroupList.contains(scanlator)) {
            return DownloadEligibility.UnsupportedGroup(scanlator)
        }
        if (isUnavailable) {
            return DownloadEligibility.Unavailable
        }
        return DownloadEligibility.Eligible
    }
}

package org.nekomanga.presentation.components.sheets

import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.database.models.MergeType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.R
import org.nekomanga.presentation.components.icons.AtsumaruLogo
import org.nekomanga.presentation.components.icons.ComixLogo
import org.nekomanga.presentation.components.icons.KaganeLogo
import org.nekomanga.presentation.components.icons.KomgaLogo
import org.nekomanga.presentation.components.icons.MangaballLogo
import org.nekomanga.presentation.components.icons.ProjectsukiLogo
import org.nekomanga.presentation.components.icons.SuwayomiLogo
import org.nekomanga.presentation.components.icons.Toonily
import org.nekomanga.presentation.components.icons.WeebcentralLogo

class MergeSheetIconTest {

    @Test
    fun `given all active MergeTypes when calling toIcon then returns expected MergeSourceIcon Vector with normalized dimensions`() {
        // Given
        val expectedVectors =
            mapOf(
                MergeType.Komga to KomgaLogo,
                MergeType.Suwayomi to SuwayomiLogo,
                MergeType.Toonily to Toonily,
                MergeType.WeebCentral to WeebcentralLogo,
                MergeType.MangaBall to MangaballLogo,
                MergeType.ProjectSuki to ProjectsukiLogo,
                MergeType.Comix to ComixLogo,
                MergeType.Atsumaru to AtsumaruLogo,
                MergeType.Kagane to KaganeLogo,
            )
        val activeMergeTypes = MergeType.entries.filter { it != MergeType.Invalid }
        val maxDimension = 64.dp

        // When / Then
        assertEquals(9, activeMergeTypes.size)
        assertEquals(activeMergeTypes.size, expectedVectors.size)
        activeMergeTypes.forEach { mergeType ->
            val icon = mergeType.toIcon()
            assertTrue(icon is MergeSourceIcon.Vector, "Expected Vector icon for $mergeType")
            val vectorIcon = icon as MergeSourceIcon.Vector
            assertEquals(
                expectedVectors[mergeType],
                vectorIcon.imageVector,
                "Unexpected ImageVector for $mergeType",
            )
            assertTrue(
                vectorIcon.imageVector.defaultWidth <= maxDimension,
                "Expected defaultWidth <= 64.dp for $mergeType but was ${vectorIcon.imageVector.defaultWidth}",
            )
            assertTrue(
                vectorIcon.imageVector.defaultHeight <= maxDimension,
                "Expected defaultHeight <= 64.dp for $mergeType but was ${vectorIcon.imageVector.defaultHeight}",
            )
        }
    }

    @Test
    fun `given MergeType Invalid when calling toIcon then returns Resource with ic_neko_yokai`() {
        // Given
        val mergeType = MergeType.Invalid

        // When
        val icon = mergeType.toIcon()

        // Then
        assertEquals(MergeSourceIcon.Resource(R.drawable.ic_neko_yokai), icon)
    }
}

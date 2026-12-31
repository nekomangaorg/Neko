package org.nekomanga.presentation.screens.download

import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.model.Download
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.domain.manga.SimpleManga

class DownloadUiModelMapperTest {

    private fun createDownloadItem(
        chapterId: Long,
        mangaId: Long = 1L,
        mangaTitle: String = "Manga $mangaId",
        chapterName: String = "Chapter $chapterId",
        scanlator: String = "Fan Group",
        downloadState: Download.State = Download.State.QUEUE,
        downloadProgress: Int = 0,
    ): DownloadItem {
        val simpleManga = SimpleManga(title = mangaTitle, id = mangaId)
        val chapterItem =
            SimpleChapter.create()
                .copy(
                    id = chapterId,
                    mangaId = mangaId,
                    name = chapterName,
                    scanlator = scanlator,
                )
                .toChapterItem(
                    downloadState = downloadState,
                    downloadProgress = downloadProgress,
                )
        return DownloadItem(mangaItem = simpleManga, chapterItem = chapterItem)
    }

    @Test
    fun `given empty download list when mapped then returns empty sections and zero totalDownloadsCount`() {
        // Given
        val downloads = emptyList<DownloadItem>()

        // When
        val result = DownloadUiModelMapper.map(downloads)

        // Then
        result shouldBe DownloadScreenUiModel(sections = emptyList(), totalDownloadsCount = 0)
        result.sections.shouldBeEmpty()
        result.totalDownloadsCount shouldBe 0
    }

    @Test
    fun `given single MangaDex item when mapped then creates MangaDex section with isFirst true and isLast true`() {
        // Given
        val item =
            createDownloadItem(
                chapterId = 10L,
                mangaId = 100L,
                mangaTitle = "Yotsuba&!",
                chapterName = "Ch. 1",
                scanlator = "Fan Group",
                downloadState = Download.State.QUEUE,
            )

        // When
        val result = DownloadUiModelMapper.map(listOf(item))

        // Then
        result.totalDownloadsCount shouldBe 1
        result.sections shouldHaveSize 1
        val section = result.sections.single()
        section.sourceName shouldBe MdConstants.name
        section.items shouldHaveSize 1
        section.items.single() shouldBe
            DownloadRowUiModel(
                chapterId = 10L,
                mangaId = 100L,
                mangaTitle = "Yotsuba&!",
                chapterName = "Ch. 1",
                displayState = DownloadDisplayState.Queued,
                isFirst = true,
                isLast = true,
            )
    }

    @Test
    fun `given mixed MangaDex and merged sources with multiple items per section when mapped then assigns independent isFirst and isLast flags per section and exact totalDownloadsCount`() {
        // Given
        val komgaCompositeScanlator =
            "${MergeType.Komga.scanlatorName}${Constants.SCANLATOR_SEPARATOR}Official"
        val downloads =
            listOf(
                createDownloadItem(chapterId = 1L, mangaId = 10L, scanlator = "Group A"),
                createDownloadItem(
                    chapterId = 2L,
                    mangaId = 20L,
                    scanlator = MergeType.Komga.scanlatorName,
                ),
                createDownloadItem(chapterId = 3L, mangaId = 10L, scanlator = ""),
                createDownloadItem(
                    chapterId = 4L,
                    mangaId = 30L,
                    scanlator = MergeType.Suwayomi.scanlatorName,
                ),
                createDownloadItem(
                    chapterId = 5L,
                    mangaId = 20L,
                    scanlator = komgaCompositeScanlator,
                ),
                createDownloadItem(
                    chapterId = 6L,
                    mangaId = 30L,
                    scanlator = MergeType.Suwayomi.scanlatorName,
                ),
                createDownloadItem(chapterId = 7L, mangaId = 11L, scanlator = "Group B"),
            )

        // When
        val result = DownloadUiModelMapper.map(downloads)

        // Then
        result.totalDownloadsCount shouldBe downloads.size
        result.sections shouldHaveSize 3

        val mangaDexSection = result.sections[0]
        mangaDexSection.sourceName shouldBe MdConstants.name
        mangaDexSection.items.map { Triple(it.chapterId, it.isFirst, it.isLast) } shouldBe
            listOf(
                Triple(1L, true, false),
                Triple(3L, false, false),
                Triple(7L, false, true),
            )

        val komgaSection = result.sections[1]
        komgaSection.sourceName shouldBe MergeType.Komga.scanlatorName
        komgaSection.items.map { Triple(it.chapterId, it.isFirst, it.isLast) } shouldBe
            listOf(
                Triple(2L, true, false),
                Triple(5L, false, true),
            )

        val suwayomiSection = result.sections[2]
        suwayomiSection.sourceName shouldBe MergeType.Suwayomi.scanlatorName
        suwayomiSection.items.map { Triple(it.chapterId, it.isFirst, it.isLast) } shouldBe
            listOf(
                Triple(4L, true, false),
                Triple(6L, false, true),
            )
    }

    @Test
    fun `given QUEUE NOT_DOWNLOADED and ERROR download states when mapped then maps to Queued and Error display states`() {
        // Given
        val downloads =
            listOf(
                createDownloadItem(
                    chapterId = 1L,
                    downloadState = Download.State.QUEUE,
                    downloadProgress = 40,
                ),
                createDownloadItem(
                    chapterId = 2L,
                    downloadState = Download.State.NOT_DOWNLOADED,
                    downloadProgress = 0,
                ),
                createDownloadItem(
                    chapterId = 3L,
                    downloadState = Download.State.ERROR,
                    downloadProgress = 75,
                ),
            )

        // When
        val result = DownloadUiModelMapper.map(downloads)

        // Then
        val items = result.sections.single().items
        items[0].displayState shouldBe DownloadDisplayState.Queued
        items[1].displayState shouldBe DownloadDisplayState.Queued
        items[2].displayState shouldBe DownloadDisplayState.Error()
    }

    @Test
    fun `given DOWNLOADING state with boundary and out-of-range progress values when mapped then clamps progress to 0f through 1f`() {
        // Given
        val downloads =
            listOf(
                createDownloadItem(
                    chapterId = 1L,
                    downloadState = Download.State.DOWNLOADING,
                    downloadProgress = -1,
                ),
                createDownloadItem(
                    chapterId = 2L,
                    downloadState = Download.State.DOWNLOADING,
                    downloadProgress = 0,
                ),
                createDownloadItem(
                    chapterId = 3L,
                    downloadState = Download.State.DOWNLOADING,
                    downloadProgress = 50,
                ),
                createDownloadItem(
                    chapterId = 4L,
                    downloadState = Download.State.DOWNLOADING,
                    downloadProgress = 100,
                ),
                createDownloadItem(
                    chapterId = 5L,
                    downloadState = Download.State.DOWNLOADING,
                    downloadProgress = 150,
                ),
            )

        // When
        val result = DownloadUiModelMapper.map(downloads)

        // Then
        val states = result.sections.single().items.map { it.displayState }
        states shouldBe
            listOf(
                DownloadDisplayState.Downloading(progress = 0f),
                DownloadDisplayState.Downloading(progress = 0f),
                DownloadDisplayState.Downloading(progress = 0.5f),
                DownloadDisplayState.Downloading(progress = 1f),
                DownloadDisplayState.Downloading(progress = 1f),
            )
    }
}

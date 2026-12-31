package org.nekomanga.presentation.components

import android.text.format.DateUtils
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter

class ChapterRowUiModelMapperTest {

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given local unavailable chapter when mapped then isLocal is true and isLocked is false`() {
        // Given
        val item =
            createChapterItem(
                scanlator = Constants.LOCAL_SOURCE,
                isUnavailable = true,
            )

        // When
        val model = ChapterRowUiModelMapper.map(item)

        // Then
        model.isLocal shouldBe true
        model.isUnavailable shouldBe true
        model.isUnsupportedGroup shouldBe false
        model.isLocked shouldBe false
    }

    @Test
    fun `given non-local unavailable chapter when mapped then isLocked is true`() {
        // Given
        val item =
            createChapterItem(
                scanlator = "Standard Group",
                isUnavailable = true,
            )

        // When
        val model = ChapterRowUiModelMapper.map(item)

        // Then
        model.isLocal shouldBe false
        model.isUnavailable shouldBe true
        model.isUnsupportedGroup shouldBe false
        model.isLocked shouldBe true
    }

    @Test
    fun `given single unsupported official scanlator when mapped then isUnsupportedGroup and isLocked are true`() {
        // Given
        val officialGroups = MdConstants.UnsupportedOfficialGroupList.toList()

        // When / Then
        for (group in officialGroups) {
            val item = createChapterItem(scanlator = group, isUnavailable = false)
            val model = ChapterRowUiModelMapper.map(item)

            model.isUnsupportedGroup shouldBe true
            model.isLocked shouldBe true
        }
    }

    @Test
    fun `given multi-scanlator string containing unsupported official scanlator when mapped then isUnsupportedGroup and isLocked are true`() {
        // Given
        val multiScanlator = "Community Scans${Constants.SCANLATOR_SEPARATOR}K MANGA"
        val item = createChapterItem(scanlator = multiScanlator, isUnavailable = false)

        // When
        val model = ChapterRowUiModelMapper.map(item)

        // Then
        model.isUnsupportedGroup shouldBe true
        model.isLocked shouldBe true
    }

    @Test
    fun `given merged chapter with unsupported official group segment when mapped then isUnsupportedGroup and isLocked are false`() {
        // Given
        val mergedScanlator =
            "${MergeType.Suwayomi.scanlatorName}${Constants.SCANLATOR_SEPARATOR}Tapas"
        val item = createChapterItem(scanlator = mergedScanlator, isUnavailable = false)

        // When
        val model = ChapterRowUiModelMapper.map(item)

        // Then
        model.isMerged shouldBe true
        model.isUnsupportedGroup shouldBe false
        model.isLocked shouldBe false
    }

    @Test
    fun `given available chapter with supported scanlator when mapped then isLocked is false`() {
        // Given
        val item = createChapterItem(scanlator = "Community Scans", isUnavailable = false)

        // When
        val model = ChapterRowUiModelMapper.map(item)

        // Then
        model.isLocal shouldBe false
        model.isUnavailable shouldBe false
        model.isUnsupportedGroup shouldBe false
        model.isLocked shouldBe false
    }

    @Test
    fun `given read chapter with positive lastPageRead when mapped then pagesLeftText is null`() {
        // Given
        val withPagesLeft = createChapterItem(read = true, lastPageRead = 5, pagesLeft = 10)
        val withoutPagesLeft = createChapterItem(read = true, lastPageRead = 5, pagesLeft = 0)

        // When
        val modelWithPagesLeft = ChapterRowUiModelMapper.map(withPagesLeft)
        val modelWithoutPagesLeft = ChapterRowUiModelMapper.map(withoutPagesLeft)

        // Then
        modelWithPagesLeft.pagesLeftText.shouldBeNull()
        modelWithoutPagesLeft.pagesLeftText.shouldBeNull()
    }

    @Test
    fun `given unread chapter with lastPageRead zero when mapped then pagesLeftText is null`() {
        // Given
        val withPagesLeft = createChapterItem(read = false, lastPageRead = 0, pagesLeft = 15)
        val withoutPagesLeft = createChapterItem(read = false, lastPageRead = 0, pagesLeft = 0)

        // When
        val modelWithPagesLeft = ChapterRowUiModelMapper.map(withPagesLeft)
        val modelWithoutPagesLeft = ChapterRowUiModelMapper.map(withoutPagesLeft)

        // Then
        modelWithPagesLeft.pagesLeftText.shouldBeNull()
        modelWithoutPagesLeft.pagesLeftText.shouldBeNull()
    }

    @Test
    fun `given unread chapter with positive lastPageRead and positive pagesLeft when mapped then pagesLeftText is PluralsResource`() {
        // Given
        val pluralItem = createChapterItem(read = false, lastPageRead = 4, pagesLeft = 12)
        val singularItem = createChapterItem(read = false, lastPageRead = 18, pagesLeft = 1)

        // When
        val pluralModel = ChapterRowUiModelMapper.map(pluralItem)
        val singularModel = ChapterRowUiModelMapper.map(singularItem)

        // Then
        pluralModel.pagesLeftText shouldBe UiText.PluralsResource(R.plurals.pages_left, 12, 12)
        singularModel.pagesLeftText shouldBe UiText.PluralsResource(R.plurals.pages_left, 1, 1)
    }

    @Test
    fun `given unread chapter with positive lastPageRead and zero pagesLeft when mapped then pagesLeftText is page_ StringResource`() {
        // Given
        val item = createChapterItem(read = false, lastPageRead = 7, pagesLeft = 0)

        // When
        val model = ChapterRowUiModelMapper.map(item)

        // Then
        model.pagesLeftText shouldBe UiText.StringResource(R.string.page_, 8)
    }

    @Test
    fun `given blank scanlator when mapped then scanlatorSegments and blockableScanlators are empty`() {
        // Given
        val emptyItem = createChapterItem(scanlator = "", uploader = "SomeUploader")
        val whitespaceItem = createChapterItem(scanlator = "   ", uploader = "SomeUploader")

        // When
        val emptyModel = ChapterRowUiModelMapper.map(emptyItem)
        val whitespaceModel = ChapterRowUiModelMapper.map(whitespaceItem)

        // Then
        emptyModel.scanlatorSegments.shouldBeEmpty()
        emptyModel.blockableScanlators.shouldBeEmpty()
        whitespaceModel.scanlatorSegments.shouldBeEmpty()
        whitespaceModel.blockableScanlators.shouldBeEmpty()
    }

    @Test
    fun `given regular single and multi scanlators with uploader when mapped then subtitle omits uploader and produces Group blockables`() {
        // Given
        val singleItem = createChapterItem(scanlator = "Group Alpha", uploader = "UploaderOne")
        val multiScanlator = "Group Alpha${Constants.SCANLATOR_SEPARATOR}Group Beta"
        val multiItem = createChapterItem(scanlator = multiScanlator, uploader = "UploaderOne")

        // When
        val singleModel = ChapterRowUiModelMapper.map(singleItem)
        val multiModel = ChapterRowUiModelMapper.map(multiItem)

        // Then
        singleModel.isMerged shouldBe false
        singleModel.scanlatorSegments shouldContainExactly listOf("Group Alpha")
        singleModel.blockableScanlators shouldContainExactly
            listOf(BlockableScanlator("Group Alpha", MangaConstants.BlockType.Group))

        multiModel.scanlatorSegments shouldContainExactly listOf(multiScanlator)
        multiModel.blockableScanlators shouldContainExactly
            listOf(
                BlockableScanlator("Group Alpha", MangaConstants.BlockType.Group),
                BlockableScanlator("Group Beta", MangaConstants.BlockType.Group),
            )
    }

    @Test
    fun `given NO_GROUP scanlator with uploader when mapped then subtitle prepends uploader and blockable targets Uploader`() {
        // Given
        val withUploader =
            createChapterItem(scanlator = Constants.NO_GROUP, uploader = "SoloUploader")
        val withoutUploader = createChapterItem(scanlator = Constants.NO_GROUP, uploader = "")

        // When
        val withUploaderModel = ChapterRowUiModelMapper.map(withUploader)
        val withoutUploaderModel = ChapterRowUiModelMapper.map(withoutUploader)

        // Then
        withUploaderModel.scanlatorSegments shouldContainExactly
            listOf("SoloUploader", Constants.NO_GROUP)
        withUploaderModel.blockableScanlators shouldContainExactly
            listOf(BlockableScanlator("SoloUploader", MangaConstants.BlockType.Uploader))

        withoutUploaderModel.scanlatorSegments shouldContainExactly listOf(Constants.NO_GROUP)
        withoutUploaderModel.blockableScanlators.shouldBeEmpty()
    }

    @Test
    fun `given composite group and NO_GROUP or scanlator matching uploader when mapped then blockableScanlators assigns Group and Uploader types`() {
        // Given
        val compositeScanlator = "Group Alpha${Constants.SCANLATOR_SEPARATOR}${Constants.NO_GROUP}"
        val compositeItem =
            createChapterItem(scanlator = compositeScanlator, uploader = "SoloUploader")
        val matchingUploaderItem =
            createChapterItem(scanlator = "DirectUploader", uploader = "DirectUploader")

        // When
        val compositeModel = ChapterRowUiModelMapper.map(compositeItem)
        val matchingUploaderModel = ChapterRowUiModelMapper.map(matchingUploaderItem)

        // Then
        compositeModel.scanlatorSegments shouldContainExactly listOf(compositeScanlator)
        compositeModel.blockableScanlators shouldContainExactly
            listOf(
                BlockableScanlator("Group Alpha", MangaConstants.BlockType.Group),
                BlockableScanlator("SoloUploader", MangaConstants.BlockType.Uploader),
            )

        matchingUploaderModel.blockableScanlators shouldContainExactly
            listOf(BlockableScanlator("DirectUploader", MangaConstants.BlockType.Uploader))
    }

    @Test
    fun `given merged chapter with and without uploader when mapped then isMerged is true and subtitle appends non-blank uploader`() {
        // Given
        val mergeSourceName = MergeType.WeebCentral.scanlatorName
        val mergedWithUploader =
            createChapterItem(scanlator = mergeSourceName, uploader = "MergedGroup")
        val mergedBlankUploader = createChapterItem(scanlator = mergeSourceName, uploader = "")

        // When
        val withUploaderModel = ChapterRowUiModelMapper.map(mergedWithUploader)
        val blankUploaderModel = ChapterRowUiModelMapper.map(mergedBlankUploader)

        // Then
        withUploaderModel.isMerged shouldBe true
        withUploaderModel.scanlatorSegments shouldContainExactly
            listOf(mergeSourceName, "MergedGroup")
        withUploaderModel.blockableScanlators shouldContainExactly
            listOf(BlockableScanlator(mergeSourceName, MangaConstants.BlockType.Group))

        blankUploaderModel.isMerged shouldBe true
        blankUploaderModel.scanlatorSegments shouldContainExactly listOf(mergeSourceName)
    }

    @Test
    fun `given integer decimal and negative chapter numbers when mapped then formattedChapterNumber formats without trailing zeroes`() {
        // Given
        val wholeChapter = createChapterItem(chapterNumber = 1.0f)
        val halfChapter = createChapterItem(chapterNumber = 1.5f)
        val unrecognizedChapter = createChapterItem(chapterNumber = -1.0f)
        val multiDecimalChapter = createChapterItem(chapterNumber = 12.125f)

        // When
        val wholeModel = ChapterRowUiModelMapper.map(wholeChapter)
        val halfModel = ChapterRowUiModelMapper.map(halfChapter)
        val unrecognizedModel = ChapterRowUiModelMapper.map(unrecognizedChapter)
        val multiDecimalModel = ChapterRowUiModelMapper.map(multiDecimalChapter)

        // Then
        wholeModel.formattedChapterNumber shouldBe "1"
        halfModel.formattedChapterNumber shouldBe "1.5"
        unrecognizedModel.formattedChapterNumber shouldBe "-1"
        multiDecimalModel.formattedChapterNumber shouldBe "12.125"
    }

    @Test
    fun `given each Download State when mapped then ChapterDownloadState isDownloaded downloadProgress and legacy round-trip match`() {
        // Given
        val expectedMappings =
            listOf(
                Triple(Download.State.NOT_DOWNLOADED, ChapterDownloadState.None, false),
                Triple(Download.State.QUEUE, ChapterDownloadState.Queued, false),
                Triple(Download.State.DOWNLOADING, ChapterDownloadState.Downloading, false),
                Triple(Download.State.DOWNLOADED, ChapterDownloadState.Downloaded, true),
                Triple(Download.State.ERROR, ChapterDownloadState.Error, false),
            )

        // When / Then
        for ((legacyState, expectedUiState, expectedIsDownloaded) in expectedMappings) {
            val item =
                createChapterItem(
                    downloadState = legacyState,
                    downloadProgress = 42,
                )
            val model = ChapterRowUiModelMapper.map(item)

            model.downloadState shouldBe expectedUiState
            model.isDownloaded shouldBe expectedIsDownloaded
            model.downloadProgress shouldBe 42
            expectedUiState.toLegacyDownloadState() shouldBe legacyState
        }
    }

    @Test
    fun `given list of ChapterItems and upload dates when mapList runs then preserves order metadata and relativeDate`() {
        // Given
        mockkStatic(DateUtils::class)
        every { DateUtils.getRelativeTimeSpanString(1_700_000_000_000L) } returns "2 days ago"

        val first =
            createChapterItem(
                id = 1L,
                name = "Ch. 1 - Start",
                dateUpload = 1_700_000_000_000L,
                language = "en",
                read = false,
                bookmark = true,
            )
        val second =
            createChapterItem(
                id = 2L,
                name = "Ch. 2 - Next",
                dateUpload = 0L,
                language = "ja",
                read = true,
                bookmark = false,
            )

        // When
        val models = ChapterRowUiModelMapper.mapList(listOf(first, second))

        // Then
        models.map { it.id } shouldContainExactly listOf(1L, 2L)
        models[0].name shouldBe "Ch. 1 - Start"
        models[0].relativeDate shouldBe "2 days ago"
        models[0].language shouldBe "en"
        models[0].isRead shouldBe false
        models[0].isBookmarked shouldBe true

        models[1].name shouldBe "Ch. 2 - Next"
        models[1].relativeDate.shouldBeNull()
        models[1].language shouldBe "ja"
        models[1].isRead shouldBe true
        models[1].isBookmarked shouldBe false
    }

    private fun createChapterItem(
        id: Long = 1L,
        name: String = "Chapter 1",
        chapterNumber: Float = 1.0f,
        dateUpload: Long = 0L,
        read: Boolean = false,
        bookmark: Boolean = false,
        lastPageRead: Int = 0,
        pagesLeft: Int = 0,
        language: String = "en",
        scanlator: String = "Fan Scans",
        uploader: String = "",
        isUnavailable: Boolean = false,
        downloadState: Download.State = Download.State.NOT_DOWNLOADED,
        downloadProgress: Int = 0,
    ): ChapterItem {
        val chapter =
            SimpleChapter.create()
                .copy(
                    id = id,
                    mangaId = 10L,
                    name = name,
                    chapterNumber = chapterNumber,
                    dateUpload = dateUpload,
                    read = read,
                    bookmark = bookmark,
                    lastPageRead = lastPageRead,
                    pagesLeft = pagesLeft,
                    language = language,
                    scanlator = scanlator,
                    uploader = uploader,
                    isUnavailable = isUnavailable,
                )
        return ChapterItem(
            chapter = chapter,
            downloadState = downloadState,
            downloadProgress = downloadProgress,
        )
    }
}

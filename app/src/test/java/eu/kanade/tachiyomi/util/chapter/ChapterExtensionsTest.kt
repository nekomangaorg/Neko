package eu.kanade.tachiyomi.util.chapter

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter

class ChapterExtensionsTest {
    @Test
    fun `Missing chapter Test`() {
        val list = listOf(createChp(1f, "test"), createChp(2f, "test2"), createChp(5f, "test5"))
        val count = list.getMissingChapters().count
        count shouldBe "2"
    }

    @Test
    fun `Unnumbered chapter is not a gap before chapter 1`() {
        // A MangaDex oneshot with no chapter number keeps the -1 default
        val list =
            listOf(
                createChp(-1f, "Oneshot"),
                createChp(1f, "test"),
                createChp(2f, "test2"),
                createChp(3f, "test3"),
            )
        val missing = list.getMissingChapters()
        missing.count shouldBe ""
        missing.estimatedChapters shouldBe ""
    }

    @Test
    fun `Last chapter number gets the end mark in the last volume only`() {
        nameWithEndMark(volume = "2", lastVolume = 2) shouldBe "Ch.5 [END]"
        nameWithEndMark(volume = "1", lastVolume = 2) shouldBe "Ch.5"
        nameWithEndMark(volume = "1.5", lastVolume = 2) shouldBe "Ch.5"
    }

    @Test
    fun `MangaBall volume with its prefix is compared by number`() {
        nameWithEndMark(volume = "Vol.2", lastVolume = 2) shouldBe "Ch.5 [END]"
        nameWithEndMark(volume = "Vol.1", lastVolume = 2) shouldBe "Ch.5"
    }

    @Test
    fun `Last chapter gets the end mark when one of the volumes is unknown`() {
        nameWithEndMark(volume = "", lastVolume = 2) shouldBe "Ch.5 [END]"
        nameWithEndMark(volume = "1", lastVolume = null) shouldBe "Ch.5 [END]"
    }

    @Test
    fun `Chapter that is not the last one gets no end mark`() {
        nameWithEndMark(volume = "2", lastVolume = 2, lastChapter = 6) shouldBe "Ch.5"
        nameWithEndMark(volume = "2", lastVolume = 2, lastChapter = null) shouldBe "Ch.5"
    }

    @Test
    fun `Last chapter keeps the end mark that its source gave it`() {
        nameWithEndMark(volume = "2", lastVolume = 2, name = "Ch.5 [END]") shouldBe "Ch.5 [END]"
        nameWithEndMark(volume = "2", lastVolume = 2, name = "Ch.5 [End] v2") shouldBe
            "Ch.5 [End] v2"
    }

    private fun nameWithEndMark(
        volume: String,
        lastVolume: Int?,
        lastChapter: Int? = 5,
        name: String = "Ch.5",
    ): String {
        val manga =
            SManga.create().apply {
                last_volume_number = lastVolume
                last_chapter_number = lastChapter
            }
        val chapter =
            SChapter.create().apply {
                this.name = name
                vol = volume
                chapter_number = 5f
            }
        chapter.addEndMark(manga)
        return chapter.name
    }

    private fun createChp(chapNum: Float, chapName: String): ChapterItem {
        return ChapterItem(
            chapter =
                SimpleChapter(
                    id = 0,
                    mangaId = 0,
                    read = false,
                    bookmark = false,
                    lastPageRead = 0,
                    dateFetch = 0,
                    sourceOrder = 1,
                    url = "",
                    name = chapName,
                    dateUpload = 0,
                    chapterNumber = chapNum,
                    pagesLeft = 0,
                    volume = "",
                    chapterText = "",
                    chapterTitle = "",
                    language = "",
                    mangaDexChapterId = "",
                    oldMangaDexChapterId = null,
                    scanlator = "",
                    uploader = "",
                    isUnavailable = false,
                    smartOrder = 0,
                ),
        )
    }
}

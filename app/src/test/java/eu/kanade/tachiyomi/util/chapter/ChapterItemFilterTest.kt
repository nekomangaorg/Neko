package eu.kanade.tachiyomi.util.chapter

import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter

class ChapterItemFilterTest {

    private val chapterItemFilter =
        ChapterItemFilter(mockk(), mockk(), mockk(), mockk(), mockk(), mockk())

    @Test
    fun `the tenth part of a chapter is not a duplicate of the first one`() {
        partition("Ch.5.1", "Ch.5.10") shouldBe listOf(listOf("Ch.5.1"), listOf("Ch.5.10"))
    }

    @Test
    fun `chapters with the same number are duplicates`() {
        partition("Ch.5.1", "Ch.5.1", "Ch.5.5", "Ch.5.50", "Ch.6") shouldBe
            listOf(listOf("Ch.5.1", "Ch.5.1"), listOf("Ch.5.5", "Ch.5.50"), listOf("Ch.6"))
    }

    @Test
    fun `chapters with the same number in different volumes are not duplicates`() {
        partition("Ch.1", "Vol.1 Ch.1", "Ch.1") shouldBe
            listOf(listOf("Ch.1", "Vol.1 Ch.1", "Ch.1"))
        partition("Vol.1 Ch.1", "Vol.2 Ch.1") shouldBe
            listOf(listOf("Vol.1 Ch.1"), listOf("Vol.2 Ch.1"))
    }

    @Test
    fun `chapters without a number are not duplicates`() {
        partition("Extra", "Extra") shouldBe listOf(listOf("Extra"), listOf("Extra"))
    }

    private fun partition(vararg names: String): List<List<String>> =
        with(chapterItemFilter) {
            names
                .map {
                    ChapterItem(
                        chapter =
                            SimpleChapter.create()
                                .copy(
                                    name = it,
                                    chapterText = it,
                                    volume = it.substringAfter("Vol.", "").substringBefore(" "),
                                ),
                    )
                }
                .partitionByChapterNumber()
                .map { duplicates -> duplicates.map { it.chapter.name } }
        }
}

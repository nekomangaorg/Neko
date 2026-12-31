package eu.kanade.tachiyomi.ui.reader.coil

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderPageStreamTest {

    /** Loader that, like HttpPageLoader, queues a page again on retry and fetches it later. */
    private class RefetchingLoader : PageLoader() {
        val retried = mutableListOf<ReaderPage>()

        override suspend fun getPages(): List<ReaderPage> = emptyList()

        override suspend fun loadPage(page: ReaderPage) {}

        override fun retryPage(page: ReaderPage) {
            retried += page
            page.stream = null
            page.status = Page.State.QUEUE
        }
    }

    /** Loader that, like HttpPageLoader, fetches a queued page once the reader asks for it. */
    private class FetchingLoader(private val bytes: ByteArray) : PageLoader() {
        override suspend fun getPages(): List<ReaderPage> = emptyList()

        override suspend fun loadPage(page: ReaderPage) {
            page.stream = { bytes.inputStream() }
            page.status = Page.State.READY
        }
    }

    /** Loader for local files, which has nothing to fetch again. */
    private class LocalLoader : PageLoader() {
        override suspend fun getPages(): List<ReaderPage> = emptyList()

        override suspend fun loadPage(page: ReaderPage) {}
    }

    private fun readyPage(loader: PageLoader?, stream: () -> InputStream): ReaderPage {
        val chapter = ReaderChapter(Chapter.create()).apply { pageLoader = loader }
        return ReaderPage(index = 0, imageUrl = "img_0", stream = stream).apply {
            this.chapter = chapter
            status = Page.State.READY
        }
    }

    private val missingFile: () -> InputStream = {
        throw FileNotFoundException("open failed: ENOENT (No such file or directory)")
    }

    @Test
    fun `a queued page is loaded before it is opened`() = runTest {
        val chapter =
            ReaderChapter(Chapter.create()).apply {
                pageLoader = FetchingLoader(byteArrayOf(4, 5, 6))
            }
        val page = ReaderPage(index = 0, imageUrl = "img_0").apply { this.chapter = chapter }
        assertEquals(Page.State.QUEUE, page.status)

        assertArrayEquals(byteArrayOf(4, 5, 6), openReaderPageStream(page).use { it.readBytes() })
    }

    @Test
    fun `a ready page whose cached file is gone is fetched again`() = runTest {
        val loader = RefetchingLoader()
        val page = readyPage(loader, missingFile)

        val opened = async { openReaderPageStream(page).use { it.readBytes() } }
        runCurrent()
        assertEquals(listOf(page), loader.retried)

        page.stream = { byteArrayOf(1, 2, 3).inputStream() }
        page.status = Page.State.READY

        assertArrayEquals(byteArrayOf(1, 2, 3), opened.await())
    }

    @Test
    fun `a page fetched again that fails keeps the error`() = runTest {
        val loader = RefetchingLoader()
        val page = readyPage(loader, missingFile)

        val opened = async { runCatching { openReaderPageStream(page) } }
        runCurrent()
        page.status = Page.State.ERROR

        assertTrue(opened.await().exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `a missing local file is not fetched again`() = runTest {
        val page = readyPage(LocalLoader(), missingFile)

        val error = runCatching { openReaderPageStream(page) }.exceptionOrNull()

        assertTrue(error is FileNotFoundException)
    }

    @Test
    fun `a missing file of a page without a loader is not fetched again`() = runTest {
        val page = readyPage(null, missingFile)

        val error = runCatching { openReaderPageStream(page) }.exceptionOrNull()

        assertTrue(error is FileNotFoundException)
    }

    @Test
    fun `a read error other than a missing file is not fetched again`() = runTest {
        val loader = RefetchingLoader()
        val page = readyPage(loader) { throw IOException("read failed") }

        val error = runCatching { openReaderPageStream(page) }.exceptionOrNull()

        assertEquals("read failed", error?.message)
        assertTrue(loader.retried.isEmpty())
    }
}

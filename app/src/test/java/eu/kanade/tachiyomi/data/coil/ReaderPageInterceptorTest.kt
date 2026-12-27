package eu.kanade.tachiyomi.data.coil

import coil3.intercept.Interceptor
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderPageInterceptorTest {

    private val interceptor = ReaderPageInterceptor()
    private val page =
        ReaderPage(0).apply { chapter = ReaderChapter(Chapter.create().apply { id = 1L }) }

    /** An image request that loads until it is cancelled or [finish] is called. */
    private inner class Load(scope: TestScope, private val data: Any) : Interceptor.Chain {
        private val result = CompletableDeferred<ImageResult>()
        private val job: Job = scope.launch { interceptor.intercept(this@Load) }
        var hasStarted = false
            private set

        override val request = mockk<ImageRequest>()
        override val size = Size.ORIGINAL

        init {
            every { request.data } returns data
        }

        override fun withRequest(request: ImageRequest) = this

        override fun withSize(size: Size) = this

        override suspend fun proceed(): ImageResult {
            hasStarted = true
            return result.await()
        }

        fun finish() = result.complete(mockk<SuccessResult>())

        fun cancel() = job.cancel()
    }

    /** Asks for the image of each entry of [data], and gives the requests that load at once. */
    private fun startsAtOnce(vararg data: Any): List<Boolean> {
        val started = mutableListOf<Boolean>()
        runTest {
            val loads = data.map { Load(this, it) }
            runCurrent()
            started += loads.map { it.hasStarted }
            repeat(loads.size) {
                loads.forEach { it.finish() }
                runCurrent()
            }
            assertEquals(List(loads.size) { true }, loads.map { it.hasStarted })
        }
        return started
    }

    @Test
    fun `a second request for a page waits for the first one`() {
        assertEquals(listOf(true, false, false), startsAtOnce(page, page, page))
    }

    @Test
    fun `the halves of a split page wait for each other and for the whole page`() {
        assertEquals(
            listOf(true, false, false),
            startsAtOnce(page, InsertPage(page), InsertPage(page)),
        )
    }

    @Test
    fun `a second request for a slice waits for the first one`() {
        val slice = ReaderPageSplit(page, topOffset = 0, splitHeight = 1000)

        assertEquals(listOf(true, false), startsAtOnce(slice, slice))
    }

    @Test
    fun `different pages and slices load at the same time`() {
        val nextPage = ReaderPage(1).apply { chapter = page.chapter }
        val slices = List(3) { ReaderPageSplit(page, topOffset = it * 1000, splitHeight = 1000) }

        assertEquals(List(5) { true }, startsAtOnce(page, nextPage, *slices.toTypedArray()))
    }

    @Test
    fun `requests for other images do not wait`() {
        val cover = "https://uploads.example.org/covers/1.jpg"

        assertEquals(listOf(true, true), startsAtOnce(cover, cover))
    }

    @Test
    fun `the next request starts when the running one is cancelled`() = runTest {
        val first = Load(this, page)
        val second = Load(this, page)
        runCurrent()
        assertEquals(false, second.hasStarted)

        first.cancel()
        runCurrent()

        assertEquals(true, second.hasStarted)
        second.finish()
    }

    @Test
    fun `a request that is cancelled while it waits does not hold up the next one`() = runTest {
        val first = Load(this, page)
        val second = Load(this, page)
        val third = Load(this, page)
        runCurrent()
        assertEquals(false, third.hasStarted)

        second.cancel()
        first.finish()
        runCurrent()

        assertEquals(listOf(false, true), listOf(second.hasStarted, third.hasStarted))
        third.finish()
    }
}

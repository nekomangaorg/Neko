package eu.kanade.tachiyomi.data.download

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * Threads for the coroutines of a [Downloader] under test.
 *
 * A download that still runs after its test calls mocks that the test has removed. That exception
 * fails the next test that uses runTest, in any class. So a test pauses the downloader, calls
 * [awaitEnd], and only then removes its mocks.
 */
internal class DownloaderThreads {

    private val executor = Executors.newCachedThreadPool()

    val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

    /** Waits until the last coroutine has ended. The downloader cannot start again after this. */
    fun awaitEnd() {
        executor.shutdown()
        check(executor.awaitTermination(10, TimeUnit.SECONDS)) { "a download did not end in 10 s" }
    }
}

package eu.kanade.tachiyomi.ui.reader.coil

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit
import kotlinx.coroutines.sync.withLock

/**
 * Lets only one request at a time load the image of a reader page or slice.
 *
 * The viewer and the preloader often ask for a page at the same time, for example when its download
 * ends. Coil does not share the work of requests that run, so each of them decodes the page. Here
 * the second request waits for the first one, and then finds the image in the memory cache.
 */
internal class ReaderPageInterceptor : Interceptor {

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val lock =
            when (val data = chain.request.data) {
                is ReaderPage -> data.imageLock
                is ReaderPageSplit -> data.imageLock
                else -> return chain.proceed()
            }
        return lock.withLock { chain.proceed() }
    }
}

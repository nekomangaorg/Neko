package eu.kanade.tachiyomi.source.model

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import tachiyomi.core.network.ProgressListener

open class Page(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
    val mangaDexChapterId: String = "",
    var uri: Uri? = null, // Deprecated but can't be deleted due to extensions
) : ProgressListener {

    val number: Int
        get() = index + 1

    private val _statusFlow = MutableStateFlow(State.QUEUE)

    val statusFlow = _statusFlow.asStateFlow()
    var status: State
        get() = _statusFlow.value
        set(value) {
            if (value != State.ERROR) errorMessage = null
            _statusFlow.value = value
        }

    /** Why the page is in [State.ERROR], for the reader's error overlay. Set before [status]. */
    var errorMessage: String? = null

    private val _progressFlow = MutableStateFlow(0)

    val progressFlow = _progressFlow.asStateFlow()
    var progress: Int
        get() = _progressFlow.value
        set(value) {
            _progressFlow.value = value
        }

    override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {
        progress =
            if (contentLength > 0) {
                (100 * bytesRead / contentLength).toInt()
            } else {
                -1
            }
    }

    enum class State {
        QUEUE,
        LOAD_PAGE,
        DOWNLOAD_IMAGE,
        READY,
        ERROR,
    }
}

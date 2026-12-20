package org.nekomanga.logging

import android.util.Log
import com.google.firebase.crashlytics.FirebaseCrashlytics
import java.util.concurrent.CancellationException as JvmCancellationException
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

class CrashReportingTree : Timber.Tree() {
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        if (t is CancellationException || t is JvmCancellationException) {
            return
        }

        val crashlytics =
            try {
                FirebaseCrashlytics.getInstance()
            } catch (ignored: IllegalStateException) {
                null
            }

        if (crashlytics != null) {
            if (priority == Log.ERROR) {
                crashlytics.log(message)
                if (t == null) {
                    crashlytics.recordException(Throwable(message))
                } else {
                    crashlytics.recordException(t)
                }
            } else if (priority == Log.WARN) {
                crashlytics.log(message)
            }
        }

        if (priority >= Log.INFO && Timber.forest().none { it is Timber.DebugTree }) {
            // Timber has already added the stack trace of t to the message
            logcatEntries(message).forEach { Log.println(priority, tag ?: "Neko", it) }
        }
    }

    /**
     * Splits [message] at line ends into parts that fit a logcat entry. Android 10 and older cut
     * off the rest of a longer text, and a stack trace has its last cause at the end.
     */
    private fun logcatEntries(message: String): List<String> = buildList {
        var start = 0
        while (message.length - start > MAX_ENTRY_LENGTH) {
            val limit = start + MAX_ENTRY_LENGTH
            val lineEnd = (limit downTo start + 1).firstOrNull { message[it] == '\n' }
            if (lineEnd != null) {
                add(message.substring(start, lineEnd))
                start = lineEnd + 1
            } else {
                // Keeps both halves of a surrogate pair, such as an emoji, in one part
                val end = if (message[limit - 1].isHighSurrogate()) limit - 1 else limit
                add(message.substring(start, end))
                start = end
            }
        }
        if (start < message.length) add(message.substring(start))
    }

    companion object {
        /** Characters, each up to 3 bytes. An entry holds 4068 bytes, the tag included. */
        private const val MAX_ENTRY_LENGTH = 1300
    }
}

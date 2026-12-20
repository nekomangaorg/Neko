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
        var rest = message
        while (rest.length > MAX_ENTRY_LENGTH) {
            val lineEnd = rest.lastIndexOf('\n', startIndex = MAX_ENTRY_LENGTH)
            val end = if (lineEnd > 0) lineEnd else MAX_ENTRY_LENGTH
            add(rest.take(end))
            rest = rest.drop(end).removePrefix("\n")
        }
        if (rest.isNotEmpty()) add(rest)
    }

    companion object {
        /** Characters. An entry holds 4068 bytes, so the tag and non-ASCII text have room. */
        private const val MAX_ENTRY_LENGTH = 3000
    }
}

package org.nekomanga.logging

import android.util.Log
import com.google.firebase.crashlytics.FirebaseCrashlytics
import io.mockk.MockKAnnotations
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import timber.log.Timber

class CrashReportingTreeTest {

    private val mockCrashlytics = mockk<FirebaseCrashlytics>(relaxed = true)
    private val printed = mutableListOf<String>()

    @BeforeEach
    fun setUp() {
        MockKAnnotations.init(this)
        mockkStatic(FirebaseCrashlytics::class)
        mockkStatic(Log::class)

        every { FirebaseCrashlytics.getInstance() } returns mockCrashlytics
        every { Log.println(any(), any(), capture(printed)) } returns 0
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
        unmockkStatic(FirebaseCrashlytics::class)
        unmockkStatic(Log::class)
    }

    @Test
    fun `log debug level does not write to logcat`() {
        val tree = CrashReportingTree()
        Timber.plant(tree)

        Timber.tag("TestTag").d("Debug Message")

        verify(exactly = 0) { Log.println(any(), any(), any()) }
        verify(exactly = 0) { mockCrashlytics.log(any()) }
    }

    @Test
    fun `log info level writes to logcat`() {
        val tree = CrashReportingTree()
        Timber.plant(tree)

        Timber.tag("TestTag").i("Info Message")

        verify(exactly = 1) { Log.println(Log.INFO, "TestTag", "Info Message") }
        verify(exactly = 0) { mockCrashlytics.log(any()) }
    }

    @Test
    fun `log warn level writes to logcat and logs warning to crashlytics`() {
        val tree = CrashReportingTree()
        Timber.plant(tree)

        Timber.tag("TestTag").w("Warn Message")

        verify(exactly = 1) { Log.println(Log.WARN, "TestTag", "Warn Message") }
        verify(exactly = 1) { mockCrashlytics.log("Warn Message") }
    }

    @Test
    fun `log error level writes to logcat and records exception`() {
        val tree = CrashReportingTree()
        Timber.plant(tree)
        val exception = Exception("Error Exception")

        Timber.tag("TestTag").e(exception, "Error Message")

        verify(exactly = 1) {
            Log.println(
                Log.ERROR,
                "TestTag",
                match { it.contains("Error Message") && it.contains("Error Exception") },
            )
        }
        verify(exactly = 1) { mockCrashlytics.recordException(exception) }
    }

    @Test
    fun `log error level writes the stack trace to logcat once`() {
        val exception = exceptionWithFrames(3)
        Timber.plant(CrashReportingTree())

        Timber.e(exception, "Error Message")

        assertEquals(listOf("Error Message\n" + exception.stackTraceToString()), printed)
        verify(exactly = 1) { Log.println(Log.ERROR, "Neko", any()) }
    }

    @Test
    fun `log error level writes the whole stack trace when it is longer than a logcat entry`() {
        // Each of these characters takes 3 bytes
        val message = "Failed to refresh " + "漫画".repeat(100)
        val exception = exceptionWithFrames(200, cause = exceptionWithFrames(150))
        Timber.plant(CrashReportingTree())

        Timber.e(exception, message)

        assertEquals("$message\n${exception.stackTraceToString()}", printed.joinToString("\n"))
        assertTrue(printed.all(::fitsLogcatEntry))
    }

    @Test
    fun `log warn level writes a line that is longer than a logcat entry in parts`() {
        // Each of these characters takes 3 bytes
        val message = "漫画".repeat(2_500)
        Timber.plant(CrashReportingTree())

        Timber.w(message)

        assertEquals(message, printed.joinToString(""))
        assertTrue(printed.all(::fitsLogcatEntry))
    }

    @Test
    fun `log warn level keeps both halves of an emoji in one part`() {
        // The x puts each emoji at an odd index, so a cut at an even one would split it
        val message = "x" + "\uD83D\uDE00".repeat(2_000)
        Timber.plant(CrashReportingTree())

        Timber.w(message)

        assertEquals(message, printed.joinToString(""))
        assertTrue(printed.none { it.last().isHighSurrogate() })
    }

    @Test
    fun `log error level with CancellationException does not record exception or write to logcat`() {
        val tree = CrashReportingTree()
        Timber.plant(tree)
        val exception = kotlinx.coroutines.CancellationException("Job was cancelled")

        Timber.tag("TestTag").e(exception, "Cancelled")

        verify(exactly = 0) { Log.println(any(), any(), any()) }
        verify(exactly = 0) { mockCrashlytics.recordException(any()) }
    }

    private fun exceptionWithFrames(count: Int, cause: Throwable? = null): Exception =
        Exception("Error Exception", cause).apply {
            stackTrace =
                Array(count) {
                    StackTraceElement("org.nekomanga.Example", "call$it", "Example.kt", it)
                }
        }

    /** An entry has 4068 bytes: the priority, then tag and text, each ending in a 0 byte. */
    private fun fitsLogcatEntry(text: String): Boolean =
        1 + "Neko".length + 1 + text.toByteArray().size + 1 <= 4068
}
